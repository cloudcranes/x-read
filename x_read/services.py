"""Reading operations and bounded successful-result caching."""
import hashlib
import json
import logging
import secrets
from datetime import datetime, timezone
from collections import OrderedDict
from collections.abc import Awaitable, Callable
from typing import Any, TypeVar

from pydantic import BaseModel
from x_read.config import Settings
from x_read.models import (
    AuthorBooksResult,
    AuthorProfile,
    Book,
    BookReviewsResult,
    ChapterContent,
    ChapterReviewsResult,
    Directory,
    HotSearchItem,
    PrefetchResult,
    RankingCatalog,
    RankingPage,
    SearchResult,
    SourceError,
)
from x_read.sources.base import BookSource
from x_read.storage import Store

M = TypeVar("M", bound=BaseModel)
log = logging.getLogger("x_read")


class Reader:
    def __init__(self, source: BookSource, store: Store, settings: Settings):
        self.source, self.store, self.settings = source, store, settings
        # Provider cursors are signed with a per-instance key. Do not reuse a
        # persisted first page (containing an old cursor) after process restart.
        self._search_session = secrets.token_hex(16)
        # 章节存在性校验索引：{book_id: (directory_total, frozenset(chapter_ids))}。
        # validate_chapter 每次写进度/书签都会调用，原先每次反序列化整本目录并
        # O(n) 线性扫描。这里缓存已解析的章节 id 集合，写入时只做 O(1) 命中判断；
        # 目录 total 变化（如章节增补后重新拉取）会自然使索引失效重建。
        # OrderedDict + 上限淘汰：单进程内 book_id 无界增长会导致常驻内存持续膨胀，
        # 用 LRU 上限封顶（命中即移到末尾，超限丢最旧）。
        self._chapter_index: "OrderedDict[str, tuple[int, frozenset[str]]]" = OrderedDict()
        self._chapter_index_cap = 512

    @staticmethod
    def check_source(source: str):
        if source != "fanqie":
            raise SourceError("SOURCE_NOT_FOUND", "书源不存在", 404)

    async def _cached(self, kind: str, args: list[Any], model: type[M], call: Callable[[BookSource], Awaitable[M]], *, refresh: bool = False) -> tuple[M, dict]:
        identity = [self.source.provider, kind, args]
        key = kind + ":" + hashlib.sha256(json.dumps(identity, ensure_ascii=False).encode()).hexdigest()
        try:
            hit = None if refresh else self.store.cache_get(key)
            if hit:
                return model.model_validate(hit["value"]), {"cached": True, "stale": False}
        except Exception:
            log.warning("cache read failed")
        try:
            result = await call(self.source)
        except SourceError as error:
            if error.temporary and kind != "search":
                try:
                    hit = self.store.cache_get(key, allow_stale=True)
                    if hit:
                        return model.model_validate(hit["value"]), {"cached": True, "stale": True, "reason": error.code}
                except Exception:
                    log.warning("stale cache read failed")
            raise
        ttl = self.settings.chapter_ttl if kind == "chapter" else self.settings.metadata_ttl
        if kind == "search":
            ttl = min(ttl, 300)  # Always shorter than the provider's 900s cursor TTL.
        try:
            self.store.cache_put(key, result.model_dump(mode="json"), ttl)
        except Exception:
            log.warning("cache write failed")
        return result, {"cached": False, "stale": False}

    async def search(self, query: str, cursor: str | None):
        # Cursor validation/expiry must run even if an identical cursor was cached.
        if cursor:
            return await self.source.search(query, cursor), {"cached": False, "stale": False}
        return await self._cached("search", [self._search_session, query], SearchResult, lambda s: s.search(query))

    async def book(self, book_id: str, *, refresh: bool = False):
        return await self._cached("book", [book_id], Book, lambda s: s.get_book(book_id), refresh=refresh)

    async def check_updates(self, source: str, book_id: str):
        self.check_source(source)
        before = self.store.shelf_get(source, book_id)
        if before is None:
            raise SourceError("SHELF_NOT_FOUND", "该书尚未加入书架", 404)
        fresh, meta = await self.book(book_id, refresh=True)
        if meta["stale"]:
            raise SourceError("UPSTREAM_UNAVAILABLE", "更新检查未取得最新数据", 503)
        old_id, new_id = before.get("latest_chapter_id"), fresh.latest_chapter_id
        old_count, new_count = before.get("chapter_count"), fresh.chapter_count
        # Missing fields mean unknown, not 'no update'. A shrinking count is
        # metadata change, not evidence of newly published chapters.
        added = max(0, new_count - old_count) if old_count is not None and new_count is not None else None
        if old_id is not None and new_id is not None:
            updated = old_id != new_id
        elif added is not None:
            updated = added > 0
        else:
            updated = None
        saved = self.store.shelf_refresh(fresh)
        if saved is None:
            raise SourceError("SHELF_NOT_FOUND", "检查期间该书已移出书架", 404)
        return {"source": source, "book_id": book_id, "updated": updated,
                "added_chapters": added, "previous_latest_chapter_id": old_id,
                "latest_chapter_id": new_id, "book": fresh, "checked_at": datetime.now(timezone.utc).isoformat()}, meta

    async def directory(self, book_id: str):
        return await self._cached("directory", [book_id], Directory, lambda s: s.get_chapters(book_id))

    async def chapter(self, book_id: str, chapter_id: str):
        return await self._cached("chapter", [book_id, chapter_id], ChapterContent, lambda s: s.get_chapter(book_id, chapter_id))

    async def validate_chapter(self, book_id: str, chapter_id: str):
        directory, meta = await self.directory(book_id)
        if meta["stale"]:
            raise SourceError("UPSTREAM_UNAVAILABLE", "目录暂时不可刷新，请稍后保存进度", 503)
        ids = frozenset(ch.chapter_id for ch in directory.chapters)
        cached = self._chapter_index.get(book_id)
        # 只比 total 不够：章节总数不变但集合变了（上游换章/删旧增新、
        # total 因去重口径与实际章节数不一致等）时旧索引不会失效，导致
        # 旧章被误接受、新章被误判 404。这里直接比对章节 id 集合本身。
        if cached is None or cached[1] != ids:
            cached = (directory.total, ids)
            self._chapter_index[book_id] = cached
            self._chapter_index.move_to_end(book_id)
            # LRU 上限：超过容量淘汰最旧条目，避免进程内无界增长。
            while len(self._chapter_index) > self._chapter_index_cap:
                self._chapter_index.popitem(last=False)
        else:
            self._chapter_index.move_to_end(book_id)
        if chapter_id not in ids:
            raise SourceError("CHAPTER_NOT_FOUND", "章节不属于指定书籍", 404)

    async def ranking_catalog(self, source: str = "fanqie"):
        self.check_source(source)
        if not hasattr(self.source, "ranking_catalog"):
            raise SourceError("UNSUPPORTED", "书源不支持排行榜", 501)
        return await self._cached("ranking_catalog", [], RankingCatalog, lambda s: s.ranking_catalog())

    async def rankings(self, source: str = "fanqie", gender: str = "male", type: str = "reading", category: str | None = None, page: int = 1, version: str | None = None):
        self.check_source(source)
        if not hasattr(self.source, "rankings"):
            raise SourceError("UNSUPPORTED", "书源不支持排行榜", 501)
        return await self._cached(
            "rankings",
            [gender, type, category, page, version],
            RankingPage,
            lambda s: s.rankings(gender=gender, type=type, category=category, page=page, version=version),
        )

    def _provider_for(self, method_name: str):
        return self.source if hasattr(self.source, method_name) else None

    async def hot_search(self, source: str = "fanqie"):
        self.check_source(source)
        provider = self._provider_for("get_hot_search")
        if not provider:
            raise SourceError("NOT_FOUND", "接口不存在", 404)
        identity = [provider.provider, None, "hot_search", []]
        key = "hot_search:" + hashlib.sha256(json.dumps(identity, ensure_ascii=False).encode()).hexdigest()
        try:
            hit = self.store.cache_get(key)
        except Exception:
            log.warning("cache read failed")
            hit = None
        if hit:
            return [HotSearchItem.model_validate(x) for x in hit["value"]], {"cached": True, "stale": False}
        try:
            res = await provider.get_hot_search()
        except SourceError as error:
            if error.temporary:
                try:
                    hit = self.store.cache_get(key, allow_stale=True)
                except Exception:
                    log.warning("stale cache read failed")
                    hit = None
                if hit:
                    return [HotSearchItem.model_validate(x) for x in hit["value"]], {"cached": True, "stale": True, "reason": error.code}
            raise
        try:
            self.store.cache_put(key, [x.model_dump(mode="json") for x in res], 1800)
        except Exception:
            log.warning("cache write failed")
        return res, {"cached": False, "stale": False}

    async def related_books(self, source: str, book_id: str):
        self.check_source(source)
        provider = self._provider_for("get_related_books")
        if not provider:
            raise SourceError("NOT_FOUND", "接口不存在", 404)
        identity = [provider.provider, None, "related_books", [book_id]]
        key = "related_books:" + hashlib.sha256(json.dumps(identity, ensure_ascii=False).encode()).hexdigest()
        try:
            hit = self.store.cache_get(key)
        except Exception:
            log.warning("cache read failed")
            hit = None
        if hit:
            return [Book.model_validate(x) for x in hit["value"]], {"cached": True, "stale": False}
        try:
            res = await provider.get_related_books(book_id)
        except SourceError as error:
            if error.temporary:
                try:
                    hit = self.store.cache_get(key, allow_stale=True)
                except Exception:
                    log.warning("stale cache read failed")
                    hit = None
                if hit:
                    return [Book.model_validate(x) for x in hit["value"]], {"cached": True, "stale": True, "reason": error.code}
            raise
        try:
            self.store.cache_put(key, [x.model_dump(mode="json") for x in res], self.settings.metadata_ttl)
        except Exception:
            log.warning("cache write failed")
        return res, {"cached": False, "stale": False}

    async def book_reviews(self, source: str, book_id: str, offset: int = 0, count: int = 20):
        self.check_source(source)
        provider = self._provider_for("get_book_reviews")
        if not provider:
            raise SourceError("NOT_FOUND", "接口不存在", 404)
        return await self._cached("book_reviews", [book_id, offset, count], BookReviewsResult, lambda s: provider.get_book_reviews(book_id, offset, count))

    async def chapter_reviews(self, source: str, book_id: str, chapter_id: str):
        self.check_source(source)
        await self.validate_chapter(book_id, chapter_id)
        provider = self._provider_for("get_chapter_reviews")
        if not provider:
            raise SourceError("NOT_FOUND", "接口不存在", 404)
        return await self._cached("chapter_reviews", [chapter_id], ChapterReviewsResult, lambda s: provider.get_chapter_reviews(chapter_id))

    async def author_profile(self, source: str, author_id: str):
        self.check_source(source)
        provider = self._provider_for("get_author")
        if not provider:
            raise SourceError("NOT_FOUND", "接口不存在", 404)
        return await self._cached("author_profile", [author_id], AuthorProfile, lambda s: provider.get_author(author_id))

    async def author_books(self, source: str, author_id: str, offset: int = 0, count: int = 20):
        self.check_source(source)
        provider = self._provider_for("get_author_books")
        if not provider:
            raise SourceError("NOT_FOUND", "接口不存在", 404)
        return await self._cached("author_books", [author_id, offset, count], AuthorBooksResult, lambda s: provider.get_author_books(author_id, offset, count))

    async def prefetch_chapters(self, source: str, book_id: str, chapter_ids: list[str]) -> tuple[PrefetchResult, dict]:
        self.check_source(source)
        if not chapter_ids:
            return PrefetchResult(prefetched_count=0, chapter_ids=[]), {"cached": False, "stale": False}
        directory, _ = await self.directory(book_id)
        valid_cids = {c.chapter_id for c in directory.chapters}
        target_cids = [cid for cid in chapter_ids if cid in valid_cids]
        if not target_cids:
            return PrefetchResult(prefetched_count=0, chapter_ids=[]), {"cached": False, "stale": False}

        needed_cids = []
        for cid in target_cids:
            identity = [self.source.provider, "chapter", [book_id, cid]]
            key = "chapter:" + hashlib.sha256(json.dumps(identity, ensure_ascii=False).encode()).hexdigest()
            if not self.store.cache_get(key):
                needed_cids.append(cid)

        if not needed_cids:
            return PrefetchResult(prefetched_count=0, chapter_ids=target_cids), {"cached": True, "stale": False}

        prefetched = []
        for cid in needed_cids:
            if cid not in prefetched:
                try:
                    await self.chapter(book_id, cid)
                    prefetched.append(cid)
                except Exception as e:
                    log.warning("prefetch chapter %s failed: %s", cid, e)

        return PrefetchResult(prefetched_count=len(prefetched), chapter_ids=target_cids), {"cached": False, "stale": False}


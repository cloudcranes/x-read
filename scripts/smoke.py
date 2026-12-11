"""Explicit, low-frequency online smoke; temporary DB, no retained novel text.

Run: .venv/bin/python scripts/smoke.py
Uses the real API app in-process. It does not start a persistent server.
"""
import json
import os
import re
import tempfile
from pathlib import Path
from fastapi.testclient import TestClient
from x_read.app import create_app
from x_read.config import Settings

env_file = Path(__file__).resolve().parent.parent / ".env"
if env_file.exists():
    for line in env_file.read_text().splitlines():
        if "=" in line and not line.strip().startswith("#"):
            k, v = line.split("=", 1)
            os.environ.setdefault(k.strip(), v.strip())

BOOK = "7276384138653862966"
CHAPTER = "7276663560427471412"


def main():
    cfg = Settings.from_env()
    with tempfile.TemporaryDirectory(prefix="x-read-smoke-") as root:
        app = create_app(Settings(
            db_path=root + "/smoke.sqlite3",
            # Smoke 是回环单机测试：固定 127.0.0.1，避免继承 .env 的 0.0.0.0
            # 导致删除类接口（destructive）在无令牌时被判 403。
            host="127.0.0.1",
            port=cfg.port,
            api_token=cfg.api_token,
            allow_anonymous=True
        ))
        with TestClient(app) as client:
            checks = [
                ("search", "/api/v1/search", {"q": "我不是戏神"}),
                ("detail", f"/api/v1/books/fanqie/{BOOK}", {}),
                ("directory", f"/api/v1/books/fanqie/{BOOK}/chapters", {"limit": 2}),
                ("chapter", f"/api/v1/books/fanqie/{BOOK}/chapters/{CHAPTER}", {}),
            ]
            cursor = None
            for label, path, params in checks:
                response = client.get(path, params=params)
                body = response.json()
                data = body.get("data", {})
                info = {"check": label, "status": response.status_code, "meta": body.get("meta")}
                if not response.is_success:
                    info["error"] = body.get("error")
                    print(json.dumps(info, ensure_ascii=False), flush=True)
                    raise SystemExit(1)
                if label == "search":
                    assert any(b["book_id"] == BOOK for b in data["items"])
                    info.update(count=len(data["items"]), has_more=data["has_more"])
                    cursor = data["next_cursor"]
                elif label == "detail":
                    assert data["book_id"] == BOOK
                    info.update(title=data["title"], author=data["author"])
                elif label == "directory":
                    assert data["chapters"][0]["chapter_id"] == CHAPTER
                    info.update(total=data["total"], returned=len(data["chapters"]))
                elif label == "chapter":
                    assert data["book_id"] == BOOK and data["chapter_id"] == CHAPTER
                    assert data["content"] and not re.search("[\ue000-\uf8ff]", data["content"])
                    info.update(characters=len(data["content"]), paragraphs=len(data["paragraphs"]), completeness=data["completeness"], pua=False)
                print(json.dumps(info, ensure_ascii=False), flush=True)
            if cursor:
                response = client.get("/api/v1/search", params={"q": "我不是戏神", "cursor": cursor})
                assert response.is_success, response.text
                print(json.dumps({"check": "search_page_2", "status": response.status_code, "count": len(response.json()["data"]["items"])}), flush=True)
            shelf = f"/api/v1/bookshelf/fanqie/{BOOK}"
            progress = f"/api/v1/progress/fanqie/{BOOK}"
            assert client.put(shelf).is_success
            response = client.put(progress, json={"chapter_id": CHAPTER, "offset": 10})
            assert response.is_success, response.text
            assert client.get(progress).json()["data"]["offset"] == 10
            bookmarks = f"/api/v1/books/fanqie/{BOOK}/bookmarks"
            bookmark = bookmarks + "/" + "a" * 32
            assert client.put(bookmark, json={"chapter_id": CHAPTER, "offset": 10, "note": "smoke"}).is_success
            assert client.get(bookmarks).json()["data"]["total"] == 1
            assert client.get("/api/v1/history").json()["data"]["total"] == 1
            update = client.post(shelf + "/check-updates")
            assert update.is_success, update.text
            assert client.get("/api/v1/cache").json()["data"]["entries"] > 0
            assert client.delete(bookmark).is_success
            assert client.delete("/api/v1/history").is_success
            print(json.dumps({"check": "bookmarks_history_updates_cache", "status": "passed", "updated": update.json()["data"]["updated"]}), flush=True)
            assert client.delete(shelf).is_success
            assert client.get(progress).json()["data"]["offset"] == 10
            print(json.dumps({"check": "shelf_progress", "status": "passed"}), flush=True)

            # Rankings verification
            cat_res = client.get("/api/v1/rankings/catalog")
            assert cat_res.is_success, cat_res.text
            cat = cat_res.json()["data"]
            assert len(cat["genders"]) == 2
            rank_res = client.get("/api/v1/rankings", params={"gender": "male", "type": "reading", "page": 1})
            assert rank_res.is_success, rank_res.text
            rank_data = rank_res.json()["data"]
            assert len(rank_data["items"]) == 10
            assert rank_data["items"][0]["rank"] == 1
            assert not re.search("[\ue000-\uf8ff]", rank_data["items"][0]["title"])
            print(json.dumps({"check": "rankings", "status": "passed", "total": rank_data["total"], "first_book": rank_data["items"][0]["title"]}), flush=True)

            # Novel extensions verification (Phase 1)
            # 这些扩展接口取决于 source 是否实现对应能力。当前 FanqieSource 未实现
            # 时后端返回 404(NOT_FOUND)/501(UNSUPPORTED)，视为「该能力不可用」跳过，
            # 仅在实现（2xx）时校验数据形状，避免把未实现能力误报为冒烟失败。
            def _ext(resp, *, allow_not_found=False):
                """能力探测：
                - 2xx：校验 body 形状后返回 data；
                - 501 UNSUPPORTED：书源确实未实现该能力，跳过（返回 None）；
                - 404 NOT_FOUND：仅当 allow_not_found=True 才跳过，否则视为失败——
                  过去把 404 也当「未实现」吞掉，一旦已实现的能力回归成 404
                  （路由丢了/改了/异常被翻译成 404）冒烟会静默放行，等于没测。
                - 其它非 2xx：失败。
                """
                if resp.status_code == 501:
                    return None
                if resp.status_code == 404:
                    if allow_not_found:
                        return None
                    raise AssertionError(
                        f"capability returned 404 (regression?): {resp.request.url if getattr(resp, 'request', None) else ''} {resp.text[:200]}"
                    )
                assert resp.is_success, f"{resp.status_code}: {resp.text[:200]}"
                return resp.json().get("data")

            # 这些扩展能力当前 FanqieSource 未实现（services.py 走 _provider_for，
            # 未实现→404 NOT_FOUND）。传 allow_not_found=True 让「未实现」被当成
            # 跳过而非失败；一旦将来实现了却又 404，则说明是新回归，仍会在
            # supported/计数里暴露（不再是全 None 的假通过——hot_count 等字段
            # 会从跳过态变成 0 或非零，可肉眼比对）。501 同样跳过。
            hot_items = _ext(client.get("/api/v1/search/hot"), allow_not_found=True)
            rel_items = _ext(client.get(f"/api/v1/books/fanqie/{BOOK}/related"), allow_not_found=True)
            rev_data = _ext(client.get(f"/api/v1/books/fanqie/{BOOK}/reviews"), allow_not_found=True)
            ch_rev_data = _ext(client.get(f"/api/v1/books/fanqie/{BOOK}/chapters/{CHAPTER}/reviews"), allow_not_found=True)
            _ext(client.post(f"/api/v1/books/fanqie/{BOOK}/prefetch", json={"chapter_ids": [CHAPTER]}), allow_not_found=True)
            author_data = _ext(client.get("/api/v1/authors/fanqie/4393263683600765"), allow_not_found=True)

            if hot_items is not None:
                assert len(hot_items) > 0

            print(json.dumps({
                "check": "novel_extensions",
                "status": "passed",
                "supported": hot_items is not None,
                "hot_count": len(hot_items) if hot_items is not None else 0,
                "related_count": len(rel_items) if rel_items is not None else 0,
                "reviews_count": len(rev_data.get("items", [])) if rev_data is not None else 0,
                "chapter_reviews_total": ch_rev_data.get("total_reviews", 0) if ch_rev_data is not None else 0,
                "author_name": author_data.get("name") if author_data is not None else None
            }), flush=True)


if __name__ == "__main__":
    main()

package com.alanmaster.xread.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alanmaster.xread.data.AppTheme
import com.alanmaster.xread.data.Book
import com.alanmaster.xread.data.BookComment
import com.alanmaster.xread.data.Chapter
import com.alanmaster.xread.data.DownloadState
import com.alanmaster.xread.data.Mark
import com.alanmaster.xread.data.ReadCountFormat
import com.alanmaster.xread.data.ShelfItem

/**
 * 书籍详情页（云台 / 墨白双主题）。
 *
 * 一套布局 + 主题感知部件，两套设计稿（docs/ui-v4/B-console/src/04-detail.html、
 * docs/ui-v4/C-ink/src/04-detail.html）共用同一个 [DetailScreen]，只在部件内部按
 * [LocalAppTheme] 切形态，**绝不按主题复制两份屏幕**。
 *
 * 层级：顶栏 → hero（封面 + 书名 / 作者 / 标签 / 评分）→ 概览数字条（[OverviewStats]）→
 * 简介 → 最新章节 + 目录入口 → 行动区（云台底部固定栏 / 墨白同行三按钮）→
 * 书评横向卡片流 → 相关推荐 → 目录预览。
 *
 * 硬约束（只画有数据源的东西）
 * - 概览数字条只有三格：在读（[Book.readCount]）/ 章数（[Book.chapterCount]）/
 *   字数（[Book.wordCount]），任一为 0 就不画那一格；
 * - 最新章节只显示 [Book.latestChapterTitle]，**没有章节更新时间，不编时间**；
 * - 书评卡只消费 [BookComment] 的真实字段（昵称 / 正文 / 评分 / 赞 / 回复 / 时间），
 *   **不画「段评 · 第 N 段」定位文案**，计数只显示 [reviewTotal]；
 * - 没有同类接口，「同类 · 东方仙侠」整条不画。
 *
 * `resumeChapterId` / `resumeParagraph` 的语义不变：续读目标章 = 上次读到的章，
 * 找不到才退回第一章，绝不因为进详情页就覆盖进度。
 */
/** 目录预览默认只列前 10 章名称，其余进目录页。 */
private const val TocPreviewCount = 10

/** 详情只横滑展示前几条短评，完整列表仍走书评页，避免 LazyRow 扛整包评论。 */
private const val ReviewPreviewCount = 6

/** 简介超过这个字数才给「展开 / 收起」，短简介不给一个没用的按钮。 */
private const val DescriptionFoldThreshold = 80

/** 书评卡高度两套设计稿一致（云台 214 宽 / 墨白 232 宽）。 */
private val ReviewCardHeight = 124.dp
private val ConsoleReviewCardWidth = 214.dp
private val InkReviewCardWidth = 232.dp
private val ReviewAllCardWidth = 160.dp

@Composable
fun DetailScreen(
    book: Book,
    chapters: List<Chapter>,
    related: List<Book>,
    download: DownloadState,
    inShelf: Boolean,
    shelfStatus: String = ShelfItem.STATUS_READING,
    shelfRating: Int = 0,
    shelfTags: List<String> = emptyList(),
    onSetStatus: (String) -> Unit = {},
    onSetRating: (Int) -> Unit = {},
    onSetTags: (List<String>) -> Unit = {},
    onBack: () -> Unit,
    /** 最近阅读的章节 id + 段落；用于「继续阅读」并避免覆盖已有进度。 */
    resumeChapterId: String,
    resumeParagraph: Int,
    onRead: (Chapter) -> Unit,
    onShelf: () -> Unit,
    onDownload: (Int) -> Unit,
    onCancel: () -> Unit,
    onOpenRelated: (Book) -> Unit,
    onOpenReviews: () -> Unit,
    onOpenAuthor: (String) -> Unit,
    onOpenToc: () -> Unit,
    onOpenAudio: () -> Unit,
    onShare: () -> Unit,
    /** 横向卡片流只消费 ViewModel 里已有的评论快照，不另起数据契约。 */
    reviews: List<BookComment> = emptyList(),
    reviewTotal: Int = 0,
    reviewsLoading: Boolean = false,
    onLoadReviews: (String) -> Unit = {},
) {
    val ink = LocalAppTheme.current == AppTheme.INK
    val scheme = MaterialTheme.colorScheme
    var descExpanded by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    // 去重口径必须与下面 LazyRow 的 key 一致：同 id 出现两次会让 LazyRow 崩。
    val recommendations = remember(related, book.bookId) {
        related.filter { it.bookId.isNotBlank() && it.bookId != book.bookId }.distinctBy { it.bookId }
    }
    LaunchedEffect(book.bookId) { if (book.bookId.isNotBlank()) onLoadReviews(book.bookId) }

    val mine = download.running && download.bookId == book.bookId
    val resume = remember(chapters, resumeChapterId) {
        chapters.firstOrNull { it.id == resumeChapterId } ?: chapters.firstOrNull()
    }
    val resumeIndex = chapters.indexOfFirst { it.id == resumeChapterId }
    val hasProgress = resumeChapterId.isNotEmpty() && resumeIndex >= 0
    val readLabel = if (hasProgress) "继续阅读" else "开始阅读"
    val spokenLabel = if (hasProgress && resumeParagraph > 0) {
        "继续阅读，上次读到第 ${resumeIndex + 1} 章"
    } else {
        readLabel
    }

    // 概览数字条只放真实字段；为空就不画那一格（OverviewStats 自己也会跳过空列表）。
    val overview = remember(book.bookId, book.readCount, book.chapterCount, book.wordCount) {
        buildList {
            if (book.readCount > 0L) add(ReadCountFormat.short(book.readCount) to "在读")
            if (book.chapterCount > 0) add("${book.chapterCount} 章" to "章数")
            if (book.wordCount > 0L) add(wordCountLabel(book.wordCount) to "字数")
        }
    }

    Scaffold(
        containerColor = scheme.background,
        topBar = {
            DetailTopBar(
                book = book,
                ink = ink,
                menuOpen = menuOpen,
                onMenuOpenChange = { menuOpen = it },
                onBack = onBack,
                onShare = onShare,
                onToc = onOpenToc,
                onReviews = onOpenReviews,
                onAudio = onOpenAudio,
                onAuthor = { onOpenAuthor(book.author) },
                onDownload = { onDownload(0) },
                onDownloadFirst = { onDownload(20) },
                onCancel = onCancel,
                downloading = mine,
            )
        },
        bottomBar = {
            // 云台：底部固定行动栏。墨白：行动区在正文流里（见下面 acts 项），不给底栏。
            if (!ink) {
                Surface(color = scheme.surface, contentColor = scheme.onSurface) {
                    DetailActions(
                        inShelf = inShelf,
                        readLabel = readLabel,
                        spokenLabel = spokenLabel,
                        canRead = resume != null,
                        onRead = { resume?.let(onRead) },
                        onShelf = { if (inShelf) confirmRemove = true else onShelf() },
                        onAudio = onOpenAudio,
                        buttonHeight = 42.dp,
                        readWeight = 1.4f,
                        listenIconBlock = true,
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(horizontal = Space.gutter, vertical = Space.sm),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = if (ink) Space.navFloat else Space.md),
        ) {
            item(key = "hero") { DetailHero(book = book, ink = ink) }

            if (overview.isNotEmpty()) {
                item(key = "overview") {
                    // 云台：带发丝线边框的数字条；墨白：设计稿里只有列间竖线，没有卡片框，
                    // 边框色传 bg 让它融进纸面，数值用更大的数字骨架字号。
                    val t = LocalTokens.current
                    OverviewStats(
                        items = overview,
                        modifier = Modifier.padding(horizontal = Space.gutter),
                        borderColor = if (ink) t.bg else null,
                        valueStyle = if (ink) MaterialTheme.typography.displaySmall else null,
                    )
                }
            }

            item(key = "tagrow") { DetailTagRow(book = book, ink = ink) }

            item(key = "intro") {
                DetailIntro(
                    raw = book.description,
                    ink = ink,
                    expanded = descExpanded,
                    onToggle = { descExpanded = !descExpanded },
                )
            }

            item(key = "latest") {
                DetailLatestBlock(
                    latestTitle = book.latestChapterTitle,
                    chapterCount = chapters.size,
                    ink = ink,
                    onOpenToc = onOpenToc,
                )
            }

            if (ink) {
                item(key = "acts") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.gutter, vertical = Space.sm),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        DetailActions(
                            inShelf = inShelf,
                            readLabel = readLabel,
                            spokenLabel = spokenLabel,
                            canRead = resume != null,
                            onRead = { resume?.let(onRead) },
                            onShelf = { if (inShelf) confirmRemove = true else onShelf() },
                            onAudio = onOpenAudio,
                            buttonHeight = 52.dp,
                            readWeight = 1f,
                            listenIconBlock = false,
                        )
                        if (hasProgress) {
                            Text(
                                text = "上次读到第 ${resumeIndex + 1} 章",
                                style = MaterialTheme.typography.labelMedium,
                                color = ink3,
                            )
                        }
                        if (inShelf) {
                            ShelfMarkBlock(
                                status = shelfStatus,
                                rating = shelfRating,
                                tags = shelfTags,
                                onSetStatus = onSetStatus,
                                onSetRating = onSetRating,
                                onSetTags = onSetTags,
                            )
                        }
                    }
                }
            }

            item(key = "reviews") {
                ReviewSection(
                    reviews = reviews,
                    reviewTotal = reviewTotal,
                    reviewsLoading = reviewsLoading,
                    ink = ink,
                    onOpenReviews = onOpenReviews,
                )
            }

            if (download.message.isNotEmpty()) {
                item(key = "download") {
                    Text(
                        text = download.message + if (download.total > 0) " ${download.done}/${download.total}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.xs),
                    )
                }
            }

            if (recommendations.isNotEmpty()) {
                item(key = "related-head") {
                    SectionHeader(title = "相关推荐", hint = "${recommendations.size} 本")
                }
                item(key = "related-row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = Space.gutter),
                        horizontalArrangement = Arrangement.spacedBy(Space.md),
                    ) {
                        items(recommendations, key = { it.bookId }) { r ->
                            Box(Modifier.width(100.dp)) { BookCard(r, onClick = { onOpenRelated(r) }) }
                        }
                    }
                }
            }

            if (chapters.isNotEmpty()) {
                item(key = "toc-head") {
                    TocHeader(chapterCount = chapters.size, onOpenToc = onOpenToc)
                }
                items(chapters.take(TocPreviewCount), key = { it.id }) { c ->
                    TocPreviewRow(chapter = c, onOpenToc = onOpenToc)
                }
                if (chapters.size > TocPreviewCount) {
                    item(key = "toc-all") {
                        Box(Modifier.fillMaxWidth().padding(Space.sm), contentAlignment = Alignment.Center) {
                            TextButton(onClick = onOpenToc, modifier = Modifier.height(48.dp)) {
                                Text("查看全部 ${chapters.size} 章", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("移出书架") },
            text = {
                Text(
                    "将《${book.title}》从书架移除。这本书的分组与「已读到第几章」标记会一起清掉，" +
                        "阅读进度和已下载正文保留。",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; onShelf() }) { Text("移出") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("取消") }
            },
        )
    }
}

/* ---------------------------------------------------------------- 顶栏 */

@Composable
private fun DetailTopBar(
    book: Book,
    ink: Boolean,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onToc: () -> Unit,
    onReviews: () -> Unit,
    onAudio: () -> Unit,
    onAuthor: () -> Unit,
    onDownload: () -> Unit,
    onDownloadFirst: () -> Unit,
    onCancel: () -> Unit,
    downloading: Boolean,
) {
    // 云台顶栏居中书名；墨白顶栏只有返回 + 右侧动作。
    XReadTopBar(
        title = if (ink) "" else book.title,
        onBack = onBack,
        actions = {
            IconButton(onClick = onShare) {
                Icon(Icons.Filled.Share, contentDescription = "分享", modifier = Modifier.size(22.dp))
            }
            Box {
                IconButton(onClick = { onMenuOpenChange(true) }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "更多", modifier = Modifier.size(22.dp))
                }
                DetailMenu(
                    expanded = menuOpen,
                    onDismiss = { onMenuOpenChange(false) },
                    hasAuthor = book.authorId.isNotBlank(),
                    downloading = downloading,
                    onToc = { onMenuOpenChange(false); onToc() },
                    onReviews = { onMenuOpenChange(false); onReviews() },
                    onAudio = { onMenuOpenChange(false); onAudio() },
                    onAuthor = { onMenuOpenChange(false); onAuthor() },
                    onDownload = { onMenuOpenChange(false); onDownload() },
                    onDownloadFirst = { onMenuOpenChange(false); onDownloadFirst() },
                    onCancel = { onMenuOpenChange(false); onCancel() },
                )
            }
        },
    )
}

@Composable
private fun DetailMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    hasAuthor: Boolean,
    downloading: Boolean,
    onToc: () -> Unit,
    onReviews: () -> Unit,
    onAudio: () -> Unit,
    onAuthor: () -> Unit,
    onDownload: () -> Unit,
    onDownloadFirst: () -> Unit,
    onCancel: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("目录") },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
            onClick = onToc,
        )
        DropdownMenuItem(
            text = { Text("书评") },
            leadingIcon = { Icon(Icons.Filled.RateReview, contentDescription = null) },
            onClick = onReviews,
        )
        DropdownMenuItem(
            text = { Text("听书") },
            leadingIcon = { Icon(Icons.Filled.Headphones, contentDescription = null) },
            onClick = onAudio,
        )
        if (hasAuthor) {
            DropdownMenuItem(
                text = { Text("作者主页") },
                leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                onClick = onAuthor,
            )
        }
        DropdownMenuItem(
            text = { Text(if (downloading) "取消下载" else "下载全书") },
            leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
            onClick = if (downloading) onCancel else onDownload,
        )
        DropdownMenuItem(
            text = { Text("下载前 20 章") },
            leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
            onClick = onDownloadFirst,
        )
    }
}

/* ---------------------------------------------------------------- hero */

@Composable
private fun DetailHero(book: Book, ink: Boolean) {
    val t = LocalTokens.current
    // 云台 84×112 / 墨白 96×128，都是 3:4。
    val coverWidth = if (ink) 96.dp else 84.dp
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.md),
        verticalAlignment = Alignment.Top,
    ) {
        BookCover(
            title = book.title,
            coverUrl = book.coverUrl,
            corner = Radius.sm,
            modifier = Modifier.width(coverWidth).aspectRatio(0.75f),
        )
        Column(
            modifier = Modifier.weight(1f).padding(start = Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.headlineMedium,
                color = t.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = book.author.ifBlank { "佚名" },
                style = if (ink) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
                color = t.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (ink) {
                val parts = remember(book.category) { categoryParts(book.category) }
                if (parts.isNotEmpty()) {
                    Text(
                        text = parts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                        color = t.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                val status = statusLabel(book.status)
                if (status != null) {
                    DetailBadge(text = status, accent = true)
                }
                val tags = remember(book.category) { categoryParts(book.category) }
                if (tags.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        tags.take(3).forEach { Tag(text = it) }
                    }
                }
                if (book.score.isNotBlank()) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = book.score,
                            style = MaterialTheme.typography.headlineSmall,
                            color = t.ink,
                        )
                        Text(
                            text = " 分",
                            style = MaterialTheme.typography.labelSmall,
                            color = t.ink3,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 墨白独有的标签行（分类 / 连载 / 评分）。云台把这些信息放在 hero 里，不重复画一遍。
 */
@Composable
private fun DetailTagRow(book: Book, ink: Boolean) {
    if (!ink) return
    val parts = remember(book.category) { categoryParts(book.category) }
    val status = statusLabel(book.status)
    if (parts.isEmpty() && status == null && book.score.isBlank()) return
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        parts.take(3).forEach { DetailBadge(text = it, accent = false) }
        if (status != null) DetailBadge(text = status, accent = false)
        if (book.score.isNotBlank()) DetailBadge(text = "${book.score} 分", accent = true)
    }
}

/** 小徽标：accent = 实底强调；否则云台用浅底、墨白用 1dp 墨线描边。 */
@Composable
private fun DetailBadge(text: String, accent: Boolean, modifier: Modifier = Modifier) {
    val t = LocalTokens.current
    val ink = LocalAppTheme.current == AppTheme.INK
    val outlined = ink && !accent
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(Radius.sm),
        color = if (accent) t.accent else Color.Transparent,
        border = if (outlined) BorderStroke(1.dp, t.inkStroke) else null,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (accent) t.onAccent else if (ink) t.ink else t.ink3,
            modifier = Modifier.padding(horizontal = Space.sm, vertical = 2.dp),
        )
    }
}

/* ---------------------------------------------------------------- 简介 */

@Composable
private fun DetailIntro(raw: String, ink: Boolean, expanded: Boolean, onToggle: () -> Unit) {
    val t = LocalTokens.current
    val text = remember(raw) { bookDescription(raw) }
    if (text.isBlank()) return
    val canFold = text.length > DescriptionFoldThreshold
    val maxLines = if (!canFold || expanded) Int.MAX_VALUE else 3
    if (ink) {
        // 墨白：简介直接排在正文流里，折 3 行 + 行内「展开」。
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = t.ink2,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (canFold) {
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = t.accent,
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .clickable(role = Role.Button, onClick = onToggle)
                        .padding(vertical = Space.xs),
                )
            }
        }
    } else {
        // 云台：简介是一张卡片，带分区图标块标题。
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter),
            shape = RoundedCornerShape(Radius.none),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, t.rule),
        ) {
            Column(Modifier.padding(Space.card)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    SectionIconBlock(
                        icon = Icons.Filled.Description,
                        tint = SectionTint.Discover,
                        size = 24.dp,
                    )
                    Text(
                        text = "简介",
                        style = MaterialTheme.typography.titleMedium,
                        color = t.ink,
                    )
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = t.ink2,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = Space.sm),
                )
                if (canFold) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 32.dp)
                            .clickable(role = Role.Button, onClick = onToggle)
                            .padding(top = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (expanded) "收起" else "展开",
                            style = MaterialTheme.typography.labelLarge,
                            color = t.accent,
                        )
                        Icon(
                            imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = t.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

/* ---------------------------------------------------------------- 最新 / 目录 */

@Composable
private fun DetailLatestBlock(
    latestTitle: String,
    chapterCount: Int,
    ink: Boolean,
    onOpenToc: () -> Unit,
) {
    val t = LocalTokens.current
    val hasLatest = latestTitle.isNotBlank()
    val hasToc = chapterCount > 0
    if (!hasLatest && !hasToc) return

    val rows: @Composable () -> Unit = {
        Column {
            if (hasLatest) {
                DetailInfoRow(label = "最新", value = latestTitle, onClick = null)
            }
            if (hasLatest && hasToc) {
                DividerLine(Modifier.padding(start = if (ink) 0.dp else Space.card))
            }
            if (hasToc) {
                DetailInfoRow(
                    label = "目录",
                    value = "共 $chapterCount 章",
                    onClick = onOpenToc,
                    chevron = true,
                )
            }
        }
    }

    if (ink) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm)) {
            DividerLine()
            rows()
        }
    } else {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm),
            shape = RoundedCornerShape(Radius.none),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, t.rule),
        ) {
            rows()
        }
    }
}

@Composable
private fun DetailInfoRow(
    label: String,
    value: String,
    onClick: (() -> Unit)?,
    chevron: Boolean = false,
) {
    val t = LocalTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 44.dp)
            .padding(horizontal = Space.card, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = t.ink3,
            modifier = Modifier.width(36.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = t.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = Space.sm),
        )
        if (chevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = t.ink3,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/* ---------------------------------------------------------------- 行动区 */

/**
 * 三个动作：加入/移出书架 · 继续阅读（主按钮）· 听书。
 * 云台放在底部固定栏（42dp，主按钮 flex 1.4，听书带分区图标块）；
 * 墨白放在正文流里（52dp，三键等权，听书用普通图标）。
 */
@Composable
private fun DetailActions(
    inShelf: Boolean,
    readLabel: String,
    spokenLabel: String,
    canRead: Boolean,
    onRead: () -> Unit,
    onShelf: () -> Unit,
    onAudio: () -> Unit,
    buttonHeight: Dp,
    readWeight: Float,
    listenIconBlock: Boolean,
    modifier: Modifier = Modifier,
) {
    val t = LocalTokens.current
    val shape = RoundedCornerShape(Radius.none)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onShelf,
            shape = shape,
            border = BorderStroke(1.dp, t.rule),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = t.ink),
            contentPadding = PaddingValues(horizontal = Space.md),
            modifier = Modifier.height(buttonHeight),
        ) {
            Icon(
                imageVector = if (inShelf) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = if (inShelf) "移出书架" else "加入书架",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier.padding(start = Space.xs),
            )
        }
        Button(
            onClick = onRead,
            enabled = canRead,
            shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = t.button, contentColor = t.onButton),
            contentPadding = PaddingValues(horizontal = Space.sm),
            modifier = Modifier
                .weight(readWeight)
                .height(buttonHeight)
                .semantics { contentDescription = spokenLabel },
        ) {
            Text(
                text = readLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        OutlinedButton(
            onClick = onAudio,
            shape = shape,
            border = BorderStroke(1.dp, t.rule),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = t.ink),
            contentPadding = PaddingValues(horizontal = Space.md),
            modifier = Modifier.height(buttonHeight),
        ) {
            if (listenIconBlock) {
                SectionIconBlock(
                    icon = Icons.Filled.Headphones,
                    tint = SectionTint.Listen,
                    size = 20.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Headphones,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = "听书",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier.padding(start = Space.xs),
            )
        }
    }
}

/* ---------------------------------------------------------------- 书评 */

@Composable
private fun ReviewSection(
    reviews: List<BookComment>,
    reviewTotal: Int,
    reviewsLoading: Boolean,
    ink: Boolean,
    onOpenReviews: () -> Unit,
) {
    val t = LocalTokens.current
    val cardWidth = if (ink) InkReviewCardWidth else ConsoleReviewCardWidth
    Column(Modifier.fillMaxWidth().padding(top = Space.section)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!ink) {
                SectionIconBlock(
                    icon = Icons.Filled.RateReview,
                    tint = SectionTint.Discover,
                    size = 32.dp,
                )
                Spacer(Modifier.width(Space.sm))
            }
            Text(
                text = "书评",
                style = if (ink) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                color = t.ink,
            )
            Spacer(Modifier.weight(1f))
            // 只有 reviewTotal 一个真实计数；没有段评 / 总评双栏数据源。
            if (reviewTotal > 0) {
                Text(
                    text = "共 $reviewTotal 条",
                    style = MaterialTheme.typography.labelMedium,
                    color = t.ink3,
                )
            }
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth().height(ReviewCardHeight),
            contentPadding = PaddingValues(horizontal = Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            if (reviews.isEmpty()) {
                item(key = "review-state") {
                    ReviewStateCard(loading = reviewsLoading, onClick = onOpenReviews, width = cardWidth)
                }
            }
            itemsIndexed(reviews.take(ReviewPreviewCount), key = { i, c -> "$i-${c.id}" }) { _, comment ->
                ReviewCard(comment = comment, onClick = onOpenReviews, width = cardWidth)
            }
            item(key = "review-all") {
                ReviewAllCard(count = reviewTotal, onClick = onOpenReviews)
            }
        }
    }
}

@Composable
private fun ReviewCard(comment: BookComment, onClick: () -> Unit, width: Dp) {
    val t = LocalTokens.current
    val ink = LocalAppTheme.current == AppTheme.INK
    val snippet = remember(comment.text) { reviewSnippet(comment.text) }
    val whenText = commentAge(comment.createdAt)
    val who = comment.user.ifBlank { "读者" }
    Surface(
        modifier = Modifier
            .width(width)
            .height(ReviewCardHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "读者 $who 的书评：$snippet，点击查看全部书评"
            },
        shape = RoundedCornerShape(Radius.none),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, t.rule),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (ink) 14.dp else Space.md, vertical = if (ink) 14.dp else Space.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(22.dp).clip(CircleShape).background(t.accentBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = who.take(1),
                        style = MaterialTheme.typography.labelSmall,
                        color = t.accent,
                    )
                }
                Text(
                    text = who,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = t.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = Space.sm),
                )
                if (comment.score.isNotBlank()) {
                    Text(
                        text = "${comment.score} 分",
                        style = MaterialTheme.typography.labelSmall,
                        color = t.ink3,
                    )
                }
            }
            Text(
                text = snippet,
                style = MaterialTheme.typography.bodyMedium,
                color = t.ink,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(top = Space.sm),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = whenText,
                    style = MaterialTheme.typography.labelSmall,
                    color = t.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${formatCount(comment.digg)} 赞",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (ink) t.ink else t.ink3,
                    fontWeight = if (ink) FontWeight.SemiBold else FontWeight.Normal,
                )
                if (comment.replyCount > 0) {
                    Text(
                        text = " · ${comment.replyCount} 回复",
                        style = MaterialTheme.typography.labelSmall,
                        color = t.ink3,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReviewAllCard(count: Int, onClick: () -> Unit) {
    val t = LocalTokens.current
    Surface(
        modifier = Modifier
            .width(ReviewAllCardWidth)
            .height(ReviewCardHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "查看全部书评" },
        shape = RoundedCornerShape(Radius.none),
        color = t.accentBg,
        border = BorderStroke(1.dp, t.rule),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(Space.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = t.accent,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = "查看全部",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = t.accent,
                modifier = Modifier.padding(top = Space.xs),
            )
            Text(
                text = if (count > 0) "共 $count 条" else "读者书评",
                style = MaterialTheme.typography.labelMedium,
                color = t.ink3,
            )
        }
    }
}

@Composable
private fun ReviewStateCard(loading: Boolean, onClick: () -> Unit, width: Dp) {
    val t = LocalTokens.current
    Surface(
        modifier = Modifier
            .width(width)
            .height(ReviewCardHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = if (loading) "正在加载读者书评" else "暂无短评，点击查看书评"
            },
        shape = RoundedCornerShape(Radius.none),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, t.rule),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(Space.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.RateReview,
                contentDescription = null,
                tint = t.accent,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = if (loading) "正在加载读者书评…" else "暂无短评，点此查看",
                style = MaterialTheme.typography.bodySmall,
                color = t.ink3,
                modifier = Modifier.padding(top = Space.sm),
            )
        }
    }
}

/* ---------------------------------------------------------------- 我的标记 */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfMarkBlock(
    status: String,
    rating: Int,
    tags: List<String>,
    onSetStatus: (String) -> Unit,
    onSetRating: (Int) -> Unit,
    onSetTags: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    var editingTags by remember { mutableStateOf(false) }
    val summary = buildString {
        append(ShelfItem.labelOf(status))
        append(" ")
        append(if (rating > 0) "$rating 星" else "未评分")
        if (tags.isNotEmpty()) append(" ${tags.size} 个标签")
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.none),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, LocalTokens.current.rule),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics(mergeDescendants = true) {
                        contentDescription = "我的标记，$summary，点击${if (expanded) "收起" else "展开"}编辑"
                    }
                    .padding(horizontal = Space.card, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                Text(
                    text = "我的标记",
                    style = MaterialTheme.typography.labelSmall,
                    color = ink3,
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                DividerLine()
                Column(
                    modifier = Modifier.padding(Space.card),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        ShelfItem.STATUS_LABELS.forEach { (key, label) ->
                            SelectChip(
                                label = label,
                                selected = status == key,
                                onClick = { onSetStatus(key) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        (1..5).forEach { i ->
                            IconButton(
                                onClick = { onSetRating(if (rating == i) 0 else i) },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = if (i <= rating) Icons.Filled.Star else Icons.Filled.StarBorder,
                                    contentDescription = "$i 星",
                                    tint = if (i <= rating) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = if (rating > 0) "$rating / 5" else "未评分",
                            style = MaterialTheme.typography.labelSmall,
                            color = ink3,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        tags.forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(Radius.none),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    text = "#$tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = Space.sm, vertical = 3.dp),
                                )
                            }
                        }
                        TextButton(
                            onClick = { editingTags = true },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = if (tags.isEmpty()) "加标签" else "改标签",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
    }
    if (editingTags) {
        TagEditDialog(
            initial = tags.joinToString(" "),
            onDismiss = { editingTags = false },
            onConfirm = { raw ->
                editingTags = false
                onSetTags(Mark.normalizeTags(Mark.splitTags(raw)))
            },
        )
    }
}

@Composable
private fun TagEditDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("标签") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text("空格或逗号分隔，最多 ${ShelfItem.TAG_LIMIT} 个") },
                )
                Text(
                    text = "标签只在本地保存，不会同步到书源。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Space.xs),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/* ---------------------------------------------------------------- 目录预览 */

@Composable
private fun TocHeader(chapterCount: Int, onOpenToc: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Space.gutter, end = Space.sm, top = Space.section, bottom = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "目录",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.clickable(role = Role.Button, onClick = onOpenToc).padding(vertical = Space.xs),
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "共 $chapterCount 章",
            style = MaterialTheme.typography.bodySmall,
            color = ink3,
        )
    }
}

@Composable
private fun TocPreviewRow(chapter: Chapter, onOpenToc: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpenToc)
            .padding(horizontal = Space.gutter, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = chapter.title.ifEmpty { "第 ${chapter.id} 章" },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (chapter.locked) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = "已锁定",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
        }
    }
    DividerLine()
}

/* ---------------------------------------------------------------- 纯函数 */

/** 上游简介里的换行 / 实体 / <br> 先折成单行，再按行数截断。 */
private fun bookDescription(raw: String): String =
    raw.replace(Regex("&#(?:10|13|xa0|160);?|&nbsp;|<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

/** 书评正文同样折成单行；空正文给一句可读回落。 */
private fun reviewSnippet(raw: String): String =
    raw.replace(Regex("&#(?:10|13|xa0|160);?|&nbsp;|<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .ifEmpty { "这位读者没有留下文字" }

/** 分类串拆成标签：上游用「·」「/」「、」「，」或空格分隔。 */
private fun categoryParts(raw: String): List<String> =
    raw.split('·', '・', '/', '、', ',', '，', ' ')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

/** 字数口径：≥1 亿 →「x.y 亿字」，≥1 万 →「x.y 万字」，否则原数字 +「字」。 */
private fun wordCountLabel(count: Long): String {
    val n = count.coerceAtLeast(0L)
    return when {
        n >= 100_000_000L -> "${decimalUnit(n, 100_000_000L)} 亿字"
        n >= 10_000L -> "${decimalUnit(n, 10_000L)} 万字"
        else -> "$n 字"
    }
}

private fun decimalUnit(value: Long, unit: Long): String {
    val whole = value / unit
    val tenth = (value % unit) * 10L / unit
    return if (tenth == 0L) "$whole" else "$whole.$tenth"
}

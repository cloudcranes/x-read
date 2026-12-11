package com.alanmaster.xread.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.alanmaster.xread.data.AppTheme
import com.alanmaster.xread.data.Chapter
import com.alanmaster.xread.data.OfflineRepo
import kotlinx.coroutines.launch

/**
 * 目录页（云台 / 墨白双主题）。
 *
 * 一套布局 + 主题感知部件：云台（docs/ui-v4/B-console/src/05-toc.html）走
 * 「目录头 + 概览数字条 + 当前章卡片 + 章节分区头 + 白底行带发丝线」；
 * 墨白（docs/ui-v4/C-ink/src/05-toc.html）走「大号总章数 + 排序分段 + 当前章一行 + 无框行」。
 * 两套共用同一份数据流与同一批行部件，只在部件内部按 [LocalAppTheme] 切形态。
 *
 * 保留的既有能力（一个都不能丢）
 * - [chapterJumpIndex]：输入章号直达；筛选框同时支持按标题过滤；
 * - 长按章节行的缓存菜单（缓存本章 / 缓存后 50 章 / 删除本章缓存）；
 * - 下拉刷新章节、补全缓存、定位到当前章。
 *
 * 真实数据口径：概览数字条只有 总章数 / 已读章数（[readChapterIndex]）/ 当前章；
 * 没有章节更新时间、没有阅读时长，一概不画。
 */
/** LazyColumn 头部固定占位项数；滚动定位要把它加到章节下标上。 */
private const val TocHeaderItems = 6

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TocScreen(
    bookTitle: String,
    chapters: List<Chapter>,
    currentChapterId: String?,
    onBack: () -> Unit,
    onSelect: (String) -> Unit,
    cached: Set<String> = emptySet(),
    downloading: Boolean = false,
    onCache: (Chapter, Int) -> Unit = { _, _ -> },
    onUncache: (Chapter) -> Unit = {},
    onFillWindow: (() -> Unit)? = null,
    tocRefreshDone: Int = 0,
    onRefreshChapters: () -> Unit = {},
    /** 已读到的章节下标（0 起，-1 未知）；只用于「已读章数」与行状态。 */
    readChapterIndex: Int = -1,
) {
    val ink = LocalAppTheme.current == AppTheme.INK
    var query by remember { mutableStateOf("") }
    var reversed by remember { mutableStateOf(false) }

    val jump = chapterJumpIndex(query.trim(), chapters.size)
    val matched = remember(chapters, query, jump) {
        val q = query.trim()
        when {
            q.isEmpty() -> chapters
            jump != null -> chapters
            else -> chapters.filter { it.title.contains(q, ignoreCase = true) }
        }
    }
    val ordered = remember(matched, reversed) { if (reversed) matched.reversed().toList() else matched }
    val ordinals = remember(chapters) {
        HashMap<String, Int>(chapters.size).also { m -> chapters.forEachIndexed { i, c -> m[c.id] = i + 1 } }
    }
    val rangeText = remember(ordered, ordinals, reversed) {
        val ords = ordered.mapNotNull { ordinals[it.id] }
        if (ords.isEmpty()) {
            ""
        } else {
            val lo = ords.min()
            val hi = ords.max()
            val order = if (reversed) "倒序" else "正序"
            if (lo == hi) "$order · 第 $lo 章" else "$order · 第 $lo – $hi 章"
        }
    }
    val haptic = rememberHaptic()
    // 修复 P1-2：原来无条件常驻 rememberInfiniteTransition，downloading=false 时也每帧让整张目录
    // 组合失效（正常阅读白耗电/掉帧）。现在只在「有章节下载中」时创建并读取动画，否则用固定静态值。
    // pulse 仍向下传给子组件（不改签名）；downloading=false 时 pulse 为常量 1f，
    // 不订阅任何动画帧，静止态整树不随帧重组。（并无 StaticPulse 组件，此前措辞有误。）
    val pulse: Float = if (downloading) {
        val transition = rememberInfiniteTransition(label = "toc-pulse")
        val animated by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(durationMillis = 900, easing = LinearEasing),
                RepeatMode.Reverse,
            ),
            label = "toc-pulse-alpha",
        )
        animated
    } else {
        1f
    }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val cachedCount = remember(cached, chapters) { chapters.count { OfflineRepo.chapterKey(it.id) in cached } }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val total = chapters.size
    val currentOrdinal = currentChapterId?.let { ordinals[it] } ?: 0
    val readChapters = if (readChapterIndex >= 0) (readChapterIndex + 1).coerceIn(0, total) else -1
    val progressBase = if (readChapters >= 0) readChapters else currentOrdinal
    val progress = if (total > 0) (progressBase.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    // 当前章变化 / 章节到齐：滚到当前章（头部占位项要算进去）。
    LaunchedEffect(currentChapterId, chapters.size) {
        val target = currentChapterId ?: return@LaunchedEffect
        val idx = ordered.indexOfFirst { it.id == target }
        if (idx >= 0) listState.scrollToItem(TocHeaderItems + idx)
    }
    // 章号直达滚到那一章；文字筛选回顶；清空筛选回当前章。
    LaunchedEffect(query, reversed) {
        val q = query.trim()
        val j = chapterJumpIndex(q, chapters.size)
        when {
            j != null -> listState.scrollToItem(TocHeaderItems + if (reversed) chapters.size - 1 - j else j)
            q.isNotEmpty() -> listState.scrollToItem(0)
            else -> {
                val target = currentChapterId ?: return@LaunchedEffect
                val idx = ordered.indexOfFirst { it.id == target }
                if (idx >= 0) listState.scrollToItem(TocHeaderItems + idx)
            }
        }
    }
    // 只切正倒序：章号直达生效时不动，否则重新定位到当前章。
    LaunchedEffect(reversed) {
        val q = query.trim()
        if (chapterJumpIndex(q, chapters.size) != null) return@LaunchedEffect
        val target = currentChapterId ?: return@LaunchedEffect
        val idx = ordered.indexOfFirst { it.id == target }
        if (idx >= 0) listState.scrollToItem(TocHeaderItems + idx)
    }

    Scaffold(
        topBar = {
            XReadTopBar(
                title = if (ink) "目录" else bookTitle.ifBlank { "目录" },
                onBack = onBack,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            var pullRefreshing by remember { mutableStateOf(false) }
            LaunchedEffect(tocRefreshDone) { pullRefreshing = false }
            PullToRefreshBox(
                isRefreshing = pullRefreshing,
                onRefresh = { pullRefreshing = true; onRefreshChapters() },
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = Space.huge),
                    ) {
                        item(key = "toc-head") {
                            TocHeadBlock(
                                bookTitle = bookTitle,
                                total = total,
                                reversed = reversed,
                                onToggleOrder = { reversed = !reversed },
                            )
                        }
                        item(key = "toc-overview") {
                            // 云台：概览数字条（只有三格真实数据）。墨白用大号总章数代替，不重复画。
                            if (!ink) {
                                val ovItems = buildList {
                                    add("$total" to "总章数")
                                    if (readChapters >= 0) add("$readChapters" to "已读")
                                    if (currentOrdinal > 0) add("$currentOrdinal" to "当前")
                                }
                                OverviewStats(
                                    items = ovItems,
                                    modifier = Modifier.padding(horizontal = Space.gutter),
                                )
                            }
                        }
                        item(key = "toc-current") {
                            TocCurrentBar(
                                currentOrdinal = currentOrdinal,
                                total = total,
                                readChapters = readChapters,
                                progress = progress,
                            )
                        }
                        item(key = "toc-section") {
                            if (!ink) TocSectionHead(rangeText = rangeText)
                        }
                        item(key = "toc-search") {
                            CompactSearchField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = "章号直达，或筛选章节标题",
                                modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.xs),
                            )
                        }
                        item(key = "toc-meta") {
                            TocMetaRow(
                                total = total,
                                matchedCount = ordered.size,
                                filtered = query.isNotBlank() && jump == null,
                                cachedCount = cachedCount,
                                onFillWindow = onFillWindow,
                            )
                        }
                        if (ordered.isEmpty()) {
                            item(key = "toc-empty") { EmptyHint("没有匹配的章节") }
                        }
                        itemsIndexed(ordered, key = { _, c -> c.id }) { index, c ->
                            val active = c.id == currentChapterId
                            val ordinal = ordinals[c.id] ?: 0
                            val key = OfflineRepo.chapterKey(c.id)
                            TocRow(
                                title = c.title.ifEmpty { c.id },
                                ordinal = ordinal,
                                active = active,
                                read = readChapters >= 0 && ordinal in 1..readChapters,
                                locked = c.locked,
                                cached = key in cached,
                                downloading = downloading,
                                pulse = pulse,
                                menuOpen = menuFor == c.id,
                                showDivider = !ink && index < ordered.lastIndex,
                                onClick = { onSelect(c.id) },
                                onLongClick = { haptic.medium(); menuFor = c.id },
                                onDismissMenu = { menuFor = null },
                                onCacheOne = { menuFor = null; onCache(c, 1) },
                                onCacheBatch = { menuFor = null; onCache(c, CACHE_BATCH) },
                                onUncache = { menuFor = null; onUncache(c) },
                            )
                        }
                    }
                }
            }

            val currentIndex = ordered.indexOfFirst { it.id == currentChapterId }
            if (currentIndex > 2) {
                LocateButton(
                    onClick = { scope.launch { listState.animateScrollToItem(TocHeaderItems + currentIndex) } },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(Space.gutter),
                )
            }
        }
    }
}

/** 一次「缓存后 N 章」的 N。 */
private const val CACHE_BATCH = 50

/**
 * 章号直达：输入纯数字且落在 1..size 内时返回下标，否则返回 null（调用方按标题筛选处理）。
 */
internal fun chapterJumpIndex(query: String, size: Int): Int? {
    if (query.isEmpty() || !query.all { it.isDigit() }) return null
    val n = query.toIntOrNull() ?: return null
    return if (n in 1..size) n - 1 else null
}

/* ---------------------------------------------------------------- 头部 */

@Composable
private fun TocHeadBlock(
    bookTitle: String,
    total: Int,
    reversed: Boolean,
    onToggleOrder: () -> Unit,
) {
    val t = LocalTokens.current
    val ink = LocalAppTheme.current == AppTheme.INK
    val options = listOf("正序", "倒序")
    val selected = if (reversed) "倒序" else "正序"
    if (ink) {
        // 墨白：44px 级大号总章数 + 右侧书名，下面单独一行排序分段。
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "$total",
                    style = MaterialTheme.typography.displayMedium,
                    color = t.ink,
                )
                Text(
                    text = " 章",
                    style = MaterialTheme.typography.labelLarge,
                    color = t.ink2,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Spacer(Modifier.weight(1f))
                if (bookTitle.isNotBlank()) {
                    Text(
                        text = bookTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = t.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = Space.sm, bottom = 6.dp),
                    )
                }
            }
            SegmentedRow(
                options = options,
                selected = selected,
                onSelect = { onToggleOrder() },
                modifier = Modifier.fillMaxWidth().padding(top = Space.sm),
            )
        }
    } else {
        // 云台：「目录」+「共 N 章」+ 右侧排序分段。
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "目录",
                style = MaterialTheme.typography.headlineMedium,
                color = t.ink,
            )
            Text(
                text = "共 $total 章",
                style = MaterialTheme.typography.bodySmall,
                color = t.ink3,
                modifier = Modifier.padding(start = Space.sm),
            )
            Spacer(Modifier.weight(1f))
            SegmentedRow(
                options = options,
                selected = selected,
                onSelect = { onToggleOrder() },
                modifier = Modifier.width(168.dp),
            )
        }
    }
}

/** 当前章 / 进度。云台是卡片，墨白是一行文字 + 进度条。 */
@Composable
private fun TocCurrentBar(
    currentOrdinal: Int,
    total: Int,
    readChapters: Int,
    progress: Float,
) {
    val t = LocalTokens.current
    val ink = LocalAppTheme.current == AppTheme.INK
    if (total <= 0) return
    val pct = (progress * 100f).toInt().coerceIn(0, 100)
    val readText = when {
        readChapters >= 0 -> "已读 $readChapters 章"
        currentOrdinal > 0 -> "读到第 $currentOrdinal 章"
        else -> "尚未开始阅读"
    }
    if (ink) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = buildAnnotatedString {
                        if (currentOrdinal > 0) {
                            append("当前第 ")
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = t.ink)) {
                                append("$currentOrdinal")
                            }
                            append(" 章 / 共 ")
                        } else {
                            append("共 ")
                        }
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = t.ink)) {
                            append("$total")
                        }
                        append(" 章")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = t.ink2,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = t.ink,
                )
            }
            ProgressHairline(
                progress = progress,
                modifier = Modifier.fillMaxWidth().padding(top = Space.sm),
                color = t.accent,
                trackColor = t.rule,
            )
        }
    } else {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm),
            shape = RoundedCornerShape(Radius.none),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, t.rule),
        ) {
            Column(Modifier.padding(Space.card)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    if (currentOrdinal > 0) {
                        Text(
                            text = "当前第",
                            style = MaterialTheme.typography.labelMedium,
                            color = t.ink3,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                        Text(
                            text = " $currentOrdinal",
                            style = MaterialTheme.typography.headlineMedium,
                            color = t.ink,
                        )
                        Text(
                            text = " 章",
                            style = MaterialTheme.typography.labelMedium,
                            color = t.ink3,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    } else {
                        Text(
                            text = "尚未开始阅读",
                            style = MaterialTheme.typography.bodyMedium,
                            color = t.ink2,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "/ 共 $total 章",
                        style = MaterialTheme.typography.labelMedium,
                        color = t.ink3,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
                ProgressHairline(
                    progress = progress,
                    modifier = Modifier.fillMaxWidth().padding(vertical = Space.sm),
                    color = t.accent,
                    trackColor = t.rule,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(t.accent))
                    Text(
                        text = "  $readText",
                        style = MaterialTheme.typography.labelMedium,
                        color = t.ink2,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelMedium,
                        color = t.ink3,
                    )
                }
            }
        }
    }
}

/** 云台的章节分区头：分区图标块 + 「章节」+ 右侧显示范围。 */
@Composable
private fun TocSectionHead(rangeText: String) {
    val t = LocalTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionIconBlock(
            icon = Icons.AutoMirrored.Filled.List,
            tint = SectionTint.Read,
            size = 32.dp,
        )
        Text(
            text = "章节",
            style = MaterialTheme.typography.titleLarge,
            color = t.ink,
            modifier = Modifier.padding(start = Space.sm),
        )
        Spacer(Modifier.weight(1f))
        if (rangeText.isNotBlank()) {
            Text(
                text = rangeText,
                style = MaterialTheme.typography.labelMedium,
                color = t.ink3,
            )
        }
    }
}

/** 筛选 / 缓存信息 + 补全入口（真实数据：匹配数、已缓存数）。 */
@Composable
private fun TocMetaRow(
    total: Int,
    matchedCount: Int,
    filtered: Boolean,
    cachedCount: Int,
    onFillWindow: (() -> Unit)?,
) {
    val t = LocalTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = buildString {
                if (filtered) append("匹配 $matchedCount 章")
                if (filtered) append("  ")
                append("已缓存 $cachedCount / $total 章")
            },
            style = MaterialTheme.typography.labelMedium,
            color = t.ink3,
            modifier = Modifier.weight(1f),
        )
        if (onFillWindow != null && cachedCount < total) {
            TextButton(
                onClick = onFillWindow,
                contentPadding = PaddingValues(horizontal = Space.sm),
            ) {
                Text(
                    text = "补全",
                    style = MaterialTheme.typography.labelMedium,
                    color = t.accent,
                )
            }
        }
    }
}

/* ---------------------------------------------------------------- 章节行 */

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TocRow(
    title: String,
    ordinal: Int,
    active: Boolean,
    read: Boolean,
    locked: Boolean,
    cached: Boolean,
    downloading: Boolean,
    pulse: Float,
    menuOpen: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onCacheOne: () -> Unit,
    onCacheBatch: () -> Unit,
    onUncache: () -> Unit,
) {
    val t = LocalTokens.current
    val ink = LocalAppTheme.current == AppTheme.INK
    // 云台 40dp / 序号列 34；墨白 44dp / 序号列 40。
    val rowHeight = if (ink) 44.dp else 40.dp
    val noWidth = if (ink) 40.dp else 34.dp
    val titleStyle = if (ink) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall
    val noStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    val statusText = when {
        active -> "当前"
        read -> "已读"
        else -> "未读"
    }
    val weight = if (active) FontWeight.SemiBold else FontWeight.Normal
    val titleColor = when {
        active -> t.accent
        read -> t.ink3
        else -> t.ink
    }
    val sideColor = if (active) t.accent else t.ink3
    val rowBackground = when {
        active -> t.accentBg
        ink -> Color.Transparent
        else -> MaterialTheme.colorScheme.surface
    }

    Column(Modifier.fillMaxWidth()) {
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .background(rowBackground)
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    .padding(horizontal = Space.gutter),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (ordinal > 0) "$ordinal" else "",
                    style = noStyle,
                    color = sideColor,
                    fontWeight = weight,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(noWidth),
                )
                Text(
                    text = title,
                    style = titleStyle,
                    color = titleColor,
                    fontWeight = weight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = Space.sm),
                )
                if (locked) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "已锁定",
                        tint = sideColor,
                        modifier = Modifier.size(14.dp).padding(end = 2.dp),
                    )
                }
                CachedDot(cached = cached, downloading = downloading, pulse = pulse)
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = sideColor,
                    fontWeight = weight,
                    modifier = Modifier.padding(end = Space.sm),
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = onDismissMenu) {
                DropdownMenuItem(
                    text = { Text("缓存本章", style = MaterialTheme.typography.bodyMedium) },
                    onClick = onCacheOne,
                )
                DropdownMenuItem(
                    text = { Text("缓存后 $CACHE_BATCH 章", style = MaterialTheme.typography.bodyMedium) },
                    onClick = onCacheBatch,
                )
                if (cached) {
                    DropdownMenuItem(
                        text = { Text("删除本章缓存", style = MaterialTheme.typography.bodyMedium) },
                        onClick = onUncache,
                    )
                }
            }
        }
        if (showDivider) {
            DividerLine(Modifier.padding(start = 56.dp))
        }
    }
}

@Composable
private fun CachedDot(cached: Boolean, downloading: Boolean, pulse: Float) {
    val hollow = !cached && !downloading
    val color = when {
        cached -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        downloading -> MaterialTheme.colorScheme.primary.copy(alpha = pulse)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Box(
        Modifier
            .padding(end = Space.sm)
            .size(6.dp)
            .then(
                if (hollow) Modifier.border(1.dp, color, CircleShape) else Modifier.background(color, CircleShape),
            ),
    )
}

@Composable
private fun LocateButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val t = LocalTokens.current
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(Radius.none))
            .background(t.button)
            .clickable { onClick() }
            .padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.GpsFixed,
            contentDescription = null,
            tint = t.onButton,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = "定位到当前章",
            style = MaterialTheme.typography.bodyMedium,
            color = t.onButton,
            modifier = Modifier.padding(start = Space.xs),
        )
    }
}

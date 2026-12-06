package com.alanmaster.xread.ui

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.alanmaster.xread.data.AppTheme
import com.alanmaster.xread.data.Book
import com.alanmaster.xread.data.BookStatus
import com.alanmaster.xread.data.DramaSeries
import com.alanmaster.xread.data.DramaSeriesGrouping
import com.alanmaster.xread.data.DramaSubscription
import com.alanmaster.xread.data.DramaSubscriptionGroup
import com.alanmaster.xread.data.ShelfGrouping
import com.alanmaster.xread.data.ShelfItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 书架页 用户的个人藏书、阅读进度、最近阅读与分组管理。
 *
 * 一套布局同时服务两套主题（云台 / 墨白）：
 * 页头（日期眉题 → 大标题 → 三枚入口 → 概览数字）→ 继续阅读卡 → 区块头 + 视图切换
 * → 筛选芯片 → 在架列表（高密度行）或封面网格。主题差异只落在部件层
 * （圆角、边框、字号阶梯、分区图标），屏幕本身不按主题复制。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShelfScreen(
    shelf: List<ShelfItem>,
    loading: Boolean,
    shelfSort: String,
    shelfGroup: String,
    shelfGroups: List<String>,
    /** 现算的自动分组（待读 / 连载中 / 已完结），只列有书的那些。 */
    builtinGroups: List<ShelfGrouping.Group> = emptyList(),
    totalCount: Int = 0,
    shelfMediaType: String = "all",
    /** 短剧入口总开关；关着时「短剧」这个板块 chip 不出现。 */
    dramaEnabled: Boolean = false,
    onSelectMediaType: (String) -> Unit = {},
    /** 短剧收藏与追剧记录 都落在 OfflineRepo，进程重启后仍在。 */
    recentDramas: List<DramaSeries> = emptyList(),
    dramaFavorites: List<DramaSeries> = emptyList(),
    dramaSubscriptions: List<DramaSubscription> = emptyList(),
    onOpenDrama: (DramaSeries) -> Unit = {},
    onOpenFavoriteDrama: (DramaSeries) -> Unit = {},
    onToggleFavoriteDrama: (DramaSeries) -> Unit = {},
    onOpenSubscription: (DramaSeries) -> Unit = {},
    onToggleSubscriptionDrama: (DramaSeries) -> Unit = {},
    onDiscoverDrama: (() -> Unit)? = null,
    updates: Map<String, Int>,
    /** 整轮刷新是否在跑（重读书架 + 查新章）；页头图标转圈并防连点。 */
    refreshing: Boolean,
    onSort: (String) -> Unit,
    onGroupFilter: (String) -> Unit,
    /**
     * 刷新书架 重读条目再查新章。页头图标与下拉手势共用这一个入口——
     * 只重读本机 shelf.json 没有意义，用户真正想知道的是「有没有新章」。
     */
    onRefresh: () -> Unit,
    onLongPressBook: (Book) -> Unit,
    /**
     * 书架数据落库计数 每完成一次刷新 +1。
     *
     * 不用布尔标记 刷新快到同一帧完成时布尔翻转会被合帧吃掉，指示器就再也收不回来。
     */
    shelfRefreshDone: Int = 0,
    onSearch: () -> Unit,
    onDiscover: () -> Unit,
    /** 追剧空态的「去发现短剧」；未接线时退回 [onDiscover]。 */
    onOpen: (Book) -> Unit,
    /** 长按菜单里的「书籍详情」 书架点按是继续读，详情要显式选。 */
    onDetail: (Book) -> Unit = {},
    onContinue: (Book) -> Unit = {},
    /** 批量操作 多选模式下一次性处理选中的书。 */
    onBatchGroup: (List<Book>) -> Unit = {},
    onBatchRemove: (List<Book>) -> Unit = {},
    onBatchCache: (List<Book>) -> Unit = {},
    onBatchFinish: (List<Book>) -> Unit = {},
    /** 改个人标记（想读 / 在读 / 读完）。长按面板里的三态芯片走这条。 */
    onBatchStatus: (List<Book>, String) -> Unit = { _, _ -> },
    shelfStatus: String = ShelfItem.STATUS_READING,
    onStatusFilter: (String) -> Unit = {},
    /**
     * 全量书架（未经排序 / 分组 / 状态过滤）。概览的状态分布与「继续阅读」取自它。
     *
     * 未接线时只有当前视图可统计：一旦带筛选，状态分布就不准，那几格会直接不画。
     */
    shelfAll: List<ShelfItem> = emptyList(),
    /** 「章节目录」入口；未接线时继续阅读卡的第二个按钮退回「书籍详情」。 */
    onOpenToc: ((Book) -> Unit)? = null,
) {
    val context = LocalContext.current
    val viewPrefs = remember {
        context.getSharedPreferences("shelf_view", Context.MODE_PRIVATE)
    }
    // 默认停在「列表」：两套设计稿的默认视图都是高密度行，网格是可选视图。
    var listView by rememberSaveable { mutableStateOf(viewPrefs.getBoolean("list", true)) }
    val widthDp = LocalConfiguration.current.screenWidthDp
    // 网格至少两列：手机上一列的封面网格会把整屏给一本书。
    val columns = if (listView) 1 else shelfColumns(listView = false, widthDp = widthDp).coerceAtLeast(2)

    val ink = LocalAppTheme.current == AppTheme.INK
    val dramaTab = shelfMediaType == "drama"
    val filtered = shelfStatus != "all" || shelfGroup.isNotBlank() || shelfMediaType != "all"
    val overview = remember(shelfAll, shelf, totalCount, filtered) {
        shelfOverview(shelfAll = shelfAll, visible = shelf, totalCount = totalCount, filtered = filtered)
    }
    /** 继续阅读 最近真正翻开过的那一本；没读过任何一本时整张卡不出现。 */
    val continueItem = remember(shelfAll, shelf) {
        val pool = shelfAll.ifEmpty { shelf }
        pool.filter { it.lastReadAt > 0 || it.chapterId.isNotBlank() }.maxByOrNull { it.lastReadAt }
    }

    /*
     * 多选。状态留在页面里而不是 ViewModel 这是纯粹的界面态，转屏丢失也无所谓
     * （真的转屏了，用户重新勾一下比把半截选择状态塞进 UiState 更省心）。
     */
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    /** 长按菜单锚在哪一本上；null 表示没有菜单展开。 */
    var menuFor by remember { mutableStateOf<String?>(null) }
    /** 多季短剧系列展开的选集面板。 */
    var subscriptionGroup by remember { mutableStateOf<DramaSubscriptionGroup?>(null) }
    val subscriptionGroups = remember(dramaSubscriptions) {
        DramaSeriesGrouping.group(dramaSubscriptions)
    }
    val haptic = rememberHaptic()
    val selectedBooks = remember(selectedIds, shelf) {
        shelf.mapNotNull { it.book.takeIf { b -> b.bookId in selectedIds } }
    }
    val toggle: (Book) -> Unit = { b ->
        selectedIds = if (b.bookId in selectedIds) selectedIds - b.bookId else selectedIds + b.bookId
    }
    val exitSelection = {
        selecting = false
        selectedIds = emptySet<String>()
    }

    Scaffold(
        topBar = {
            if (selecting) {
                ShelfSelectionHeader(
                    count = selectedIds.size,
                    total = shelf.size,
                    onToggleAll = {
                        selectedIds = if (selectedIds.size >= shelf.size && shelf.isNotEmpty()) emptySet()
                        else shelf.mapTo(mutableSetOf()) { it.book.bookId }
                    },
                    onCancel = { exitSelection() },
                )
            }
        },
    ) { padding ->
        // material3 1.3 起有官方 PullToRefreshBox 手势、指示器、收起动画都在里面，
        // 不用再自己拼 Box + nestedScroll + 指示器。
        // 指示器由 isRefreshing 布尔驱动 拉到底它自己置 true，数据回来我们置 false。
        var pullRefreshing by remember { mutableStateOf(false) }
        // 数据回来了就收起指示器。挂刷新完成计数而不是布尔 刷新快到同一帧完成时，
        // 布尔翻转会被合帧吃掉，指示器就永远停在屏上收不回来。
        LaunchedEffect(shelfRefreshDone) {
            pullRefreshing = false
        }
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            PullToRefreshBox(
                isRefreshing = pullRefreshing,
                onRefresh = {
                    pullRefreshing = true
                    onRefresh()
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = Space.navFloat),
                ) {
                    /* -------------------- 页头 -------------------- */
                    item(key = "page-head") {
                        if (selecting) {
                            // 多选是模态的 排序/分组切换会让用户勾中的书从列表里消失，
                            // 所以这里直接不给入口，并写明原因。
                            Text(
                                text = "多选中 排序与查更新暂不可用",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(
                                    horizontal = Space.gutter, vertical = Space.sm,
                                ),
                            )
                        } else {
                            ShelfPageHead(
                                overview = overview,
                                refreshing = refreshing,
                                sortable = !dramaTab,
                                sort = shelfSort,
                                group = shelfGroup,
                                groups = shelfGroups,
                                builtinGroups = builtinGroups,
                                onSort = onSort,
                                onGroupFilter = onGroupFilter,
                                onRefresh = onRefresh,
                                onSearch = onSearch,
                            )
                        }
                    }

                    /* -------------------- 板块 -------------------- */
                    // 短剧入口关着时这排芯片只剩「全部 / 小说」两个同义项，直接收掉。
                    if (dramaEnabled && !selecting) {
                        item(key = "media-tabs") {
                            ShelfMediaTabs(
                                selected = shelfMediaType,
                                showDrama = dramaEnabled,
                                onSelect = onSelectMediaType,
                            )
                        }
                    }

                    if (dramaTab) {
                        /* -------------------- 短剧 订阅 + 收藏 + 追剧记录 -------------------- */
                        item {
                            val updateCount = subscriptionGroups.count { it.newEpisodeCount > 0 }
                            ShelfSectionTitle(
                                "我的订阅",
                                when {
                                    subscriptionGroups.isEmpty() -> "还没有订阅"
                                    updateCount > 0 -> "${subscriptionGroups.size} 个系列 $updateCount 个有更新"
                                    else -> "${subscriptionGroups.size} 个系列"
                                },
                            )
                        }
                        if (subscriptionGroups.isEmpty()) {
                            item {
                                ShelfEmpty(
                                    onDiscover = onDiscoverDrama ?: onDiscover,
                                    title = "还没有订阅短剧",
                                    description = "",
                                    primaryLabel = "去发现短剧",
                                )
                            }
                        } else {
                            items(subscriptionGroups, key = { "drama-sub-${it.title}" }) { group ->
                                RecentDramaCard(
                                    drama = group.primary.series,
                                    titleOverride = group.title,
                                    onClick = {
                                        if (group.subscriptions.size > 1) {
                                            subscriptionGroup = group
                                        } else {
                                            onOpenSubscription(group.primary.series)
                                        }
                                    },
                                    onToggleSubscription = { onToggleSubscriptionDrama(group.primary.series) },
                                    subtitle = subscriptionGroupSubtitle(group),
                                )
                            }
                        }
                        item { ShelfSectionTitle("我的收藏", if (dramaFavorites.isEmpty()) "还没有收藏" else "${dramaFavorites.size} 部") }
                        if (dramaFavorites.isEmpty()) {
                            item {
                                ShelfEmpty(
                                    onDiscover = onDiscoverDrama ?: onDiscover,
                                    title = "还没有收藏短剧",
                                    description = "",
                                    primaryLabel = "去发现短剧",
                                )
                            }
                        } else {
                            items(dramaFavorites, key = { "drama-fav-${it.seriesId}" }) { drama ->
                                RecentDramaCard(
                                    drama = drama,
                                    onClick = { onOpenFavoriteDrama(drama) },
                                    onToggleFavorite = { onToggleFavoriteDrama(drama) },
                                )
                            }
                        }
                        item { ShelfSectionTitle("追剧记录", if (recentDramas.isEmpty()) "还没有记录" else "${recentDramas.size} 部") }
                        if (recentDramas.isEmpty()) {
                            item {
                                ShelfEmpty(
                                    onDiscover = onDiscoverDrama ?: onDiscover,
                                    title = "还没有追剧记录",
                                    description = "",
                                    primaryLabel = "去发现短剧",
                                )
                            }
                        } else {
                            val favoriteIds = dramaFavorites.mapTo(mutableSetOf()) { it.seriesId }
                            items(recentDramas, key = { "drama-recent-${it.seriesId}" }) { drama ->
                                RecentDramaCard(
                                    drama = drama,
                                    onClick = { onOpenDrama(drama) },
                                    onToggleFavorite = if (drama.seriesId in favoriteIds) {
                                        { onToggleFavoriteDrama(drama) }
                                    } else null,
                                )
                            }
                        }
                    } else {
                        /* -------------------- 继续阅读 -------------------- */
                        if (!selecting && continueItem != null) {
                            item(key = "continue-${continueItem.book.bookId}") {
                                Spacer(Modifier.height(Space.lg))
                                ShelfContinueCard(
                                    item = continueItem,
                                    onContinue = { onContinue(continueItem.book) },
                                    onToc = onOpenToc?.let { toc -> { toc(continueItem.book) } },
                                    onDetail = { onDetail(continueItem.book) },
                                )
                            }
                        }

                        /* -------------------- 在架 -------------------- */
                        item(key = "shelf-section-head") {
                            Spacer(Modifier.height(Space.xl))
                            ShelfSectionHead(
                                title = if (ink) "在架" else "我的书架",
                                count = shelf.size,
                                listView = listView,
                                onToggleView = {
                                    listView = !listView
                                    viewPrefs.edit().putBoolean("list", listView).apply()
                                },
                            )
                        }

                        if (!selecting) {
                            item(key = "shelf-filters") {
                                ShelfFilterChips(
                                    status = shelfStatus,
                                    onStatus = onStatusFilter,
                                    group = shelfGroup,
                                    groups = shelfGroups,
                                    builtinGroups = builtinGroups,
                                    onGroup = { key ->
                                        onGroupFilter(key)
                                        onSort("group")
                                    },
                                )
                            }
                        }

                        when {
                            shelf.isEmpty() && loading -> item { Loading() }
                            shelf.isEmpty() -> {
                                // 书架默认停在「在读」，架上有书但一本都不符合筛选时，
                                // 说「书架还是空的」会让人以为书没了。这里一键清掉三层筛选。
                                item {
                                    if (filtered) {
                                        ShelfEmpty(
                                            onDiscover = {
                                                onStatusFilter("all")
                                                onGroupFilter("")
                                                onSelectMediaType("all")
                                            },
                                            title = "这一栏还没有书",
                                            description = "",
                                            primaryLabel = "看全部",
                                        )
                                    } else {
                                        ShelfEmpty(onDiscover = onDiscover)
                                    }
                                }
                            }
                            listView -> itemsIndexed(
                                items = shelf,
                                key = { _, item -> "shelf-${item.book.bookId}" },
                            ) { index, item ->
                                ShelfItemRow(
                                    item = item,
                                    newChapters = updates[item.book.bookId],
                                    selecting = selecting,
                                    checked = item.book.bookId in selectedIds,
                                    // 云台把整架收进一张卡；墨白靠间距分层，不画外框。
                                    framed = !ink,
                                    isFirst = index == 0,
                                    isLast = index == shelf.lastIndex,
                                    onOpen = onOpen,
                                    onToggle = { book -> haptic.light(); toggle(book) },
                                    onLongPress = { book -> haptic.medium(); menuFor = book.bookId },
                                )
                            }
                            else -> items(
                                items = shelf.chunked(columns),
                                key = { "shelf-grid-${it.first().book.bookId}" },
                            ) { row ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Space.gutter, vertical = Space.xs),
                                    horizontalArrangement = Arrangement.spacedBy(Space.md),
                                ) {
                                    row.forEach { item ->
                                        ShelfCoverCell(
                                            item = item,
                                            newChapters = updates[item.book.bookId],
                                            selecting = selecting,
                                            checked = item.book.bookId in selectedIds,
                                            modifier = Modifier.weight(1f),
                                            onOpen = onOpen,
                                            onToggle = { book -> haptic.light(); toggle(book) },
                                            onLongPress = { book -> haptic.medium(); menuFor = book.bookId },
                                        )
                                    }
                                    // 单数本时补一个空位，最后一格不会被拉成整行宽。
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
            // 长按菜单挂在页面根部而不是列表项里 列表项会随滚动回收，
            // 面板一旦跟着 item 走，滑一下就会自己消失。
            val actionItem = shelf.firstOrNull { it.book.bookId == menuFor }
            if (actionItem != null) {
                ModalBottomSheet(
                    onDismissRequest = { menuFor = null },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    ShelfBookActionsSheet(
                        item = actionItem,
                        onDetail = { menuFor = null; onDetail(actionItem.book) },
                        onFinish = { menuFor = null; onBatchFinish(listOf(actionItem.book)) },
                        onSetStatus = { status ->
                            menuFor = null
                            onBatchStatus(listOf(actionItem.book), status)
                        },
                        onGroup = { menuFor = null; onLongPressBook(actionItem.book) },
                        onMultiSelect = {
                            menuFor = null
                            selectedIds = setOf(actionItem.book.bookId)
                            selecting = true
                        },
                        onRemove = { menuFor = null; onBatchRemove(listOf(actionItem.book)) },
                    )
                }
            }
            subscriptionGroup?.let { group ->
                ModalBottomSheet(
                    onDismissRequest = { subscriptionGroup = null },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    Column(Modifier.fillMaxWidth().padding(bottom = Space.lg)) {
                        Text(
                            text = group.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.md),
                        )
                        group.subscriptions.forEach { sub ->
                            RecentDramaCard(
                                drama = sub.series,
                                onClick = {
                                    subscriptionGroup = null
                                    onOpenSubscription(sub.series)
                                },
                                subtitle = when {
                                    sub.newEpisodeCount > 0 -> "更新 ${sub.newEpisodeCount} 集 共 ${sub.series.episodeCount} 集"
                                    sub.series.episodeCount > 0 -> "全 ${sub.series.episodeCount} 集"
                                    else -> "连载中"
                                },
                            )
                        }
                    }
                }
            }
            if (selecting) {
                ShelfSelectionActions(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = Space.navFloat),
                    count = selectedBooks.size,
                    onGroup = { onBatchGroup(selectedBooks); exitSelection() },
                    onCache = { onBatchCache(selectedBooks); exitSelection() },
                    onFinish = { onBatchFinish(selectedBooks); exitSelection() },
                    onRemove = { onBatchRemove(selectedBooks); exitSelection() },
                )
            }
        }
    }
}

/* --------------------------- 概览数字 --------------------------- */

/**
 * 页头概览的四个数。状态分布拿不到全量书架时是 null——那一格直接不画，
 * 而不是拿过滤后的结果充数（过滤到「在读」时「读完」会显示 0，那是假数据）。
 */
private class ShelfOverview(
    val total: Int,
    val reading: Int?,
    val done: Int?,
    val want: Int?,
) {
    /** 云台概览条：藏书 / 在读 / 读完，缺哪格就不传哪格。 */
    fun stats(): List<Pair<String, String>> = buildList {
        add(total.toString() to "藏书")
        reading?.let { add(it.toString() to "在读") }
        done?.let { add(it.toString() to "读完") }
    }
}

private fun shelfOverview(
    shelfAll: List<ShelfItem>,
    visible: List<ShelfItem>,
    totalCount: Int,
    filtered: Boolean,
): ShelfOverview {
    val total = if (totalCount > 0) totalCount else visible.size
    val source = when {
        shelfAll.isNotEmpty() -> shelfAll
        filtered -> null
        else -> visible
    }
    return ShelfOverview(
        total = total,
        reading = source?.count { it.status == ShelfItem.STATUS_READING },
        done = source?.count { it.status == ShelfItem.STATUS_DONE },
        want = source?.count { it.status == ShelfItem.STATUS_WANT },
    )
}

/* --------------------------- 页头 --------------------------- */

/**
 * 页头 日期眉题 → 大标题 → 入口图标 → 概览数字。
 *
 * 入口按设计稿是 刷新 / 排序 / 分组 三枚；搜索在设计稿里没有位置，
 * 但 [onSearch] 是真实入口，收成第四枚图标而不是砍掉。
 */
@Composable
private fun ShelfPageHead(
    overview: ShelfOverview,
    refreshing: Boolean,
    sortable: Boolean,
    sort: String,
    group: String,
    groups: List<String>,
    builtinGroups: List<ShelfGrouping.Group>,
    onSort: (String) -> Unit,
    onGroupFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
) {
    val tokens = LocalTokens.current
    val ink = LocalAppTheme.current == AppTheme.INK
    val today = remember {
        SimpleDateFormat("M 月 d 日 · EEEE", Locale.CHINA).format(Date())
    }
    var sortOpen by remember { mutableStateOf(false) }
    var groupOpen by remember { mutableStateOf(false) }
    val sortOptions = listOf("最近" to "recent", "入架" to "added", "书名" to "title")

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter)
            .padding(top = Space.xl, bottom = Space.md),
    ) {
        Text(
            text = today,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            letterSpacing = 2.sp,
            color = tokens.ink3,
        )
        Spacer(Modifier.height(Space.sm))
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = "书架",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                ShelfHeadButton(
                    enabled = !refreshing,
                    onClick = onRefresh,
                    description = "刷新书架",
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = tokens.ink,
                        )
                    } else {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp), tint = tokens.ink)
                    }
                }
                if (sortable) {
                    Box {
                        ShelfHeadButton(onClick = { sortOpen = true }, description = "排序") {
                            Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp), tint = tokens.ink)
                        }
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            sortOptions.forEach { (label, key) ->
                                DropdownMenuItem(
                                    text = { Text(label, fontSize = 13.sp) },
                                    trailingIcon = if (sort == key) {
                                        { Icon(Icons.Filled.Check, null, Modifier.size(16.dp)) }
                                    } else null,
                                    onClick = {
                                        onSort(key)
                                        sortOpen = false
                                    },
                                )
                            }
                        }
                    }
                    Box {
                        ShelfHeadButton(onClick = { groupOpen = true }, description = "分组") {
                            Icon(Icons.Filled.Category, null, Modifier.size(18.dp), tint = tokens.ink)
                        }
                        DropdownMenu(expanded = groupOpen, onDismissRequest = { groupOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("全部分组", fontSize = 13.sp) },
                                trailingIcon = if (sort == "group" && group.isBlank()) {
                                    { Icon(Icons.Filled.Check, null, Modifier.size(16.dp)) }
                                } else null,
                                onClick = {
                                    onGroupFilter("")
                                    onSort("group")
                                    groupOpen = false
                                },
                            )
                            groups.forEach { g ->
                                DropdownMenuItem(
                                    text = { Text(g, fontSize = 13.sp) },
                                    trailingIcon = if (sort == "group" && group == g) {
                                        { Icon(Icons.Filled.Check, null, Modifier.size(16.dp)) }
                                    } else null,
                                    onClick = {
                                        onGroupFilter(g)
                                        onSort("group")
                                        groupOpen = false
                                    },
                                )
                            }
                            // 自动分组排在手工分组之后 它们是现算的，改不了也删不掉，
                            // 放在上面会让人以为能编辑。
                            if (builtinGroups.isNotEmpty()) {
                                DividerLine()
                                Text(
                                    text = "自动分组",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(
                                        start = 16.dp, top = Space.sm, bottom = Space.xs,
                                    ),
                                )
                                builtinGroups.forEach { g ->
                                    DropdownMenuItem(
                                        text = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(g.label, fontSize = 13.sp)
                                                Spacer(Modifier.width(Space.sm))
                                                Text(
                                                    text = "${g.count}",
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        },
                                        trailingIcon = if (sort == "group" && group == g.key) {
                                            { Icon(Icons.Filled.Check, null, Modifier.size(16.dp)) }
                                        } else null,
                                        onClick = {
                                            onGroupFilter(g.key)
                                            onSort("group")
                                            groupOpen = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                ShelfHeadButton(onClick = onSearch, description = "搜索书架") {
                    Icon(Icons.Filled.Search, null, Modifier.size(18.dp), tint = tokens.ink)
                }
            }
        }
        Spacer(Modifier.height(Space.lg))
        // 墨白用大号等宽数字做骨架，云台用等分数字条——同一个 overview，两种呈现。
        if (ink) ShelfHeadNums(overview) else OverviewStats(overview.stats())
    }
}

@Composable
private fun ShelfHeadButton(
    onClick: () -> Unit,
    description: String,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier
            .size(40.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
        shape = RoundedCornerShape(Radius.none),
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
    }
}

/** 墨白的数字骨架：左边「N 本在架」，右边在读 / 读完 / 想读三个小数字。 */
@Composable
private fun ShelfHeadNums(overview: ShelfOverview) {
    val tokens = LocalTokens.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = overview.total.toString(),
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
                color = tokens.ink,
            )
            Text(
                text = "本在架",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = tokens.ink3,
                modifier = Modifier.padding(start = 3.dp, bottom = 6.dp),
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(Space.lg),
            modifier = Modifier.padding(bottom = 6.dp),
        ) {
            listOfNotNull(
                overview.reading?.let { it to "在读" },
                overview.done?.let { it to "读完" },
                overview.want?.let { it to "想读" },
            ).forEach { (value, label) ->
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = value.toString(),
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.ink,
                    )
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = tokens.ink3,
                        modifier = Modifier.padding(start = 3.dp),
                    )
                }
            }
        }
    }
}

/* --------------------------- 继续阅读 --------------------------- */

/**
 * 继续阅读卡 全页唯一带强调边框的重点块。
 *
 * 只写段落口径（读到第 N 段）与百分比：ShelfItem 里没有当前章在目录中的序号。
 */
@Composable
private fun ShelfContinueCard(
    item: ShelfItem,
    onContinue: () -> Unit,
    onToc: (() -> Unit)?,
    onDetail: () -> Unit,
) {
    val tokens = LocalTokens.current
    val ink = LocalAppTheme.current == AppTheme.INK
    val book = item.book
    val progress = shelfProgress(item)
    val pct = progress?.let { (it * 100).toInt() }
    val ago = relativeTime(item.lastReadAt)
    val line = listOfNotNull(
        book.author.takeIf { it.isNotBlank() },
        shelfReadText(item),
    ).joinToString(" · ")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter),
        shape = RoundedCornerShape(Radius.none),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (ink) tokens.inkStroke else tokens.rule),
    ) {
        Column {
            Row(Modifier.padding(Space.lg)) {
                BookCover(
                    title = book.title,
                    coverUrl = book.coverUrl,
                    modifier = Modifier
                        .width(56.dp)
                        .aspectRatio(0.72f),
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = Space.lg),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionIconBlock(
                            icon = Icons.Filled.Book,
                            tint = SectionTint.Read,
                            size = 24.dp,
                        )
                        Spacer(Modifier.width(Space.sm))
                        Text(
                            text = "继续阅读",
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 1.8.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.accent,
                        )
                        Spacer(Modifier.weight(1f))
                        if (ago != null) {
                            Text(
                                text = ago,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = tokens.ink3,
                            )
                        }
                    }
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = tokens.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = Space.xs),
                    )
                    Text(
                        text = line,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = tokens.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    if (progress != null && pct != null) {
                        Row(
                            Modifier.padding(top = Space.md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ShelfProgressBar(progress, Modifier.weight(1f))
                            Spacer(Modifier.width(Space.sm))
                            Text(
                                text = "$pct%",
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = tokens.ink2,
                            )
                        }
                    }
                }
            }
            DividerLine()
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp),
            ) {
                ShelfContButton(
                    label = "接着读",
                    primary = true,
                    onClick = onContinue,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(tokens.rule),
                )
                ShelfContButton(
                    label = if (onToc != null) "章节目录" else "书籍详情",
                    primary = false,
                    onClick = onToc ?: onDetail,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ShelfContButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTokens.current
    Box(
        modifier.clickable(onClick = onClick, role = Role.Button),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            color = if (primary) tokens.accent else tokens.ink2,
        )
    }
}

@Composable
private fun ShelfProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val tokens = LocalTokens.current
    Box(
        modifier
            .height(2.dp)
            .background(tokens.rule),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress)
                .height(2.dp)
                .background(tokens.accent),
        )
    }
}

/* --------------------------- 区块头与筛选 --------------------------- */

@Composable
private fun ShelfSectionHead(
    title: String,
    count: Int,
    listView: Boolean,
    onToggleView: () -> Unit,
) {
    val tokens = LocalTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionIconBlock(
            icon = Icons.Filled.LocalLibrary,
            tint = SectionTint.Shelf,
            size = 28.dp,
        )
        Spacer(Modifier.width(Space.sm))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = tokens.ink,
        )
        Spacer(Modifier.width(Space.sm))
        Text(text = "$count 本", fontSize = 11.sp, lineHeight = 16.sp, color = tokens.ink3)
        Spacer(Modifier.weight(1f))
        ShelfViewSeg(listView = listView, onToggle = onToggleView)
    }
}

/** 列表 / 网格 两格切换。 */
@Composable
private fun ShelfViewSeg(listView: Boolean, onToggle: () -> Unit) {
    val tokens = LocalTokens.current
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = Color.Transparent,
        border = BorderStroke(1.dp, tokens.rule),
    ) {
        Row {
            ShelfViewSegCell(
                selected = listView,
                description = "列表视图",
                onClick = { if (!listView) onToggle() },
                icon = Icons.AutoMirrored.Filled.ViewList,
            )
            Box(
                Modifier
                    .width(1.dp)
                    .height(28.dp)
                    .background(tokens.rule),
            )
            ShelfViewSegCell(
                selected = !listView,
                description = "网格视图",
                onClick = { if (listView) onToggle() },
                icon = Icons.Filled.GridView,
            )
        }
    }
}

@Composable
private fun ShelfViewSegCell(
    selected: Boolean,
    description: String,
    onClick: () -> Unit,
    icon: ImageVector,
) {
    val tokens = LocalTokens.current
    Box(
        Modifier
            .size(width = 34.dp, height = 28.dp)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) tokens.ink else tokens.ink3,
            modifier = Modifier.size(15.dp),
        )
    }
}

/**
 * 状态 + 分组筛选合成一排芯片。
 *
 * 两类筛选各管一件事（我读到哪一步 / 这本书归在哪），但都属于「看哪一批书」，
 * 分两排会让首屏被工具条吃掉半屏。
 */
@Composable
private fun ShelfFilterChips(
    status: String,
    onStatus: (String) -> Unit,
    group: String,
    groups: List<String>,
    builtinGroups: List<ShelfGrouping.Group>,
    onGroup: (String) -> Unit,
) {
    val statusOptions = remember {
        listOf("all" to "全部") + ShelfItem.STATUS_LABELS.toList()
    }
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = Space.gutter),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(statusOptions, key = { "status-${it.first}" }) { (key, label) ->
            SelectChip(label = label, selected = status == key, onClick = { onStatus(key) })
        }
        if (groups.isNotEmpty() || builtinGroups.isNotEmpty()) {
            item(key = "group-gap") {
                Box(
                    Modifier
                        .width(1.dp)
                        .height(16.dp)
                        .background(MaterialTheme.colorScheme.outline),
                )
            }
            item(key = "group-all") {
                SelectChip(
                    label = "全部分组",
                    selected = group.isBlank(),
                    onClick = { onGroup("") },
                )
            }
            items(groups, key = { "group-$it" }) { g ->
                SelectChip(label = g, selected = group == g, onClick = { onGroup(g) })
            }
            // 自动分组排在手工分组之后 它们是现算的，改不了也删不掉。
            items(builtinGroups, key = { "builtin-${it.key}" }) { g ->
                SelectChip(
                    label = "${g.label} ${g.count}",
                    selected = group == g.key,
                    onClick = { onGroup(g.key) },
                )
            }
        }
    }
}

/* --------------------------- 在架行 --------------------------- */

/**
 * 在架列表的一行 封面 + 书名 / 元信息 / 进度 + 右侧徽标与分组。
 *
 * 云台把整架收进一张卡：逐行补左右两条竖边，首行补上边、末行补下边，
 * 行间补发丝线——这样仍然是懒加载的 items，而不是把整架塞进一个 item。
 * 墨白不画外框（framed = false），靠间距分层。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfItemRow(
    item: ShelfItem,
    newChapters: Int?,
    selecting: Boolean,
    checked: Boolean,
    framed: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onOpen: (Book) -> Unit,
    onToggle: (Book) -> Unit,
    onLongPress: (Book) -> Unit,
) {
    val tokens = LocalTokens.current
    val ink = LocalAppTheme.current == AppTheme.INK
    val book = item.book
    val progress = shelfProgress(item)
    val newCount = shelfNewChapters(item, newChapters)
    val statusLabel = ShelfItem.labelOf(item.status)
    val done = item.status == ShelfItem.STATUS_DONE
    val meta = listOfNotNull(
        book.author.takeIf { it.isNotBlank() },
        shelfSeriesMeta(book),
    ).joinToString(" · ")
    val shape = when {
        !framed -> RoundedCornerShape(0.dp)
        isFirst && isLast -> RoundedCornerShape(Radius.none)
        isFirst -> RoundedCornerShape(topStart = Radius.none, topEnd = Radius.none)
        isLast -> RoundedCornerShape(bottomStart = Radius.none, bottomEnd = Radius.none)
        else -> RoundedCornerShape(0.dp)
    }
    val edge = tokens.rule
    val onClick: () -> Unit = { if (selecting) onToggle(book) else onOpen(book) }
    val onLong: () -> Unit = if (selecting) ({ onToggle(book) }) else ({ onLongPress(book) })
    // 右侧徽标：有新章优先报更新；云台再报进度 / 状态，墨白的状态在左侧状态行里。
    val sideBadge: Pair<String, BadgeTone>? = when {
        newCount != null -> "更新 $newCount 章" to BadgeTone.Accent
        ink -> null
        progress != null && progress < 1f -> "已读 ${(progress * 100).toInt()}%" to BadgeTone.Plain
        else -> statusLabel to if (done) BadgeTone.Solid else BadgeTone.Plain
    }
    val sideText = if (ink) item.group else {
        listOf(item.group, statusLabel).filter { it.isNotBlank() }.joinToString(" · ")
    }

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = if (framed) Space.gutter else 0.dp)
            .clip(shape)
            .background(if (framed) MaterialTheme.colorScheme.surface else Color.Transparent)
            .then(
                if (framed) Modifier.drawBehind {
                    val w = size.width
                    val h = size.height
                    val px = 1.dp.toPx()
                    drawLine(edge, Offset(0f, 0f), Offset(0f, h), px)
                    drawLine(edge, Offset(w, 0f), Offset(w, h), px)
                    if (isFirst) drawLine(edge, Offset(0f, 0f), Offset(w, 0f), px)
                    if (isLast) drawLine(edge, Offset(0f, h), Offset(w, h), px)
                } else Modifier,
            )
            .combinedClickable(onClick = onClick, onLongClick = onLong),
    ) {
        Column {
            if (framed && !isFirst) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = Space.md)
                        .height(1.dp)
                        .background(edge),
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = Space.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BookCover(
                    title = book.title,
                    coverUrl = book.coverUrl,
                    modifier = Modifier
                        .width(46.dp)
                        .aspectRatio(0.74f),
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = Space.md),
                ) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = tokens.ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Row(
                        Modifier.padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (ink) {
                            ShelfBadge(
                                text = statusLabel,
                                tone = if (done) BadgeTone.Solid else BadgeTone.Plain,
                            )
                            Spacer(Modifier.width(Space.sm))
                        }
                        if (progress != null) {
                            ShelfProgressBar(progress, Modifier.width(56.dp))
                            Spacer(Modifier.width(Space.sm))
                        }
                        Text(
                            text = shelfReadText(item),
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = tokens.ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Column(
                    Modifier.padding(start = Space.sm),
                    horizontalAlignment = Alignment.End,
                ) {
                    if (sideBadge != null) {
                        ShelfBadge(text = sideBadge.first, tone = sideBadge.second)
                    }
                    if (sideText.isNotBlank()) {
                        Text(
                            text = sideText,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.6.sp,
                            color = tokens.ink3,
                            maxLines = 1,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
        if (selecting) {
            SelectionMark(
                selected = checked,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = Space.md, top = Space.md),
            )
        }
    }
}

/** 网格视图的一格 封面 + 书名 + 一行状态。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfCoverCell(
    item: ShelfItem,
    newChapters: Int?,
    selecting: Boolean,
    checked: Boolean,
    onOpen: (Book) -> Unit,
    onToggle: (Book) -> Unit,
    onLongPress: (Book) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTokens.current
    val book = item.book
    val newCount = shelfNewChapters(item, newChapters)
    val onClick: () -> Unit = { if (selecting) onToggle(book) else onOpen(book) }
    val onLong: () -> Unit = if (selecting) ({ onToggle(book) }) else ({ onLongPress(book) })
    val meta = listOfNotNull(
        shelfReadText(item),
        newCount?.let { "更新 $it 章" },
    ).joinToString(" · ")

    Box(modifier.combinedClickable(onClick = onClick, onLongClick = onLong)) {
        Column {
            BookCover(
                title = book.title,
                coverUrl = book.coverUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.70f),
            )
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = tokens.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = Space.sm),
            )
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = tokens.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selecting) {
            SelectionMark(
                selected = checked,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(Space.sm),
            )
        }
    }
}

/* --------------------------- 徽标 --------------------------- */

private enum class BadgeTone { Accent, Solid, Plain }

@Composable
private fun ShelfBadge(text: String, tone: BadgeTone) {
    val tokens = LocalTokens.current
    val border = when (tone) {
        BadgeTone.Accent -> tokens.accent
        BadgeTone.Solid -> tokens.button
        BadgeTone.Plain -> tokens.rule
    }
    val bg = when (tone) {
        BadgeTone.Accent -> tokens.accentBg
        BadgeTone.Solid -> tokens.button
        BadgeTone.Plain -> Color.Transparent
    }
    val fg = when (tone) {
        BadgeTone.Accent -> tokens.accent
        BadgeTone.Solid -> tokens.onButton
        BadgeTone.Plain -> tokens.ink2
    }
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/* --------------------------- 长按操作面板 --------------------------- */

/**
 * 长按一本书弹出的操作面板。
 *
 * 顶部是这本书本身（封面 + 书名 + 一行元信息），下面才是动作——先确认「我对谁操作」，
 * 再选做什么，比一列没有上下文的文字安全。动作按「常用 → 管理 → 危险」分组，
 * 每条都有图标、主文案和一句副文案 只写「设置分组」四个字没人知道分组是干什么用的。
 */
@Composable
private fun ShelfBookActionsSheet(
    item: ShelfItem,
    onDetail: () -> Unit,
    onFinish: () -> Unit,
    onSetStatus: (String) -> Unit,
    onGroup: () -> Unit,
    onMultiSelect: () -> Unit,
    onRemove: () -> Unit,
) {
    val book = item.book
    val meta = listOfNotNull(
        book.author.takeIf { it.isNotBlank() },
        shelfSeriesMeta(book),
        shelfReadText(item).takeIf { it != "尚未开始" },
    ).joinToString(" ")

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = Space.xl),
    ) {
        // 头部 这本书。封面用统一的 BookCover，没有封面时退回书名首字。
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.gutter, vertical = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(
                title = book.title,
                coverUrl = book.coverUrl,
                modifier = Modifier
                    .width(44.dp)
                    .aspectRatio(0.72f),
            )
            Column(Modifier.padding(start = Space.md).weight(1f)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = ink3,
                        modifier = Modifier.padding(top = 2.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        DividerLine()

        // 个人标记 想读 / 在读 / 读完。三态直接摆在面板上，比藏进二级菜单少一次点击，
        // 也是「手动移入待读」唯一的入口——详情页里同样的三个芯片，学一次就够。
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.gutter, vertical = Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Text(
                text = "我的标记",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = ink3,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                ShelfItem.STATUS_LABELS.forEach { (key, label) ->
                    SelectChip(
                        label = label,
                        selected = item.status == key,
                        onClick = { onSetStatus(key) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        DividerLine()
        ShelfActionRow(
            icon = Icons.Filled.Info,
            label = "书籍详情",
            hint = "简介、章节列表与我的标记",
            onClick = onDetail,
        )
        ShelfActionRow(
            icon = Icons.Filled.Check,
            label = "标记读完",
            hint = "把阅读进度推到最后一章",
            onClick = onFinish,
        )
        DividerLine()

        // 管理动作 分组与多选属于整理书架，不是阅读本身，所以单独成组。
        ShelfActionRow(
            icon = Icons.Filled.Category,
            label = "设置分组",
            hint = "把这本书收进自定义分组",
            onClick = onGroup,
        )
        ShelfActionRow(
            icon = Icons.Filled.Checklist,
            label = "多选",
            hint = "勾选多本后批量处理",
            onClick = onMultiSelect,
        )
        DividerLine()

        // 危险动作 移出书架会给一次撤销窗口，但仍要和上面的动作拉开距离。
        ShelfActionRow(
            icon = Icons.Filled.DeleteOutline,
            label = "移出书架",
            hint = "可从底部提示里撤销",
            danger = true,
            onClick = onRemove,
        )
    }
}

/**
 * 面板里的一行动作 左图标、右主副文案。
 *
 * 点击范围铺满整行（48dp 高），不仅仅是有字的地方——这个面板单手拇指操作，
 * 行内留白也算命中区。
 */
@Composable
private fun ShelfActionRow(
    icon: ImageVector,
    label: String,
    hint: String,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Space.gutter, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (danger) tint else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Column(Modifier.padding(start = Space.md)) {
            Text(text = label, fontSize = 14.sp, color = tint)
            Text(
                text = hint,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = if (danger) MaterialTheme.colorScheme.error.copy(alpha = 0.75f) else ink3,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

/* --------------------------- 多选 --------------------------- */

/**
 * 多选顶栏 替代页头，只保留「已选 N 本 / 全选 / 取消」。
 *
 * 多选期间不显示搜索、刷新——这些都会改变列表内容，
 * 与「我已经勾好这几本」冲突。
 */
@Composable
private fun ShelfSelectionHeader(
    count: Int,
    total: Int,
    onToggleAll: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = Space.gutter, end = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "已选 $count 本",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onToggleAll, enabled = total > 0) {
                Text(
                    text = if (count >= total && total > 0) "取消全选" else "全选",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Close, "退出多选", Modifier.size(20.dp))
            }
        }
    }
}

/** 多选底部动作条 分组 / 缓存 / 读完 / 移出。没有选中时全部禁用。 */
@Composable
private fun ShelfSelectionActions(
    count: Int,
    onGroup: () -> Unit,
    onCache: () -> Unit,
    onFinish: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = count > 0
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.sm, vertical = Space.xs),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            SelectionAction("分组", Icons.Filled.Category, enabled, onGroup)
            SelectionAction("缓存", Icons.Filled.Download, enabled, onCache)
            SelectionAction("读完", Icons.Filled.Check, enabled, onFinish)
            SelectionAction("移出", Icons.Filled.DeleteOutline, enabled, onRemove, danger = true)
        }
    }
}

@Composable
private fun SelectionAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val tint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        danger -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.md, vertical = Space.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = tint,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/* --------------------------- 短剧书架 --------------------------- */

@Composable
private fun ShelfMediaTabs(
    selected: String,
    showDrama: Boolean,
    onSelect: (String) -> Unit,
) {
    val tabs = buildList {
        add("all" to "全部")
        add("novel" to "小说")
        // 短剧入口收起时连 chip 一起收 否则点进去只有空状态页。
        if (showDrama) add("drama" to "短剧")
    }
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp),
        contentPadding = PaddingValues(horizontal = Space.gutter),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(tabs, key = { it.first }) { (key, label) ->
            SelectChip(
                label = label,
                selected = selected == key,
                onClick = { onSelect(key) },
            )
        }
    }
}

@Composable
private fun ShelfSectionTitle(title: String, hint: String) {
    val tokens = LocalTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionIconBlock(
            icon = Icons.Filled.Movie,
            tint = SectionTint.Listen,
            size = 28.dp,
        )
        Spacer(Modifier.width(Space.sm))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = tokens.ink,
            modifier = Modifier.weight(1f),
        )
        Text(text = hint, fontSize = 11.sp, lineHeight = 16.sp, color = tokens.ink3)
    }
}

private fun subscriptionGroupSubtitle(group: DramaSubscriptionGroup): String {
    val update = group.newEpisodeCount
    val total = group.totalEpisodeCount
    return when {
        group.subscriptions.size > 1 && update > 0 -> "${group.subscriptions.size} 部 更新 $update 集 共 $total 集"
        group.subscriptions.size > 1 -> "${group.subscriptions.size} 部 共 $total 集"
        update > 0 -> "更新 $update 集 共 $total 集"
        total > 0 -> "全 $total 集"
        else -> "连载中"
    }
}

@Composable
private fun RecentDramaCard(
    drama: DramaSeries,
    onClick: () -> Unit,
    onToggleFavorite: (() -> Unit)? = null,
    onToggleSubscription: (() -> Unit)? = null,
    subtitle: String? = null,
    titleOverride: String? = null,
) {
    val tokens = LocalTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Space.gutter, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(56.dp)
                .aspectRatio(0.72f)
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (drama.coverUrl.isNotEmpty()) {
                AsyncImage(
                    model = drama.coverUrl,
                    contentDescription = titleOverride ?: drama.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    Icons.Filled.Movie,
                    contentDescription = null,
                    modifier = Modifier
                        .size(24.dp)
                        .align(Alignment.Center),
                    tint = MaterialTheme.colorScheme.outline,
                )
            }
        }
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = titleOverride ?: drama.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (drama.isMotionComic) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.tertiary,
                        shape = MaterialTheme.shapes.extraSmall,
                    ) {
                        Text(
                            text = "漫剧",
                            fontSize = 10.sp,
                            color = tokens.onButton,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                text = subtitle ?: if (drama.episodeCount > 0) "全 ${drama.episodeCount} 集" else "连载中",
                fontSize = 12.sp,
                color = if (subtitle?.contains("更新") == true) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(top = 2.dp),
            )
            if (drama.intro.isNotBlank()) {
                Text(
                    text = drama.intro,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(Space.sm))
        if (onToggleSubscription != null) {
            IconButton(onClick = onToggleSubscription, modifier = Modifier.size(36.dp)) {
                Icon(
                    if (subtitle?.contains("更新") == true) {
                        Icons.Filled.NotificationsActive
                    } else {
                        Icons.Filled.Notifications
                    },
                    contentDescription = "取消订阅",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (onToggleFavorite != null) {
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = "取消收藏",
                    tint = scoreColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        OutlinedButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            shape = MaterialTheme.shapes.extraSmall,
        ) {
            Text("播放", fontSize = 12.sp)
        }
    }
}

/* --------------------------- 列数 --------------------------- */

/**
 * 书架卡片视图的列数。
 *
 * 阅读页用 720dp 作为「这是块平板」的判断，书架沿用同一个阈值，
 * 免得同一个设备上阅读页两栏、书架却还是单列。列表视图永远是单列
 * 它的信息密度按整行设计，劈成两半每行只剩几个字。
 */
internal fun shelfColumns(listView: Boolean, widthDp: Int): Int =
    if (!listView && widthDp >= 720) 2 else 1

/* --------------------------- 空态 --------------------------- */

/** 空态 一行说明 + 一个动作。两套设计稿都不画卡片骨架。 */
@Composable
private fun ShelfEmpty(
    onDiscover: () -> Unit,
    title: String = "书架还是空的",
    description: String = "",
    primaryLabel: String = "去发现",
) {
    val tokens = LocalTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = Space.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = tokens.ink,
        )
        if (description.isNotBlank()) {
            Text(
                text = description,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                color = tokens.ink2,
                modifier = Modifier.padding(top = Space.xs),
            )
        }
        TextButton(onClick = onDiscover, modifier = Modifier.padding(top = Space.xs)) {
            Text(primaryLabel, fontSize = 13.sp, color = tokens.accent)
        }
    }
}

/* --------------------------- 书架卡片状态 --------------------------- */

/** 「完结/连载  共 N 章」，未知的部分直接省略。 */
private fun shelfSeriesMeta(book: Book): String? {
    val state = when (book.status) {
        BookStatus.Finished -> "完结"
        BookStatus.Serial -> "连载"
        BookStatus.Unknown -> ""
    }
    val total = if (book.chapterCount > 0) "共 ${book.chapterCount} 章" else ""
    return listOf(state, total).filter { it.isNotBlank() }.joinToString(" ").ifBlank { null }
}

/** 阅读进度 0..1；章节总数未知时用最近一次查更新拿到的章数。 */
private fun shelfProgress(item: ShelfItem): Float? {
    val index = item.readChapterIndex
    val total = if (item.book.chapterCount > 0) item.book.chapterCount else item.knownChapters
    if (index < 0 || total <= 0) return null
    return ((index + 1).toFloat() / total).coerceIn(0.01f, 1f)
}

/**
 * 读到哪了——只用段落口径。
 *
 * 书架数据里只有当前章 id 与段落下标，拿不到当前章在目录里的序号，
 * 写「第 N 章」会是假数据。
 */
private fun shelfReadText(item: ShelfItem): String {
    val total = if (item.book.chapterCount > 0) item.book.chapterCount else item.knownChapters
    val index = item.readChapterIndex
    val started = item.chapterId.isNotBlank() || item.lastReadAt > 0 || index >= 0
    if (!started) return "尚未开始"
    if (total > 0 && index >= total - 1) return "已读完"
    if (item.chapterId.isNotBlank()) return "读到第 ${item.chapterOffset + 1} 段"
    return "在阅读"
}

/**
 * 「更新 N 章」。
 *
 * 先信服务端查更新（[fromServer]），没有就退回 knownChapters 与 chapterCount 的差；
 * knownChapters 未知（0）时不算，免得把整本书的章数当成新章。
 */
private fun shelfNewChapters(item: ShelfItem, fromServer: Int?): Int? {
    if (fromServer != null && fromServer > 0) return fromServer
    if (item.knownChapters <= 0) return null
    val diff = item.book.chapterCount - item.knownChapters
    return if (diff > 0) diff else null
}

/* --------------------------- 相对时间 --------------------------- */

/** 「刚刚 / N 分钟前 / N 小时前 / N 天前」；没读过或超过 30 天返回 null。 */
private fun relativeTime(ms: Long, now: Long = System.currentTimeMillis()): String? {
    if (ms <= 0) return null
    val diff = now - ms
    if (diff < 0) return null
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
        diff < 30 * 86_400_000L -> "${diff / 86_400_000L} 天前"
        else -> null
    }
}

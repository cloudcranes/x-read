package com.alanmaster.xread.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alanmaster.xread.data.AppTheme
import com.alanmaster.xread.data.Book
import com.alanmaster.xread.data.HomeBoard
import com.alanmaster.xread.data.ReadCountFormat

/** 自动续页上限 避免 LaunchedEffect 随列表增长反复拉取，把整页撑到上千本。 */
private const val MaxAutoLoadBooks = 120

/** 单个网格块的书本数 把每块高度压在 Compose Constraints 可编码范围内。 */
internal const val RecommendationChunkSize = 60

/** 榜单固定露出前 30 本，接口没有分页，也不画页码。 */
private const val BoardBookLimit = 30

/**
 * 发现页（方案 B「主笔甄选流」） 以小说为主，保留一个短剧剧场入口。
 *
 * 一套布局同时满足两套设计稿：云台（无衬线 + 分区色图标块 + 发丝线）与
 * 墨白（衬线标题 + 单一靛蓝 + 0 圆角）。差异只落在**字号角色**与**共享部件**上，
 * 圆角走 `Radius.*`、颜色走令牌，绝不按主题复制两份屏幕。
 *
 * 数据仍来自 ranked / newBooks / boards / recommended，
 * 业务回调（onRank / onCategory / onAudio / onDrama / onBoard / onMore / onOpen）一个不改。
 */
@Composable
fun DiscoverScreen(
    ranked: List<Book>,
    recommended: List<Book>,
    newBooks: List<Book>,
    boards: List<HomeBoard>,
    moreLoading: Boolean,
    feedError: String = "",
    exhausted: Boolean,
    loading: Boolean,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onRank: () -> Unit,
    onCategory: () -> Unit,
    onAudio: () -> Unit = {},
    /** 短剧入口总开关；关着时整块「短剧剧场」卡片不渲染。 */
    dramaEnabled: Boolean = false,
    onDrama: () -> Unit = {},
    onBoard: (Int) -> Unit,
    onMore: () -> Unit,
    onOpen: (Book) -> Unit,
) {
    var moreRequested by remember { mutableStateOf(-1) }
    // 榜单板块默认全部收进「更多榜单」；展开后逐个露出完整榜单入口。
    var boardsExpanded by remember { mutableStateOf(false) }

    // 已收敛为纯小说阅读器 新书榜并入 01 横滑带，漫剧/短剧榜不再露出。
    val boardList = boards.filter {
        it.name != "新书榜" && !it.name.contains("漫剧") && !it.name.contains("短剧")
    }
    val hero = ranked.firstOrNull()
    // 01 横滑带 热榜魁首之外 + 新书 + 各榜单，按 bookId 去重，信息量足且不重复封面。
    val stripBooks = (ranked.drop(1) + newBooks + boardList.flatMap { it.books })
        .distinctBy { it.bookId }
        .take(20)

    // 概览数字条只放当前 state 真能算出来的数；加载中或全空时整条不画。
    val stats = if (loading || (ranked.isEmpty() && recommended.isEmpty() && boardList.isEmpty())) {
        emptyList()
    } else {
        listOf(
            ranked.size.toString() to "热榜",
            boardList.size.toString() to "榜单",
            recommended.size.toString() to "推荐",
        )
    }

    Scaffold(
        topBar = { DiscoverHeader(onRefresh = onRefresh, dramaEnabled = dramaEnabled) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = Space.navFloat),
        ) {
            /* -------------------- 搜索栏 -------------------- */
            item {
                SearchBarEntry(placeholder = "搜索书名、作者、主角", onClick = onSearch)
            }

            /* -------------------- 概览数字条 -------------------- */
            if (stats.isNotEmpty()) {
                item {
                    OverviewStats(
                        items = stats,
                        modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.sm),
                    )
                }
            }

            /* -------------------- 猜你喜欢（折页主卡） -------------------- */
            if (hero != null) {
                item { HeroFeatureCard(hero, onClick = { onOpen(hero) }) }
            }

            /* -------------------- 三色快捷入口 -------------------- */
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.gutter, vertical = Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    DiscoverTile(
                        title = "排行榜",
                        hint = "榜单总览",
                        icon = Icons.Filled.Leaderboard,
                        tint = SectionTint.Discover,
                        onClick = onRank,
                        modifier = Modifier.weight(1f),
                    )
                    DiscoverTile(
                        title = "题材书库",
                        hint = "按题材找书",
                        icon = Icons.Filled.GridView,
                        tint = SectionTint.Shelf,
                        onClick = onCategory,
                        modifier = Modifier.weight(1f),
                    )
                    DiscoverTile(
                        title = "官方听书",
                        hint = "声临其境",
                        icon = Icons.Filled.Headphones,
                        tint = SectionTint.Listen,
                        onClick = onAudio,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            /* -------------------- 短剧剧场入口 -------------------- */
            if (dramaEnabled) {
                item { DramaTheatreEntry(onClick = onDrama) }
            }

            /* -------------------- 01 飙升与完本 -------------------- */
            if (stripBooks.isNotEmpty()) {
                item {
                    ThemedSectionHead(
                        title = "飙升与完本",
                        index = "01",
                        icon = Icons.Filled.Leaderboard,
                        tint = SectionTint.Discover,
                        action = "全部榜单" to onRank,
                    )
                }
                item { BookStrip(stripBooks, onOpen) }
            }

            /* -------------------- 更多榜单（默认折叠） -------------------- */
            if (boardsExpanded) {
                boardList.forEach { board ->
                    item {
                        ThemedSectionHead(
                            title = board.name,
                            hint = "${board.books.size.coerceAtMost(BoardBookLimit)} 本",
                            icon = Icons.Filled.Leaderboard,
                            tint = SectionTint.Shelf,
                            action = "完整榜单" to { onBoard(board.algorithm) },
                        )
                    }
                    item { BookStrip(board.books.take(BoardBookLimit), onOpen, ranked = true) }
                }
            } else if (boardList.isNotEmpty()) {
                item {
                    MoreBoardsEntry(
                        remaining = boardList.size,
                        onClick = { boardsExpanded = true },
                    )
                }
            }

            /* -------------------- 02 个性化淘书 -------------------- */
            if (recommended.isNotEmpty()) {
                item {
                    ThemedSectionHead(
                        title = "个性化淘书",
                        index = "02",
                        icon = Icons.Filled.GridView,
                        tint = SectionTint.Search,
                        action = "换一批" to onMore,
                    )
                }
                // 拆成固定大小的网格块 单块高度有上限，避免长列表把
                // LazyVerticalGrid 的 height() 推到 Constraints 无法编码的数值。
                val chunks = recommended.chunked(RecommendationChunkSize)
                chunks.forEach { chunk ->
                    item { RecommendationGrid(chunk, onOpen) }
                }
                item {
                    // 到达上限后只提示手动「换一批」，不再自动把列表拉到无限长。
                    val autoLoadCapReached = recommended.size >= MaxAutoLoadBooks
                    LaunchedEffect(recommended.size, moreLoading, exhausted, autoLoadCapReached) {
                        if (moreLoading || exhausted || autoLoadCapReached) return@LaunchedEffect
                        if (moreRequested == recommended.size) return@LaunchedEffect
                        moreRequested = recommended.size
                        onMore()
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(Space.xl),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            moreLoading -> Text(
                                "正在取更多…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            exhausted -> Text(
                                "共 ${recommended.size} 本",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            autoLoadCapReached -> Text(
                                "已展示 ${recommended.size} 本",
                                style = MaterialTheme.typography.labelMedium,
                                color = ink3,
                            )
                            else -> Text(
                                "继续下滑",
                                style = MaterialTheme.typography.labelMedium,
                                color = ink3,
                            )
                        }
                    }
                }
            }

            if (loading && ranked.isEmpty() && recommended.isEmpty()) {
                item { Loading() }
            }
            if (!loading && ranked.isEmpty() && recommended.isEmpty()) {
                item {
                    EmptyHint(
                        text = feedError.ifEmpty { "推荐加载失败" },
                        actionLabel = "刷新",
                        onAction = onRefresh,
                    )
                }
            }
        }
    }
}

/* --------------------------- 主题感知排版 --------------------------- */

/**
 * 区块标题字号角色。
 *
 * 云台 sec-t 是 14sp 无衬线 SemiBold（`titleMedium`），墨白 t-h2 是 20sp 衬线
 * （`headlineMedium` 换衬线字族）。两套都不是同一个 sp，所以走角色而不是写死。
 */
@Composable
internal fun sectionTitleStyle(): TextStyle =
    if (LocalAppTheme.current == AppTheme.INK) {
        MaterialTheme.typography.headlineMedium.copy(fontFamily = Serif)
    } else {
        MaterialTheme.typography.titleMedium
    }

/**
 * 卡片主标题字号角色。
 *
 * 云台 --fs-h2 16sp 无衬线（`titleLarge`），墨白卡片标题 20sp 衬线。
 */
@Composable
internal fun cardTitleStyle(): TextStyle =
    if (LocalAppTheme.current == AppTheme.INK) {
        MaterialTheme.typography.headlineMedium.copy(fontFamily = Serif)
    } else {
        MaterialTheme.typography.titleLarge
    }

/**
 * 区块头 分区图标块 + 序号 + 标题 + 右侧动作。
 *
 * 设计稿里两套主题的区块头同构，只是字号与图标块样式不同，
 * 图标块样式由 [SectionIconBlock] 自己按主题决定，这里不分支。
 */
@Composable
internal fun ThemedSectionHead(
    title: String,
    icon: ImageVector,
    tint: SectionTint,
    modifier: Modifier = Modifier,
    index: String = "",
    hint: String = "",
    action: Pair<String, () -> Unit>? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = Space.gutter, end = Space.sm, top = Space.section, bottom = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionIconBlock(icon = icon, tint = tint, size = 28.dp)
        Spacer(Modifier.width(Space.sm))
        if (index.isNotEmpty()) {
            Text(
                text = index,
                style = MaterialTheme.typography.labelSmall,
                color = ink3,
            )
            Spacer(Modifier.width(Space.xs))
        }
        Text(
            text = title,
            style = sectionTitleStyle(),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (hint.isNotEmpty()) {
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = ink3,
                maxLines = 1,
                modifier = Modifier.padding(start = Space.sm),
            )
        }
        if (action != null) {
            TextButton(onClick = action.second) {
                Text(
                    text = action.first,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/* --------------------------- 页头 --------------------------- */

@Composable
private fun DiscoverHeader(onRefresh: () -> Unit, dramaEnabled: Boolean = false) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = Space.gutter, end = Space.xs, top = Space.lg, bottom = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                // 眉题 + 主标题 + 副标题三段式，两套设计稿一致。
                Text(
                    text = "发现",
                    style = MaterialTheme.typography.labelMedium,
                    color = ink3,
                )
                Spacer(Modifier.height(Space.xxs))
                Text(
                    text = if (dramaEnabled) "小说与短剧" else "小说精选",
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Space.xxs))
                Text(
                    text = "拾页精选",
                    style = MaterialTheme.typography.labelSmall,
                    color = ink3,
                )
            }
            // 搜索已有整行入口，页头只保留刷新；显式 48dp 触控，图标仍是 22dp。
            IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Refresh, "刷新", Modifier.size(22.dp))
            }
        }
    }
}

/* --------------------------- 搜索栏入口 --------------------------- */

@Composable
private fun SearchBarEntry(placeholder: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = Space.sm)
            .height(44.dp)
            .clickable(onClick = onClick, role = Role.Button),
        shape = RoundedCornerShape(Radius.none),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(Space.sm))
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/* --------------------------- 猜你喜欢折页大卡 --------------------------- */

@Composable
private fun HeroFeatureCard(book: Book, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surface
    val meta = listOfNotNull(
        book.author.takeIf { it.isNotBlank() },
        if (book.readCount > 0) "${ReadCountFormat.short(book.readCount)}人在读" else null,
        statusLabel(book.status),
    ).joinToString(" ").ifBlank { "小说" }
    // 接口简介常带换行、&#10; 实体与【标签】，折成单行短引文，避免两行里大半行被空行吃掉。
    val quote = book.description
        .replace(Regex("&#(?:10|13|xa0|160);?|&nbsp;|<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .takeIf { it.isNotBlank() }
        ?: ""

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = Space.sm)
            .heightIn(min = 132.dp)
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) {
                contentDescription = "猜你喜欢《${book.title}》"
            },
        shape = RoundedCornerShape(Radius.none),
        color = surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box {
            // 整卡先铺强调色，右侧内容再以卡面覆盖，天然留出 4dp 折页竖线。
            Box(Modifier.matchParentSize().background(primary))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp)
                    .background(surface)
                    .padding(horizontal = Space.md, vertical = Space.md),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    BookCover(
                        title = book.title,
                        coverUrl = book.coverUrl,
                        modifier = Modifier.width(84.dp).height(112.dp),
                    )
                    Spacer(Modifier.width(Space.md))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "猜你喜欢",
                            style = MaterialTheme.typography.labelSmall,
                            color = primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.none))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = Space.sm, vertical = Space.xxs),
                        )
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            text = book.title,
                            style = cardTitleStyle(),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (quote.isNotEmpty()) {
                            Spacer(Modifier.height(Space.xxs))
                            Text(
                                text = quote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Space.sm))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/* --------------------------- 快捷入口卡 --------------------------- */

@Composable
private fun DramaTheatreEntry(onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = Space.xs)
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) { contentDescription = "短剧剧场" },
        shape = RoundedCornerShape(Radius.none),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.md, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionIconBlock(icon = Icons.Filled.PlayArrow, tint = SectionTint.Listen)
            Spacer(Modifier.width(Space.md))
            Text(
                text = "短剧剧场",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "进入",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun DiscoverTile(
    title: String,
    hint: String,
    icon: ImageVector,
    tint: SectionTint,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .heightIn(min = 58.dp)
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) { contentDescription = "$title，$hint" },
        shape = RoundedCornerShape(Radius.none),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.sm, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 分区色只由共享件决定：云台彩色实底 + 白图标，墨白 1px 墨线 + 靛蓝图标。
            SectionIconBlock(icon = icon, tint = tint)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/* --------------------------- 横向封面带 --------------------------- */

@Composable
private fun BookStrip(books: List<Book>, onOpen: (Book) -> Unit, ranked: Boolean = false) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Space.gutter),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        itemsIndexed(books, key = { _, b -> b.bookId }) { index, book ->
            StripBookCard(
                book = book,
                rank = if (ranked) index + 1 else null,
                onClick = { onOpen(book) },
            )
        }
    }
}

/** 90×126 纯封面卡 书名两行 + 一行作者/题材，不铺大段文字。 */
@Composable
private fun StripBookCard(book: Book, rank: Int?, onClick: () -> Unit) {
    Column(
        Modifier
            .width(90.dp)
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) { contentDescription = "打开《${book.title}》" },
    ) {
        Box {
            BookCover(
                title = book.title,
                coverUrl = book.coverUrl,
                modifier = Modifier.width(90.dp).height(126.dp),
            )
            // 榜单序号 只有名次，没有升降箭头——接口不给 rank_change。
            if (rank != null) {
                RankBadge(rank, Modifier.align(Alignment.TopStart).padding(Space.xs))
            }
        }
        Spacer(Modifier.height(Space.xs))
        Text(
            text = book.title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = book.author.takeIf { it.isNotBlank() }
                ?: book.category.takeIf { it.isNotBlank() }
                ?: "小说",
            style = MaterialTheme.typography.labelSmall,
            color = ink3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 榜单序号徽标 等宽数字，避免 1 与 11 宽度差把封面带挤歪。 */
@Composable
private fun RankBadge(rank: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(20.dp)
            .clip(RoundedCornerShape(Radius.none))
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = rank.toString(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontFeatureSettings = "tnum",
                letterSpacing = 0.sp,
            ),
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
        )
    }
}

/* --------------------------- 推荐网格 --------------------------- */

/** 卡片最小宽度 再窄书名会折成三行，读不出书名。 */
private val CardMinWidth = 104.dp

/** 卡片之间的横向间距。 */
private val CardSpacing = Space.md

/** 网格行间距。 */
private val CardRowSpacing = Space.xl

/** 封面之外的高度 书名两行 + 元信息一行 + 与封面的间隙。 */
private val CardTextHeight = 66.dp

/**
 * 按可用宽度算网格列数。
 *
 * LazyVerticalGrid 自己会按 Adaptive 决定列数，但外层是 LazyColumn，
 * 必须给出确定高度，所以这里得用同一套规则先算出来——两边算法不一致
 * 就会少算一行，最后一行直接被裁掉。
 */
internal fun recommendationColumns(
    availableWidth: Dp,
    minCardWidth: Dp = CardMinWidth,
    spacing: Dp = CardSpacing,
): Int = ((availableWidth + spacing) / (minCardWidth + spacing)).toInt().coerceAtLeast(2)

/** 单行高度 封面（按 0.70 的宽高比）+ 书名与元信息。 */
internal fun recommendationRowHeight(cardWidth: Dp): Dp = cardWidth / 0.70f + CardTextHeight

/** 网格总高度 行数 × 行高 + 行间空隙。 */
internal fun recommendationGridHeight(
    bookCount: Int,
    availableWidth: Dp,
    rowSpacing: Dp = CardRowSpacing,
): Dp {
    if (bookCount <= 0) return 0.dp
    val columns = recommendationColumns(availableWidth)
    val cardWidth = (availableWidth - CardSpacing * (columns - 1)) / columns
    val rows = (bookCount + columns - 1) / columns
    return recommendationRowHeight(cardWidth) * rows + rowSpacing * (rows - 1)
}

@Composable
private fun RecommendationGrid(books: List<Book>, onOpen: (Book) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = maxWidth - Space.gutter * 2
        LazyVerticalGrid(
            columns = GridCells.Fixed(recommendationColumns(available)),
            modifier = Modifier
                .fillMaxWidth()
                .height(recommendationGridHeight(books.size, available)),
            contentPadding = PaddingValues(horizontal = Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(CardSpacing),
            verticalArrangement = Arrangement.spacedBy(CardRowSpacing),
            userScrollEnabled = false,
        ) {
            gridItems(books, key = { it.bookId }) { book ->
                PosterCard(book, onClick = { onOpen(book) })
            }
        }
    }
}

/** 三列竖版海报 书名单行截断，封面按 0.70 宽高比撑满列宽。 */
@Composable
private fun PosterCard(book: Book, onClick: () -> Unit) {
    Column(
        Modifier
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) { contentDescription = "打开《${book.title}》" },
    ) {
        BookCover(
            title = book.title,
            coverUrl = book.coverUrl,
            modifier = Modifier.fillMaxWidth().aspectRatio(0.70f),
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            text = book.title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = book.author.takeIf { it.isNotBlank() }
                ?: book.category.takeIf { it.isNotBlank() }
                ?: "小说",
            style = MaterialTheme.typography.labelSmall,
            color = ink3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 「更多榜单」入口 把榜单板块收一行，展开后逐个露出完整榜单入口。
 */
@Composable
private fun MoreBoardsEntry(remaining: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) {
                contentDescription = "更多榜单"
            }
            .padding(horizontal = Space.gutter, vertical = Space.xl),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "更多榜单",
            style = sectionTitleStyle(),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(Space.sm))
        Text(
            text = "还有 $remaining 个",
            style = MaterialTheme.typography.labelSmall,
            color = ink3,
        )
        Spacer(Modifier.weight(1f))
        Icon(
            Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = ink3,
            modifier = Modifier.size(18.dp),
        )
    }
}

package com.alanmaster.xread.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alanmaster.xread.data.AppTheme
import com.alanmaster.xread.data.ThemePrefs

/* ================================================================== *
 * x-read 设计系统
 *
 * 四层，互不越界
 *  1. 令牌  [ThemeTokens] —— 两套外壳主题（云台 / 墨白）各带浅色与深色辅态，
 *          颜色、圆角、是否衬线页头都在这里，界面只读令牌不写死色值。
 *  2. 色板  由令牌派生 Material [androidx.compose.material3.ColorScheme]，
 *          老代码继续用 `MaterialTheme.colorScheme.*` 就能跟着换肤。
 *          阅读页另用 [ReaderPalette]，因为阅读底色必须由用户显式挑选护眼方案。
 *  3. 字体  界面用无衬线，阅读正文用衬线（宋体）——中文长文本在宋体下更护眼；
 *          墨白主题的页头与大号数字改用衬线。
 *  4. 尺度  [Space] 4dp 基网格、[Radius] 圆角（随主题）、[AppTypography] 字号阶梯。
 * ================================================================== */

/* ------------------------------ 间距 ------------------------------ */

/** 4dp 基网格。页面留白只允许取这里的值，不要随手写 13.dp / 18.dp。 */
object Space {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val huge = 32.dp

    /** 列表类页面的左右安全边距。 */
    val gutter = 20.dp

    /** 悬浮底栏让出的高度 贴着屏幕底部浮着，列表末尾要留出这么多才不会被它压住。 */
    val navFloat = 80.dp

    /** 卡片内边距。 */
    val card = 12.dp

    /** 区块之间的纵向间距。 */
    val section = 28.dp
}

/* ------------------------------ 圆角 ------------------------------ */

/**
 * 圆角档位，**两套主题统一取圆角**（卡片 12 / 芯片 10 / 封面 8 / 抽屉 20dp）。
 *
 *  - [none] 卡片 / 输入框 / 按钮 / 面板 —— 12dp；
 *  - [sm]   封面 —— 8dp；
 *  - [xl]   底部抽屉顶部 —— 20dp；
 *  - 芯片、徽标等小控件取 `radiusChip` 10dp。
 *
 * 旧实现墨白是直角、云台 8/6/16/6，整套界面边角生硬；现在所有边角统一走令牌，
 * 页面里不要再写死 0dp 直角。
 */
object Radius {
    /** 卡片、芯片、输入框、按钮。 */
    val none: Dp
        @Composable get() = LocalTokens.current.radiusCard

    /** 封面。 */
    val sm: Dp
        @Composable get() = LocalTokens.current.radiusCover

    /** 底部抽屉顶部。 */
    val xl: Dp
        @Composable get() = LocalTokens.current.radiusSheet
}

/* ------------------------------ 阴影 ------------------------------ */

/**
 * 分层只有两级 **贴面** 与 **浮起**。
 *
 * 旧实现里同一个 `surfaceVariant` 同时当占位底、卡片底和分割线，
 * 导致层级全糊在一起；现在用 surface 系列分层、outline 系列画边。
 */
object Elevation {
    /** 贴面 卡片。 */
    val flat = 0.dp

    /** 浮起 浮层、抽屉、弹出菜单。 */
    val raised = 6.dp
}

/* ------------------------------ 字体 ------------------------------ */

/** 界面字体 无衬线，用于所有非正文文本。 */
val Sans = FontFamily.SansSerif

/**
 * 阅读字体 衬线。Android 上 `FontFamily.Serif` 映射到 Noto Serif，
 * 中文回退到思源宋体，横向笔画更细、白底/米黄底上的正视疲劳低于黑体。
 */
val Serif = FontFamily.Serif

private val LineTrim = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

private fun style(
    family: FontFamily,
    size: Int,
    line: Int,
    weight: FontWeight = FontWeight.Normal,
    tracking: Double = 0.0,
) = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp,
    lineHeightStyle = LineTrim,
)

/* ------------------------------ 令牌 ------------------------------ */

/**
 * 一套主题在一个明暗下的全部令牌。
 *
 * 颜色一律用 `Color(0xAARRGGBB)`；文字色只允许 [ink] / [ink2] / [ink3] 三级，
 * 三级都必须在底色上过 WCAG AA（4.5:1），由 `DesignTokensTest` 钉住。
 */
@Immutable
data class ThemeTokens(
    /** 页面底。 */
    val bg: Color,
    /** 卡片面。 */
    val surface: Color,
    /** 卡片内的次级面（内嵌块、选中底）。 */
    val raised: Color,
    /** 骨架占位 / 封面无图兜底。 */
    val placeholder: Color,
    /** 发丝分隔线与描边。 */
    val rule: Color,
    /** 一级文字。 */
    val ink: Color,
    /** 二级文字。 */
    val ink2: Color,
    /** 三级文字（序号、单位、元信息）。 */
    val ink3: Color,
    /** 强调色：只用于选中态与进度。 */
    val accent: Color,
    val onAccent: Color,
    /** 强调浅底（选中芯片、徽标）。 */
    val accentBg: Color,
    /** 主操作按钮底：两套主题都用中性墨色，不用强调色。 */
    val button: Color,
    val onButton: Color,
    /** 评分等数值色：中性，不与强调色抢。 */
    val score: Color,
    /** 分区色：书架 / 发现 / 搜索 / 阅读 / 听书，只用于图标块与分区标签。 */
    val sectionShelf: Color,
    val sectionDiscover: Color,
    val sectionSearch: Color,
    val sectionRead: Color,
    val sectionListen: Color,
    val radiusCard: Dp,
    val radiusCover: Dp,
    val radiusSheet: Dp,
    val radiusChip: Dp,
    /** 页头与大号数字是否用衬线。 */
    val serifDisplay: Boolean,
)

/** B「云台」浅色：浅灰底白卡 + 概览数字条 + 分区彩色图标块。 */
private val ConsoleLight = ThemeTokens(
    bg = Color(0xFFF5F6F8),
    surface = Color(0xFFFFFFFF),
    raised = Color(0xFFF0F2F5),
    placeholder = Color(0xFFEEF0F3),
    rule = Color(0xFFE3E6EB),
    ink = Color(0xFF111827),
    ink2 = Color(0xFF4B5563),
    // 设计稿原值 #6B7280 在 #F5F6F8 上只有 4.47:1；#667085 过了 bg/surface 但在 raised
    // (#F0F2F5) 只有 4.44、placeholder (#EEF0F3) 只有 4.36，最终取 #5F6B7E：
    // bg 4.99 / surface 5.40 / raised 4.81 / placeholder 4.73，全部过 AA。
    ink3 = Color(0xFF5F6B7E),
    // 设计稿原值 #3B82F6 白字压上只有 3.68:1，正文级强调改用 #2563EB（5.17）；
    // 图标块仍用分区色 #3B82F6（图形不参与文字对比度）
    accent = Color(0xFF2563EB),
    onAccent = Color(0xFFFFFFFF),
    accentBg = Color(0xFFEFF6FF),
    button = Color(0xFF111827),
    onButton = Color(0xFFFFFFFF),
    score = Color(0xFF4B5563),
    sectionShelf = Color(0xFF3B82F6),
    sectionDiscover = Color(0xFF8B5CF6),
    sectionSearch = Color(0xFF06B6D4),
    sectionRead = Color(0xFFF59E0B),
    sectionListen = Color(0xFF10B981),
    radiusCard = 12.dp,
    radiusCover = 8.dp,
    radiusSheet = 20.dp,
    radiusChip = 10.dp,
    serifDisplay = false,
)

/** B「云台」深色辅态。 */
private val ConsoleDark = ThemeTokens(
    bg = Color(0xFF0F1216),
    surface = Color(0xFF171B21),
    raised = Color(0xFF1D2229),
    placeholder = Color(0xFF232932),
    rule = Color(0xFF252B34),
    ink = Color(0xFFE5E7EB),
    ink2 = Color(0xFFA7B0BD),
    ink3 = Color(0xFF8E98A6),
    accent = Color(0xFF60A5FA),
    onAccent = Color(0xFF0B1220),
    accentBg = Color(0xFF1B2537),
    button = Color(0xFFE5E7EB),
    onButton = Color(0xFF0F1216),
    score = Color(0xFFA7B0BD),
    sectionShelf = Color(0xFF60A5FA),
    sectionDiscover = Color(0xFFA78BFA),
    sectionSearch = Color(0xFF22D3EE),
    sectionRead = Color(0xFFFBBF24),
    sectionListen = Color(0xFF34D399),
    radiusCard = 12.dp,
    radiusCover = 8.dp,
    radiusSheet = 20.dp,
    radiusChip = 10.dp,
    serifDisplay = false,
)

/** C「墨白」浅色：纯白墨黑 + 唯一靛蓝强调 + 圆角。 */
private val InkLight = ThemeTokens(
    bg = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    raised = Color(0xFFF7F7F8),
    placeholder = Color(0xFFF4F4F5),
    rule = Color(0xFFECECEF),
    ink = Color(0xFF0B0B0C),
    ink2 = Color(0xFF52525B),
    // 设计稿原值 #71717A 在占位面 (#F4F4F5) 上只有 4.40:1，取 #6B6B73：
    // bg 5.28 / raised 4.93 / placeholder 4.81，全部过 AA，且仍明显浅于 ink2 (7.03)。
    ink3 = Color(0xFF6B6B73),
    accent = Color(0xFF3B5BDB),
    onAccent = Color(0xFFFFFFFF),
    accentBg = Color(0xFFEDF0FD),
    button = Color(0xFF0B0B0C),
    onButton = Color(0xFFFFFFFF),
    score = Color(0xFF52525B),
    // 墨白只有唯一强调色，分区图标块也用靛蓝
    sectionShelf = Color(0xFF3B5BDB),
    sectionDiscover = Color(0xFF3B5BDB),
    sectionSearch = Color(0xFF3B5BDB),
    sectionRead = Color(0xFF3B5BDB),
    sectionListen = Color(0xFF3B5BDB),
    radiusCard = 12.dp,
    radiusCover = 8.dp,
    radiusSheet = 20.dp,
    radiusChip = 10.dp,
    serifDisplay = true,
)

/** C「墨白」深色辅态。 */
private val InkDark = ThemeTokens(
    bg = Color(0xFF0B0B0C),
    surface = Color(0xFF141416),
    raised = Color(0xFF1C1C1F),
    placeholder = Color(0xFF1F1F22),
    rule = Color(0xFF242428),
    ink = Color(0xFFFAFAFA),
    ink2 = Color(0xFFD4D4D8),
    ink3 = Color(0xFFA1A1AA),
    accent = Color(0xFF7C8CF8),
    onAccent = Color(0xFF0B0B0C),
    accentBg = Color(0xFF1E2140),
    button = Color(0xFFFAFAFA),
    onButton = Color(0xFF0B0B0C),
    score = Color(0xFFD4D4D8),
    sectionShelf = Color(0xFF7C8CF8),
    sectionDiscover = Color(0xFF7C8CF8),
    sectionSearch = Color(0xFF7C8CF8),
    sectionRead = Color(0xFF7C8CF8),
    sectionListen = Color(0xFF7C8CF8),
    radiusCard = 12.dp,
    radiusCover = 8.dp,
    radiusSheet = 20.dp,
    radiusChip = 10.dp,
    serifDisplay = true,
)

/** 当前主题令牌。界面读它拿圆角、分区色、三级文字色。 */
val LocalTokens = staticCompositionLocalOf { ConsoleLight }

/** 当前主题（云台 / 墨白），给需要按主题分支的组件用。 */
val LocalAppTheme = staticCompositionLocalOf { AppTheme.CONSOLE }

/** 当前是否深色。 */
val LocalDark = staticCompositionLocalOf { false }

/** 取某个主题在某个明暗下的令牌；测试用它钉对比度与圆角档位。 */
internal fun tokensOf(theme: AppTheme, dark: Boolean): ThemeTokens = when (theme) {
    AppTheme.CONSOLE -> if (dark) ConsoleDark else ConsoleLight
    AppTheme.INK -> if (dark) InkDark else InkLight
}

/**
 * 墨白主题的「墨线」描边色。
 *
 * 浅色用墨黑（#0B0B0C）；深色底上纯墨（#FAFAFA）会变成刺眼的白框，
 * 所以深色退到 ink3（#A1A1AA），保留描边的骨架感但不抢内容。
 */
val ThemeTokens.inkStroke: Color
    @Composable get() = if (LocalDark.current) ink3 else ink

/* ------------------------------ 色板 ------------------------------ */

/**
 * 由令牌派生 Material 色板。
 *
 * 映射原则：
 *  - `primary` = 强调色（选中态、进度），**不是**按钮色；按钮走 [ThemeTokens.button]；
 *  - `secondary` / `tertiary` 一律中性（次级文字 / 数值色），两套主题都不给语义色；
 *  - 层级靠 surface 系列 + outline 系列分层，占位底单独走 `surfaceContainerHigh`。
 */
private fun colorSchemeOf(t: ThemeTokens, dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = t.accent,
        onPrimary = t.onAccent,
        primaryContainer = t.accentBg,
        onPrimaryContainer = t.accent,
        inversePrimary = t.accent,
        secondary = t.ink2,
        onSecondary = t.bg,
        secondaryContainer = t.raised,
        onSecondaryContainer = t.ink,
        tertiary = t.score,
        onTertiary = t.bg,
        tertiaryContainer = t.raised,
        onTertiaryContainer = t.ink,
        background = t.bg,
        onBackground = t.ink,
        surface = t.surface,
        onSurface = t.ink,
        surfaceVariant = t.raised,
        onSurfaceVariant = t.ink2,
        surfaceContainerLowest = t.surface,
        surfaceContainerLow = t.bg,
        surfaceContainer = t.raised,
        surfaceContainerHigh = t.placeholder,
        surfaceContainerHighest = t.rule,
        surfaceTint = t.accent,
        inverseSurface = t.ink,
        inverseOnSurface = t.bg,
        outline = t.rule,
        outlineVariant = t.rule,
        scrim = Color(0xFF000000),
        error = Color(0xFFF2B8B5),
        onError = Color(0xFF601410),
        errorContainer = Color(0xFF8C1D18),
        onErrorContainer = Color(0xFFF9DEDC),
    )
} else {
    lightColorScheme(
        primary = t.accent,
        onPrimary = t.onAccent,
        primaryContainer = t.accentBg,
        onPrimaryContainer = t.accent,
        inversePrimary = t.accent,
        secondary = t.ink2,
        onSecondary = t.surface,
        secondaryContainer = t.raised,
        onSecondaryContainer = t.ink,
        tertiary = t.score,
        onTertiary = t.surface,
        tertiaryContainer = t.raised,
        onTertiaryContainer = t.ink,
        background = t.bg,
        onBackground = t.ink,
        surface = t.surface,
        onSurface = t.ink,
        surfaceVariant = t.raised,
        onSurfaceVariant = t.ink2,
        surfaceContainerLowest = t.surface,
        surfaceContainerLow = t.bg,
        surfaceContainer = t.raised,
        surfaceContainerHigh = t.placeholder,
        surfaceContainerHighest = t.rule,
        surfaceTint = t.accent,
        inverseSurface = t.ink,
        inverseOnSurface = t.bg,
        outline = t.rule,
        outlineVariant = t.rule,
        scrim = Color(0xFF16150F),
        error = Color(0xFFB3261E),
        onError = Color.White,
        errorContainer = Color(0xFFF9DEDC),
        onErrorContainer = Color(0xFF410E0B),
    )
}

/* ------------------------------ 字号阶梯 ------------------------------ */

/**
 * 云台：全无衬线，页头 26、标题 20/16、正文 14/13、元信息 12/11。
 *
 * 中文字形的字面框比西文满，同样的 pt 在中文里看着更大，
 * 所以基准比 M3 默认值低一档；行高按中文行文取 1.5–1.75 倍。
 */
private val ConsoleTypography = Typography(
    displayLarge = style(Sans, 26, 32, FontWeight.Bold),
    displayMedium = style(Sans, 26, 32, FontWeight.Bold),
    displaySmall = style(Sans, 22, 28, FontWeight.Bold),
    headlineLarge = style(Sans, 20, 28, FontWeight.Bold),
    headlineMedium = style(Sans, 20, 28, FontWeight.Bold),
    headlineSmall = style(Sans, 16, 24, FontWeight.SemiBold),
    titleLarge = style(Sans, 16, 24, FontWeight.SemiBold),
    titleMedium = style(Sans, 14, 20, FontWeight.SemiBold),
    titleSmall = style(Sans, 13, 18, FontWeight.Medium),
    bodyLarge = style(Sans, 14, 22),
    bodyMedium = style(Sans, 13, 20),
    bodySmall = style(Sans, 12, 18),
    labelLarge = style(Sans, 14, 20, FontWeight.Medium),
    labelMedium = style(Sans, 12, 16, FontWeight.Medium),
    labelSmall = style(Sans, 11, 16, FontWeight.Medium),
)

/** 墨白：页头与大号数字用衬线（38/46、28/36），正文与元信息仍用无衬线。 */
private val InkTypography = Typography(
    displayLarge = style(Serif, 38, 46, FontWeight.Bold),
    displayMedium = style(Serif, 38, 46, FontWeight.Bold),
    displaySmall = style(Serif, 28, 36, FontWeight.Bold),
    headlineLarge = style(Serif, 28, 36, FontWeight.Bold),
    headlineMedium = style(Serif, 20, 28, FontWeight.SemiBold),
    headlineSmall = style(Sans, 15, 22, FontWeight.SemiBold),
    titleLarge = style(Sans, 15, 22, FontWeight.SemiBold),
    titleMedium = style(Sans, 14, 22, FontWeight.Medium),
    titleSmall = style(Sans, 13, 20, FontWeight.Medium),
    bodyLarge = style(Sans, 14, 22),
    bodyMedium = style(Sans, 14, 22),
    bodySmall = style(Sans, 12, 18),
    labelLarge = style(Sans, 13, 18, FontWeight.Medium),
    labelMedium = style(Sans, 12, 18, FontWeight.Medium),
    labelSmall = style(Sans, 11, 16, FontWeight.Medium),
)

private fun typographyOf(theme: AppTheme): Typography = when (theme) {
    AppTheme.CONSOLE -> ConsoleTypography
    AppTheme.INK -> InkTypography
}

private fun shapesOf(t: ThemeTokens) = Shapes(
    extraSmall = RoundedCornerShape(t.radiusChip),
    small = RoundedCornerShape(t.radiusChip),
    medium = RoundedCornerShape(t.radiusCard),
    large = RoundedCornerShape(t.radiusCover),
    extraLarge = RoundedCornerShape(t.radiusSheet),
)

/* ------------------------------ 便捷访问器 ------------------------------ */

/** 三级文字（序号、单位、元信息）。随主题与明暗走。 */
val ink3: Color
    @Composable get() = LocalTokens.current.ink3

/** 评分等数值色。中性，不与强调色抢。 */
val scoreColor: Color
    @Composable get() = LocalTokens.current.score

/** 发丝线 / 描边色。 */
val hairline: Color
    @Composable get() = LocalTokens.current.rule

/* ------------------------------ 主题入口 ------------------------------ */

/**
 * 应用外壳主题。
 *
 * @param prefs 主题与明暗偏好；明暗默认跟随系统。
 */
@Composable
fun XReadTheme(prefs: ThemePrefs, content: @Composable () -> Unit) {
    val dark = prefs.isDark(isSystemInDarkTheme())
    val tokens = tokensOf(prefs.theme, dark)
    androidx.compose.runtime.CompositionLocalProvider(
        LocalTokens provides tokens,
        LocalAppTheme provides prefs.theme,
        LocalDark provides dark,
    ) {
        MaterialTheme(
            colorScheme = colorSchemeOf(tokens, dark),
            typography = typographyOf(prefs.theme),
            shapes = shapesOf(tokens),
            content = content,
        )
    }
}

/**
 * 强制明暗的局部外壳（短剧等沉浸页用）。
 *
 * 主题沿用外层 [LocalAppTheme]；外层没有主题时回落默认主题。
 */
@Composable
fun XReadTheme(dark: Boolean, content: @Composable () -> Unit) {
    val theme = LocalAppTheme.current
    val tokens = tokensOf(theme, dark)
    androidx.compose.runtime.CompositionLocalProvider(
        LocalTokens provides tokens,
        LocalAppTheme provides theme,
        LocalDark provides dark,
    ) {
        MaterialTheme(
            colorScheme = colorSchemeOf(tokens, dark),
            typography = typographyOf(theme),
            shapes = shapesOf(tokens),
            content = content,
        )
    }
}

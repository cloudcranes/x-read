package com.alanmaster.xread.data

/**
 * 应用外壳主题偏好。纯数据，无 Android 依赖，便于单测与落盘。
 *
 * 外壳主题与阅读器底色是两套东西：
 *  - 外壳（书架 / 发现 / 搜索 / 详情 / 目录）由这里的 [AppTheme] 决定；
 *  - 阅读器内文底色由 [ReaderPrefs.theme] 显式挑选，不跟随外壳。
 *
 * 两套主题都是浅色主导、各自带一套深色辅态，所以明暗单独一档 [DarkMode]。
 */
enum class AppTheme(val key: String, val label: String, val hint: String) {
    /** B「云台」：浅灰底白卡 + 顶部概览数字条 + 分区彩色图标块。 */
    CONSOLE("console", "云台", "概览数字条 · 分区彩色图标"),

    /** C「墨白」：纯白墨黑 + 唯一靛蓝强调 + 衬线大标题与数字骨架。 */
    INK("ink", "墨白", "衬线页头 · 数字骨架 · 直角");

    companion object {
        val DEFAULT = CONSOLE

        /** 落盘值不可信（老版本、导入的备份、手改），一律回落到默认主题。 */
        fun from(raw: String?): AppTheme = values().firstOrNull { it.key == raw } ?: DEFAULT
    }
}

/** 明暗档位。默认跟随系统，保留用户显式锁定的能力。 */
enum class DarkMode(val key: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        val DEFAULT = SYSTEM

        fun from(raw: String?): DarkMode = values().firstOrNull { it.key == raw } ?: DEFAULT
    }
}

/** 外壳主题偏好。 */
data class ThemePrefs(
    val theme: AppTheme = AppTheme.DEFAULT,
    val darkMode: DarkMode = DarkMode.DEFAULT,
) {
    /** 残缺数据一律归一，避免脏值把界面压成不可读的组合。 */
    fun normalized(): ThemePrefs = copy(
        theme = AppTheme.from(theme.key),
        darkMode = DarkMode.from(darkMode.key),
    )

    /** 给定系统是否深色，算出最终明暗。 */
    fun isDark(systemDark: Boolean): Boolean = when (darkMode) {
        DarkMode.SYSTEM -> systemDark
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }

    companion object {
        /** 从两个落盘字符串还原；任一缺失都回落默认。 */
        fun from(rawTheme: String?, rawDarkMode: String?): ThemePrefs = ThemePrefs(
            theme = AppTheme.from(rawTheme),
            darkMode = DarkMode.from(rawDarkMode),
        )
    }
}

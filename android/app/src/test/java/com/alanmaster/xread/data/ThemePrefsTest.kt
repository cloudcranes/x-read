package com.alanmaster.xread.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 外壳主题偏好守卫。
 *
 * 落盘值不可信（老版本、导入的备份、手改），非法值必须回落默认，
 * 绝不能让界面落到「浅色主题 + 深色文字」这种不可读组合。
 */
class ThemePrefsTest {

    @Test fun unknownRawFallsBackToDefault() {
        assertEquals(AppTheme.CONSOLE, AppTheme.from(null))
        assertEquals(AppTheme.CONSOLE, AppTheme.from(""))
        assertEquals(AppTheme.CONSOLE, AppTheme.from("night"))
        assertEquals(AppTheme.INK, AppTheme.from("ink"))

        assertEquals(DarkMode.SYSTEM, DarkMode.from(null))
        assertEquals(DarkMode.SYSTEM, DarkMode.from("auto"))
        assertEquals(DarkMode.DARK, DarkMode.from("dark"))
    }

    @Test fun fromPairFallsBackPerField() {
        val both = ThemePrefs.from("ink", "dark")
        assertEquals(AppTheme.INK, both.theme)
        assertEquals(DarkMode.DARK, both.darkMode)

        val partial = ThemePrefs.from("ink", "???")
        assertEquals(AppTheme.INK, partial.theme)
        assertEquals(DarkMode.SYSTEM, partial.darkMode)

        val none = ThemePrefs.from(null, null)
        assertEquals(AppTheme.DEFAULT, none.theme)
        assertEquals(DarkMode.DEFAULT, none.darkMode)
    }

    @Test fun isDarkHonoursExplicitLock() {
        assertTrue("跟随系统 + 系统深色", ThemePrefs(darkMode = DarkMode.SYSTEM).isDark(true))
        assertFalse("跟随系统 + 系统浅色", ThemePrefs(darkMode = DarkMode.SYSTEM).isDark(false))
        assertFalse("锁浅色时系统深色也不变", ThemePrefs(darkMode = DarkMode.LIGHT).isDark(true))
        assertTrue("锁深色时系统浅色也不变", ThemePrefs(darkMode = DarkMode.DARK).isDark(false))
    }

    @Test fun normalizedKeepsValidValues() {
        val prefs = ThemePrefs(AppTheme.INK, DarkMode.LIGHT)
        assertEquals(prefs, prefs.normalized())
    }

    @Test fun keysAreStable() {
        // 落盘键改了会丢用户选择，改之前先让测试红。
        assertEquals("console", AppTheme.CONSOLE.key)
        assertEquals("ink", AppTheme.INK.key)
        assertEquals("system", DarkMode.SYSTEM.key)
        assertEquals("light", DarkMode.LIGHT.key)
        assertEquals("dark", DarkMode.DARK.key)
    }
}

package com.alanmaster.xread.ui

import androidx.compose.ui.graphics.Color
import com.alanmaster.xread.data.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设计令牌守卫（两套主题 × 明暗 = 四套令牌）。
 *
 * 这里钉三件事，防止有人随手改色把可读性改坏：
 *  1. 圆角档位：云台 8/6/16/6，墨白 0/4/16/0；
 *  2. 间距网格：4dp 基网格（xxs=2dp 是唯一半格例外）；
 *  3. 对比度：三级文字 / 强调色上的反白字 / 按钮反白字 / 强调浅底上的文字，全部 ≥ 4.5。
 *
 * 注意 [Radius] 的三档是 `@Composable get()`，单测里没有组合上下文，
 * 所以圆角断言直接读 [tokensOf] 的令牌字段。
 */
class DesignTokensTest {

    private val all = listOf(
        "云台·浅" to tokensOf(AppTheme.CONSOLE, false),
        "云台·深" to tokensOf(AppTheme.CONSOLE, true),
        "墨白·浅" to tokensOf(AppTheme.INK, false),
        "墨白·深" to tokensOf(AppTheme.INK, true),
    )

    @Test fun radiusStepsPerTheme() {
        val console = tokensOf(AppTheme.CONSOLE, false)
        assertEquals("云台卡片圆角 8dp", 8f, console.radiusCard.value)
        assertEquals("云台封面圆角 6dp", 6f, console.radiusCover.value)
        assertEquals("云台抽屉圆角 16dp", 16f, console.radiusSheet.value)
        assertEquals("云台芯片圆角 6dp", 6f, console.radiusChip.value)

        val ink = tokensOf(AppTheme.INK, false)
        assertEquals("墨白卡片必须直角", 0f, ink.radiusCard.value)
        assertEquals("墨白封面圆角 4dp", 4f, ink.radiusCover.value)
        assertEquals("墨白抽屉圆角 16dp", 16f, ink.radiusSheet.value)
        assertEquals("墨白芯片必须直角", 0f, ink.radiusChip.value)
    }

    @Test fun radiusIsSameInLightAndDark() {
        listOf(AppTheme.CONSOLE, AppTheme.INK).forEach { theme ->
            val light = tokensOf(theme, false)
            val dark = tokensOf(theme, true)
            assertEquals("${theme.label} 明暗圆角必须一致", light.radiusCard.value, dark.radiusCard.value)
            assertEquals("${theme.label} 明暗封面圆角必须一致", light.radiusCover.value, dark.radiusCover.value)
            assertEquals("${theme.label} 明暗抽屉圆角必须一致", light.radiusSheet.value, dark.radiusSheet.value)
        }
    }

    @Test fun gutterIsTwentyDp() {
        assertEquals("页面边距定为 20dp", 20f, Space.gutter.value)
    }

    @Test fun spacingIsOnFourDpGrid() {
        // xxs=2dp 是唯一的半格例外：只用于图标内部的像素级偏移，不参与版面节奏。
        listOf(
            Space.xs, Space.sm, Space.md, Space.lg,
            Space.xl, Space.xxl, Space.huge, Space.gutter, Space.card, Space.section,
        ).forEach { step ->
            assertTrue("间距 ${step.value}dp 不在 4dp 网格上", step.value % 4f == 0f)
        }
    }

    /** 三级文字在页面底、卡片面、抬升面与占位面上都要过 AA，否则「数字成列扫读」就不成立。 */
    @Test fun inkLevelsPassAa() {
        all.forEach { (name, t) ->
            listOf(
                "ink" to t.ink,
                "ink2" to t.ink2,
                "ink3" to t.ink3,
            ).forEach { (level, color) ->
                listOf(
                    "bg" to t.bg,
                    "surface" to t.surface,
                    "raised" to t.raised,
                    "placeholder" to t.placeholder,
                ).forEach { (bgName, bg) ->
                    val ratio = contrast(color, bg)
                    assertTrue("$name $level 在 $bgName 上只有 $ratio，低于 4.5", ratio >= 4.5)
                }
            }
        }
    }

    /** 反白字压在强调色 / 按钮底上必须过 AA。 */
    @Test fun onColorsPassAa() {
        all.forEach { (name, t) ->
            val onAccent = contrast(t.onAccent, t.accent)
            assertTrue("$name onAccent/accent 只有 $onAccent，低于 4.5", onAccent >= 4.5)
            val onButton = contrast(t.onButton, t.button)
            assertTrue("$name onButton/button 只有 $onButton，低于 4.5", onButton >= 4.5)
        }
    }

    /** 强调浅底上的文字用强调色本身，也要过 AA。 */
    @Test fun accentOnAccentBgPassesAa() {
        all.forEach { (name, t) ->
            val ratio = contrast(t.accent, t.accentBg)
            assertTrue("$name accent/accentBg 只有 $ratio，低于 4.5", ratio >= 4.5)
        }
    }

    /** 墨白只有唯一强调色：五个分区色必须全等于强调色。 */
    @Test fun inkThemeHasSingleAccent() {
        val ink = tokensOf(AppTheme.INK, false)
        listOf(ink.sectionShelf, ink.sectionDiscover, ink.sectionSearch, ink.sectionRead, ink.sectionListen)
            .forEach { assertEquals("墨白分区色必须等于强调色", ink.accent, it) }
        assertTrue("墨白页头用衬线", ink.serifDisplay)
        assertTrue("云台页头不用衬线", !tokensOf(AppTheme.CONSOLE, false).serifDisplay)
    }

    /** WCAG 对比度。颜色分量取自 Compose 的 [Color]，与真机渲染同源。 */
    private fun contrast(fg: Color, bg: Color): Double {
        fun luminance(c: Color): Double {
            fun channel(v: Float): Double {
                val d = v.toDouble()
                return if (d <= 0.03928) d / 12.92 else Math.pow((d + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
        }
        val a = luminance(fg)
        val b = luminance(bg)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }
}

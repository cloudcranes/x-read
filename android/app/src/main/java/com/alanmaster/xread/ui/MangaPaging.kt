package com.alanmaster.xread.ui

/**
 * 漫画翻页模式的页码换算 纯整数、无副作用，便于单测钉住。
 *
 * 翻页模式用自己的 pagerState，不再经过正文列表的 locate/indexOf，
 * 恢复页码、翻页越界与页脚百分比都要单独有一套口径。
 */
internal object MangaPaging {

    /** 恢复页码：把保存的页下标夹进 [0, pageCount - 1]；没有图片时回到第 0 页。 */
    fun restorePage(saved: Int, pageCount: Int): Int =
        if (pageCount <= 0) 0 else saved.coerceIn(0, pageCount - 1)

    /** 翻页目标；越界返回 null，由调用方去换章。 */
    fun stepPage(current: Int, delta: Int, pageCount: Int): Int? {
        if (pageCount <= 0) return null
        val target = current + delta
        return if (target in 0 until pageCount) target else null
    }

    /** 页脚百分比口径，与条漫模式（p / size）一致。 */
    fun pageProgress(page: Int, pageCount: Int): Float =
        if (pageCount <= 1) 0f else (page.coerceIn(0, pageCount - 1).toFloat() / pageCount).coerceIn(0f, 1f)
}

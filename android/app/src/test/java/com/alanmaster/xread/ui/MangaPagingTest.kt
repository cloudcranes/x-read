package com.alanmaster.xread.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 漫画翻页模式的页码换算守卫。 */
class MangaPagingTest {

    @Test fun restorePageClampsIntoTrackRange() {
        assertEquals(0, MangaPaging.restorePage(-1, 10))
        assertEquals(9, MangaPaging.restorePage(99, 10))
        assertEquals(4, MangaPaging.restorePage(4, 10))
        assertEquals(0, MangaPaging.restorePage(3, 0))
    }

    @Test fun stepPageReturnsNullAtBothEnds() {
        assertNull(MangaPaging.stepPage(0, -1, 10))
        assertNull(MangaPaging.stepPage(9, 1, 10))
        assertEquals(1, MangaPaging.stepPage(0, 1, 10))
        assertEquals(8, MangaPaging.stepPage(9, -1, 10))
        assertNull(MangaPaging.stepPage(0, 1, 0))
    }

    @Test fun pageProgressMatchesVerticalModeFormula() {
        assertEquals(0f, MangaPaging.pageProgress(0, 10), 0.0001f)
        assertEquals(0.5f, MangaPaging.pageProgress(5, 10), 0.0001f)
        assertEquals(0f, MangaPaging.pageProgress(0, 1), 0.0001f)
        assertEquals(0f, MangaPaging.pageProgress(0, 0), 0.0001f)
    }
}

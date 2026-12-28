package com.wide.takeover.recents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentsMotionTest {
    @Test
    fun twoByThreeGridFitsSixCardsInThreeRowsLeftToRight() {
        val density = 2.625f
        val screenW = 1080f
        val gridViewportPx = 1880f // ~716dp of grid viewport after compact chrome
        val cellH = RecentsGridSpec.cellHeightPx(gridViewportPx, density)
        val cellW = RecentsGridSpec.cellWidthPx(screenW, density)
        val chromePx = (2f * RecentsGridSpec.VERTICAL_PADDING_DP + 2f * RecentsGridSpec.VERTICAL_GAP_DP) * density
        assertEquals(gridViewportPx, 3f * cellH + chromePx, 0.5f)
        assertTrue(cellH > cellW * 0.9f) // usable card body, not squashed

        val first = RecentsGridSpec.fallbackPreviewBounds(0, 0f, 0f, screenW, 2400f, density)
        val second = RecentsGridSpec.fallbackPreviewBounds(1, 0f, 0f, screenW, 2400f, density)
        val third = RecentsGridSpec.fallbackPreviewBounds(2, 0f, 0f, screenW, 2400f, density)
        assertTrue(second.left > first.right) // column 1 sits right of column 0
        assertEquals(first.top, second.top, 0.01f)
        assertTrue(third.top > first.bottom) // row 2 sits below row 1
        assertEquals(first.left, third.left, 0.01f)
    }

    @Test
    fun homeActivityClassFilterKeepsSettingsNormalTasksButDropsFallbackHome() {
        val raw = listOf(
            RawRecentTask(1, "com.android.settings", "com.android.settings.Settings", "Settings", 100L),
            RawRecentTask(2, "com.android.settings", "com.android.settings.FallbackHome", "Setup", 90L),
        )
        val result = RecentTaskFilter.filterTasks(
            rawTasks = raw,
            homePackages = setOf("com.android.settings"),
            homeActivityClasses = setOf("com.android.settings.FallbackHome"),
        )
        assertEquals(listOf(1), result.map { it.taskId })
    }

    @Test
    fun appToRecentsTargetCardStaysInPlaceWhileOthersStagger() {
        val midTarget = RecentsMotion.enterCardVisual(0.5f, RecentsMotion.ROUTE_APP_TO_RECENTS, 2, isTargetCard = true)
        assertEquals(1f, midTarget.alpha, 0.001f)
        assertEquals(0f, midTarget.translationYDp, 0.001f)
        assertTrue(midTarget.headerAlpha > 0.4f && midTarget.headerAlpha < 0.6f)

        val earlyOther = RecentsMotion.enterCardVisual(0.1f, RecentsMotion.ROUTE_APP_TO_RECENTS, 3, isTargetCard = false)
        assertTrue(earlyOther.alpha < 0.5f)
        val settledOther = RecentsMotion.enterCardVisual(1f, RecentsMotion.ROUTE_APP_TO_RECENTS, 3, isTargetCard = false)
        assertEquals(1f, settledOther.alpha, 0.001f)
        assertEquals(1f, settledOther.scale, 0.001f)
    }

    @Test
    fun cardToAppTargetPreviewStaysOpaqueUnderLiveShell() {
        val v = RecentsMotion.cardToAppExitVisual(0.8f, isTargetCard = true)
        assertEquals(1f, v.alpha, 0.001f)
        assertTrue(v.headerAlpha < 0.05f)
    }
}

package com.wide.takeover.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppShellMorphTest {
    private val full = AppTransitionPolicy.BoundsRect(0f, 0f, 1080f, 2400f)
    private val icon = AppTransitionPolicy.BoundsRect(880f, 240f, 1060f, 420f)
    private val screenRadius = 112f

    @Test
    fun openStartsAsExactCircleIconAndEndsAtExactFullScreen() {
        val start = AppShellMorph.computeOpen(0f, icon, full, screenRadius, hasSnapshot = true)
        assertEquals(icon.left, start.shellLeft, 0.01f)
        assertEquals(icon.top, start.shellTop, 0.01f)
        assertEquals(icon.width, start.shellWidth, 0.01f)
        assertEquals(icon.height, start.shellHeight, 0.01f)
        assertEquals(icon.width / 2f, start.shellCornerRadiusPx, 0.01f)
        assertEquals(1f, start.fgAlpha, 0.001f)
        assertEquals(1f, start.iconBgAlpha, 0.001f)
        assertEquals(0f, start.snapshotAlpha, 0.001f)
        assertEquals(0f, start.liveAlpha, 0.001f)
        assertEquals(icon.width, start.fgSidePx, 0.01f)
        assertEquals(icon.centerX, start.fgCenterX, 0.01f)
        assertEquals(icon.centerY, start.fgCenterY, 0.01f)

        val end = AppShellMorph.computeOpen(1f, icon, full, screenRadius, hasSnapshot = true)
        assertEquals(full.left, end.shellLeft, 0.01f)
        assertEquals(full.top, end.shellTop, 0.01f)
        assertEquals(full.width, end.shellWidth, 0.01f)
        assertEquals(full.height, end.shellHeight, 0.01f)
        assertEquals(screenRadius, end.shellCornerRadiusPx, 0.01f)
        assertEquals(full.left, end.innerLeft, 0.01f)
        assertEquals(full.top, end.innerTop, 0.01f)
        assertEquals(full.width, end.innerWidth, 0.01f)
        assertEquals(full.height, end.innerHeight, 0.01f)
        assertEquals(1f, end.liveAlpha, 0.001f)
        assertEquals(0f, end.fgAlpha, 0.001f)
    }

    @Test
    fun closeEndsAsExactCircleIconAtIconBounds() {
        val start = AppShellMorph.computeClose(0f, icon, full, screenRadius, hasSnapshot = true)
        assertEquals(full.width, start.shellWidth, 0.01f)
        assertEquals(full.height, start.shellHeight, 0.01f)
        assertEquals(screenRadius, start.shellCornerRadiusPx, 0.01f)
        assertEquals(1f, start.liveAlpha, 0.001f)
        assertEquals(0f, start.fgAlpha, 0.001f)

        val end = AppShellMorph.computeClose(1f, icon, full, screenRadius, hasSnapshot = true)
        assertEquals(icon.left, end.shellLeft, 0.01f)
        assertEquals(icon.top, end.shellTop, 0.01f)
        assertEquals(icon.width, end.shellWidth, 0.01f)
        assertEquals(icon.height, end.shellHeight, 0.01f)
        assertEquals(icon.width / 2f, end.shellCornerRadiusPx, 0.01f)
        assertEquals(1f, end.fgAlpha, 0.001f)
        assertEquals(1f, end.iconBgAlpha, 0.001f)
        assertEquals(0f, end.liveAlpha, 0.001f)
        assertEquals(0f, end.snapshotAlpha, 0.001f)
        assertEquals(icon.width, end.fgSidePx, 0.01f)
        assertEquals(icon.centerX, end.fgCenterX, 0.01f)
        assertEquals(icon.centerY, end.fgCenterY, 0.01f)
        assertEquals(1f, end.secondaryScale, 0.001f)
    }

    @Test
    fun outerShellMovesFasterThanInnerContentAndInnerStaysUndistorted() {
        for (i in 1..9) {
            val t = i / 10f
            val f = AppShellMorph.computeOpen(t, icon, full, screenRadius, hasSnapshot = true)
            // Shell has traveled further from its start scale ratio than inner content.
            val shellSpanFraction = (f.shellWidth - icon.width) / (full.width - icon.width)
            val innerScale = f.innerWidth / full.width
            val innerSpanFraction = (innerScale - AppShellMorph.INNER_START_SCALE) / (1f - AppShellMorph.INNER_START_SCALE)
            assertTrue("shell leads inner at t=$t ($shellSpanFraction vs $innerSpanFraction)", shellSpanFraction > innerSpanFraction)
            // Inner content keeps the exact screen aspect ratio (uniform scale only).
            assertEquals(full.width / full.height, f.innerWidth / f.innerHeight, 0.0005f)
            // Inner content starts already large (not tiny icon scale).
            assertTrue(innerScale >= AppShellMorph.INNER_START_SCALE - 0.001f)
        }
        val first = AppShellMorph.computeOpen(0f, icon, full, screenRadius, hasSnapshot = true)
        val innerAtStartScale = first.innerWidth / full.width
        assertEquals(AppShellMorph.INNER_START_SCALE, innerAtStartScale, 0.001f)
        assertTrue("inner starts much larger than icon shell", first.innerWidth > first.shellWidth * 2f)
    }

    @Test
    fun crossfadeSequenceIconThenSnapshotThenLiveAppWithoutBlankGap() {
        // Early: icon dominates before snapshot crossfade begins.
        val early = AppShellMorph.computeOpen(0.1f, icon, full, screenRadius, hasSnapshot = true)
        assertEquals(1f, early.fgAlpha, 0.001f)
        assertEquals(0f, early.snapshotAlpha, 0.001f)
        assertEquals(0f, early.liveAlpha, 0.001f)

        // Middle: snapshot fully in, live app not yet crossfading in.
        val mid = AppShellMorph.computeOpen(0.48f, icon, full, screenRadius, hasSnapshot = true)
        assertEquals(1f, mid.snapshotAlpha, 0.001f)
        assertEquals(0f, mid.liveAlpha, 0.001f)
        assertEquals(0f, mid.fgAlpha, 0.001f)
        assertEquals(1f, mid.iconBgAlpha, 0.001f)

        // Late: live app is taking over.
        val late = AppShellMorph.computeOpen(0.8f, icon, full, screenRadius, hasSnapshot = true)
        assertTrue(late.liveAlpha > 0.5f)

        // Demo close: live stays opaque until 0.54, then fades into icon bg and logo (no snapshot layer).
        val closeEarly = AppShellMorph.computeClose(0.35f, icon, full, screenRadius, hasSnapshot = true)
        assertEquals(1f, closeEarly.liveAlpha, 0.001f)
        assertEquals(0f, closeEarly.snapshotAlpha, 0.001f)
        assertEquals(0f, closeEarly.fgAlpha, 0.001f)

        val closeFade = AppShellMorph.computeClose(0.65f, icon, full, screenRadius, hasSnapshot = true)
        assertTrue(closeFade.liveAlpha < 0.7f)
        assertEquals(0f, closeFade.fgAlpha, 0.001f)

        val closeLate = AppShellMorph.computeClose(0.99f, icon, full, screenRadius, hasSnapshot = true)
        assertTrue(closeLate.fgAlpha > 0.95f)
        assertEquals(0f, closeLate.liveAlpha, 0.001f)
        assertEquals(1f, closeLate.iconBgAlpha, 0.001f)
    }

    @Test
    fun closeOuterShellMatchesOpenReverseWhileInnerSlowZoomCoversShell() {
        for (i in 0..20) {
            val t = i / 20f
            val openFrame = AppShellMorph.computeOpen(t, icon, full, screenRadius, hasSnapshot = true)
            val closeFrame = AppShellMorph.computeClose(1f - t, icon, full, screenRadius, hasSnapshot = true)
            assertEquals(openFrame.shellLeft, closeFrame.shellLeft, 0.01f)
            assertEquals(openFrame.shellTop, closeFrame.shellTop, 0.01f)
            assertEquals(openFrame.shellWidth, closeFrame.shellWidth, 0.01f)
            assertEquals(openFrame.shellHeight, closeFrame.shellHeight, 0.01f)
            assertEquals(openFrame.shellCornerRadiusPx, closeFrame.shellCornerRadiusPx, 0.01f)
            // Inner zoom is slower: at the same outer shell size it is at least as large and centered on the shell.
            assertTrue(closeFrame.innerWidth >= openFrame.innerWidth - 0.01f)
            assertTrue(closeFrame.innerWidth >= closeFrame.shellWidth - 0.01f)
            assertTrue(closeFrame.innerHeight >= closeFrame.shellHeight - 0.01f)
            assertEquals(closeFrame.shellLeft + closeFrame.shellWidth / 2f, closeFrame.fgCenterX, 0.01f)
        }
        val mid = AppShellMorph.computeClose(0.5f, icon, full, screenRadius, hasSnapshot = false, closeInnerEndScale = 0.85f)
        assertTrue(mid.innerWidth < full.width * 0.95f)
        assertTrue(mid.innerWidth > full.width * 0.88f)
    }

    @Test
    fun placeholderIconCloseDissolvesAtEndInsteadOfPoppingOut() {
        val keepReal = AppShellMorph.computeClose(1f, icon, full, screenRadius, hasSnapshot = false, dissolveAtEnd = false)
        assertEquals(1f, keepReal.fgAlpha, 0.001f)
        assertEquals(1f, keepReal.iconBgAlpha, 0.001f)

        val placeholder = AppShellMorph.computeClose(1f, icon, full, screenRadius, hasSnapshot = false, dissolveAtEnd = true)
        assertEquals(0f, placeholder.fgAlpha, 0.001f)
        assertEquals(0f, placeholder.iconBgAlpha, 0.001f)
        assertEquals(0f, placeholder.liveAlpha, 0.001f)
    }

    @Test
    fun fallbackIconAnchorIsVisibleOnScreenSquare() {
        val anchor = AppShellMorph.fallbackIconAnchor(full)
        assertEquals(anchor.width, anchor.height, 0.01f)
        assertTrue(anchor.left >= 0f && anchor.right <= full.width)
        assertTrue(anchor.top >= 0f && anchor.bottom < full.bottom)
    }
}

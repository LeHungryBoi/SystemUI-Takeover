package com.wide.takeover.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InkGestureLogicTest {
    private val cfg = InkGestureLogic.Config(
        screenWidthPx = 1080f,
        screenHeightPx = 2400f,
        bottomTriggerPercent = 20f, // maxBottomDrag = 480px
        sideThresholdPercent = 80f, // sideThreshold = 864px
        touchSlopPx = 28f,
    )

    @Test
    fun classifyDownSelectsBottomBarAndSideStrips() {
        assertEquals(InkGestureLogic.Mode.BOTTOM, InkGestureLogic.classifyDown(540f, 2375f, cfg))
        assertEquals(InkGestureLogic.Mode.SIDE, InkGestureLogic.classifyDown(20f, 1000f, cfg))
        assertEquals(InkGestureLogic.Mode.SIDE, InkGestureLogic.classifyDown(1060f, 1000f, cfg))
        assertEquals(InkGestureLogic.Mode.NONE, InkGestureLogic.classifyDown(540f, 1000f, cfg))
    }

    @Test
    fun bottomTwoStageRoutesByDragAndForegroundScene() {
        val maxDrag = cfg.maxBottomDragPx // 480
        // Short swipe (< threshold) and tap always HOME (Home action is no-op on Launcher, return on Recents).
        val shortApp = InkGestureLogic.Session(InkGestureLogic.Mode.BOTTOM, 540f, 2380f, false).apply {
            onMove(540f, 2380f - maxDrag * 0.5f, 1000L, cfg)
        }
        assertEquals(InkGestureLogic.BottomOutcome.HOME, shortApp.releaseBottom(false, cfg).outcome)
        assertEquals(InkGestureLogic.BottomOutcome.HOME, shortApp.releaseBottom(true, cfg).outcome)

        // Stage 2 in App or Launcher -> RECENTS; inside Recents -> HOME (back to Launcher).
        val longDrag = InkGestureLogic.Session(InkGestureLogic.Mode.BOTTOM, 540f, 2380f, false).apply {
            onMove(540f, 2380f - maxDrag - 10f, 1000L, cfg)
        }
        assertEquals(InkGestureLogic.BottomOutcome.RECENTS, longDrag.releaseBottom(false, cfg).outcome)
        assertEquals(InkGestureLogic.BottomOutcome.HOME, longDrag.releaseBottom(true, cfg).outcome)

        val ink = InkGestureLogic.bottomInk(longDrag, cfg, nowMs = 1500L)
        assertTrue(ink.reachedStage2)
        assertEquals(InkGestureLogic.COLOR_GREEN, ink.color)
        assertTrue(ink.chev1.alpha > 0.99f && ink.chev2.alpha > 0.99f)
        assertTrue(ink.chev1.reveal > 0.9f)
        // Tip lies above base (screen bottom) and above second chevron.
        assertTrue(ink.tipY < cfg.screenHeightPx - 100f)
        assertEquals(cfg.screenWidthPx / 2f, ink.stem.points[ink.stem.points.size - 2], 0.01f)
    }

    @Test
    fun sideThresholdBackKillAndBackgroundAndArrowDirection() {
        val left = InkGestureLogic.Session(InkGestureLogic.Mode.SIDE, 20f, 1000f, true).apply {
            onMove(20f + cfg.sideThresholdPx * 0.4f, 1005f, 1000L, cfg)
        }
        assertTrue(left.sideSwiping)
        assertEquals(InkGestureLogic.SideOutcome.BACK, left.releaseSide(cfg).outcome)
        val backInk = InkGestureLogic.sideInk(left, cfg)
        assertEquals(InkGestureLogic.COLOR_CYAN, backInk.color)
        assertFalse(backInk.reached)
        val pts = backInk.heads.first().points
        // Left inward arrow points right: tip x > both wing x values.
        assertTrue(pts[2] > pts[0] && pts[2] > pts[4])
        assertTrue(backInk.sparks.isEmpty())

        val right = InkGestureLogic.Session(InkGestureLogic.Mode.SIDE, 1060f, 1000f, false).apply {
            onMove(1060f - cfg.sideThresholdPx, 1020f, 1000L, cfg)
        }
        assertEquals(InkGestureLogic.SideOutcome.KILL, right.releaseSide(cfg).outcome)
        val killInk = InkGestureLogic.sideInk(right, cfg)
        assertTrue(killInk.killReached)
        assertEquals(InkGestureLogic.COLOR_RED, killInk.color)
        assertEquals(2, killInk.heads.size) // X cross = two lines
        assertEquals(12, killInk.sparks.size)
        // Right arrow points left (<): tip x < wing x.
        val preKill = InkGestureLogic.Session(InkGestureLogic.Mode.SIDE, 1060f, 1000f, false).apply {
            onMove(900f, 1000f, 1000L, cfg)
        }
        val rpts = InkGestureLogic.sideInk(preKill, cfg).heads.first().points
        assertTrue(rpts[2] < rpts[0] && rpts[2] < rpts[4])

        val bgCfg = cfg.copy(sideAction = InkGestureLogic.ACTION_BACKGROUND)
        val bg = InkGestureLogic.Session(InkGestureLogic.Mode.SIDE, 20f, 1000f, true).apply {
            onMove(20f + cfg.sideThresholdPx + 30f, 1000f, 1000L, bgCfg)
        }
        assertEquals(InkGestureLogic.SideOutcome.BACKGROUND, bg.releaseSide(bgCfg).outcome)
        val bgInk = InkGestureLogic.sideInk(bg, bgCfg)
        assertTrue(bgInk.backgroundReached)
        assertEquals(InkGestureLogic.COLOR_CYAN, bgInk.color)
        assertTrue(bgInk.extraChevron.alpha > 0.99f)
        assertTrue(bgInk.sparks.isEmpty())
    }

    @Test
    fun sideVerticalScrollAndTapYieldToNative() {
        val s = InkGestureLogic.Session(InkGestureLogic.Mode.SIDE, 15f, 1000f, true)
        assertFalse(s.onMove(22f, 1120f, 1000L, cfg)) // mostly vertical -> proxy native
        assertTrue(s.forwardingNative)

        val tap = InkGestureLogic.Session(InkGestureLogic.Mode.SIDE, 15f, 1000f, true)
        tap.onMove(20f, 1004f, 1000L, cfg)
        assertEquals(InkGestureLogic.SideOutcome.NONE, tap.releaseSide(cfg).outcome)
    }
}

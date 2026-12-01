package com.wide.takeover.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Test

class LauncherEdgeRevealControllerTest {

    @Test
    fun firstPagePullRevealsLeftEdgeAndConsumesReturnBeforePager() {
        val controller = LauncherEdgeRevealController()
        val revealed = controller.onPostScroll(
            unconsumedX = 110f,
            atFirstPage = true,
            atLastPage = false,
        )

        assertNotNull(revealed)
        assertEquals(-0.5f, revealed!!, 0.01f)
        assertEquals(-55f, controller.consumeReturnDelta(-55f), 0.01f)
        assertEquals(-0.25f, controller.fraction, 0.01f)
        assertEquals(0f, controller.consumeReturnDelta(20f), 0.01f)
    }

    @Test
    fun lastPagePullRevealsRightEdgeAndCanReturnToRest() {
        val controller = LauncherEdgeRevealController()
        assertEquals(
            0.4f,
            controller.onPostScroll(-88f, atFirstPage = false, atLastPage = true)!!,
            0.01f,
        )
        assertEquals(44f, controller.consumeReturnDelta(44f), 0.01f)
        assertEquals(0.2f, controller.fraction, 0.01f)
    }

    @Test
    fun partialReturnKeepsTheSlowSnapBackMode() {
        val controller = LauncherEdgeRevealController()
        controller.onPostScroll(110f, atFirstPage = true, atLastPage = false)
        assertEquals(-55f, controller.consumeReturnDelta(-55f), 0.01f)
        assertEquals(-0.25f, controller.fraction, 0.01f)
        assertFalse(controller.shouldSnapBackFast())
        assertFalse(controller.consumeFastSnapBackRequest())
    }

    @Test
    fun crossingThePullOriginKeepsResidualForFastOverlappingRelease() {
        val controller = LauncherEdgeRevealController()
        controller.onPostScroll(110f, atFirstPage = true, atLastPage = false)
        assertEquals(-110f, controller.consumeReturnDelta(-140f), 0.01f)
        assertEquals(-0.5f, controller.fraction, 0.01f)
        assertTrue(controller.shouldSnapBackFast())
        assertTrue(controller.consumeFastSnapBackRequest())
        assertFalse(controller.consumeFastSnapBackRequest())
    }

    @Test
    fun pullDistanceScalesToTheLauncherViewport() {
        val controller = LauncherEdgeRevealController(maxPullPx = 550f)
        assertEquals(
            -0.5f,
            controller.onPostScroll(275f, atFirstPage = true, atLastPage = false)!!,
            0.01f,
        )
    }

    @Test
    fun releaseResetClearsEdgeState() {
        val controller = LauncherEdgeRevealController()
        controller.onPostScroll(100f, atFirstPage = true, atLastPage = false)
        controller.reset()
        assertEquals(0f, controller.fraction, 0.001f)
        assertEquals(0f, controller.consumeReturnDelta(-20f), 0.001f)
    }
}

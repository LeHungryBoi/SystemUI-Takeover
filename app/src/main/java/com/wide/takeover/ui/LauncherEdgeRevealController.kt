package com.wide.takeover.ui

import kotlin.math.abs

/**
 * Launcher-side port of the wallpaper edge-overreach gesture.
 *
 * Normal horizontal movement belongs to HorizontalPager. Only unconsumed edge
 * movement pulls the wallpaper. An inward reversal first reduces that pull; when
 * it passes the original pull distance, the residual is released quickly while
 * the pager is allowed to begin its next-page motion.
 */
internal class LauncherEdgeRevealController(
    private val maxPullPx: Float = 220f,
) {
    private var pullPx = 0f
    private var activeEdge = 0
    private var fastSnapBack = false
    private var fastSnapBackPending = false

    val fraction: Float
        get() = (pullPx / maxPullPx.coerceAtLeast(1f)).coerceIn(-1f, 1f)

    fun shouldSnapBackFast(): Boolean = fastSnapBack

    fun consumeFastSnapBackRequest(): Boolean {
        val pending = fastSnapBackPending
        fastSnapBackPending = false
        return pending
    }

    fun onPostScroll(
        unconsumedX: Float,
        atFirstPage: Boolean,
        atLastPage: Boolean,
    ): Float? {
        if (activeEdge == 0) {
            activeEdge = when {
                atFirstPage && unconsumedX > 0f -> -1
                atLastPage && unconsumedX < 0f -> 1
                else -> return null
            }
            fastSnapBack = false
            fastSnapBackPending = false
        }

        val nextPull = if (activeEdge < 0) {
            (pullPx - unconsumedX).coerceIn(-maxPullPx, 0f)
        } else {
            (pullPx - unconsumedX).coerceIn(0f, maxPullPx)
        }

        pullPx = nextPull
        if (abs(pullPx) < RESET_EPSILON_PX) reset()
        return fraction
    }

    /**
     * Returns the delta consumed from an inward swipe. If the finger crosses the
     * pull origin, the remaining delta is returned to HorizontalPager while the
     * current wallpaper pull is retained for a fast overlapping release.
     */
    fun consumeReturnDelta(deltaX: Float): Float {
        if (activeEdge < 0 && pullPx < 0f && deltaX < 0f) {
            val availableToReturn = -pullPx
            val requestedReturn = -deltaX
            if (requestedReturn > availableToReturn + RESET_EPSILON_PX) {
                activeEdge = 0
                fastSnapBack = true
                fastSnapBackPending = true
                return -availableToReturn
            }
            val consumed = -minOf(availableToReturn, requestedReturn)
            pullPx -= consumed
            if (pullPx >= -RESET_EPSILON_PX) reset()
            return consumed
        }

        if (activeEdge > 0 && pullPx > 0f && deltaX > 0f) {
            val availableToReturn = pullPx
            val requestedReturn = deltaX
            if (requestedReturn > availableToReturn + RESET_EPSILON_PX) {
                activeEdge = 0
                fastSnapBack = true
                fastSnapBackPending = true
                return availableToReturn
            }
            val consumed = minOf(availableToReturn, requestedReturn)
            pullPx -= consumed
            outwardVelocityNorm *= 0.45f
            if (pullPx <= RESET_EPSILON_PX) reset()
            return consumed
        }
        return 0f
    }

    fun reset() {
        pullPx = 0f
        activeEdge = 0
        fastSnapBack = false
        fastSnapBackPending = false
    }

    companion object {
        private const val RESET_EPSILON_PX = 0.5f
    }
}

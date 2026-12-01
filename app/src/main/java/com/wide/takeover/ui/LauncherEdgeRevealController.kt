package com.wide.takeover.ui

/**
 * Minimal overscroll state for the Launcher pager.
 * Only unconsumed deltas at the first/last page reveal available image content.
 */
internal class LauncherEdgeRevealController {
    private var pullPx = 0f
    private var activeEdge = 0

    val fraction: Float get() = (pullPx / MAX_PULL_PX).coerceIn(-1f, 1f)

    fun onPostScroll(unconsumedX: Float, atFirstPage: Boolean, atLastPage: Boolean): Float? {
        if (activeEdge == 0) {
            activeEdge = when {
                atFirstPage && unconsumedX > 0f -> -1
                atLastPage && unconsumedX < 0f -> 1
                else -> return null
            }
        }
        pullPx = if (activeEdge < 0) {
            (pullPx - unconsumedX).coerceIn(-MAX_PULL_PX, 0f)
        } else {
            (pullPx - unconsumedX).coerceIn(0f, MAX_PULL_PX)
        }
        if (kotlin.math.abs(pullPx) < RESET_EPSILON_PX) reset()
        return fraction
    }

    fun consumeReturnDelta(deltaX: Float): Float {
        if (activeEdge < 0 && pullPx < 0f && deltaX < 0f) {
            val consumed = -minOf(-pullPx, -deltaX)
            pullPx -= consumed
            if (pullPx >= -RESET_EPSILON_PX) reset()
            return consumed
        }
        if (activeEdge > 0 && pullPx > 0f && deltaX > 0f) {
            val consumed = minOf(pullPx, deltaX)
            pullPx -= consumed
            if (pullPx <= RESET_EPSILON_PX) reset()
            return consumed
        }
        return 0f
    }

    fun reset() {
        pullPx = 0f
        activeEdge = 0
    }

    companion object {
        private const val MAX_PULL_PX = 220f
        private const val RESET_EPSILON_PX = 0.5f
    }
}

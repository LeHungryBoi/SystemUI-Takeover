package com.wide.takeover.ui

import kotlin.math.abs
import kotlin.math.max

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
    private var peakPullPx = 0f
    private var fastSnapBack = false
    private var fastSnapBackPending = false
    private var lastSampleNanos = 0L
    private var outwardVelocityNorm = 0f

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
        eventTimeNanos: Long = System.nanoTime(),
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

        val outwardDelta = if (activeEdge < 0) unconsumedX else -unconsumedX
        updateVelocity(outwardDelta, eventTimeNanos)
        val nextPull = if (activeEdge < 0) {
            (pullPx - unconsumedX).coerceIn(-maxPullPx, 0f)
        } else {
            (pullPx - unconsumedX).coerceIn(0f, maxPullPx)
        }

        peakPullPx = max(peakPullPx, abs(nextPull))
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
            outwardVelocityNorm *= 0.45f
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
        peakPullPx = 0f
        fastSnapBack = false
        fastSnapBackPending = false
        lastSampleNanos = 0L
        outwardVelocityNorm = 0f
    }

    private fun updateVelocity(outwardDelta: Float, eventTimeNanos: Long) {
        val previous = lastSampleNanos
        lastSampleNanos = eventTimeNanos
        if (previous == 0L || eventTimeNanos <= previous) return

        val dtSeconds = ((eventTimeNanos - previous) / 1_000_000_000f).coerceAtLeast(0.001f)
        val referencePxPerSecond = (maxPullPx / DRAG_DISTANCE_SCREEN_FRACTION) * VELOCITY_REFERENCE_SCREEN_PER_SEC
        val instantNorm = (abs(outwardDelta) / dtSeconds / referencePxPerSecond).coerceIn(0f, 1f)
        if (outwardDelta > 0f) {
            outwardVelocityNorm = max(instantNorm, outwardVelocityNorm * 0.92f)
        } else if (outwardDelta < 0f) {
            outwardVelocityNorm *= 0.45f
        }
    }

    companion object {
        private const val RESET_EPSILON_PX = 0.5f
        private const val DRAG_DISTANCE_SCREEN_FRACTION = 0.55f
        private const val VELOCITY_REFERENCE_SCREEN_PER_SEC = 2.4f
    }
}

package com.wide.takeover.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/**
 * Launcher-side port of the old wallpaper edge overreach feel.
 *
 * The pager owns normal page movement. Only its unconsumed horizontal delta is
 * converted into a resisted edge pull. Reversing first pays that pull back before
 * the pager can move inward. A partial pull eases back slowly; a deliberate
 * reversal uses the faster recovery curve.
 */
internal class LauncherEdgeRevealController(
    private val maxPullPx: Float = 220f,
) {
    private var pullPx = 0f
    private var activeEdge = 0
    private var peakPullPx = 0f
    private var reversed = false
    private var lastSampleNanos = 0L
    private var outwardVelocityNorm = 0f

    val fraction: Float
        get() = (pullPx / maxPullPx.coerceAtLeast(1f)).coerceIn(-1f, 1f)

    fun shouldSnapBackFast(): Boolean = reversed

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
        }

        val outwardDelta = if (activeEdge < 0) unconsumedX else -unconsumedX
        updateVelocity(outwardDelta, eventTimeNanos)
        val nextPull = if (activeEdge < 0) {
            (pullPx - unconsumedX).coerceIn(-maxPullPx, 0f)
        } else {
            (pullPx - unconsumedX).coerceIn(0f, maxPullPx)
        }

        if (abs(nextPull) > peakPullPx) {
            peakPullPx = abs(nextPull)
        } else if (abs(nextPull) + 1f < peakPullPx) {
            reversed = true
        }
        pullPx = nextPull
        if (abs(pullPx) < RESET_EPSILON_PX) reset()
        return fraction
    }

    /**
     * Consumes only the part of an inward swipe that returns the edge pull to zero.
     * Any remaining delta is left for HorizontalPager to consume.
     */
    fun consumeReturnDelta(deltaX: Float): Float {
        if (activeEdge < 0 && pullPx < 0f && deltaX < 0f) {
            val consumed = -minOf(-pullPx, -deltaX)
            pullPx -= consumed
            reversed = true
            outwardVelocityNorm *= 0.45f
            if (pullPx >= -RESET_EPSILON_PX) reset()
            return consumed
        }
        if (activeEdge > 0 && pullPx > 0f && deltaX > 0f) {
            val consumed = minOf(pullPx, deltaX)
            pullPx -= consumed
            reversed = true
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
        reversed = false
        lastSampleNanos = 0L
        outwardVelocityNorm = 0f
    }

    private fun updateVelocity(outwardDelta: Float, eventTimeNanos: Long) {
        val previous = lastSampleNanos
        lastSampleNanos = eventTimeNanos
        if (previous == 0L || eventTimeNanos <= previous) return

        val dtSeconds = ((eventTimeNanos - previous) / 1_000_000_000f).coerceAtLeast(0.001f)
        val instantNorm = (abs(outwardDelta) / dtSeconds / (maxPullPx / DRAG_DISTANCE_SCREEN_FRACTION * VELOCITY_REFERENCE_SCREEN_PER_SEC))
            .coerceIn(0f, 1f)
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

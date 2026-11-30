package com.lehungryboi.cum.hook

import kotlin.math.abs

internal enum class TouchAction {
    DOWN,
    MOVE,
    UP,
    CANCEL,
    OTHER,
}

/**
 * Pure gesture state machine. The input hook maps Android MotionEvents to these samples.
 */
internal class BottomSwipeRecognizer(
    private val density: Float,
    private val onSwipeUp: () -> Unit,
) {
    private var tracking = false
    private var triggered = false
    private var downX = 0f
    private var downY = 0f

    @Synchronized
    fun onEvent(
        action: TouchAction,
        x: Float,
        y: Float,
        screenHeight: Float,
        enabled: Boolean,
    ): Boolean {
        if (action == TouchAction.DOWN) {
            reset()
            if (!enabled || screenHeight <= 0f || y < screenHeight - BOTTOM_START_ZONE_DP * density) {
                return false
            }

            tracking = true
            downX = x
            downY = y
            return true
        }

        if (!tracking) return false

        if (action == TouchAction.MOVE || action == TouchAction.UP) {
            maybeTrigger(x, y)
        }

        if (action == TouchAction.UP || action == TouchAction.CANCEL) {
            tracking = false
        }

        // Once a touch starts in the configured bottom zone, consume its whole stream.
        return true
    }

    private fun maybeTrigger(x: Float, y: Float) {
        if (triggered) return

        val upwardDistance = downY - y
        val horizontalDistance = abs(x - downX)
        if (
            upwardDistance >= SWIPE_UP_THRESHOLD_DP * density &&
            upwardDistance > horizontalDistance * DIRECTION_RATIO
        ) {
            triggered = true
            onSwipeUp()
        }
    }

    private fun reset() {
        tracking = false
        triggered = false
        downX = 0f
        downY = 0f
    }

    private companion object {
        const val BOTTOM_START_ZONE_DP = 84f
        const val SWIPE_UP_THRESHOLD_DP = 72f
        const val DIRECTION_RATIO = 1.15f
    }
}

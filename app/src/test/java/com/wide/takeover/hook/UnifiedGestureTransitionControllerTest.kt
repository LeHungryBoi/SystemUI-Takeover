package com.wide.takeover.hook

import com.wide.takeover.config.AppConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class UnifiedGestureTransitionControllerTest {

    @Test
    fun resolveTargetModeMapsHomeAndCustomRecents() {
        assertEquals(
            UnifiedGestureTransitionController.MODE_LAUNCHER,
            UnifiedGestureTransitionController.resolveTargetModeForAction("home"),
        )
        assertEquals(
            UnifiedGestureTransitionController.MODE_RECENTS,
            UnifiedGestureTransitionController.resolveTargetModeForAction(AppConfig.CUSTOM_RECENTS_ACTION),
        )
    }

    @Test
    fun decideOutcomeRespectsCancelThresholdAndUpwardFling() {
        assertEquals(
            UnifiedGestureTransitionController.OUTCOME_CANCEL_TO_APP,
            UnifiedGestureTransitionController.decideOutcome(
                canceled = true,
                progress = 0.8f,
                velocityY = -900f,
                targetMode = UnifiedGestureTransitionController.MODE_RECENTS,
            ),
        )

        assertEquals(
            UnifiedGestureTransitionController.OUTCOME_CANCEL_TO_APP,
            UnifiedGestureTransitionController.decideOutcome(
                canceled = false,
                progress = 0.08f,
                velocityY = -120f,
                targetMode = UnifiedGestureTransitionController.MODE_RECENTS,
            ),
        )

        // Fast upward flick commits even with low drag distance
        assertEquals(
            UnifiedGestureTransitionController.OUTCOME_SETTLE_TO_RECENTS,
            UnifiedGestureTransitionController.decideOutcome(
                canceled = false,
                progress = 0.05f,
                velocityY = -700f,
                targetMode = UnifiedGestureTransitionController.MODE_RECENTS,
            ),
        )

        assertEquals(
            UnifiedGestureTransitionController.OUTCOME_SETTLE_TO_LAUNCHER,
            UnifiedGestureTransitionController.decideOutcome(
                canceled = false,
                progress = 0.30f,
                velocityY = 0f,
                targetMode = UnifiedGestureTransitionController.MODE_LAUNCHER,
            ),
        )
    }
}

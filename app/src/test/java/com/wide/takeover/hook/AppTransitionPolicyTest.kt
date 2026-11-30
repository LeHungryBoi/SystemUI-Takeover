package com.wide.takeover.hook

import com.wide.takeover.BuildConfig
import com.wide.takeover.config.AppConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTransitionPolicyTest {

    @Test
    fun configDefaultsAndClampingWork() {
        val empty: (String, String) -> String = { _, def -> def }
        assertTrue(AppTransitionPolicy.isEnabled(empty))
        assertEquals(AppConfig.APP_TRANSITION_ROTATION_DEFAULT, AppTransitionPolicy.resolveRotationDegrees(empty))
        assertEquals(AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS, AppTransitionPolicy.resolveDurationMs(empty))

        val disabled: (String, String) -> String = { key, def ->
            if (key == AppConfig.APP_TRANSITION_SCALE_ROTATE_ENABLED) "false" else def
        }
        assertFalse(AppTransitionPolicy.isEnabled(disabled))

        val clamped: (String, String) -> String = { key, def ->
            when (key) {
                AppConfig.APP_TRANSITION_ROTATION_DEGREES -> "999"
                AppConfig.APP_TRANSITION_DURATION_MS -> "50"
                else -> def
            }
        }
        assertEquals(720f, AppTransitionPolicy.resolveRotationDegrees(clamped))
        assertEquals(120L, AppTransitionPolicy.resolveDurationMs(clamped))
    }

    @Test
    fun shouldAttachRemoteTransitionSkipsRecentsKeyguardDisplayAndExcludedUi() {
        assertFalse(
            AppTransitionPolicy.shouldAttachRemoteTransition(
                transitionType = AppTransitionPolicy.TRANSIT_OPEN,
                hasDisplayChange = false,
                isRecentsTransition = true,
                isKeyguardTransition = false,
                hasStartTask = true,
                startTaskActivityType = AppTransitionPolicy.ACTIVITY_TYPE_STANDARD,
                startTaskPackage = "com.example.app",
                startTaskClass = "com.example.app.MainActivity",
                participants = emptyList(),
            ),
        )

        assertFalse(
            AppTransitionPolicy.shouldAttachRemoteTransition(
                transitionType = AppTransitionPolicy.TRANSIT_OPEN,
                hasDisplayChange = false,
                isRecentsTransition = false,
                isKeyguardTransition = true,
                hasStartTask = true,
                startTaskActivityType = AppTransitionPolicy.ACTIVITY_TYPE_STANDARD,
                startTaskPackage = "com.example.app",
                startTaskClass = "com.example.app.MainActivity",
                participants = emptyList(),
            ),
        )

        assertFalse(
            AppTransitionPolicy.shouldAttachRemoteTransition(
                transitionType = AppTransitionPolicy.TRANSIT_OPEN,
                hasDisplayChange = false,
                isRecentsTransition = false,
                isKeyguardTransition = false,
                hasStartTask = true,
                startTaskActivityType = AppTransitionPolicy.ACTIVITY_TYPE_STANDARD,
                startTaskPackage = BuildConfig.APPLICATION_ID,
                startTaskClass = "${BuildConfig.APPLICATION_ID}.ui.CustomRecentsActivity",
                participants = emptyList(),
            ),
        )
    }

    @Test
    fun shouldAttachRemoteTransitionDistinguishesRootCloseFromIntraAppPop() {
        // Intra-app Activity close (another running activity remains in the same task) -> ignore
        assertFalse(
            AppTransitionPolicy.shouldAttachRemoteTransition(
                transitionType = AppTransitionPolicy.TRANSIT_CLOSE,
                hasDisplayChange = false,
                isRecentsTransition = false,
                isKeyguardTransition = false,
                hasStartTask = false,
                startTaskActivityType = AppTransitionPolicy.ACTIVITY_TYPE_UNDEFINED,
                startTaskPackage = "",
                startTaskClass = "",
                participants = listOf(
                    AppTransitionPolicy.RequestParticipant(
                        isTask = false,
                        activityType = AppTransitionPolicy.ACTIVITY_TYPE_STANDARD,
                        packageName = "com.example.app",
                        className = "com.example.app.DetailActivity",
                        taskId = 42,
                        taskHasRemainingActivity = true,
                    ),
                ),
            ),
        )

        // Root Activity close (no remaining activity in the task) -> intercept
        assertTrue(
            AppTransitionPolicy.shouldAttachRemoteTransition(
                transitionType = AppTransitionPolicy.TRANSIT_CLOSE,
                hasDisplayChange = false,
                isRecentsTransition = false,
                isKeyguardTransition = false,
                hasStartTask = false,
                startTaskActivityType = AppTransitionPolicy.ACTIVITY_TYPE_UNDEFINED,
                startTaskPackage = "",
                startTaskClass = "",
                participants = listOf(
                    AppTransitionPolicy.RequestParticipant(
                        isTask = false,
                        activityType = AppTransitionPolicy.ACTIVITY_TYPE_STANDARD,
                        packageName = "com.example.app",
                        className = "com.example.app.MainActivity",
                        taskId = 42,
                        taskHasRemainingActivity = false,
                    ),
                ),
            ),
        )
    }

    @Test
    fun classifyTransitionIdentifiesOpenCloseAndSwitch() {
        val openPlan = AppTransitionPolicy.classifyTransition(
            listOf(
                change(0, AppTransitionPolicy.TRANSIT_OPEN, 10, AppTransitionPolicy.ACTIVITY_TYPE_STANDARD, "com.app.a"),
                change(1, AppTransitionPolicy.TRANSIT_TO_BACK, 1, AppTransitionPolicy.ACTIVITY_TYPE_HOME, "com.launcher"),
            ),
        )
        assertEquals(AppTransitionPolicy.TransitionKind.OPEN_APP, openPlan.kind)
        assertEquals(0, openPlan.primaryIndex)
        assertEquals(1, openPlan.secondaryIndex)

        val closePlan = AppTransitionPolicy.classifyTransition(
            listOf(
                change(0, AppTransitionPolicy.TRANSIT_TO_FRONT, 1, AppTransitionPolicy.ACTIVITY_TYPE_HOME, "com.launcher"),
                change(1, AppTransitionPolicy.TRANSIT_CLOSE, 10, AppTransitionPolicy.ACTIVITY_TYPE_STANDARD, "com.app.a"),
            ),
        )
        assertEquals(AppTransitionPolicy.TransitionKind.CLOSE_APP, closePlan.kind)
        assertEquals(1, closePlan.primaryIndex)
        assertEquals(0, closePlan.secondaryIndex)

        val switchPlan = AppTransitionPolicy.classifyTransition(
            listOf(
                change(0, AppTransitionPolicy.TRANSIT_TO_FRONT, 20, AppTransitionPolicy.ACTIVITY_TYPE_STANDARD, "com.app.b"),
                change(1, AppTransitionPolicy.TRANSIT_TO_BACK, 10, AppTransitionPolicy.ACTIVITY_TYPE_STANDARD, "com.app.a"),
            ),
        )
        assertEquals(AppTransitionPolicy.TransitionKind.SWITCH_APP, switchPlan.kind)
        assertEquals(0, switchPlan.primaryIndex)
        assertEquals(1, switchPlan.secondaryIndex)
    }

    @Test
    fun computeFrameRotatesAndScalesSymmetricallyForOpenAndClose() {
        val openStart = AppTransitionPolicy.computeFrame(AppTransitionPolicy.TransitionKind.OPEN_APP, 0f, 45f)
        val openEnd = AppTransitionPolicy.computeFrame(AppTransitionPolicy.TransitionKind.OPEN_APP, 1f, 45f)
        assertEquals(-45f, openStart.primaryRotationDeg, 0.01f)
        assertTrue(openStart.primaryScale < 0.5f)
        assertEquals(0f, openEnd.primaryRotationDeg, 0.01f)
        assertEquals(1f, openEnd.primaryScale, 0.01f)
        assertEquals(1f, openEnd.primaryAlpha, 0.01f)

        val closeStart = AppTransitionPolicy.computeFrame(AppTransitionPolicy.TransitionKind.CLOSE_APP, 0f, 90f)
        val closeEnd = AppTransitionPolicy.computeFrame(AppTransitionPolicy.TransitionKind.CLOSE_APP, 1f, 90f)
        assertEquals(0f, closeStart.primaryRotationDeg, 0.01f)
        assertEquals(1f, closeStart.primaryScale, 0.01f)
        assertEquals(90f, closeEnd.primaryRotationDeg, 0.01f)
        assertTrue(closeEnd.primaryScale < 0.5f)
        assertEquals(0f, closeEnd.primaryAlpha, 0.01f)
    }

    private fun change(
        index: Int,
        mode: Int,
        taskId: Int,
        activityType: Int,
        pkg: String,
    ) = AppTransitionPolicy.TransitionChangeSpec(
        index = index,
        mode = mode,
        taskId = taskId,
        activityType = activityType,
        packageName = pkg,
        className = "$pkg.MainActivity",
        isWallpaper = false,
        isDisplay = false,
        hasParent = false,
    )
}

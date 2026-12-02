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
    fun classicPresetRotatesAndScalesSymmetricallyForOpenAndClose() {
        val openStart = AppTransitionPolicy.computeFrame(
            AppTransitionPolicy.TransitionKind.OPEN_APP, 0f, 45f,
            fullBounds = null, anchorBounds = null, style = AppTransitionPolicy.TransitionStyle.CLASSIC,
        )
        val openEnd = AppTransitionPolicy.computeFrame(
            AppTransitionPolicy.TransitionKind.OPEN_APP, 1f, 45f,
            fullBounds = null, anchorBounds = null, style = AppTransitionPolicy.TransitionStyle.CLASSIC,
        )
        assertEquals(-45f, openStart.primaryRotationDeg, 0.01f)
        assertTrue(openStart.primaryScale < 0.5f)
        assertEquals(0f, openEnd.primaryRotationDeg, 0.01f)
        assertEquals(1f, openEnd.primaryScale, 0.01f)
        assertEquals(1f, openEnd.primaryAlpha, 0.01f)

        val closeStart = AppTransitionPolicy.computeFrame(
            AppTransitionPolicy.TransitionKind.CLOSE_APP, 0f, 90f,
            fullBounds = null, anchorBounds = null, style = AppTransitionPolicy.TransitionStyle.CLASSIC,
        )
        val closeEnd = AppTransitionPolicy.computeFrame(
            AppTransitionPolicy.TransitionKind.CLOSE_APP, 1f, 90f,
            fullBounds = null, anchorBounds = null, style = AppTransitionPolicy.TransitionStyle.CLASSIC,
        )
        assertEquals(0f, closeStart.primaryRotationDeg, 0.01f)
        assertEquals(1f, closeStart.primaryScale, 0.01f)
        assertEquals(90f, closeEnd.primaryRotationDeg, 0.01f)
        assertTrue(closeEnd.primaryScale < 0.5f)
        assertEquals(0f, closeEnd.primaryAlpha, 0.01f)
    }

    @Test
    fun computeFrameWithAnchorBoundsMorphsCenterAndScaleFromIconToFullScreen() {
        val full = AppTransitionPolicy.BoundsRect(0f, 0f, 1080f, 2400f)
        val icon = AppTransitionPolicy.BoundsRect(100f, 1800f, 316f, 2016f)

        val openStart = AppTransitionPolicy.computeFrame(
            kind = AppTransitionPolicy.TransitionKind.OPEN_APP,
            rawFraction = 0f,
            maxRotationDegrees = 45f,
            fullBounds = full,
            anchorBounds = icon,
            style = AppTransitionPolicy.TransitionStyle.CLASSIC,
        )
        assertEquals(icon.centerX, openStart.primaryCenterX, 0.01f)
        assertEquals(icon.centerY, openStart.primaryCenterY, 0.01f)
        assertEquals(0.20f, openStart.primaryScale, 0.01f)
        assertEquals(-45f, openStart.primaryRotationDeg, 0.01f)

        val openEnd = AppTransitionPolicy.computeFrame(
            kind = AppTransitionPolicy.TransitionKind.OPEN_APP,
            rawFraction = 1f,
            maxRotationDegrees = 45f,
            fullBounds = full,
            anchorBounds = icon,
            style = AppTransitionPolicy.TransitionStyle.CLASSIC,
        )
        assertEquals(full.centerX, openEnd.primaryCenterX, 0.01f)
        assertEquals(full.centerY, openEnd.primaryCenterY, 0.01f)
        assertEquals(1f, openEnd.primaryScale, 0.01f)
        assertEquals(0f, openEnd.primaryRotationDeg, 0.01f)

        val closeEnd = AppTransitionPolicy.computeFrame(
            kind = AppTransitionPolicy.TransitionKind.CLOSE_APP,
            rawFraction = 1f,
            maxRotationDegrees = 60f,
            fullBounds = full,
            anchorBounds = icon,
            style = AppTransitionPolicy.TransitionStyle.CLASSIC,
        )
        assertEquals(icon.centerX, closeEnd.primaryCenterX, 0.01f)
        assertEquals(icon.centerY, closeEnd.primaryCenterY, 0.01f)
        assertEquals(60f, closeEnd.primaryRotationDeg, 0.01f)
    }

    @Test
    fun transitionStyleDefaultsToDefaultAndMigratesSeamlessMorph() {
        val empty: (String, String) -> String = { _, def -> def }
        assertEquals(AppTransitionPolicy.TransitionStyle.DEFAULT, AppTransitionPolicy.resolveStyle(empty))

        val morph: (String, String) -> String = { key, def ->
            if (key == AppConfig.APP_TRANSITION_STYLE) AppConfig.APP_TRANSITION_STYLE_SEAMLESS_MORPH else def
        }
        assertEquals(AppTransitionPolicy.TransitionStyle.DEFAULT, AppTransitionPolicy.resolveStyle(morph))
    }

    @Test
    fun seamlessMorphKeepsWindowOpaqueAndMovesBetweenIconAndFullBounds() {
        val full = AppTransitionPolicy.BoundsRect(0f, 0f, 1080f, 2400f)
        val icon = AppTransitionPolicy.BoundsRect(100f, 1800f, 316f, 2016f)

        val openStart = AppTransitionPolicy.computeFrame(
            kind = AppTransitionPolicy.TransitionKind.OPEN_APP,
            rawFraction = 0f,
            maxRotationDegrees = 90f,
            fullBounds = full,
            anchorBounds = icon,
            style = AppTransitionPolicy.TransitionStyle.SEAMLESS_MORPH,
        )
        assertEquals(icon.centerX, openStart.primaryCenterX, 0.01f)
        assertEquals(icon.centerY, openStart.primaryCenterY, 0.01f)
        assertEquals(0.20f, openStart.primaryScaleX!!, 0.01f)
        assertEquals(0.09f, openStart.primaryScaleY!!, 0.01f)
        assertEquals(0f, openStart.primaryRotationDeg, 0.001f)
        assertEquals(1f, openStart.primaryAlpha, 0.001f)

        val closeMiddle = AppTransitionPolicy.computeFrame(
            kind = AppTransitionPolicy.TransitionKind.CLOSE_APP,
            rawFraction = 0.5f,
            maxRotationDegrees = 90f,
            fullBounds = full,
            anchorBounds = icon,
            style = AppTransitionPolicy.TransitionStyle.SEAMLESS_MORPH,
        )
        assertEquals(1f, closeMiddle.primaryAlpha, 0.001f)
        assertEquals(0f, closeMiddle.primaryRotationDeg, 0.001f)
        assertTrue(closeMiddle.primaryScaleX!! in 0.20f..1f)
        assertTrue(closeMiddle.primaryScaleY!! in 0.09f..1f)

        val closeEnd = AppTransitionPolicy.computeFrame(
            kind = AppTransitionPolicy.TransitionKind.CLOSE_APP,
            rawFraction = 1f,
            maxRotationDegrees = 90f,
            fullBounds = full,
            anchorBounds = icon,
            style = AppTransitionPolicy.TransitionStyle.SEAMLESS_MORPH,
        )
        assertEquals(icon.centerX, closeEnd.primaryCenterX, 0.01f)
        assertEquals(icon.centerY, closeEnd.primaryCenterY, 0.01f)
        assertEquals(0.20f, closeEnd.primaryScaleX!!, 0.01f)
        assertEquals(0.09f, closeEnd.primaryScaleY!!, 0.01f)
        assertEquals(1f, closeEnd.primaryAlpha, 0.001f)
    }

    @Test
    fun defaultWithoutVisibleIconUsesAnInScreenHomePortalWithoutFadingAway() {
        val full = AppTransitionPolicy.BoundsRect(0f, 0f, 1080f, 2400f)
        val portal = AppTransitionPolicy.homePortalTarget(full)
        assertTrue(portal.top < full.bottom)
        assertTrue(portal.centerY < full.bottom)

        val closeEnd = AppTransitionPolicy.computeFrame(
            kind = AppTransitionPolicy.TransitionKind.CLOSE_APP,
            rawFraction = 1f,
            maxRotationDegrees = 0f,
            fullBounds = full,
            anchorBounds = null,
            style = AppTransitionPolicy.TransitionStyle.DEFAULT,
        )
        assertEquals(portal.centerX, closeEnd.primaryCenterX, 0.01f)
        assertEquals(portal.centerY, closeEnd.primaryCenterY, 0.01f)
        assertTrue(closeEnd.primaryScaleX!! < 0.2f)
        assertTrue(closeEnd.primaryAlpha >= 0.99f)
    }

    @Test
    fun allNamedTransitionPresetsResolveAndProduceDistinctMotion() {
        val full = AppTransitionPolicy.BoundsRect(0f, 0f, 1080f, 2400f)
        val icon = AppTransitionPolicy.BoundsRect(120f, 1740f, 300f, 1920f)
        val select: (String) -> (String, String) -> String = { style ->
            { key, default -> if (key == AppConfig.APP_TRANSITION_STYLE) style else default }
        }
        assertEquals(
            AppTransitionPolicy.TransitionStyle.WINDOWS_PHONE,
            AppTransitionPolicy.resolveStyle(select(AppConfig.APP_TRANSITION_STYLE_WINDOWS_PHONE)),
        )
        assertEquals(
            AppTransitionPolicy.TransitionStyle.IPHONE,
            AppTransitionPolicy.resolveStyle(select(AppConfig.APP_TRANSITION_STYLE_IPHONE)),
        )

        val defaultFrame = AppTransitionPolicy.computeFrame(
            AppTransitionPolicy.TransitionKind.OPEN_APP, 0.45f, 45f, full, icon,
            AppTransitionPolicy.TransitionStyle.DEFAULT,
        )
        val windowsFrame = AppTransitionPolicy.computeFrame(
            AppTransitionPolicy.TransitionKind.OPEN_APP, 0.45f, 45f, full, icon,
            AppTransitionPolicy.TransitionStyle.WINDOWS_PHONE,
        )
        val iphoneFrame = AppTransitionPolicy.computeFrame(
            AppTransitionPolicy.TransitionKind.OPEN_APP, 0.45f, 45f, full, icon,
            AppTransitionPolicy.TransitionStyle.IPHONE,
        )
        assertTrue(defaultFrame.primaryRotationDeg == 0f)
        assertTrue(windowsFrame.primaryRotationDeg != 0f)
        assertTrue(iphoneFrame.primaryRotationDeg == 0f)
        assertTrue(iphoneFrame.primaryScaleX!! > defaultFrame.primaryScaleX!!)
    }

    @Test
    fun computeScrubFrameScalesTiltsAndFollowsDragDelta() {
        val full = AppTransitionPolicy.BoundsRect(0f, 0f, 1080f, 2400f)
        val resting = AppTransitionPolicy.computeScrubFrame(
            progress = 0f,
            dragDxPx = 0f,
            dragDyPx = 0f,
            fullBounds = full,
            maxRotationDegrees = 45f,
        )
        assertEquals(1f, resting.scale, 0.001f)
        assertEquals(0f, resting.rotationDeg, 0.001f)
        assertEquals(full.centerX, resting.centerX, 0.01f)
        assertEquals(full.centerY, resting.centerY, 0.01f)

        val dragged = AppTransitionPolicy.computeScrubFrame(
            progress = 1f,
            dragDxPx = 120f,
            dragDyPx = -600f,
            fullBounds = full,
            maxRotationDegrees = 45f,
        )
        assertEquals(0.44f, dragged.scale, 0.01f)
        assertTrue(dragged.rotationDeg > 0f)
        assertTrue(dragged.centerX > full.centerX)
        assertTrue(dragged.centerY < full.centerY)
        assertEquals(76f, dragged.cornerRadiusPx, 0.01f)
    }

    @Test
    fun shouldAttachRemoteTransitionAllowsTakeoverHomeAsHomeButSkipsStandardWindow() {
        assertTrue(
            AppTransitionPolicy.shouldAttachRemoteTransition(
                transitionType = AppTransitionPolicy.TRANSIT_TO_FRONT,
                hasDisplayChange = false,
                isRecentsTransition = false,
                isKeyguardTransition = false,
                hasStartTask = true,
                startTaskActivityType = AppTransitionPolicy.ACTIVITY_TYPE_HOME,
                startTaskPackage = BuildConfig.APPLICATION_ID,
                startTaskClass = "${BuildConfig.APPLICATION_ID}.ui.TakeoverHomeActivity",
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
                startTaskClass = "${BuildConfig.APPLICATION_ID}.ui.TakeoverHomeActivity",
                participants = emptyList(),
            ),
        )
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

package com.wide.takeover.hook

import com.wide.takeover.BuildConfig
import com.wide.takeover.config.AppConfig
import kotlin.math.pow

/**
 * Pure decision & transform math for Takeover's custom App Open / Close transitions.
 * Kept free of Xposed/Framework dependencies so it can be unit-tested on the JVM.
 */
internal object AppTransitionPolicy {
    const val TRANSIT_OPEN = 1
    const val TRANSIT_CLOSE = 2
    const val TRANSIT_TO_FRONT = 3
    const val TRANSIT_TO_BACK = 4

    const val ACTIVITY_TYPE_UNDEFINED = 0
    const val ACTIVITY_TYPE_STANDARD = 1
    const val ACTIVITY_TYPE_HOME = 2
    const val ACTIVITY_TYPE_RECENTS = 3

    private val EXCLUDED_PACKAGES = setOf(
        "com.android.systemui",
    )

    private val EXCLUDED_TAKEOVER_ACTIVITIES = setOf(
        "${BuildConfig.APPLICATION_ID}.ui.CustomRecentsActivity",
        "${BuildConfig.APPLICATION_ID}.ui.DummyTakeoverActivity",
    )

    enum class TransitionKind {
        OPEN_APP,
        CLOSE_APP,
        SWITCH_APP,
        IGNORE,
    }

    data class RequestParticipant(
        val isTask: Boolean,
        val activityType: Int,
        val packageName: String,
        val className: String,
        val taskId: Int,
        val taskHasRemainingActivity: Boolean,
    )

    data class TransitionChangeSpec(
        val index: Int,
        val mode: Int,
        val taskId: Int,
        val activityType: Int,
        val packageName: String,
        val className: String,
        val isWallpaper: Boolean,
        val isDisplay: Boolean,
        val hasParent: Boolean,
    )

    data class TransitionPlan(
        val kind: TransitionKind,
        val primaryIndex: Int,
        val secondaryIndex: Int?,
    )

    data class ScaleRotateFrame(
        val primaryScale: Float,
        val primaryRotationDeg: Float,
        val primaryAlpha: Float,
        val primaryCornerRadiusPx: Float,
        val secondaryScale: Float,
        val secondaryAlpha: Float,
        val primaryOnTop: Boolean,
    )

    fun isEnabled(resolveConfig: (String, String) -> String): Boolean =
        resolveConfig(AppConfig.APP_TRANSITION_SCALE_ROTATE_ENABLED, "true") != "false"

    fun resolveRotationDegrees(resolveConfig: (String, String) -> String): Float =
        resolveConfig(
            AppConfig.APP_TRANSITION_ROTATION_DEGREES,
            AppConfig.APP_TRANSITION_ROTATION_DEFAULT.toString(),
        ).toFloatOrNull()?.coerceIn(0f, 720f) ?: AppConfig.APP_TRANSITION_ROTATION_DEFAULT

    fun resolveDurationMs(resolveConfig: (String, String) -> String): Long =
        resolveConfig(
            AppConfig.APP_TRANSITION_DURATION_MS,
            AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS.toString(),
        ).toLongOrNull()?.coerceIn(120L, 1200L) ?: AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS

    fun isExcludedComponent(packageName: String, className: String): Boolean {
        if (packageName in EXCLUDED_PACKAGES) return true
        if (className in EXCLUDED_TAKEOVER_ACTIVITIES) return true
        return false
    }

    fun shouldAttachRemoteTransition(
        transitionType: Int,
        hasDisplayChange: Boolean,
        isRecentsTransition: Boolean,
        isKeyguardTransition: Boolean,
        hasStartTask: Boolean,
        startTaskActivityType: Int,
        startTaskPackage: String,
        startTaskClass: String,
        participants: List<RequestParticipant>,
    ): Boolean {
        if (hasDisplayChange || isRecentsTransition || isKeyguardTransition) return false
        if (transitionType !in setOf(TRANSIT_OPEN, TRANSIT_CLOSE, TRANSIT_TO_FRONT, TRANSIT_TO_BACK)) {
            return false
        }

        if (isExcludedComponent(startTaskPackage, startTaskClass)) {
            return false
        }

        if (hasStartTask) {
            return startTaskActivityType == ACTIVITY_TYPE_STANDARD ||
                startTaskActivityType == ACTIVITY_TYPE_HOME
        }

        if (participants.isEmpty()) return false

        val hasExcludedParticipant = participants.any {
            isExcludedComponent(it.packageName, it.className)
        }
        if (hasExcludedParticipant && participants.none { it.isTask && it.activityType == ACTIVITY_TYPE_STANDARD }) {
            return false
        }

        // Task-level participants or Home activation always qualify.
        if (participants.any { it.isTask && (it.activityType == ACTIVITY_TYPE_STANDARD || it.activityType == ACTIVITY_TYPE_HOME) }) {
            return true
        }

        // For ActivityRecord-only transitions (e.g., Back closing the root activity of an app task):
        // intercept only when closing the last non-finishing activity in the task so intra-app
        // Activity-to-Activity navigation keeps standard behavior.
        if (transitionType == TRANSIT_CLOSE || transitionType == TRANSIT_TO_BACK) {
            return participants.any {
                !it.isTask &&
                    it.activityType == ACTIVITY_TYPE_STANDARD &&
                    !it.taskHasRemainingActivity
            }
        }

        // Opening a brand-new standard task where startTask wasn't populated yet.
        val distinctTasks = participants.map { it.taskId }.filter { it >= 0 }.distinct()
        return distinctTasks.size >= 2
    }

    fun classifyTransition(changes: List<TransitionChangeSpec>): TransitionPlan {
        val taskChanges = changes.filter {
            !it.isDisplay && !it.isWallpaper && it.taskId >= 0 && !it.hasParent
        }.ifEmpty {
            changes.filter { !it.isDisplay && !it.isWallpaper && it.taskId >= 0 }
        }

        if (taskChanges.isEmpty()) {
            return TransitionPlan(TransitionKind.IGNORE, primaryIndex = -1, secondaryIndex = null)
        }

        val opening = taskChanges.filter { it.mode == TRANSIT_OPEN || it.mode == TRANSIT_TO_FRONT }
        val closing = taskChanges.filter { it.mode == TRANSIT_CLOSE || it.mode == TRANSIT_TO_BACK }

        val openingStandard = opening.firstOrNull {
            it.activityType == ACTIVITY_TYPE_STANDARD && !isExcludedComponent(it.packageName, it.className)
        }
        val openingHome = opening.firstOrNull { it.activityType == ACTIVITY_TYPE_HOME }
        val closingStandard = closing.firstOrNull {
            it.activityType == ACTIVITY_TYPE_STANDARD && !isExcludedComponent(it.packageName, it.className)
        }
        val closingHome = closing.firstOrNull { it.activityType == ACTIVITY_TYPE_HOME }

        return when {
            // App opening over Launcher (or opening a standard app task)
            openingStandard != null && (closingHome != null || closingStandard == null) -> {
                TransitionPlan(
                    kind = TransitionKind.OPEN_APP,
                    primaryIndex = openingStandard.index,
                    secondaryIndex = closingHome?.index ?: closing.firstOrNull { it.index != openingStandard.index }?.index,
                )
            }
            // App closing back to Launcher (or closing with no standard replacement)
            closingStandard != null && (openingHome != null || openingStandard == null) -> {
                TransitionPlan(
                    kind = TransitionKind.CLOSE_APP,
                    primaryIndex = closingStandard.index,
                    secondaryIndex = openingHome?.index ?: opening.firstOrNull { it.index != closingStandard.index }?.index,
                )
            }
            // Switching directly between two different standard app tasks
            openingStandard != null && closingStandard != null && openingStandard.taskId != closingStandard.taskId -> {
                TransitionPlan(
                    kind = TransitionKind.SWITCH_APP,
                    primaryIndex = openingStandard.index,
                    secondaryIndex = closingStandard.index,
                )
            }
            else -> TransitionPlan(TransitionKind.IGNORE, primaryIndex = -1, secondaryIndex = null)
        }
    }

    fun easeOutCubic(fraction: Float): Float {
        val t = fraction.coerceIn(0f, 1f)
        return 1f - (1f - t).pow(3)
    }

    fun computeFrame(
        kind: TransitionKind,
        rawFraction: Float,
        maxRotationDegrees: Float,
    ): ScaleRotateFrame {
        val t = rawFraction.coerceIn(0f, 1f)
        val eased = easeOutCubic(t)
        val angle = maxRotationDegrees.coerceIn(0f, 720f)

        return when (kind) {
            TransitionKind.OPEN_APP, TransitionKind.SWITCH_APP -> {
                val scale = lerp(0.24f, 1.0f, eased)
                val rotation = lerp(-angle, 0f, eased)
                val alpha = ((t / 0.35f).coerceIn(0f, 1f)).let { a -> lerp(0.15f, 1.0f, a) }
                val cornerRadius = lerp(90f, 0f, eased)
                val bgScale = lerp(1.0f, 0.92f, eased)
                val bgAlpha = lerp(1.0f, 0.72f, eased)
                ScaleRotateFrame(
                    primaryScale = scale,
                    primaryRotationDeg = rotation,
                    primaryAlpha = alpha,
                    primaryCornerRadiusPx = cornerRadius,
                    secondaryScale = bgScale,
                    secondaryAlpha = bgAlpha,
                    primaryOnTop = true,
                )
            }
            TransitionKind.CLOSE_APP -> {
                val scale = lerp(1.0f, 0.22f, eased)
                val rotation = lerp(0f, angle, eased)
                val fadeFraction = ((t - 0.52f) / 0.48f).coerceIn(0f, 1f)
                val alpha = lerp(1.0f, 0.0f, fadeFraction)
                val cornerRadius = lerp(0f, 96f, eased)
                val bgScale = lerp(0.92f, 1.0f, eased)
                val bgAlpha = lerp(0.72f, 1.0f, eased)
                ScaleRotateFrame(
                    primaryScale = scale,
                    primaryRotationDeg = rotation,
                    primaryAlpha = alpha,
                    primaryCornerRadiusPx = cornerRadius,
                    secondaryScale = bgScale,
                    secondaryAlpha = bgAlpha,
                    primaryOnTop = true,
                )
            }
            TransitionKind.IGNORE -> ScaleRotateFrame(
                primaryScale = 1f,
                primaryRotationDeg = 0f,
                primaryAlpha = 1f,
                primaryCornerRadiusPx = 0f,
                secondaryScale = 1f,
                secondaryAlpha = 1f,
                primaryOnTop = true,
            )
        }
    }

    private fun lerp(start: Float, stop: Float, fraction: Float): Float =
        start + (stop - start) * fraction
}

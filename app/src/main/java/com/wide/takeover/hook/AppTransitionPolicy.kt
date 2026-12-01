package com.wide.takeover.hook

import com.wide.takeover.BuildConfig
import com.wide.takeover.config.AppConfig
import kotlin.math.pow

/**
 * Pure decision & transform math for Takeover's unified App <-> Launcher <-> Recents transitions.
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
        "${BuildConfig.APPLICATION_ID}.ui.TakeoverHomeActivity",
    )

    enum class TransitionKind {
        OPEN_APP,
        CLOSE_APP,
        SWITCH_APP,
        IGNORE,
    }

    enum class TransitionStyle {
        CLASSIC,
        SEAMLESS_MORPH,
    }

    data class BoundsRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) {
        val width: Float get() = (right - left).coerceAtLeast(0f)
        val height: Float get() = (bottom - top).coerceAtLeast(0f)
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f
        val isEmpty: Boolean get() = width <= 1f || height <= 1f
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
        val primaryCenterX: Float = Float.NaN,
        val primaryCenterY: Float = Float.NaN,
        val primaryScaleX: Float? = null,
        val primaryScaleY: Float? = null,
    )

    data class ScrubFrame(
        val scale: Float,
        val rotationDeg: Float,
        val centerX: Float,
        val centerY: Float,
        val cornerRadiusPx: Float,
        val alpha: Float,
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

    fun resolveStyle(resolveConfig: (String, String) -> String): TransitionStyle =
        when (resolveConfig(AppConfig.APP_TRANSITION_STYLE, AppConfig.APP_TRANSITION_STYLE_CLASSIC)) {
            AppConfig.APP_TRANSITION_STYLE_SEAMLESS_MORPH -> TransitionStyle.SEAMLESS_MORPH
            else -> TransitionStyle.CLASSIC
        }

    fun bottomDrawerTarget(fullBounds: BoundsRect): BoundsRect {
        val extent = (minOf(fullBounds.width, fullBounds.height) * 0.12f).coerceIn(40f, 104f)
        val left = fullBounds.centerX - extent / 2f
        val top = fullBounds.bottom + extent * 0.55f
        return BoundsRect(left, top, left + extent, top + extent)
    }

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

        if (startTaskActivityType != ACTIVITY_TYPE_HOME &&
            isExcludedComponent(startTaskPackage, startTaskClass)
        ) {
            return false
        }

        if (hasStartTask) {
            return startTaskActivityType == ACTIVITY_TYPE_STANDARD ||
                startTaskActivityType == ACTIVITY_TYPE_HOME
        }

        if (participants.isEmpty()) return false

        val hasExcludedParticipant = participants.any {
            it.activityType != ACTIVITY_TYPE_HOME && isExcludedComponent(it.packageName, it.className)
        }
        if (hasExcludedParticipant && participants.none { it.isTask && it.activityType == ACTIVITY_TYPE_STANDARD }) {
            return false
        }

        if (participants.any { it.isTask && (it.activityType == ACTIVITY_TYPE_STANDARD || it.activityType == ACTIVITY_TYPE_HOME) }) {
            return true
        }

        if (transitionType == TRANSIT_CLOSE || transitionType == TRANSIT_TO_BACK) {
            return participants.any {
                !it.isTask &&
                    it.activityType == ACTIVITY_TYPE_STANDARD &&
                    !it.taskHasRemainingActivity
            }
        }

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
            openingStandard != null && (closingHome != null || closingStandard == null) -> {
                TransitionPlan(
                    kind = TransitionKind.OPEN_APP,
                    primaryIndex = openingStandard.index,
                    secondaryIndex = closingHome?.index ?: closing.firstOrNull { it.index != openingStandard.index }?.index,
                )
            }
            closingStandard != null && (openingHome != null || openingStandard == null) -> {
                TransitionPlan(
                    kind = TransitionKind.CLOSE_APP,
                    primaryIndex = closingStandard.index,
                    secondaryIndex = openingHome?.index ?: opening.firstOrNull { it.index != closingStandard.index }?.index,
                )
            }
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
    ): ScaleRotateFrame = computeFrame(
        kind = kind,
        rawFraction = rawFraction,
        maxRotationDegrees = maxRotationDegrees,
        fullBounds = null,
        anchorBounds = null,
    )

    fun computeFrame(
        kind: TransitionKind,
        rawFraction: Float,
        maxRotationDegrees: Float,
        fullBounds: BoundsRect?,
        anchorBounds: BoundsRect?,
        style: TransitionStyle = TransitionStyle.CLASSIC,
    ): ScaleRotateFrame {
        val t = rawFraction.coerceIn(0f, 1f)
        if (style == TransitionStyle.SEAMLESS_MORPH) {
            return computeSeamlessMorphFrame(kind, t, fullBounds, anchorBounds)
        }
        val eased = easeOutCubic(t)
        val angle = maxRotationDegrees.coerceIn(0f, 720f)
        val hasAnchor = fullBounds != null && !fullBounds.isEmpty && anchorBounds != null && !anchorBounds.isEmpty

        return when (kind) {
            TransitionKind.OPEN_APP, TransitionKind.SWITCH_APP -> {
                val minScale = if (hasAnchor) {
                    (anchorBounds!!.width / fullBounds!!.width).coerceIn(0.14f, 0.72f)
                } else {
                    0.24f
                }
                val scale = lerp(minScale, 1.0f, eased)
                val rotation = lerp(-angle, 0f, eased)
                val alpha = ((t / 0.28f).coerceIn(0f, 1f)).let { a -> lerp(0.18f, 1.0f, a) }
                val cornerRadius = lerp(90f, 0f, eased)
                val bgScale = lerp(1.0f, 0.90f, eased)
                val bgAlpha = lerp(1.0f, 0.68f, eased)
                val cx = if (hasAnchor) lerp(anchorBounds!!.centerX, fullBounds!!.centerX, eased) else Float.NaN
                val cy = if (hasAnchor) lerp(anchorBounds!!.centerY, fullBounds!!.centerY, eased) else Float.NaN
                ScaleRotateFrame(
                    primaryScale = scale,
                    primaryRotationDeg = rotation,
                    primaryAlpha = alpha,
                    primaryCornerRadiusPx = cornerRadius,
                    secondaryScale = bgScale,
                    secondaryAlpha = bgAlpha,
                    primaryOnTop = true,
                    primaryCenterX = cx,
                    primaryCenterY = cy,
                )
            }
            TransitionKind.CLOSE_APP -> {
                val minScale = if (hasAnchor) {
                    (anchorBounds!!.width / fullBounds!!.width).coerceIn(0.14f, 0.72f)
                } else {
                    0.22f
                }
                val scale = lerp(1.0f, minScale, eased)
                val rotation = lerp(0f, angle, eased)
                val fadeStart = if (hasAnchor) 0.62f else 0.52f
                val fadeFraction = ((t - fadeStart) / (1f - fadeStart)).coerceIn(0f, 1f)
                val alpha = lerp(1.0f, 0.0f, fadeFraction)
                val cornerRadius = lerp(0f, 96f, eased)
                val bgScale = lerp(0.90f, 1.0f, eased)
                val bgAlpha = lerp(0.68f, 1.0f, eased)
                val cx = if (hasAnchor) lerp(fullBounds!!.centerX, anchorBounds!!.centerX, eased) else Float.NaN
                val cy = if (hasAnchor) lerp(fullBounds!!.centerY, anchorBounds!!.centerY, eased) else Float.NaN
                ScaleRotateFrame(
                    primaryScale = scale,
                    primaryRotationDeg = rotation,
                    primaryAlpha = alpha,
                    primaryCornerRadiusPx = cornerRadius,
                    secondaryScale = bgScale,
                    secondaryAlpha = bgAlpha,
                    primaryOnTop = true,
                    primaryCenterX = cx,
                    primaryCenterY = cy,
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

    private fun computeSeamlessMorphFrame(
        kind: TransitionKind,
        fraction: Float,
        fullBounds: BoundsRect?,
        anchorBounds: BoundsRect?,
    ): ScaleRotateFrame {
        if (kind == TransitionKind.IGNORE || fullBounds == null || fullBounds.isEmpty) {
            return ScaleRotateFrame(
                primaryScale = 1f,
                primaryRotationDeg = 0f,
                primaryAlpha = 1f,
                primaryCornerRadiusPx = 0f,
                secondaryScale = 1f,
                secondaryAlpha = 1f,
                primaryOnTop = true,
            )
        }

        val t = easeOutCubic(fraction)
        val opening = kind == TransitionKind.OPEN_APP || kind == TransitionKind.SWITCH_APP
        val target = anchorBounds?.takeUnless { it.isEmpty }
        val scaleXAtIcon = target?.let { (it.width / fullBounds.width).coerceIn(0.035f, 1f) } ?: 0.24f
        val scaleYAtIcon = target?.let { (it.height / fullBounds.height).coerceIn(0.035f, 1f) } ?: 0.24f
        val scaleX = if (opening) lerp(scaleXAtIcon, 1f, t) else lerp(1f, scaleXAtIcon, t)
        val scaleY = if (opening) lerp(scaleYAtIcon, 1f, t) else lerp(1f, scaleYAtIcon, t)

        val startX = if (opening) target?.centerX ?: fullBounds.centerX else fullBounds.centerX
        val startY = if (opening) target?.centerY ?: fullBounds.centerY else fullBounds.centerY
        val endX = if (opening) fullBounds.centerX else target?.centerX ?: fullBounds.centerX
        val endY = if (opening) fullBounds.centerY else target?.centerY ?: fullBounds.centerY
        val centerX = lerp(startX, endX, t)
        val centerY = lerp(startY, endY, t)
        val iconRadius = target?.let { minOf(it.width, it.height) * 0.48f } ?: 0f
        val radius = if (opening) {
            lerp(iconRadius, 0f, t)
        } else {
            lerp(0f, iconRadius, t)
        }

        return ScaleRotateFrame(
            primaryScale = 1f,
            primaryRotationDeg = 0f,
            primaryAlpha = 1f,
            primaryCornerRadiusPx = radius,
            secondaryScale = 1f,
            secondaryAlpha = 1f,
            primaryOnTop = true,
            primaryCenterX = centerX,
            primaryCenterY = centerY,
            primaryScaleX = scaleX,
            primaryScaleY = scaleY,
        )
    }

    fun computeScrubFrame(
        progress: Float,
        dragDxPx: Float,
        dragDyPx: Float,
        fullBounds: BoundsRect,
        maxRotationDegrees: Float,
    ): ScrubFrame {
        val p = progress.coerceIn(0f, 1.15f)
        val scale = lerp(1.0f, 0.44f, p.coerceIn(0f, 1f))
        val dxNorm = if (fullBounds.width > 0f) (dragDxPx / fullBounds.width).coerceIn(-0.6f, 0.6f) else 0f
        val subtleAngle = (maxRotationDegrees * 0.25f).coerceIn(0f, 22f)
        val rotation = (p.coerceIn(0f, 1f) * subtleAngle) + (dxNorm * 16f)
        val centerX = fullBounds.centerX + dragDxPx * 0.52f
        val centerY = fullBounds.centerY + dragDyPx * 0.60f
        val cornerRadius = lerp(0f, 76f, p.coerceIn(0f, 1f))
        return ScrubFrame(
            scale = scale,
            rotationDeg = rotation,
            centerX = centerX,
            centerY = centerY,
            cornerRadiusPx = cornerRadius,
            alpha = 1f,
        )
    }

    fun lerp(start: Float, stop: Float, fraction: Float): Float =
        start + (stop - start) * fraction
}

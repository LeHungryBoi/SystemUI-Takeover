package com.wide.takeover.hook

import kotlin.math.min

/**
 * Pure geometry and crossfade timeline for the layered icon-shell App open/close transition.
 *
 * Layer stack (bottom -> top inside the outer shell container):
 *   ICON_BACKGROUND (fills shell, alpha = iconBgAlpha)
 *     < TASK_SNAPSHOT (sized to inner rect)
 *       < live app leash (sized to inner rect)
 *         < ICON_FOREGROUND (square glyph centered in shell)
 *
 * Outer shell uses uniform identity scale + setPosition/setCrop/setCornerRadius so the morphing
 * mask goes from a circle (icon radius = half side) to the phone screen's rounded-rect corners
 * without ellipse distortion. Inner content (snapshot and live app) expands on its own slower
 * timeline and keeps full-screen aspect ratio, so it is revealed ("peeled") inside the faster
 * expanding outer border rather than stretched out of a tiny rectangle.
 */
internal object AppShellMorph {
    /** Inner content starts already this large relative to full app bounds. */
    const val INNER_START_SCALE = 0.66f
    const val DEFAULT_CLOSE_INNER_END_SCALE = 0.85f

    /** Foreground logo surface side as a fraction of shell width as the border reaches full size. */
    const val FG_TARGET_RATIO = 0.80f

    data class Frame(
        val shellLeft: Float,
        val shellTop: Float,
        val shellWidth: Float,
        val shellHeight: Float,
        val shellCornerRadiusPx: Float,
        val innerLeft: Float,
        val innerTop: Float,
        val innerWidth: Float,
        val innerHeight: Float,
        val liveAlpha: Float,
        val snapshotAlpha: Float,
        val iconBgAlpha: Float,
        val fgCenterX: Float,
        val fgCenterY: Float,
        val fgSidePx: Float,
        val fgAlpha: Float,
        val secondaryScale: Float,
        val secondaryAlpha: Float,
    )

    /** On-screen fallback icon box near the dock row when launcher icon bounds are unknown. */
    fun fallbackIconAnchor(full: AppTransitionPolicy.BoundsRect): AppTransitionPolicy.BoundsRect {
        val side = (full.width * 0.135f).coerceAtLeast(36f)
        val cx = full.centerX
        val cy = full.bottom - side * 1.6f
        return AppTransitionPolicy.BoundsRect(
            left = cx - side / 2f,
            top = cy - side / 2f,
            right = cx + side / 2f,
            bottom = cy + side / 2f,
        )
    }

    fun computeOpen(
        rawFraction: Float,
        iconBounds: AppTransitionPolicy.BoundsRect,
        fullBounds: AppTransitionPolicy.BoundsRect,
        screenCornerRadiusPx: Float,
        hasSnapshot: Boolean,
    ): Frame {
        val t = rawFraction.coerceIn(0f, 1f)
        val g = geometryAt(t, iconBounds, fullBounds, screenCornerRadiusPx)
        val iconSide = min(iconBounds.width, iconBounds.height)

        // 顺序交叉淡化不叠画：logo 先淡出干净（0.12–0.30），再进快照/真实 App，避免 logo 叠在文字上像叠开了另一个窗口
        val snapshotAlpha = if (hasSnapshot) {
            smoothRamp((t - 0.30f) / 0.18f)
        } else {
            0f
        }
        val fgAlpha = 1f - smoothRamp((t - 0.12f) / 0.18f)
        val liveAlpha = if (hasSnapshot) {
            smoothRamp((t - 0.56f) / 0.32f)
        } else {
            smoothRamp((t - 0.30f) / 0.42f)
        }
        // Logo scales proportionally with the expanding outer border while fading out.
        val fgSide = g.shellWidth * lerp(1f, FG_TARGET_RATIO, g.shellProgress)

        return Frame(
            shellLeft = g.shellLeft,
            shellTop = g.shellTop,
            shellWidth = g.shellWidth,
            shellHeight = g.shellHeight,
            shellCornerRadiusPx = g.shellCornerRadiusPx,
            innerLeft = g.innerLeft,
            innerTop = g.innerTop,
            innerWidth = g.innerWidth,
            innerHeight = g.innerHeight,
            liveAlpha = if (t >= 1f) 1f else liveAlpha,
            snapshotAlpha = snapshotAlpha.coerceIn(0f, 1f),
            iconBgAlpha = 1f,
            fgCenterX = g.shellCenterX,
            fgCenterY = g.shellCenterY,
            fgSidePx = fgSide,
            fgAlpha = fgAlpha.coerceIn(0f, 1f),
            secondaryScale = lerp(1f, 0.92f, g.shellProgress).coerceIn(0.8f, 1f),
            secondaryAlpha = 1f,
        )
    }

    /**
     * Demo close timeline: outer shell keeps smoothRamp(1 - t) shrink, inner app zooms out slowly
     * from 1 to [closeInnerEndScale] centered on the shell and stays opaque until t=0.54, then
     * crossfades into icon background and logo without stacking.
     */
    fun computeClose(
        rawFraction: Float,
        iconBounds: AppTransitionPolicy.BoundsRect,
        fullBounds: AppTransitionPolicy.BoundsRect,
        screenCornerRadiusPx: Float,
        @Suppress("UNUSED_PARAMETER") hasSnapshot: Boolean,
        dissolveAtEnd: Boolean = false,
        closeInnerEndScale: Float = DEFAULT_CLOSE_INNER_END_SCALE,
    ): Frame {
        val t = rawFraction.coerceIn(0f, 1f)
        val g = geometryAt(1f - t, iconBounds, fullBounds, screenCornerRadiusPx)

        val pZoom = smoothRamp((t - 0.04f) / 0.96f)
        val innerScale = lerp(1f, closeInnerEndScale.coerceIn(0.5f, 1f), pZoom)
        val iw = fullBounds.width * innerScale
        val ih = fullBounds.height * innerScale
        val icx = g.shellLeft + g.shellWidth / 2f
        val icy = g.shellTop + g.shellHeight / 2f

        val liveAlpha = 1f - smoothRamp((t - 0.54f) / 0.28f)
        val fgAlpha = smoothRamp((t - 0.82f) / 0.18f)
        val fgSide = g.shellWidth * lerp(1f, FG_TARGET_RATIO, g.shellProgress)
        val placeholderDissolve = if (dissolveAtEnd) {
            1f - smoothRamp((t - 0.80f) / 0.20f)
        } else {
            1f
        }

        return Frame(
            shellLeft = g.shellLeft,
            shellTop = g.shellTop,
            shellWidth = g.shellWidth,
            shellHeight = g.shellHeight,
            shellCornerRadiusPx = g.shellCornerRadiusPx,
            innerLeft = icx - iw / 2f,
            innerTop = icy - ih / 2f,
            innerWidth = iw,
            innerHeight = ih,
            liveAlpha = liveAlpha.coerceIn(0f, 1f),
            snapshotAlpha = 0f,
            iconBgAlpha = placeholderDissolve.coerceIn(0f, 1f),
            fgCenterX = icx,
            fgCenterY = icy,
            fgSidePx = fgSide,
            fgAlpha = (fgAlpha * placeholderDissolve).coerceIn(0f, 1f),
            secondaryScale = 1f,
            secondaryAlpha = 1f,
        )
    }

    private class Geometry(
        val shellLeft: Float,
        val shellTop: Float,
        val shellWidth: Float,
        val shellHeight: Float,
        val shellCenterX: Float,
        val shellCenterY: Float,
        val shellCornerRadiusPx: Float,
        val shellProgress: Float,
        val innerLeft: Float,
        val innerTop: Float,
        val innerWidth: Float,
        val innerHeight: Float,
    )

    private fun geometryAt(
        u: Float,
        icon: AppTransitionPolicy.BoundsRect,
        full: AppTransitionPolicy.BoundsRect,
        screenCornerRadiusPx: Float,
    ): Geometry {
        val pShell = smoothRamp(u)
        val pInner = smoothRamp(((u - 0.08f) / 0.92f).coerceIn(0f, 1f))

        val shellW = lerp(icon.width, full.width, pShell)
        val shellH = lerp(icon.height, full.height, pShell)
        val shellCx = lerp(icon.centerX, full.centerX, pShell)
        val shellCy = lerp(icon.centerY, full.centerY, pShell)
        val startRadius = min(icon.width, icon.height) * 0.5f
        val shellRadius = lerp(startRadius, screenCornerRadiusPx, pShell)

        val innerScale = lerp(INNER_START_SCALE, 1f, pInner)
        val innerW = full.width * innerScale
        val innerH = full.height * innerScale
        val innerCx = lerp(icon.centerX, full.centerX, pInner)
        val innerCy = lerp(icon.centerY, full.centerY, pInner)

        if (u <= 0f) {
            return Geometry(
                shellLeft = icon.left,
                shellTop = icon.top,
                shellWidth = icon.width,
                shellHeight = icon.height,
                shellCenterX = icon.centerX,
                shellCenterY = icon.centerY,
                shellCornerRadiusPx = startRadius,
                shellProgress = 0f,
                innerLeft = icon.centerX - innerW / 2f,
                innerTop = icon.centerY - innerH / 2f,
                innerWidth = innerW,
                innerHeight = innerH,
            )
        }
        if (u >= 1f) {
            return Geometry(
                shellLeft = full.left,
                shellTop = full.top,
                shellWidth = full.width,
                shellHeight = full.height,
                shellCenterX = full.centerX,
                shellCenterY = full.centerY,
                shellCornerRadiusPx = screenCornerRadiusPx,
                shellProgress = 1f,
                innerLeft = full.left,
                innerTop = full.top,
                innerWidth = full.width,
                innerHeight = full.height,
            )
        }

        return Geometry(
            shellLeft = shellCx - shellW / 2f,
            shellTop = shellCy - shellH / 2f,
            shellWidth = shellW,
            shellHeight = shellH,
            shellCenterX = shellCx,
            shellCenterY = shellCy,
            shellCornerRadiusPx = shellRadius,
            shellProgress = pShell,
            innerLeft = innerCx - innerW / 2f,
            innerTop = innerCy - innerH / 2f,
            innerWidth = innerW,
            innerHeight = innerH,
        )
    }

    private fun smoothRamp(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun lerp(start: Float, stop: Float, fraction: Float): Float =
        start + (stop - start) * fraction
}

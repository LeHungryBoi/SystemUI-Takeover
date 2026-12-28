package com.wide.takeover.recents

/**
 * Pure timeline curves for Launcher/App <-> Recents routes and the 2x3 Recents grid geometry.
 * Shared by Compose rendering and SurfaceControl card morphs so frame(p) matches at handoff.
 */
object RecentsMotion {
    const val ROUTE_NONE = 0
    const val ROUTE_LAUNCHER_TO_RECENTS = 1
    const val ROUTE_APP_TO_RECENTS = 2
    const val ROUTE_RECENTS_TO_LAUNCHER = 3
    const val ROUTE_RECENTS_TO_APP = 4

    const val MAX_SCRIM_ALPHA = 0.72f
    const val CARD_REST_TRANSLATION_Y_DP = 26f
    const val CARD_MIN_SCALE = 0.94f

    fun clamp01(value: Float): Float = value.coerceIn(0f, 1f)

    fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

    fun smoothRamp(value: Float): Float {
        val x = clamp01(value)
        return x * x * (3f - 2f * x)
    }

    fun easeOutCubic(value: Float): Float {
        val x = clamp01(value)
        return 1f - (1f - x) * (1f - x) * (1f - x)
    }

    fun easeInOutCubic(value: Float): Float {
        val x = clamp01(value)
        return if (x < 0.5f) 4f * x * x * x else 1f - Math.pow((-2.0 * x + 2.0), 3.0).toFloat() / 2f
    }

    data class CardVisual(
        val alpha: Float,
        val scale: Float,
        val translationYDp: Float,
        val headerAlpha: Float,
    )

    /**
     * Home -> Recents card motion. [sceneProgress] runs 0 (Launcher) -> 1 (Recents).
     * In App -> Recents the target card stays in place (live app window covers its preview rect)
     * and only its header fades in; other cards emerge with a slight stagger.
     */
    fun enterCardVisual(sceneProgress: Float, route: Int, index: Int, isTargetCard: Boolean): CardVisual {
        val p = clamp01(sceneProgress)
        if (route == ROUTE_APP_TO_RECENTS && isTargetCard) {
            return CardVisual(alpha = 1f, scale = 1f, translationYDp = 0f, headerAlpha = smoothRamp(p))
        }
        val stagger = if (route == ROUTE_APP_TO_RECENTS) {
            minOf(0.30f, index * 0.035f)
        } else {
            minOf(0.32f, index * 0.04f)
        }
        val e = easeOutCubic((p - stagger) / (1f - stagger))
        return CardVisual(
            alpha = e,
            scale = lerp(CARD_MIN_SCALE, 1f, e),
            translationYDp = (1f - e) * CARD_REST_TRANSLATION_Y_DP,
            headerAlpha = 1f,
        )
    }

    /** Exact spatial unwind for Recents -> Launcher as sceneProgress runs 1 -> 0. */
    fun exitToLauncherCardVisual(sceneProgress: Float): CardVisual {
        val e = easeInOutCubic(sceneProgress)
        return CardVisual(
            alpha = e,
            scale = lerp(CARD_MIN_SCALE, 1f, e),
            translationYDp = (1f - e) * CARD_REST_TRANSLATION_Y_DP,
            headerAlpha = 1f,
        )
    }

    /** Card -> App exit visuals for expansion progress q in 0 -> 1 (preview stays under live shell). */
    fun cardToAppExitVisual(q: Float, isTargetCard: Boolean): CardVisual {
        if (isTargetCard) {
            return CardVisual(
                alpha = 1f,
                scale = 1f,
                translationYDp = 0f,
                headerAlpha = 1f - smoothRamp((q * 1.6f).coerceAtMost(1f)),
            )
        }
        val e = 1f - smoothRamp((q * 1.15f).coerceAtMost(1f))
        return CardVisual(
            alpha = e,
            scale = lerp(CARD_MIN_SCALE, 1f, e),
            translationYDp = (1f - e) * CARD_REST_TRANSLATION_Y_DP,
            headerAlpha = 1f,
        )
    }

    fun scrimAlpha(sceneProgress: Float): Float = MAX_SCRIM_ALPHA * smoothRamp(sceneProgress)
}

object RecentsGridSpec {
    const val COLUMNS = 2
    const val VISIBLE_ROWS = 3
    const val HORIZONTAL_PADDING_DP = 14f
    const val HORIZONTAL_GAP_DP = 10f
    const val VERTICAL_PADDING_DP = 6f
    const val VERTICAL_GAP_DP = 8f
    const val CARD_HEADER_HEIGHT_DP = 28f
    const val CARD_CORNER_DP = 16f

    data class GridBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    fun cellWidthPx(screenWidthPx: Float, density: Float): Float =
        ((screenWidthPx - (2f * HORIZONTAL_PADDING_DP + HORIZONTAL_GAP_DP) * density) / COLUMNS)
            .coerceAtLeast(1f)

    fun cellHeightPx(gridViewportHeightPx: Float, density: Float): Float {
        val chromePx = (2f * VERTICAL_PADDING_DP + (VISIBLE_ROWS - 1) * VERTICAL_GAP_DP) * density
        return ((gridViewportHeightPx - chromePx) / VISIBLE_ROWS).coerceAtLeast(1f)
    }

    fun previewHeightPx(cellHeightPx: Float, density: Float): Float =
        (cellHeightPx - CARD_HEADER_HEIGHT_DP * density).coerceAtLeast(1f)

    /** Initial target estimate before Compose reports measured preview bounds over Binder. */
    fun fallbackPreviewBounds(
        index: Int,
        fullLeft: Float,
        fullTop: Float,
        screenWidthPx: Float,
        screenHeightPx: Float,
        density: Float,
    ): GridBounds {
        val slot = index.coerceIn(0, COLUMNS * VISIBLE_ROWS - 1)
        val row = slot / COLUMNS
        val col = slot % COLUMNS
        val topInsetPx = 80f * density
        val bottomInsetPx = 110f * density
        val gridHeightPx = (screenHeightPx - topInsetPx - bottomInsetPx).coerceAtLeast(density * 200f)
        val cellW = cellWidthPx(screenWidthPx, density)
        val cellH = cellHeightPx(gridHeightPx, density)
        val left = fullLeft + HORIZONTAL_PADDING_DP * density + col * (cellW + HORIZONTAL_GAP_DP * density)
        val top = fullTop + topInsetPx + VERTICAL_PADDING_DP * density +
            row * (cellH + VERTICAL_GAP_DP * density) + CARD_HEADER_HEIGHT_DP * density
        val h = previewHeightPx(cellH, density)
        return GridBounds(left, top, left + cellW, top + h)
    }
}

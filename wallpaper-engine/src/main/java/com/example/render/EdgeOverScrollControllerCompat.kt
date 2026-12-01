package com.example.render

/**
 * Compatibility threshold only. LauncherEdgeRevealController owns the actual gesture.
 * The original WallpaperService overscroll controller is deliberately excluded.
 */
internal object EdgeOverScrollController {
    const val FRACTION_EPSILON = 0.0005f
}

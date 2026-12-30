package com.wide.takeover.ui.compose.screens

import android.graphics.Rect
import com.wide.takeover.ui.LauncherWorkspaceItem
import kotlin.math.abs
import kotlin.math.hypot

internal enum class LauncherDragKind { WORKSPACE, DOCK }

internal data class LauncherDragSource(
    val kind: LauncherDragKind,
    val page: Int,
    val index: Int,
    val item: LauncherWorkspaceItem,
    val tileRect: Rect,
)

internal sealed interface LauncherDropTarget {
    data class Workspace(val page: Int, val index: Int) : LauncherDropTarget
    data class Dock(val index: Int) : LauncherDropTarget
}

/**
 * Pure geometry resolver for launcher icon drag-and-drop. Pointer and rects share window
 * coordinates (pixels) so measure/report code can feed it directly from Compose bounds.
 */
internal object LauncherDropResolver {
    private const val MAX_WORKSPACE_SNAP_DP = 240f
    private const val DOT_HIT_PADDING_DP = 16f
    private const val DOCK_HIT_PADDING_DP = 20f

    fun resolve(
        pointerX: Float,
        pointerY: Float,
        currentPage: Int,
        pages: List<List<LauncherWorkspaceItem>>,
        dockItems: List<LauncherWorkspaceItem>,
        workspaceRects: Map<String, Rect>,
        dockRects: Map<String, Rect>,
        dotRects: Map<Int, Rect>,
        dockBounds: Rect?,
        density: Float,
    ): LauncherDropTarget? {
        val px = pointerX.toInt()
        val py = pointerY.toInt()

        for ((page, rect) in dotRects) {
            if (page !in pages.indices) continue
            if (expand(rect, DOT_HIT_PADDING_DP * density).contains(px, py)) {
                return LauncherDropTarget.Workspace(page, pages[page].size)
            }
        }

        if (dockBounds != null && !dockBounds.isEmpty && expand(dockBounds, DOCK_HIT_PADDING_DP * density).contains(px, py)) {
            if (dockItems.isEmpty()) return LauncherDropTarget.Dock(0)
            var bestIndex = 0
            var bestDistance = Float.MAX_VALUE
            dockItems.forEachIndexed { index, item ->
                val rect = dockRects[item.id] ?: return@forEachIndexed
                val distance = abs(pointerX - rect.exactCenterX())
                if (distance < bestDistance) {
                    bestDistance = distance
                    bestIndex = index
                }
            }
            return LauncherDropTarget.Dock(bestIndex)
        }

        val items = pages.getOrNull(currentPage).orEmpty()
        if (items.isEmpty()) return null

        items.forEachIndexed { index, item ->
            val rect = workspaceRects[item.id] ?: return@forEachIndexed
            if (rect.contains(px, py)) return LauncherDropTarget.Workspace(currentPage, index)
        }

        var bestTarget: LauncherDropTarget? = null
        var bestDistance = Float.MAX_VALUE
        items.forEachIndexed { index, item ->
            val rect = workspaceRects[item.id] ?: return@forEachIndexed
            val distance = hypot(pointerX - rect.exactCenterX(), pointerY - rect.exactCenterY())
            if (distance < bestDistance) {
                bestDistance = distance
                bestTarget = LauncherDropTarget.Workspace(currentPage, index)
            }
        }
        return if (bestTarget != null && bestDistance <= MAX_WORKSPACE_SNAP_DP * density) bestTarget else null
    }

    private fun expand(rect: Rect, paddingPx: Float): Rect {
        val p = paddingPx.toInt()
        return Rect(rect.left - p, rect.top - p, rect.right + p, rect.bottom + p)
    }
}

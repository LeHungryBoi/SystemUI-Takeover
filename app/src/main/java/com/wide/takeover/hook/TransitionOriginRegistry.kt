package com.wide.takeover.hook

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

/**
 * Stores live icon and Recents card bounds shared by TakeoverHomeActivity over Binder,
 * plus short-lived launch/switch origins so AppTransitionHook can morph directly from/to them.
 */
internal object TransitionOriginRegistry {
    private const val ORIGIN_TTL_MS = 2_000L

    data class PendingOrigin(
        val packageName: String?,
        val taskId: Int?,
        val bounds: AppTransitionPolicy.BoundsRect,
        val recordedAtMs: Long,
    )

    private val iconBounds = ConcurrentHashMap<String, AppTransitionPolicy.BoundsRect>()

    @Volatile
    private var firstRecentsCardBounds: AppTransitionPolicy.BoundsRect? = null

    @Volatile
    private var pendingOrigin: PendingOrigin? = null

    fun updateLayoutBounds(iconBoundsBundle: Bundle?, firstCardRect: Rect?) {
        if (iconBoundsBundle != null) {
            val next = HashMap<String, AppTransitionPolicy.BoundsRect>(iconBoundsBundle.size())
            for (pkg in iconBoundsBundle.keySet()) {
                val rect = readRect(iconBoundsBundle, pkg) ?: continue
                val bounds = toBoundsRect(rect)
                if (!bounds.isEmpty) {
                    next[pkg] = bounds
                }
            }
            iconBounds.clear()
            iconBounds.putAll(next)
        }
        if (firstCardRect != null) {
            val cardBounds = toBoundsRect(firstCardRect)
            if (!cardBounds.isEmpty) {
                firstRecentsCardBounds = cardBounds
            }
        }
    }

    fun recordPendingLaunch(packageName: String?, sourceBounds: Rect?, nowMs: Long = SystemClock.uptimeMillis()) {
        val bounds = sourceBounds?.let(::toBoundsRect) ?: return
        if (bounds.isEmpty) return
        pendingOrigin = PendingOrigin(
            packageName = packageName,
            taskId = null,
            bounds = bounds,
            recordedAtMs = nowMs,
        )
    }

    fun recordPendingTaskSwitch(taskId: Int, sourceBounds: Rect?, nowMs: Long = SystemClock.uptimeMillis()) {
        val bounds = sourceBounds?.let(::toBoundsRect) ?: return
        if (bounds.isEmpty) return
        pendingOrigin = PendingOrigin(
            packageName = null,
            taskId = taskId,
            bounds = bounds,
            recordedAtMs = nowMs,
        )
    }

    fun consumePendingOriginDetails(
        packageName: String,
        taskId: Int,
        nowMs: Long = SystemClock.uptimeMillis(),
    ): PendingOrigin? {
        val current = pendingOrigin ?: return null
        if (nowMs - current.recordedAtMs > ORIGIN_TTL_MS) {
            pendingOrigin = null
            return null
        }
        val matchesTask = current.taskId != null && current.taskId == taskId
        val matchesPkg = !current.packageName.isNullOrBlank() && current.packageName == packageName
        return if (matchesTask || matchesPkg) {
            pendingOrigin = null
            current
        } else {
            null
        }
    }

    fun consumePendingOrigin(
        packageName: String,
        taskId: Int,
        nowMs: Long = SystemClock.uptimeMillis(),
    ): AppTransitionPolicy.BoundsRect? =
        consumePendingOriginDetails(packageName, taskId, nowMs)?.bounds

    fun getIconBounds(packageName: String): AppTransitionPolicy.BoundsRect? =
        iconBounds[packageName]

    fun getFirstRecentsCardBounds(): AppTransitionPolicy.BoundsRect? =
        firstRecentsCardBounds

    fun toBoundsRect(rect: Rect): AppTransitionPolicy.BoundsRect =
        AppTransitionPolicy.BoundsRect(
            left = rect.left.toFloat(),
            top = rect.top.toFloat(),
            right = rect.right.toFloat(),
            bottom = rect.bottom.toFloat(),
        )

    private fun readRect(bundle: Bundle, key: String): Rect? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            bundle.getParcelable(key, Rect::class.java)
        } else {
            @Suppress("DEPRECATION")
            bundle.getParcelable(key)
        }
}

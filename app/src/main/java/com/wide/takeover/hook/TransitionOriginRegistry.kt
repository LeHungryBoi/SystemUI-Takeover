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
    private const val ORIGIN_TTL_MS = 10_000L

    enum class OriginKind { ICON, RECENTS_CARD }

    data class PendingOrigin(
        val packageName: String?,
        val taskId: Int?,
        val bounds: AppTransitionPolicy.BoundsRect,
        val recordedAtMs: Long,
        val kind: OriginKind = OriginKind.ICON,
    )

    data class PendingAppToRecents(
        val packageName: String?,
        val taskId: Int,
        val targetIndex: Int,
        val recordedAtMs: Long,
    )

    private val iconBounds = ConcurrentHashMap<String, AppTransitionPolicy.BoundsRect>()
    private val recentsCardBounds = ConcurrentHashMap<Int, AppTransitionPolicy.BoundsRect>()

    @Volatile
    private var firstRecentsCardBounds: AppTransitionPolicy.BoundsRect? = null

    @Volatile
    private var pendingOrigin: PendingOrigin? = null

    @Volatile
    private var pendingAppToRecents: PendingAppToRecents? = null

    @Volatile
    private var homeMode: Int = 0

    @Volatile
    private var appToRecentsTaskId: Int = -1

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

    fun updateRecentsCardBounds(bundle: Bundle?) {
        if (bundle == null) return
        val next = HashMap<Int, AppTransitionPolicy.BoundsRect>()
        for (key in bundle.keySet()) {
            if (!key.startsWith("card_")) continue
            val taskId = key.removePrefix("card_").toIntOrNull() ?: continue
            val rect = readRect(bundle, key) ?: continue
            val bounds = toBoundsRect(rect)
            if (!bounds.isEmpty) next[taskId] = bounds
        }
        if (next.isNotEmpty()) {
            recentsCardBounds.clear()
            recentsCardBounds.putAll(next)
        }
    }

    fun getRecentsCardBounds(taskId: Int): AppTransitionPolicy.BoundsRect? = recentsCardBounds[taskId]

    fun updateHomeMode(mode: Int) {
        homeMode = mode
        if (mode != 1) appToRecentsTaskId = -1
    }

    fun getAppToRecentsTaskId(): Int = appToRecentsTaskId

    fun getHomeMode(): Int = homeMode

    fun recordPendingLaunch(packageName: String?, sourceBounds: Rect?, nowMs: Long = SystemClock.uptimeMillis()) {
        val bounds = sourceBounds?.let(::toBoundsRect) ?: return
        if (bounds.isEmpty) return
        pendingOrigin = PendingOrigin(
            packageName = packageName,
            taskId = null,
            bounds = bounds,
            recordedAtMs = nowMs,
            kind = OriginKind.ICON,
        )
    }

    fun recordPendingTaskSwitch(
        taskId: Int,
        sourceBounds: Rect?,
        packageName: String? = null,
        nowMs: Long = SystemClock.uptimeMillis(),
    ) {
        val bounds = sourceBounds?.let(::toBoundsRect) ?: return
        if (bounds.isEmpty) return
        pendingOrigin = PendingOrigin(
            packageName = packageName,
            taskId = taskId,
            bounds = bounds,
            recordedAtMs = nowMs,
            kind = OriginKind.RECENTS_CARD,
        )
    }

    fun recordPendingAppToRecents(
        packageName: String?,
        taskId: Int,
        targetIndex: Int,
        nowMs: Long = SystemClock.uptimeMillis(),
    ) {
        pendingAppToRecents = PendingAppToRecents(packageName, taskId, targetIndex, nowMs)
        appToRecentsTaskId = taskId
    }

    fun peekPendingAppToRecents(nowMs: Long = SystemClock.uptimeMillis()): PendingAppToRecents? {
        val entry = pendingAppToRecents ?: return null
        if (nowMs - entry.recordedAtMs > ORIGIN_TTL_MS) {
            pendingAppToRecents = null
            return null
        }
        return entry
    }

    fun consumePendingAppToRecents(): PendingAppToRecents? {
        val entry = peekPendingAppToRecents() ?: return null
        pendingAppToRecents = null
        return entry
    }

    fun clearPendingAppToRecents() {
        pendingAppToRecents = null
    }

    /**
     * Non-destructive lookup used when a transition is requested. The entry stays in the registry
     * until the remote animation actually starts, so a discarded or merged transition request can
     * never swallow the only origin hint for the real animation.
     */
    fun peekPendingOriginForCandidates(
        taskIds: Set<Int>,
        packages: Set<String>,
        nowMs: Long = SystemClock.uptimeMillis(),
    ): PendingOrigin? {
        val current = pendingOrigin ?: return null
        if (nowMs - current.recordedAtMs > ORIGIN_TTL_MS) {
            pendingOrigin = null
            return null
        }
        val matchesTask = current.taskId != null && current.taskId in taskIds
        val matchesPkg = !current.packageName.isNullOrBlank() && current.packageName in packages
        return if (matchesTask || matchesPkg) current else null
    }

    fun consumePendingOriginForCandidates(
        taskIds: Set<Int>,
        packages: Set<String>,
        nowMs: Long = SystemClock.uptimeMillis(),
    ): PendingOrigin? {
        val current = peekPendingOriginForCandidates(taskIds, packages, nowMs) ?: return null
        if (pendingOrigin === current) pendingOrigin = null
        return current
    }

    fun consumePendingOriginIfSame(origin: PendingOrigin) {
        if (pendingOrigin === origin) pendingOrigin = null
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

    fun getIconBounds(packageName: String): AppTransitionPolicy.BoundsRect? = iconBounds[packageName]

    fun getFirstRecentsCardBounds(): AppTransitionPolicy.BoundsRect? = firstRecentsCardBounds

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

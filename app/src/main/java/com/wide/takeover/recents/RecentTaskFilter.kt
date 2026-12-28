package com.wide.takeover.recents

import com.wide.takeover.BuildConfig

data class RawRecentTask(
    val taskId: Int,
    val packageName: String,
    val className: String,
    val label: String,
    val lastActiveTime: Long,
)

object RecentTaskFilter {
    private val EXCLUDED_CLASSES = setOf(
        "${BuildConfig.APPLICATION_ID}.ui.CustomRecentsActivity",
        "${BuildConfig.APPLICATION_ID}.ui.DummyTakeoverActivity",
        "${BuildConfig.APPLICATION_ID}.ui.TakeoverHomeActivity",
    )

    fun filterTasks(
        rawTasks: List<RawRecentTask>,
        homePackages: Set<String>,
        maxTasks: Int = 20,
        homeActivityClasses: Set<String> = emptySet(),
    ): List<RecentTaskItem> {
        val seenTaskIds = HashSet<Int>()
        val filtered = ArrayList<RecentTaskItem>()

        for (task in rawTasks) {
            if (task.taskId < 0) continue
            if (task.packageName.isBlank()) continue
            if (task.packageName in homePackages &&
                (homeActivityClasses.isEmpty() || task.className in homeActivityClasses)
            ) {
                continue
            }
            if (task.className in EXCLUDED_CLASSES) continue
            if (!seenTaskIds.add(task.taskId)) continue

            filtered.add(
                RecentTaskItem(
                    taskId = task.taskId,
                    packageName = task.packageName,
                    className = task.className,
                    label = task.label.ifBlank { task.packageName },
                    isCurrentTask = filtered.isEmpty(),
                    lastActiveTime = task.lastActiveTime,
                ),
            )
            if (filtered.size >= maxTasks) break
        }
        return filtered
    }
}

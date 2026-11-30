package com.wide.takeover.ui

import com.wide.takeover.config.AppConfig

data class LaunchableAppEntry(
    val packageName: String,
    val activityName: String,
    val label: String,
)

data class LauncherLayoutPlan(
    val dockApps: List<LaunchableAppEntry>,
    val pages: List<List<LaunchableAppEntry>>,
    val homePageIndex: Int,
)

/**
 * Arranges launchable apps into a bottom dock and >= 2 workspace pages
 * so Page 2 (index 1) works immediately as the default Home screen.
 */
object LauncherPageAllocator {
    const val DEFAULT_DOCK_SIZE = 4
    const val DEFAULT_PAGE_CAPACITY = 16

    fun allocate(
        allApps: List<LaunchableAppEntry>,
        requestedHomePageIndex: Int = AppConfig.LAUNCHER_HOME_PAGE_DEFAULT,
        dockSize: Int = DEFAULT_DOCK_SIZE,
        pageCapacity: Int = DEFAULT_PAGE_CAPACITY,
    ): LauncherLayoutPlan {
        val sorted = allApps.sortedBy { it.label.lowercase() }
        val dockCount = dockSize.coerceAtLeast(0).coerceAtMost(sorted.size)
        val dockApps = sorted.take(dockCount)
        val remaining = sorted.drop(dockCount)

        val capacity = pageCapacity.coerceAtLeast(4)
        val pages: List<List<LaunchableAppEntry>> = when {
            remaining.isEmpty() -> listOf(emptyList(), emptyList())
            remaining.size == 1 -> listOf(emptyList(), remaining)
            remaining.size <= capacity -> {
                val firstPageCount = remaining.size / 2
                listOf(
                    remaining.take(firstPageCount),
                    remaining.drop(firstPageCount),
                )
            }
            else -> remaining.chunked(capacity)
        }

        val safeHomeIndex = resolveHomePageIndex(requestedHomePageIndex, pages.size)
        return LauncherLayoutPlan(
            dockApps = dockApps,
            pages = pages,
            homePageIndex = safeHomeIndex,
        )
    }

    fun resolveHomePageIndex(storedIndex: Int, pageCount: Int): Int {
        if (pageCount <= 0) return 0
        return storedIndex.coerceIn(0, pageCount - 1)
    }
}

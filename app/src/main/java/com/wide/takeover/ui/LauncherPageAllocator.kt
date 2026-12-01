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
 * A conventional home screen: installed apps are never auto-pinned. The workspace is
 * populated only by the package -> page assignments explicitly saved by the user.
 */
object LauncherPageAllocator {
    fun allocate(
        allApps: List<LaunchableAppEntry>,
        requestedHomePageIndex: Int = AppConfig.LAUNCHER_HOME_PAGE_DEFAULT,
        pageCount: Int = 3,
        pinnedAppPages: Map<String, Int> = emptyMap(),
    ): LauncherLayoutPlan {
        val safePageCount = pageCount.coerceIn(1, 7)
        val sortedApps = allApps.sortedBy { it.label.lowercase() }
        val pages = List(safePageCount) { pageIndex ->
            sortedApps.filter { entry ->
                val pinnedPage = pinnedAppPages[entry.packageName] ?: return@filter false
                pinnedPage.coerceIn(0, safePageCount - 1) == pageIndex
            }
        }
        return LauncherLayoutPlan(
            dockApps = emptyList(),
            pages = pages,
            homePageIndex = resolveHomePageIndex(requestedHomePageIndex, safePageCount),
        )
    }

    fun resolveHomePageIndex(storedIndex: Int, pageCount: Int): Int {
        if (pageCount <= 0) return 0
        return storedIndex.coerceIn(0, pageCount - 1)
    }
}

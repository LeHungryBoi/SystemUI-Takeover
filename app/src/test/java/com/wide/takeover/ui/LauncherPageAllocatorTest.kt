package com.wide.takeover.ui

import com.wide.takeover.config.AppConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherPageAllocatorTest {

    @Test
    fun allocateDefaultsToSecondPageAsHomeEvenForEmptyOrTinyLists() {
        val emptyPlan = LauncherPageAllocator.allocate(emptyList())
        assertEquals(AppConfig.LAUNCHER_HOME_PAGE_DEFAULT, emptyPlan.homePageIndex)
        assertEquals(1, emptyPlan.homePageIndex)
        assertTrue(emptyPlan.pages.size >= 2)
        assertTrue(emptyPlan.dockApps.isEmpty())

        val fiveApps = listOf("Zulu", "Alpha", "Echo", "Charlie", "Bravo")
            .map { name -> LaunchableAppEntry("com.app.${name.lowercase()}", "Main", name) }
        val smallPlan = LauncherPageAllocator.allocate(fiveApps)
        assertEquals(4, smallPlan.dockApps.size)
        assertEquals(listOf("Alpha", "Bravo", "Charlie", "Echo"), smallPlan.dockApps.map { it.label })
        assertEquals(2, smallPlan.pages.size)
        assertEquals(1, smallPlan.homePageIndex)
        assertEquals(listOf("Zulu"), smallPlan.pages[1].map { it.label })
    }

    @Test
    fun allocateDistributesDockAndChunksPagesAlphabetically() {
        val entries = (1..25).map { idx ->
            LaunchableAppEntry(
                packageName = "com.test.app$idx",
                activityName = "MainActivity",
                label = "App ${idx.toString().padStart(2, '0')}",
            )
        }.reversed()

        val plan = LauncherPageAllocator.allocate(
            allApps = entries,
            requestedHomePageIndex = 1,
            dockSize = 4,
            pageCapacity = 16,
        )

        assertEquals(4, plan.dockApps.size)
        assertEquals(listOf("App 01", "App 02", "App 03", "App 04"), plan.dockApps.map { it.label })
        assertEquals(2, plan.pages.size)
        assertEquals(16, plan.pages[0].size)
        assertEquals(5, plan.pages[1].size)
        assertEquals(1, plan.homePageIndex)
    }

    @Test
    fun resolveHomePageIndexClampsOutOfRangeValues() {
        assertEquals(0, LauncherPageAllocator.resolveHomePageIndex(3, pageCount = 0))
        assertEquals(0, LauncherPageAllocator.resolveHomePageIndex(-2, pageCount = 3))
        assertEquals(2, LauncherPageAllocator.resolveHomePageIndex(10, pageCount = 3))
        assertEquals(1, LauncherPageAllocator.resolveHomePageIndex(1, pageCount = 3))
    }
}

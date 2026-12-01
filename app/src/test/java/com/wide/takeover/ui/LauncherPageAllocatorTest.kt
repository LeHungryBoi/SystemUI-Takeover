package com.wide.takeover.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherPageAllocatorTest {
    private fun app(packageName: String, label: String = packageName) =
        LaunchableAppEntry(packageName, "$packageName.Main", label)

    @Test
    fun allocateStartsWithAnEmptyWorkspaceAndNoDock() {
        val apps = listOf(app("pkg.a"), app("pkg.b"), app("pkg.c"))
        val result = LauncherPageAllocator.allocate(
            allApps = apps,
            requestedHomePageIndex = 1,
            pageCount = 3,
        )

        assertTrue(result.dockApps.isEmpty())
        assertEquals(3, result.pages.size)
        assertTrue(result.pages.all { it.isEmpty() })
        assertEquals(1, result.homePageIndex)
    }

    @Test
    fun allocateOnlyPlacesAppsThatWereExplicitlyPinned() {
        val apps = listOf(app("pkg.c", "Charlie"), app("pkg.a", "Alpha"), app("pkg.b", "Bravo"))
        val result = LauncherPageAllocator.allocate(
            allApps = apps,
            requestedHomePageIndex = 2,
            pageCount = 3,
            pinnedAppPages = mapOf("pkg.a" to 0, "pkg.c" to 2, "pkg.missing" to 1),
        )

        assertEquals(listOf("pkg.a"), result.pages[0].map { it.packageName })
        assertTrue(result.pages[1].isEmpty())
        assertEquals(listOf("pkg.c"), result.pages[2].map { it.packageName })
        assertEquals(2, result.homePageIndex)
        assertTrue(result.dockApps.isEmpty())
    }

    @Test
    fun allocationClampsPinnedPageAndHomePageCounts() {
        val apps = listOf(app("pkg.a"))
        val result = LauncherPageAllocator.allocate(
            allApps = apps,
            requestedHomePageIndex = 8,
            pageCount = 20,
            pinnedAppPages = mapOf("pkg.a" to 6),
        )

        assertEquals(7, result.pages.size)
        assertEquals(6, result.homePageIndex)
        assertEquals(listOf("pkg.a"), result.pages[6].map { it.packageName })
    }

    @Test
    fun persistedPinsAreKeptVisibleWhenPageCountShrinks() {
        val result = LauncherPageAllocator.allocate(
            allApps = listOf(app("pkg.a")),
            pageCount = 2,
            pinnedAppPages = mapOf("pkg.a" to 6),
        )
        assertEquals(listOf("pkg.a"), result.pages[1].map { it.packageName })
    }

    @Test
    fun resolveHomePageIndexClampsToAvailablePages() {
        assertEquals(0, LauncherPageAllocator.resolveHomePageIndex(-1, 3))
        assertEquals(2, LauncherPageAllocator.resolveHomePageIndex(9, 3))
        assertEquals(0, LauncherPageAllocator.resolveHomePageIndex(9, 0))
    }
}

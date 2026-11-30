package com.wide.takeover.recents

import com.wide.takeover.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentTaskFilterTest {

    @Test
    fun filtersLaunchersSelfSwitchersInvalidIdsAndDuplicates() {
        val raw = listOf(
            RawRecentTask(-1, "com.invalid", "A", "Invalid", 10L),
            RawRecentTask(1, "com.android.launcher3", "Launcher", "Home", 20L),
            RawRecentTask(2, BuildConfig.APPLICATION_ID, "${BuildConfig.APPLICATION_ID}.ui.CustomRecentsActivity", "Custom Recents", 30L),
            RawRecentTask(3, BuildConfig.APPLICATION_ID, "${BuildConfig.APPLICATION_ID}.ui.DummyTakeoverActivity", "Takeover", 40L),
            RawRecentTask(4, "com.example.browser", "com.example.browser.Main", "Browser", 50L),
            RawRecentTask(4, "com.example.browser", "com.example.browser.Main", "Browser", 50L),
            RawRecentTask(5, BuildConfig.APPLICATION_ID, "${BuildConfig.APPLICATION_ID}.ui.MainActivity", "Takeover Settings", 60L),
            RawRecentTask(6, "com.example.notes", "com.example.notes.Edit", "", 70L),
        )

        val result = RecentTaskFilter.filterTasks(
            rawTasks = raw,
            homePackages = setOf("com.android.launcher3"),
        )

        assertEquals(3, result.size)
        assertEquals(4, result[0].taskId)
        assertTrue(result[0].isCurrentTask)
        assertEquals("Browser", result[0].label)

        assertEquals(5, result[1].taskId)
        assertFalse(result[1].isCurrentTask)

        assertEquals(6, result[2].taskId)
        assertEquals("com.example.notes", result[2].label)
        assertFalse(result[2].isCurrentTask)
    }
}

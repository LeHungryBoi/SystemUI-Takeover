package com.wide.takeover.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigContractTest {
    @Test
    fun edgeZonesStayCompatibleWithHookSnapshotKeys() {
        assertEquals(16, AppConfig.ZONES.size)
        assertEquals("left", AppConfig.fallbackEdgeZone("left_mid"))
        assertEquals("right", AppConfig.fallbackEdgeZone("right_bottom"))
        assertEquals("top", AppConfig.fallbackEdgeZone("top_mid"))
        assertEquals("bottom", AppConfig.fallbackEdgeZone("bottom_right"))
    }

    @Test
    fun uiThemeKeysAreUiOnlyPreferences() {
        assertEquals("ui_accent", AppConfig.UI_ACCENT)
        assertEquals("ui_dark_mode", AppConfig.UI_DARK_MODE)
        assertEquals("ui_density", AppConfig.UI_DENSITY)
        assertTrue(AppConfig.GESTURES.contains("swipe_left"))
        assertTrue(AppConfig.GESTURES.contains("swipe_right"))
    }

    @Test
    fun actionKeysCanBeMappedBackToRuntimeEnableFlags() {
        assertEquals("right_mid" to "swipe_left", AppConfig.gestureActionParts("right_mid_swipe_left"))
        assertEquals(24 to "double_click", AppConfig.keyActionParts("key_24_double_click"))
        assertTrue(AppConfig.isActiveActionValue("back"))
        assertEquals(null, AppConfig.gestureActionParts("right_mid_swipe_left_label"))
        assertEquals(null, AppConfig.keyActionParts("key_24_double_click_label"))
    }

    @Test
    fun triggerConditionKeysAreRuntimeHookKeys() {
        val keys = listOf(
            AppConfig.GESTURES_TRIGGER_LOCKED,
            AppConfig.KEYS_TRIGGER_SCREEN_OFF,
            AppConfig.KEYS_TRIGGER_LOCKED,
            AppConfig.AUTO_UPDATE_CHECK,
        )
        keys.forEach { key ->
            assertTrue("Expected $key to be exported to hook snapshot", HookConfigSnapshot.isHookRuntimeKey(key))
        }
    }

    @Test
    fun takeoverDefaultBindingKeysAreRuntimeSnapshotKeys() {
        val actionKey = AppConfig.gestureAction("bottom", "swipe_up")
        val labelKey = AppConfig.gestureActionLabel("bottom", "swipe_up")
        val zoneKey = AppConfig.zoneEnabled("bottom")

        assertEquals("bottom" to "swipe_up", AppConfig.gestureActionParts(actionKey))
        assertTrue(AppConfig.isActiveActionValue(AppConfig.DUMMY_TAKEOVER_ACTION))
        assertTrue(AppConfig.isActiveActionValue(AppConfig.CUSTOM_RECENTS_ACTION))
        assertTrue(HookConfigSnapshot.isHookRuntimeKey(actionKey))
        assertTrue(HookConfigSnapshot.isHookRuntimeKey(zoneKey))
        assertTrue(HookConfigSnapshot.isHookRuntimeKey(AppConfig.GESTURES_ENABLED))
        assertEquals(false, HookConfigSnapshot.isHookRuntimeKey(labelKey))
    }
}

package com.wide.takeover.config

object AppConfig {
    const val PREFS_NAME = "config"

    // Top-level flags
    const val GESTURES_ENABLED = "gestures_enabled"
    const val KEYS_ENABLED = "keys_enabled"
    const val GESTURES_TRIGGER_LOCKED = "gestures_trigger_locked"
    const val KEYS_TRIGGER_SCREEN_OFF = "keys_trigger_screen_off"
    const val KEYS_TRIGGER_LOCKED = "keys_trigger_locked"
    const val DEBUG_MATRIX = "debug_matrix_enabled"
    const val FREEZER_APP_LIST = "freezer_app_list"
    const val HAS_MIGRATED_FREEZER_LIST = "has_migrated_freezer_list"
    const val HAS_BOOTSTRAPPED_TAKEOVER = "has_bootstrapped_takeover"
    const val THEME_PRESET = "theme_preset"
    const val THEME_CUSTOM_COLOR = "theme_custom_color"
    const val UI_ACCENT = "ui_accent"
    const val UI_DARK_MODE = "ui_dark_mode"
    const val UI_DENSITY = "ui_density"
    const val HAPTIC_FEEDBACK = "haptic_feedback_enabled"
    const val LONG_SWIPE_BACK_ENABLED = "long_swipe_back_enabled"
    const val LONG_SWIPE_BACK_THRESHOLD_PERCENT = "long_swipe_back_threshold_percent"
    const val LONG_SWIPE_BACK_ACTION = "long_swipe_back_action"
    const val RECENTS_ARROW_FEEDBACK_ENABLED = "recents_arrow_feedback_enabled"
    const val RECENTS_ARROW_TRIGGER_HEIGHT_PERCENT = "recents_arrow_trigger_height_percent"
    const val LONG_SWIPE_THRESHOLD_DEFAULT = 80
    const val RECENTS_ARROW_TRIGGER_DEFAULT = 20
    const val HAPTIC_FEEDBACK_TYPE = "haptic_feedback_type"
    const val GESTURE_EXECUTE_ON_RELEASE = "gesture_execute_on_release"
    const val AUTO_UPDATE_CHECK = "auto_update_check"
    const val EDGE_LIGHTING_ENABLED = "edge_lighting_enabled"
    const val EDGE_LIGHTING_AUTO_COLOR = "edge_lighting_auto_color"
    const val EDGE_LIGHTING_COLOR = "edge_lighting_color"
    const val EDGE_LIGHTING_WIDTH_DP = "edge_lighting_width_dp"
    const val EDGE_LIGHTING_DURATION_MS = "edge_lighting_duration_ms"
    const val EDGE_LIGHTING_ALPHA = "edge_lighting_alpha"
    const val EDGE_LIGHTING_APP_LIST = "edge_lighting_app_list"
    const val EDGE_LIGHTING_EFFECT = "edge_lighting_effect"
    const val EDGE_LIGHTING_EFFECT_BASIC = "basic"
    const val EDGE_LIGHTING_EFFECT_BREATHING = "breathing"
    const val EDGE_LIGHTING_EFFECT_FLOW = "flow"
    const val EDGE_LIGHTING_EFFECT_MULTICOLOR = "multicolor"
    const val EDGE_LIGHTING_EFFECT_SPOTLIGHT = "spotlight"
    const val EDGE_LIGHTING_EFFECT_ECLIPSE = "eclipse"
    const val EDGE_LIGHTING_EFFECT_ECHO = "echo"
    const val EDGE_LIGHTING_EFFECT_COMET = "comet"
    const val EDGE_LIGHTING_EFFECT_RIPPLE = "ripple"
    const val FLUID_EFFECT_ENABLED = "fluid_effect_enabled"
    const val FLUID_EFFECT_COLOR = "fluid_effect_color"
    const val FLUID_EFFECT_COLOR_LEFT = "fluid_effect_color_left"
    const val FLUID_EFFECT_COLOR_RIGHT = "fluid_effect_color_right"
    const val FLUID_EFFECT_COLOR_TOP = "fluid_effect_color_top"
    const val FLUID_EFFECT_COLOR_BOTTOM = "fluid_effect_color_bottom"
    const val FLUID_EFFECT_SIZE = "fluid_effect_size"
    const val FLUID_EFFECT_ALPHA = "fluid_effect_alpha"
    const val FLUID_EFFECT_SIZE_DEFAULT = 63

    const val APP_TRANSITION_SCALE_ROTATE_ENABLED = "app_transition_scale_rotate_enabled"
    const val APP_TRANSITION_ROTATION_DEGREES = "app_transition_rotation_degrees"
    const val APP_TRANSITION_DURATION_MS = "app_transition_duration_ms"
    const val APP_TRANSITION_CLOSE_INNER_SCALE = "app_close_inner_scale"
    const val APP_TRANSITION_CLOSE_INNER_SCALE_DEFAULT = 0.85f
    const val APP_TRANSITION_STYLE = "app_transition_style"
    const val APP_TRANSITION_STYLE_DEFAULT = "default"
    const val APP_TRANSITION_STYLE_CLASSIC = "classic"
    const val APP_TRANSITION_STYLE_WINDOWS_PHONE = "windows_phone"
    const val APP_TRANSITION_STYLE_IPHONE = "iphone"
    const val APP_TRANSITION_STYLE_SEAMLESS_MORPH = "seamless_morph"
    const val APP_TRANSITION_ROTATION_DEFAULT = 45f
    /** Reference duration at which ink/auxiliary timings were originally authored. */
    const val APP_TRANSITION_DURATION_BASE_MS = 380L
    const val APP_TRANSITION_DURATION_LEGACY_DEFAULT_MS = 380L
    const val APP_TRANSITION_DURATION_DEFAULT_MS = 280L
    const val LAUNCHER_HOME_PAGE_INDEX = "launcher_home_page_index"
    const val LAUNCHER_PINNED_APPS = "launcher_pinned_apps"
    const val LAUNCHER_HOME_PAGE_DEFAULT = 1

    const val HAPTIC_FEEDBACK_TYPE_CLICK = "click"
    const val HAPTIC_FEEDBACK_TYPE_TICK = "tick"
    const val HAPTIC_FEEDBACK_TYPE_HEAVY_CLICK = "heavy_click"
    const val HAPTIC_FEEDBACK_TYPE_DOUBLE_CLICK = "double_click"

    const val CUSTOM_PANEL_ACTION = "custom_panel"
    const val QUICK_SETTINGS_PANEL_ACTION = "quick_settings_panel"
    const val NATIVE_QUICK_SETTINGS_ACTION = "quick_settings"
    const val TAKEOVER_SHADE_ACTION = "takeover_shade"
    const val TAKEOVER_NOTIFICATIONS_ACTION = "takeover_notifications"
    const val TAKEOVER_QUICK_SETTINGS_ACTION = "takeover_quick_settings"
    const val SIDE_BAR_LEFT_ACTION = "side_bar:left"
    const val SIDE_BAR_RIGHT_ACTION = "side_bar:right"
    const val CUSTOM_PANEL_ROWS = 4
    const val CUSTOM_PANEL_COLUMNS = 4
    const val SIDE_BAR_SLOTS = 7
    const val CUSTOM_PANEL_COLOR = "custom_panel_color"
    const val SIDE_BAR_LEFT_COLOR = "side_bar_left_color"
    const val SIDE_BAR_RIGHT_COLOR = "side_bar_right_color"

    val ZONES = listOf(
        "left_top",
        "left_mid",
        "left_bottom",
        "left",
        "right_top",
        "right_mid",
        "right_bottom",
        "right",
        "top_left",
        "top_mid",
        "top_right",
        "top",
        "bottom_left",
        "bottom_mid",
        "bottom_right",
        "bottom",
    )
    val GESTURES = listOf("click", "double_click", "long_press", "swipe_up", "swipe_down", "swipe_left", "swipe_right")
    val KEY_TRIGGERS = listOf("click", "double_click", "long_press")

    const val SUB_GESTURE_ACTION = "sub_gesture"
    const val GESTURE_POINTER_ACTION = "gesture_pointer"
    val SUB_GESTURE_DIRECTIONS = listOf("hold", "swipe_left", "swipe_right", "swipe_up", "swipe_down")

    fun subGestureChildKey(parentKey: String, direction: String) = "${parentKey}_sub_${direction}"

    const val PIE_ACTION = "pie"
    const val PARTIAL_SCREENSHOT_ACTION = "partial_screenshot"
    const val TOGGLE_IMMERSIVE_MODE_ACTION = "toggle_immersive_mode"
    const val TAKEOVER_GESTURE_MODE_ENABLED = "takeover_gesture_mode_enabled"
    const val GESTURE_MODE_PILL_ENABLED = "gesture_mode_pill_enabled"
    const val DUMMY_TAKEOVER_ACTION = "dummy_takeover"
    const val CUSTOM_RECENTS_ACTION = "custom_recents"
    const val PIE_RINGS = 2
    const val PIE_SLOTS_PER_RING = 6
    const val PIE_SIZE_SCALE = "pie_size_scale"
    const val PIE_COLOR = "pie_color"
    const val PIE_SIZE_SCALE_DEFAULT = 1.0f
    val PIE_EDGES = listOf("left", "right", "top", "bottom")

    fun pieSlot(edge: String, ring: Int, slot: Int) = "pie_${edge}_ring${ring}_slot${slot}"
    fun pieSlotLabel(edge: String, ring: Int, slot: Int) = "pie_${edge}_ring${ring}_slot${slot}_label"

    fun zoneEnabled(zone: String) = "zone_enabled_$zone"
    fun gestureAction(zone: String, gesture: String) = "${zone}_${gesture}"
    fun gestureActionLabel(zone: String, gesture: String) = "${zone}_${gesture}_label"
    fun keyEnabled(keyCode: Int) = "key_enabled_$keyCode"
    fun keyAction(keyCode: Int, trigger: String) = "key_${keyCode}_$trigger"
    fun keyActionLabel(keyCode: Int, trigger: String) = "key_${keyCode}_${trigger}_label"
    fun customPanelSlot(row: Int, column: Int) = "custom_panel_${row}_${column}"
    fun customPanelSlotTitle(row: Int, column: Int) = "custom_panel_${row}_${column}_title"
    fun sideBarSlot(side: String, index: Int) = "side_bar_${side}_$index"
    fun sideBarSlotTitle(side: String, index: Int) = "side_bar_${side}_${index}_title"

    const val DEFAULT_SPLIT_FIRST_PERCENT = 33
    const val DEFAULT_SPLIT_SECOND_PERCENT = 66
    const val MIN_SEGMENT_PERCENT = 10
    const val DEFAULT_THICKNESS_DP = 16
    const val MIN_THICKNESS_DP = 8
    const val MAX_THICKNESS_DP = 32

    fun zoneSplitFirstPercentKey(edge: String) = "zone_split_${edge}_first_percent"
    fun zoneSplitSecondPercentKey(edge: String) = "zone_split_${edge}_second_percent"
    fun zoneThicknessKey(zone: String) = "zone_thickness_${zone}_dp"

    fun fallbackEdgeZone(zone: String): String? =
        when (zone) {
            "left_top", "left_mid", "left_bottom" -> "left"
            "right_top", "right_mid", "right_bottom" -> "right"
            "top_left", "top_mid", "top_right" -> "top"
            "bottom_left", "bottom_mid", "bottom_right" -> "bottom"
            else -> null
        }

    fun isActiveActionValue(value: String): Boolean =
        value.isNotBlank() && value != "none"

    fun gestureActionParts(key: String): Pair<String, String>? {
        val gesture = GESTURES.sortedByDescending(String::length)
            .firstOrNull { key.endsWith("_$it") }
            ?: return null
        val zone = key.removeSuffix("_$gesture")
        return if (zone in ZONES) zone to gesture else null
    }

    fun keyActionParts(key: String): Pair<Int, String>? {
        if (!key.startsWith("key_")) return null
        val trigger = KEY_TRIGGERS.sortedByDescending(String::length)
            .firstOrNull { key.endsWith("_$it") }
            ?: return null
        val keyCode = key
            .removePrefix("key_")
            .removeSuffix("_$trigger")
            .toIntOrNull()
            ?: return null
        return keyCode to trigger
    }
}

package com.wide.takeover.hook

import com.wide.takeover.config.AppConfig

internal object LockscreenActionPolicy {
    fun requiresUnlock(action: String): Boolean = when {
        action == "home" -> true
        action == "recent" || action == "recents" -> true
        action == "kill_app" -> true
        action == "prev_app" || action == "next_app" -> true
        action == "clipboard" || action == "universal_copy" -> true
        action == AppConfig.DUMMY_TAKEOVER_ACTION -> true
        action == AppConfig.CUSTOM_RECENTS_ACTION -> true
        action.startsWith("fast_scroll:") -> true
        action.startsWith("launch_app:") -> true
        else -> false
    }
}

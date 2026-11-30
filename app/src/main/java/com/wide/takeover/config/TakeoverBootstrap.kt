package com.wide.takeover.config

import android.content.Context
import com.wide.takeover.R
import java.util.concurrent.atomic.AtomicBoolean

object TakeoverBootstrap {
    private val started = AtomicBoolean(false)

    fun ensureBootstrapped(context: Context) {
        val appContext = context.applicationContext ?: context
        if (appContext.getConfigBool(AppConfig.HAS_BOOTSTRAPPED_TAKEOVER)) return
        if (!started.compareAndSet(false, true)) return

        try {
            if (appContext.getConfigBool(AppConfig.HAS_BOOTSTRAPPED_TAKEOVER)) return

            val prefs = appContext.configPrefs()
            val actionKey = AppConfig.gestureAction("bottom", "swipe_up")
            val labelKey = AppConfig.gestureActionLabel("bottom", "swipe_up")
            val bottomEnabledKey = AppConfig.zoneEnabled("bottom")

            val entries = mutableListOf(
                AppConfig.HAS_BOOTSTRAPPED_TAKEOVER to true.toString(),
            )
            if (!prefs.contains(AppConfig.GESTURES_ENABLED)) {
                entries += AppConfig.GESTURES_ENABLED to true.toString()
            }
            if (!prefs.contains(bottomEnabledKey)) {
                entries += bottomEnabledKey to true.toString()
            }
            if (!prefs.contains(actionKey)) {
                entries += actionKey to AppConfig.DUMMY_TAKEOVER_ACTION
                entries += labelKey to appContext.getString(R.string.action_dummy_takeover)
            }

            appContext.putConfigsSync(*entries.toTypedArray())
        } finally {
            started.set(false)
        }
    }
}

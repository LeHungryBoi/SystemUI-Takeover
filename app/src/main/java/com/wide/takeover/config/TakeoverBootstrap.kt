package com.wide.takeover.config

import android.content.Context
import com.wide.takeover.R
import java.util.concurrent.atomic.AtomicBoolean

object TakeoverBootstrap {
    private val started = AtomicBoolean(false)
    private const val HAS_MIGRATED_FAST_TRANSITION = "has_migrated_fast_transition_duration"

    fun ensureBootstrapped(context: Context) {
        val appContext = context.applicationContext ?: context
        migrateFastTransitionDuration(appContext)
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

    /** One-time bump of the old 380 ms default to the faster 280 ms default. */
    private fun migrateFastTransitionDuration(context: Context) {
        val prefs = context.configPrefs()
        if (prefs.contains(HAS_MIGRATED_FAST_TRANSITION)) return
        val entries = mutableListOf(HAS_MIGRATED_FAST_TRANSITION to true.toString())
        val storedDuration = prefs.getString(AppConfig.APP_TRANSITION_DURATION_MS, null)
        if (storedDuration == AppConfig.APP_TRANSITION_DURATION_LEGACY_DEFAULT_MS.toString()) {
            entries += AppConfig.APP_TRANSITION_DURATION_MS to AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS.toString()
        }
        context.putConfigsSync(*entries.toTypedArray())
    }
}

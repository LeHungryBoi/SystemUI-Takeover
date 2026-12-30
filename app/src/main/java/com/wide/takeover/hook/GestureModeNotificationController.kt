package com.wide.takeover.hook

import android.os.Handler
import android.os.Looper
import com.wide.takeover.config.AppConfig

/**
 * Headless takeover gesture-mode state holder in system_server.
 *
 * The old on-screen floating pill is gone; the persistent notification is owned by the app
 * process (see `GestureModeNotificationManager`) and toggles `takeover_gesture_mode_enabled`
 * through the normal config sync broadcast. This controller only mirrors that config value
 * inside system_server and notifies listeners (gesture gating / zone overlay visibility).
 */
internal class GestureModeNotificationController(
    private val resolveConfig: (String, String) -> String,
    private val reloadConfig: () -> Unit,
    private val onModeChanged: (enabled: Boolean, userInitiated: Boolean) -> Unit,
    private val onPollTick: (modeEnabled: Boolean) -> Unit = {},
    private val log: (String) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val startLock = Any()
    @Volatile private var started = false
    @Volatile private var takeoverModeEnabled: Boolean =
        resolveConfig(AppConfig.TAKEOVER_GESTURE_MODE_ENABLED, "true") != "false"

    private val pollRunnable = object : Runnable {
        override fun run() {
            runCatching {
                reloadConfig()
                refreshModeFromConfig()
                onPollTick(takeoverModeEnabled)
            }
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    fun start() {
        if (started) return
        synchronized(startLock) {
            if (started) return
            started = true
        }
        mainHandler.post {
            runCatching {
                refreshModeFromConfig(forceNotify = true)
                onPollTick(takeoverModeEnabled)
                mainHandler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
                log("GestureModeState started mode=$takeoverModeEnabled")
            }.onFailure { log("GestureModeState init failed: ${it.message}") }
        }
    }

    fun onConfigChanged() {
        if (!started) return
        mainHandler.post {
            runCatching {
                refreshModeFromConfig()
                onPollTick(takeoverModeEnabled)
            }
        }
    }

    fun isTakeoverModeEnabled(): Boolean = takeoverModeEnabled

    private fun refreshModeFromConfig(forceNotify: Boolean = false) {
        val enabled = resolveConfig(AppConfig.TAKEOVER_GESTURE_MODE_ENABLED, "true") != "false"
        if (enabled != takeoverModeEnabled || forceNotify) {
            takeoverModeEnabled = enabled
            runCatching { onModeChanged(enabled, false) }
        }
    }

    private companion object {
        const val POLL_INTERVAL_MS = 1200L
    }
}

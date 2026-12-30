package com.wide.takeover.config

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wide.takeover.service.GestureModeNotificationManager
import com.wide.takeover.service.UpdateCheckJobService
import com.wide.takeover.utils.UpdateNotificationManager

class ConfigSnapshotReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                TakeoverBootstrap.ensureBootstrapped(context)
                context.broadcastFullConfigSnapshot()
                GestureModeNotificationManager.sync(context)
                UpdateCheckJobService.syncSchedule(context)
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                TakeoverBootstrap.ensureBootstrapped(context)
                context.broadcastFullConfigSnapshot()
                GestureModeNotificationManager.sync(context)
                UpdateCheckJobService.syncSchedule(context)
                UpdateNotificationManager.cancelStaleAppNotification(context)
            }
            HookConfigSnapshot.ACTION_CONFIG_SNAPSHOT_REQUEST -> context.broadcastFullConfigSnapshot()
            HookConfigSnapshot.ACTION_CONFIG_CHANGED -> {
                if (!intent.getBooleanExtra(EXTRA_FROM_GESTURE_PILL, false)) return
                val keys = intent.getStringArrayExtra(HookConfigSnapshot.EXTRA_KEYS) ?: return
                val values = intent.getStringArrayExtra(HookConfigSnapshot.EXTRA_VALUES) ?: return
                if (keys.size != values.size) return
                context.configPrefs().edit().apply {
                    keys.forEachIndexed { index, key -> putString(key, values[index]) }
                }.apply()
                HookConfigSnapshot.writeFromPreferences(context)
            }
            HookConfigSnapshot.ACTION_HOOK_STATUS_RESPONSE -> {
                val activeAt = intent.getLongExtra(HookConfigSnapshot.EXTRA_HOOK_ACTIVE_AT, 0L)
                if (activeAt > 0L) {
                    ModuleActivationState.markActive(context, activeAt)
                }
            }
        }
    }

    companion object {
        const val EXTRA_FROM_GESTURE_PILL = "from_gesture_mode_pill"
    }
}

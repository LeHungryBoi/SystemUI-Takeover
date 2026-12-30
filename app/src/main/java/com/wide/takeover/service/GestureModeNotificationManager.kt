package com.wide.takeover.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.wide.takeover.R
import com.wide.takeover.config.AppConfig
import com.wide.takeover.config.HookConfigSnapshot
import com.wide.takeover.config.getConfigBool
import com.wide.takeover.config.putConfig
import com.wide.takeover.ui.MainActivity

/**
 * Persistent (ongoing) notification that toggles Takeover gesture interception.
 * Replaces the old floating overlay pill; the app owns the notification so it appears
 * under Takeover with its own icon, and the action updates the shared config snapshot.
 */
object GestureModeNotificationManager {
    private const val CHANNEL_ID = "takeover_gesture_mode"
    private const val NOTIFICATION_ID = 7395
    private const val REQUEST_CODE_TOGGLE = 73950
    private const val REQUEST_CODE_OPEN = 73951

    fun sync(context: Context) {
        val appContext = context.applicationContext ?: context
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        val enabledByConfig = appContext.getConfigBool(AppConfig.GESTURE_MODE_PILL_ENABLED, true)
        if (!enabledByConfig || !canPostNotifications(appContext, nm)) {
            runCatching { nm.cancel(NOTIFICATION_ID) }
            return
        }
        runCatching {
            ensureChannel(nm)
            nm.notify(NOTIFICATION_ID, buildNotification(appContext))
        }
    }

    fun toggle(context: Context) {
        val appContext = context.applicationContext ?: context
        val current = appContext.getConfigBool(AppConfig.TAKEOVER_GESTURE_MODE_ENABLED, true)
        appContext.putConfig(AppConfig.TAKEOVER_GESTURE_MODE_ENABLED, !current)
        sync(appContext)
    }

    private fun canPostNotifications(context: Context, nm: NotificationManager): Boolean {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        return granted && nm.areNotificationsEnabled()
    }

    private fun buildNotification(context: Context): Notification {
        val enabled = context.getConfigBool(AppConfig.TAKEOVER_GESTURE_MODE_ENABLED, true)
        val toggleIntent = Intent(HookConfigSnapshot.ACTION_TOGGLE_GESTURE_MODE).apply {
            component = ComponentName(context, GestureModeToggleReceiver::class.java)
        }
        val togglePendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_TOGGLE,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val actionLabel = if (enabled) "关闭手势接管" else "开启手势接管"
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle("Takeover 手势接管")
            .setContentText(
                if (enabled) "已开启 · 点按钮暂时交还原生手势" else "已关闭 · 点按钮恢复手势接管",
            )
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setLocalOnly(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(null, actionLabel, togglePendingIntent).build())
            .build()
    }

    private fun ensureChannel(nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Takeover 手势接管",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }
}

class GestureModeToggleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == HookConfigSnapshot.ACTION_TOGGLE_GESTURE_MODE) {
            GestureModeNotificationManager.toggle(context)
        }
    }
}

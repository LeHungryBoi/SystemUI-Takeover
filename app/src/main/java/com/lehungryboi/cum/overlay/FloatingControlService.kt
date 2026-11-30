package com.lehungryboi.cum.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.lehungryboi.cum.MainActivity
import com.lehungryboi.cum.config.GestureConfigStore

class FloatingControlService : Service() {
    private var windowManager: WindowManager? = null
    private var overlayRoot: LinearLayout? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification())
        if (overlayRoot == null) showOverlay()
        return START_STICKY
    }

    override fun onDestroy() {
        overlayRoot?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        overlayRoot = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun showOverlay() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBackground(Color.rgb(29, 34, 45), dp(18).toFloat())
            elevation = dp(8).toFloat()
        }

        val heading = TextView(this).apply {
            text = "CuM controls"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        panel.addView(heading)

        var suppressToggleCallback = false
        val gestureToggle = Switch(this).apply {
            text = "Intercept system gesture"
            textSize = 14f
            setTextColor(Color.WHITE)
            isChecked = GestureConfigStore.isEnabled(this@FloatingControlService)
        }
        val toggleParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = dp(10)
        }
        panel.addView(gestureToggle, toggleParams)

        val hint = TextView(this).apply {
            text = "When enabled, swipe up from the bottom edge to open the dummy Recents screen."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(8), 0, 0)
        }
        panel.addView(hint)

        gestureToggle.setOnCheckedChangeListener { button, enabled ->
            if (suppressToggleCallback) return@setOnCheckedChangeListener
            if (!GestureConfigStore.write(this, enabled)) {
                suppressToggleCallback = true
                button.isChecked = !enabled
                suppressToggleCallback = false
                Toast.makeText(this, "Could not save gesture setting", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    this,
                    if (enabled) "System gesture interception enabled" else "System gesture interception disabled",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }

        val bubble = TextView(this).apply {
            text = "CM"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = "Open CuM controls"
            background = roundedBackground(Color.rgb(67, 100, 170), dp(28).toFloat(), circular = true)
            elevation = dp(10).toFloat()
            setOnClickListener {
                panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }

        val bubbleParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply {
            topMargin = dp(8)
        }
        root.addView(panel, LinearLayout.LayoutParams(dp(256), LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(bubble, bubbleParams)

        val windowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(10)
        }

        wm.addView(root, windowParams)
        overlayRoot = root
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "CuM floating controls",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("CuM floating controls active")
            .setContentText("Tap the floating button to configure gesture interception.")
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
    }

    private fun roundedBackground(
        color: Int,
        radius: Float,
        circular: Boolean = false,
    ) = GradientDrawable().apply {
        shape = if (circular) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
        setColor(color)
        if (!circular) cornerRadius = radius
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val CHANNEL_ID = "cum_floating_controls"
        const val NOTIFICATION_ID = 82
    }
}

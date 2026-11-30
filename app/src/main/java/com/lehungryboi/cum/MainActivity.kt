package com.lehungryboi.cum

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.lehungryboi.cum.config.GestureConfigStore
import com.lehungryboi.cum.overlay.FloatingControlService

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var showButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(28), dp(24), dp(28))
            setBackgroundColor(Color.rgb(16, 19, 26))
        }

        val title = TextView(this).apply {
            text = "CuM"
            textSize = 30f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "System gesture interception prototype"
            textSize = 15f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(6), 0, dp(24))
        }
        root.addView(subtitle)

        status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(210, 216, 228))
            setPadding(0, 0, 0, dp(20))
        }
        root.addView(status)

        showButton = Button(this).apply {
            text = "Show floating button"
            setOnClickListener { showFloatingButton() }
        }
        root.addView(showButton, matchWidth())

        val stopButton = Button(this).apply {
            text = "Stop floating button"
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingControlService::class.java))
                Toast.makeText(this@MainActivity, "Floating button stopped", Toast.LENGTH_SHORT).show()
            }
        }
        val stopParams = matchWidth()
        stopParams.topMargin = dp(8)
        root.addView(stopButton, stopParams)

        val note = TextView(this).apply {
            text = "Requires an Xposed-compatible framework (API 82+) with CuM enabled in the Android / System Framework scope. Reboot after changing the module scope."
            textSize = 13f
            setTextColor(Color.GRAY)
            setPadding(0, dp(24), 0, 0)
        }
        root.addView(note)

        setContentView(root)
        updateStatus()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun showFloatingButton() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName),
                ),
            )
            return
        }

        startForegroundService(Intent(this, FloatingControlService::class.java))
        Toast.makeText(this, "Floating button started", Toast.LENGTH_SHORT).show()
    }

    private fun updateStatus() {
        val overlayGranted = Settings.canDrawOverlays(this)
        val gestureEnabled = GestureConfigStore.isEnabled(this)
        status.text = buildString {
            append("Overlay permission: ")
            append(if (overlayGranted) "Granted" else "Not granted")
            append("\nIntercept system gesture: ")
            append(if (gestureEnabled) "On" else "Off")
            append("\n\nTap the floating button to open its control panel.")
        }
        showButton.text = if (overlayGranted) "Show floating button" else "Grant overlay permission"
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

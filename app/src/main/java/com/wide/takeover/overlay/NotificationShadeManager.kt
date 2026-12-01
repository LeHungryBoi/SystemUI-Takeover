package com.wide.takeover.overlay

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.wide.takeover.IShadeNotificationBridge
import com.wide.takeover.R
import com.wide.takeover.hook.ModuleRes
import com.wide.takeover.service.ShadeNotificationBridgeService
import java.util.Date
import android.text.format.DateFormat
import android.text.format.DateUtils
import kotlin.math.abs

internal object NotificationShadeManager {
    enum class Mode { COMBINED, NOTIFICATIONS, QUICK_SETTINGS }
    @Volatile private var active: ShadeWindow? = null

    @Synchronized fun show(context: Context, mode: Mode) {
        active?.dismiss()
        val window = ShadeWindow(context, mode) { if (active === it) active = null }
        active = window
        if (!window.show()) active = null
    }
    @Synchronized fun dismiss() { active?.dismiss(); active = null }
}

private class ShadeWindow(
    private val context: Context,
    private val mode: NotificationShadeManager.Mode,
    private val onClosed: (ShadeWindow) -> Unit,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val controller = QuickSettingsController(context)
    private val iconResolver = SystemQuickSettingsIconResolver(context)
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private val bounds = runCatching { wm.currentWindowMetrics.bounds }.getOrNull()
    private val screenHeight = bounds?.height() ?: context.resources.displayMetrics.heightPixels
    private val insets = runCatching { wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
        android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
    ) }.getOrNull()
    private val statusTop = insets?.top ?: dp(24)
    private val navBottom = insets?.bottom ?: dp(24)
    private val root = FrameLayout(context)
    private val notifications = LinearLayout(context)
    private val notificationList = LinearLayout(context)
    private val qsPanel = LinearLayout(context)
    private val qsContent = LinearLayout(context)
    private val qsScroll = ScrollView(context)
    private val notificationScroll = ScrollView(context)
    private val handle = TextView(context)
    private val tileViews = mutableMapOf<String, Pair<View, ImageView>>()
    private var expanded = mode == NotificationShadeManager.Mode.QUICK_SETTINGS
    private var startY = 0f
    private var dragging = false
    private var attached = false
    private var notificationBridge: IShadeNotificationBridge? = null
    private var lastNotificationSignature: String? = null
    private var bound = false
    private var state: QuickSettingsState? = null
    private var brightness: SeekBar? = null
    private var brightnessTracking = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            notificationBridge = IShadeNotificationBridge.Stub.asInterface(service)
            refreshNotifications()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            notificationBridge = null
            renderNotifications(emptyList(), false)
        }
    }
    private val poll = object : Runnable {
        override fun run() {
            if (!attached) return
            refreshNotifications()
            handler.postDelayed(this, 1200L)
        }
    }

    private data class Tile(val key: String, val label: String, val icon: QuickSettingsIcon,
        val active: (QuickSettingsState) -> Boolean, val click: () -> Unit)
    private val tiles = listOf(
        Tile("wifi", "Wi-Fi", QuickSettingsIcon.WIFI, { it.wifi }) { controller.toggleWifi() },
        Tile("bluetooth", "Bluetooth", QuickSettingsIcon.BLUETOOTH, { it.bluetooth }) { controller.toggleBluetooth() },
        Tile("airplane", "Airplane", QuickSettingsIcon.AIRPLANE, { it.airplane }) { controller.toggleAirplaneMode() },
        Tile("hotspot", "Hotspot", QuickSettingsIcon.HOTSPOT, { it.hotspot }) { controller.toggleHotspot() },
        Tile("dnd", "Do Not Disturb", QuickSettingsIcon.DO_NOT_DISTURB, { it.doNotDisturb }) { controller.toggleDoNotDisturb() },
        Tile("flashlight", "Flashlight", QuickSettingsIcon.FLASHLIGHT, { it.flashlight }) { controller.toggleFlashlight() },
        Tile("rotation", "Auto-rotate", QuickSettingsIcon.ROTATION_LOCK, { it.rotationLocked }) { controller.toggleRotationLock() },
    )

    fun show(): Boolean = runCatching {
        build()
        wm.addView(root, WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; setTitle("System UI Takeover Shade") })
        attached = true
        root.requestFocus()
        if (mode != NotificationShadeManager.Mode.QUICK_SETTINGS) bindNotifications()
        if (mode != NotificationShadeManager.Mode.NOTIFICATIONS) controller.start { s ->
            state = s
            renderTileStates(s)
            if (!brightnessTracking) brightness?.progress = (s.brightness * 100).toInt()
        }
        handler.post(poll)
        true
    }.getOrElse { dismiss(); false }

    fun dismiss() {
        if (attached) {
            attached = false
            handler.removeCallbacks(poll)
            runCatching { controller.stop() }
            runCatching { notificationBridge = null; if (bound) context.unbindService(connection) }
            bound = false
            runCatching { wm.removeView(root) }
        }
        onClosed(this)
    }

    private fun build() {
        root.setBackgroundColor(Color.TRANSPARENT)
        root.isFocusableInTouchMode = true
        root.setOnKeyListener { _, key, event ->
            if (key == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { dismiss(); true } else false
        }
        if (mode != NotificationShadeManager.Mode.QUICK_SETTINGS) buildNotifications()
        if (mode != NotificationShadeManager.Mode.NOTIFICATIONS) buildQuickSettings()
    }

    private fun buildNotifications() {
        notifications.orientation = LinearLayout.VERTICAL
        notifications.setBackgroundColor(Color.rgb(32, 19, 5))
        notifications.setPadding(dp(16), statusTop + dp(8), dp(16), navBottom + dp(8))
        val header = TextView(context).apply {
            text = DateFormat.format("HH:mm   M月d日 EEE", Date()).toString()
            setTextColor(Color.WHITE); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL; layoutParams = LinearLayout.LayoutParams(-1, dp(48))
        }
        notifications.addView(header)
        notificationList.orientation = LinearLayout.VERTICAL
        notificationScroll.isVerticalScrollBarEnabled = false
        notificationScroll.addView(notificationList)
        notifications.addView(notificationScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(notifications, FrameLayout.LayoutParams(-1, -1))
    }

    private fun bindNotifications() {
        val intent = Intent().setComponent(ComponentName("com.wide.takeover", "com.wide.takeover.service.ShadeNotificationBridgeService"))
        bound = runCatching { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) renderNotifications(emptyList(), false)
    }

    private fun refreshNotifications() {
        val bridge = notificationBridge ?: return
        val connected = runCatching { bridge.isConnected }.getOrDefault(false)
        val items = runCatching { bridge.notifications.map(::Bundle) }.getOrDefault(emptyList())
        val signature = items.joinToString("|") { "${it.getString("key")}:${it.getLong("postTime")}:${it.getString("title")}:${it.getString("text")}" }
        val nextSignature = "$connected:$signature"
        if (nextSignature != lastNotificationSignature) {
            lastNotificationSignature = nextSignature
            renderNotifications(items, connected)
        }
    }

    private fun renderNotifications(items: List<Bundle>, connected: Boolean) {
        if (mode == NotificationShadeManager.Mode.QUICK_SETTINGS) return
        notificationList.removeAllViews()
        notificationList.setPadding(0, dp(8), 0,
            if (mode == NotificationShadeManager.Mode.COMBINED) dp(232) else dp(8))
        if (!connected) {
            notificationList.addView(message("Enable Takeover's notification access to show notifications"))
            notificationList.addView(button("Open notification access settings") {
                context.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            return
        }
        if (items.isEmpty()) {
            notificationList.addView(message("No notifications"))
            return
        }
        items.filterNot { it.getBoolean("groupSummary") }.forEach { b ->
            val key = b.getString("key").orEmpty()
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Color.BLACK, 22f)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isClickable = true
                setOnClickListener { notificationBridge?.openNotification(key); dismiss() }
            }
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val icon = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                setImageDrawable(runCatching { context.packageManager.getApplicationIcon(b.getString("package").orEmpty()) }.getOrNull()
                    ?: ModuleRes.getDrawable(R.drawable.ic_notifications))
            }
            val app = TextView(context).apply {
                text = b.getString("app").orEmpty()
                setTextColor(Color.LTGRAY); textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f); setPadding(dp(10), 0, 0, 0)
            }
            val clear = TextView(context).apply {
                text = "×"; textSize = 22f; setTextColor(Color.LTGRAY)
                setPadding(dp(12), 0, dp(4), 0)
                visibility = if (b.getBoolean("clearable")) View.VISIBLE else View.GONE
                setOnClickListener { notificationBridge?.dismissNotification(key) }
            }
            head.addView(icon); head.addView(app); head.addView(clear); card.addView(head)
            card.addView(TextView(context).apply {
                text = b.getString("title").orEmpty(); setTextColor(Color.WHITE); textSize = 15f
                typeface = Typeface.DEFAULT_BOLD; maxLines = 2; setPadding(0, dp(8), 0, dp(3))
            })
            val body = b.getString("text").orEmpty()
            if (body.isNotBlank()) card.addView(TextView(context).apply {
                text = body; setTextColor(Color.LTGRAY); textSize = 13f; maxLines = 4
            })
            card.addView(TextView(context).apply {
                text = DateUtils.getRelativeTimeSpanString(b.getLong("postTime"))
                setTextColor(Color.GRAY); textSize = 10f; setPadding(0, dp(6), 0, 0)
            })
            notificationList.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        notificationList.addView(button("Clear all") { notificationBridge?.clearAll() })
    }

    private fun buildQuickSettings() {
        qsPanel.orientation = LinearLayout.VERTICAL
        qsPanel.background = rounded(Color.rgb(12, 12, 9), 28f)
        qsPanel.clipToOutline = true
        qsPanel.setPadding(dp(12), if (expanded) statusTop + dp(6) else dp(6), dp(12), navBottom + dp(8))
        handle.text = "⌃"
        handle.gravity = Gravity.CENTER
        handle.setTextColor(Color.LTGRAY)
        handle.textSize = 18f
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startY = e.rawY; dragging = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawY - startY) > dp(18)) {
                        dragging = true
                        if (mode == NotificationShadeManager.Mode.COMBINED) setExpanded(e.rawY > startY)
                    }; true
                }
                MotionEvent.ACTION_UP -> { if (!dragging && mode == NotificationShadeManager.Mode.COMBINED) setExpanded(!expanded); true }
                else -> true
            }
        }
        qsPanel.addView(handle, LinearLayout.LayoutParams(dp(52), dp(30)).apply { gravity = Gravity.CENTER })
        qsContent.orientation = LinearLayout.VERTICAL
        qsScroll.isVerticalScrollBarEnabled = false
        qsScroll.addView(qsContent)
        qsPanel.addView(qsScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(qsPanel, FrameLayout.LayoutParams(-1, if (expanded) screenHeight else dp(220), Gravity.BOTTOM))
        renderQuickSettings()
    }

    private fun renderQuickSettings() {
        qsContent.removeAllViews()
        tileViews.clear()
        if (expanded) {
            qsContent.addView(TextView(context).apply {
                text = "Quick Settings"; setTextColor(Color.WHITE); textSize = 20f
                typeface = Typeface.DEFAULT_BOLD; setPadding(dp(8), dp(8), dp(8), dp(8))
            })
            val slider = SeekBar(context).apply {
                max = 100; progress = ((state?.brightness ?: 0.5f) * 100).toInt()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {}
                    override fun onStartTrackingTouch(s: SeekBar?) { brightnessTracking = true }
                    override fun onStopTrackingTouch(s: SeekBar?) { brightnessTracking = false; controller.setBrightness((s?.progress ?: 50) / 100f) }
                })
            }
            brightness = slider
            qsContent.addView(slider)
            qsContent.addView(tileGrid(tiles))
        } else {
            qsContent.addView(tileGrid(tiles.take(6)))
        }
        state?.let(::renderTileStates)
        handle.text = if (expanded) "⌄" else "⌃"
    }

    private fun tileGrid(specs: List<Tile>): View {
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        specs.chunked(4).forEach { rowTiles ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            rowTiles.forEach { tile ->
                val cell = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(2), dp(5), dp(2), dp(5)) }
                val circle = FrameLayout(context).apply {
                    background = rounded(Color.rgb(28, 28, 20), 50f)
                    layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
                    setOnClickListener { tile.click() }
                }
                val icon = ImageView(context).apply {
                    setImageDrawable(iconResolver.load(tile.icon, R.drawable.ic_quick_settings))
                    setColorFilter(Color.WHITE)
                    layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
                }
                circle.addView(icon)
                cell.addView(circle)
                cell.addView(TextView(context).apply {
                    text = tile.label; setTextColor(Color.WHITE); textSize = 10f
                    gravity = Gravity.CENTER; maxLines = 1; setPadding(0, dp(4), 0, 0)
                })
                tileViews[tile.key] = circle to icon
                row.addView(cell, LinearLayout.LayoutParams(0, dp(88), 1f))
            }
            repeat(4-rowTiles.size) { row.addView(View(context), LinearLayout.LayoutParams(0, dp(88), 1f)) }
            grid.addView(row)
        }
        return grid
    }

    private fun renderTileStates(s: QuickSettingsState) {
        tiles.forEach { t -> tileViews[t.key]?.let { (bg, icon) ->
            val on = t.active(s)
            bg.background = rounded(if (on) Color.rgb(211, 163, 163) else Color.rgb(28, 28, 20), 50f)
            icon.setColorFilter(if (on) Color.rgb(38, 24, 24) else Color.WHITE)
        } }
    }

    private fun setExpanded(value: Boolean) {
        if (expanded == value || mode != NotificationShadeManager.Mode.COMBINED) return
        expanded = value
        renderQuickSettings()
        val lp = qsPanel.layoutParams as FrameLayout.LayoutParams
        lp.height = if (expanded) screenHeight else dp(220)
        qsPanel.layoutParams = lp
        handle.text = if (expanded) "⌄" else "⌃"
    }

    private fun message(text: String) = TextView(context).apply {
        this.text = text; setTextColor(Color.LTGRAY); textSize = 14f
        gravity = Gravity.CENTER; setPadding(dp(16), dp(40), dp(16), dp(40))
    }
    private fun button(text: String, action: () -> Unit) = TextView(context).apply {
        this.text = text; setTextColor(Color.WHITE); textSize = 14f; gravity = Gravity.CENTER
        background = rounded(Color.BLACK, 24f); setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnClickListener { action() }
    }
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
}

package com.wide.takeover.hook

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.wide.takeover.config.AppConfig

/**
 * Non-touchable full-screen overlay showing armed TakeOver side/bottom hitboxes and
 * dual-stage thresholds. All public methods must run on the main thread.
 */
internal class GestureZoneOverlayController(
    private val resolveConfig: (String, String) -> String,
    private val log: (String) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var overlayView: ZoneView? = null

    fun updateVisibility(context: Context, modeEnabled: Boolean, pulse: Boolean = false) {
        val shouldShow = modeEnabled && isScreenInteractive(context) && !isKeyguardLocked(context)
        if (!shouldShow) {
            hide()
            return
        }
        val view = ensureView(context) ?: return
        view.applyConfig()
        if (pulse) {
            view.boostUntilMs = SystemClock.uptimeMillis() + PULSE_DURATION_MS
            handler.postDelayed({ runCatching { view.invalidate() } }, PULSE_DURATION_MS + 40L)
        }
        view.invalidate()
    }

    fun setLiveDrag(bottomDragPx: Float?, sideDragPx: Float?) {
        val view = overlayView ?: return
        view.bottomDragPx = bottomDragPx
        view.sideDragPx = sideDragPx
        view.invalidate()
    }

    fun hide() {
        overlayView?.let { view ->
            runCatching { wm?.removeViewImmediate(view) }
        }
        overlayView = null
        wm = null
    }

    private fun ensureView(context: Context): ZoneView? {
        overlayView?.let { return it }
        val windowManager = context.getSystemService(WindowManager::class.java) ?: return null
        val view = ZoneView(context)
        return runCatching {
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
                fitInsetsTypes = 0
                alpha = 1f
                setTitle("TakeoverGestureZoneOverlay")
            }
            windowManager.addView(view, lp)
            wm = windowManager
            overlayView = view
            view
        }.onFailure { log("GestureZoneOverlay addView failed: ${it.message}") }.getOrNull()
    }

    private fun isScreenInteractive(context: Context): Boolean = runCatching {
        context.getSystemService(PowerManager::class.java)?.isInteractive != false
    }.getOrDefault(true)

    private fun isKeyguardLocked(context: Context): Boolean = runCatching {
        context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    }.getOrDefault(false)

    private inner class ZoneView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val loc = IntArray(2)
        private val rect = RectF()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f * density
            textAlign = Paint.Align.CENTER
            color = Color.WHITE
        }

        var bottomDragPx: Float? = null
        var sideDragPx: Float? = null
        var boostUntilMs: Long = 0L

        private var maxBottomDragPx = 480f
        private var sideThresholdPx = 864f
        private var sideLabelLong = "KILL"

        fun applyConfig() {
            val h = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
            val w = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            val arrowPct = (resolveConfig(
                AppConfig.RECENTS_ARROW_TRIGGER_HEIGHT_PERCENT,
                AppConfig.RECENTS_ARROW_TRIGGER_DEFAULT.toString(),
            ).toFloatOrNull() ?: AppConfig.RECENTS_ARROW_TRIGGER_DEFAULT.toFloat()).coerceIn(10f, 45f)
            val sidePct = (resolveConfig(
                AppConfig.LONG_SWIPE_BACK_THRESHOLD_PERCENT,
                AppConfig.LONG_SWIPE_THRESHOLD_DEFAULT.toString(),
            ).toFloatOrNull() ?: AppConfig.LONG_SWIPE_THRESHOLD_DEFAULT.toFloat()).coerceIn(20f, 100f)
            maxBottomDragPx = h * arrowPct / 100f
            sideThresholdPx = w * sidePct / 100f
            sideLabelLong = if (resolveConfig(AppConfig.LONG_SWIPE_BACK_ACTION, "kill") == "background") "BG" else "KILL"
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            applyConfig()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = if (width > 0) width.toFloat() else 1080f
            val h = if (height > 0) height.toFloat() else 2400f
            getLocationOnScreen(loc)
            canvas.save()
            canvas.translate(-loc[0].toFloat(), -loc[1].toFloat())

            val boost = if (SystemClock.uptimeMillis() < boostUntilMs) 1.9f else 1f
            val sideActive = sideDragPx != null
            val bandFillAlpha = (((if (sideActive) 70 else 22) * boost).toInt()).coerceAtMost(255)
            val bandW = 28f * density
            val top = h * 0.10f
            val bottom = h * 0.90f
            val radius = 12f * density
            val cyan = Color.rgb(0x5C, 0xC8, 0xFF)

            fillPaint.color = Color.argb(bandFillAlpha, 0x5C, 0xC8, 0xFF)
            strokePaint.color = Color.argb(((100 * boost).toInt()).coerceAtMost(255), 0x5C, 0xC8, 0xFF)
            strokePaint.strokeWidth = 1.4f * density

            rect.set(-radius, top, bandW, bottom)
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            rect.set(w - bandW, top, w + radius, bottom)
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            canvas.drawLine(bandW, top + radius, bandW, bottom - radius, strokePaint)
            canvas.drawLine(w - bandW, top + radius, w - bandW, bottom - radius, strokePaint)

            val overSideThreshold = sideActive && (sideDragPx ?: 0f) >= sideThresholdPx
            drawSideBadges(canvas, bandW / 2f, h * 0.32f, "BACK", sideActive && !overSideThreshold, cyan)
            drawSideBadges(canvas, bandW / 2f, h * 0.68f, sideLabelLong, overSideThreshold, cyan)
            drawSideBadges(canvas, w - bandW / 2f, h * 0.32f, "BACK", sideActive && !overSideThreshold, cyan)
            drawSideBadges(canvas, w - bandW / 2f, h * 0.68f, sideLabelLong, overSideThreshold, cyan)

            val bottomStrip = 24f * density
            fillPaint.color = Color.argb((((22 * boost).toInt())).coerceAtMost(255), 0x5C, 0xC8, 0xFF)
            rect.set(0f, h - bottomStrip, w, h)
            canvas.drawRect(rect, fillPaint)
            strokePaint.color = Color.argb(((100 * boost).toInt()).coerceAtMost(255), 0x5C, 0xC8, 0xFF)
            strokePaint.strokeWidth = 1.4f * density
            canvas.drawLine(0f, h - bottomStrip, w, h - bottomStrip, strokePaint)

            val thresholdY = h - maxBottomDragPx
            val stage2 = (bottomDragPx ?: 0f) >= maxBottomDragPx && bottomDragPx != null
            if (stage2) {
                strokePaint.pathEffect = null
                strokePaint.strokeWidth = 2.5f * density
                strokePaint.color = Color.rgb(0x4A, 0xDE, 0x80)
            } else {
                strokePaint.pathEffect = DashPathEffect(floatArrayOf(12f * density, 8f * density), 0f)
                strokePaint.strokeWidth = 2f * density
                strokePaint.color = Color.argb(((220 * boost).toInt()).coerceAtMost(255), 0x5C, 0xC8, 0xFF)
            }
            canvas.drawLine(w * 0.24f, thresholdY, w * 0.76f, thresholdY, strokePaint)
            strokePaint.pathEffect = null

            drawLabelBadge(canvas, w * 0.12f, thresholdY, "1 HOME", bottomDragPx != null && !stage2, cyan)
            drawLabelBadge(canvas, w * 0.88f, thresholdY, "2 RECENTS", stage2, cyan)
            canvas.restore()
        }

        private fun drawSideBadges(canvas: Canvas, cx: Float, cy: Float, text: String, bright: Boolean, cyan: Int) {
            drawPill(canvas, cx, cy, text, bright, if (bright) Color.rgb(0x4A, 0xDE, 0x80) else cyan)
        }

        private fun drawLabelBadge(canvas: Canvas, cx: Float, cy: Float, text: String, bright: Boolean, cyan: Int) {
            drawPill(canvas, cx, cy, text, bright, cyan)
        }

        private fun drawPill(canvas: Canvas, cx: Float, cy: Float, text: String, bright: Boolean, accent: Int) {
            val padH = 6f * density
            val halfW = textPaint.measureText(text) / 2f + padH
            val halfH = 10f * density
            fillPaint.color = if (bright) Color.argb(0xE0, 0x18, 0x38, 0x4A) else Color.argb(0xD9, 0x10, 0x18, 0x24)
            rect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
            canvas.drawRoundRect(rect, halfH, halfH, fillPaint)
            strokePaint.pathEffect = null
            strokePaint.strokeWidth = (if (bright) 1.6f else 1f) * density
            strokePaint.color = if (bright) accent else Color.argb(0x66, Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawRoundRect(rect, halfH, halfH, strokePaint)
            textPaint.color = if (bright) Color.WHITE else Color.argb(0xD9, 0xFF, 0xFF, 0xFF)
            textPaint.textSize = (if (text.length > 6) 9f else 10f) * density
            val baseline = cy - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(text, cx, baseline, textPaint)
        }
    }

    private companion object {
        const val PULSE_DURATION_MS = 1200L
    }
}

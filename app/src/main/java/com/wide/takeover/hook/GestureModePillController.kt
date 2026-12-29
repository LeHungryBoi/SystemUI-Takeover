package com.wide.takeover.hook

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import com.wide.takeover.config.AppConfig
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Floating handle that toggles TakeOver custom gesture interception on/off.
 * Never launches activities or switches launchers.
 */
internal class GestureModePillController(
    private val resolveConfig: (String, String) -> String,
    private val reloadConfig: () -> Unit,
    private val onModeChanged: (enabled: Boolean, userInitiated: Boolean) -> Unit,
    private val onPollTick: (modeEnabled: Boolean) -> Unit = {},
    private val log: (String) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val startLock = Any()
    @Volatile private var started = false
    @Volatile private var touchEnabled = true
    @Volatile private var touchVisible = false
    @Volatile private var touchMarginPx = 16f
    @Volatile private var bLeft = 0f
    @Volatile private var bTop = 0f
    @Volatile private var bRight = 0f
    @Volatile private var bBottom = 0f
    @Volatile private var activeTouchStream = false
    @Volatile private var takeoverModeEnabled: Boolean =
        resolveConfig(AppConfig.TAKEOVER_GESTURE_MODE_ENABLED, "true") != "false"

    private var appContext: Context? = null
    private var wm: WindowManager? = null
    private var view: PillView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var attached = false
    private var sizePx = 152f
    private var visibleTabPx = 74f
    private var screenW = 1080
    private var screenH = 2400
    private var minY = 210f
    private var maxY = 2000f
    private var density = 2.625f
    private var dockSide: String? = "right"
    private var snapAnimator: ValueAnimator? = null
    private var screenOn = true
    private val stateFile = File("/data/system/takeover/gesture_mode_pill.properties")

    private fun readSavedState(): Properties = Properties().apply {
        if (stateFile.isFile) runCatching { FileInputStream(stateFile).use { load(it) } }
    }

    private fun writeSavedState(props: Properties) {
        runCatching {
            stateFile.parentFile?.mkdirs()
            val tmp = File(stateFile.parentFile, stateFile.name + ".tmp")
            FileOutputStream(tmp).use { props.store(it, "gesture-mode-pill") }
            if (!tmp.renameTo(stateFile)) tmp.copyTo(stateFile, overwrite = true)
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            runCatching {
                reloadConfig()
                refreshModeFromConfig()
                refreshState()
                onPollTick(takeoverModeEnabled)
            }
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    screenOn = isScreenInteractive()
                    reloadConfig()
                    refreshModeFromConfig()
                }
            }
            refreshState()
            runCatching { onPollTick(takeoverModeEnabled) }
        }
    }

    fun start(context: Context) {
        if (started) return
        synchronized(startLock) {
            if (started) return
            started = true
        }
        mainHandler.post {
            runCatching { initOnMain(context) }
                .onFailure { log("GestureModePill init failed: ${it.message}") }
        }
    }

    fun onConfigChanged() {
        if (!started) return
        mainHandler.post {
            runCatching {
                refreshModeFromConfig()
                refreshState()
                onPollTick(takeoverModeEnabled)
            }
        }
    }

    fun isTakeoverModeEnabled(): Boolean = takeoverModeEnabled

    fun shouldPassThroughTouch(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            val m = touchMarginPx
            val inside = touchVisible && touchEnabled &&
                event.rawX >= bLeft - m && event.rawX <= bRight + m &&
                event.rawY >= bTop - m && event.rawY <= bBottom + m
            activeTouchStream = inside
            return inside
        }
        if (!activeTouchStream) return false
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            activeTouchStream = false
        }
        return true
    }

    private fun initOnMain(context: Context) {
        val ctx = context
        appContext = ctx
        density = ctx.resources.displayMetrics.density
        sizePx = 58f * density
        visibleTabPx = 28f * density
        touchMarginPx = 6f * density
        val wManager = ctx.getSystemService(WindowManager::class.java) ?: return
        wm = wManager
        runCatching { wManager.currentWindowMetrics.bounds }.getOrNull()?.let {
            screenW = it.width()
            screenH = it.height()
        }
        minY = statusBarHeightPx(ctx) + 56f * density
        maxY = screenH - 164f * density
        val saved = readSavedState()
        dockSide = saved.getProperty(KEY_DOCK_SIDE, "right").takeIf { it == "left" || it == "right" }
        val yFrac = (saved.getProperty(KEY_Y_FRAC)?.toFloatOrNull() ?: 0.35f).coerceIn(0.12f, 0.80f)
        val initialW = if (dockSide != null) visibleTabPx.toInt() else sizePx.toInt()
        val initialX = when (dockSide) { "left" -> 0; "right" -> screenW - initialW; else -> (screenW - initialW) / 2 }
        val initialY = (yFrac * screenH - sizePx / 2f).coerceIn(minY, maxY).toInt()
        val windowFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        val params = WindowManager.LayoutParams(
            initialW, sizePx.toInt(), WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
            windowFlags, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX; y = initialY; fitInsetsTypes = 0; alpha = 1f
            setTitle("TakeoverGestureModePill")
        }
        val pillView = PillView(ctx)
        view = pillView
        lp = params
        runCatching {
            ctx.registerReceiver(screenReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
            })
        }.onFailure { log("GestureModePill receiver failed: ${it.message}") }
        refreshModeFromConfig(forceNotify = true)
        refreshState(forceReposition = true)
        mainHandler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
        log("GestureModePill started dockSide=$dockSide pos=(${params.x},${params.y}) mode=$takeoverModeEnabled")
    }

    private fun isEnabledByConfig(): Boolean = resolveConfig(AppConfig.GESTURE_MODE_PILL_ENABLED, "true") != "false"

    private fun refreshModeFromConfig(forceNotify: Boolean = false) {
        val enabled = resolveConfig(AppConfig.TAKEOVER_GESTURE_MODE_ENABLED, "true") != "false"
        if (enabled != takeoverModeEnabled || forceNotify) {
            takeoverModeEnabled = enabled; view?.invalidate()
            runCatching { onModeChanged(enabled, false) }
        }
    }

    private fun toggleTakeoverMode() {
        if (isKeyguardLocked()) return
        takeoverModeEnabled = !takeoverModeEnabled
        view?.invalidate()
        log("GestureModePill TakeOver gesture mode enabled=$takeoverModeEnabled")
        runCatching { onModeChanged(takeoverModeEnabled, true) }
            .onFailure { log("GestureModePill mode change callback failed: ${it.message}") }
    }

    private fun isKeyguardLocked(): Boolean = runCatching {
        appContext?.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    }.getOrDefault(false)

    private fun isScreenInteractive(): Boolean = runCatching {
        appContext?.getSystemService(PowerManager::class.java)?.isInteractive != false
    }.getOrDefault(true)

    private fun refreshState(forceReposition: Boolean = false) {
        val ctx = appContext ?: return
        val wManager = wm ?: return
        val params = lp ?: return
        val pillView = view ?: return
        touchEnabled = isEnabledByConfig()
        val shouldShow = touchEnabled && screenOn && isScreenInteractive() && !isKeyguardLocked()
        if (!shouldShow) {
            if (attached) runCatching { wManager.removeView(pillView) }
            attached = false
            touchVisible = false
            touchEnabled = false
            activeTouchStream = false
            return
        }
        touchEnabled = true
        if (forceReposition && dockSide != null) {
            params.width = visibleTabPx.toInt()
            params.x = if (dockSide == "left") 0 else screenW - params.width
        }
        params.y = params.y.toFloat().coerceIn(minY, maxY).toInt()
        if (!attached) {
            runCatching {
                wManager.addView(pillView, params)
                attached = true
            }.onFailure { log("GestureModePill addView failed: ${it.message}") }
        } else {
            runCatching { wManager.updateViewLayout(pillView, params) }
        }
        touchVisible = attached
        publishBounds()
        pillView.invalidate()
    }

    private fun publishBounds() {
        val params = lp ?: return
        bLeft = params.x.toFloat().coerceAtLeast(0f)
        bRight = (params.x + params.width).toFloat().coerceAtMost(screenW.toFloat())
        bTop = params.y.toFloat()
        bBottom = params.y + sizePx
    }

    private fun persistPosition() {
        writeSavedState(Properties().apply {
            setProperty(KEY_DOCK_SIDE, dockSide.orEmpty())
            setProperty(KEY_Y_FRAC, (((lp?.y ?: 0) + sizePx / 2f) / screenH.toFloat()).toString())
        })
    }

    private fun settleAfterDrag() {
        val params = lp ?: return
        val centerX = params.x + sizePx / 2f
        val targetDock: String? = when {
            centerX < 0.30f * screenW -> "left"; centerX > 0.70f * screenW -> "right"; else -> null
        }
        val targetW = if (targetDock != null) visibleTabPx else sizePx
        val targetX = when (targetDock) {
            "left" -> 0f
            "right" -> screenW - targetW
            else -> params.x.toFloat().coerceIn(12f * density, screenW - targetW - 12f * density)
        }
        animateTo(targetX, params.y.toFloat().coerceIn(minY, maxY), targetW, targetDock)
    }

    private fun animateTo(targetX: Float, targetY: Float, targetW: Float, targetDock: String?) {
        val params = lp ?: return
        val pillView = view ?: return
        val wManager = wm ?: return
        snapAnimator?.cancel()
        val startX = params.x.toFloat(); val startY = params.y.toFloat(); val startW = params.width.toFloat()
        dockSide = targetDock
        persistPosition()
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { va ->
                val p = va.animatedValue as Float
                params.width = (startW + (targetW - startW) * p).toInt()
                params.x = (startX + (targetX - startX) * p).toInt()
                params.y = (startY + (targetY - startY) * p).toInt()
                runCatching { wManager.updateViewLayout(pillView, params) }
                publishBounds()
                pillView.invalidate()
            }
        }
        snapAnimator = anim
        anim.start()
    }

    private fun vibrateTick() {
        val ctx = appContext ?: return
        runCatching {
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator?.vibrate(
                VibrationEffect.createOneShot(15L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun statusBarHeightPx(ctx: Context): Float {
        val res = ctx.resources
        val id = res.getIdentifier("status_bar_height", "dimen", "android")
        return if (id != 0) res.getDimensionPixelSize(id).toFloat() else 24f * density
    }


    private inner class PillView(context: Context) : View(context) {
        private val touchSlop = 7f * density
        private var downTime = 0L
        private var baseRawX = 0f
        private var baseRawY = 0f
        private var baseWinY = 0f
        private var anchorRawX = 0f
        private var anchorRawY = 0f
        private var anchorWinX = 0f
        private var anchorWinY = 0f
        private var moved = false
        private var pressing = false
        private var verticalOnly = false
        private var draggingCircle = false

        private val longPressRunnable = Runnable {
            if (pressing && !moved) {
                vibrateTick()
                expandToCircle()
                moved = true
                draggingCircle = true
                beginCircleAnchor()
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val params = lp ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!touchEnabled || isKeyguardLocked()) return false
                    snapAnimator?.cancel()
                    baseRawX = event.rawX
                    baseRawY = event.rawY
                    baseWinY = params.y.toFloat()
                    downTime = SystemClock.uptimeMillis()
                    moved = false
                    verticalOnly = false
                    draggingCircle = false
                    pressing = true
                    mainHandler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!pressing) return true
                    val dx = event.rawX - baseRawX
                    val dy = event.rawY - baseRawY
                    if (!moved) {
                        when {
                            dockSide != null && abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.3f -> {
                                mainHandler.removeCallbacks(longPressRunnable)
                                verticalOnly = true
                                moved = true
                            }
                            dockSide != null && abs(dx) > 3 * touchSlop && pulledInsideScreen(event) -> {
                                mainHandler.removeCallbacks(longPressRunnable)
                                expandToCircle()
                                moved = true
                                draggingCircle = true
                                beginCircleAnchor(event)
                            }
                            dockSide == null && hypot(dx.toDouble(), dy.toDouble()) > touchSlop -> {
                                mainHandler.removeCallbacks(longPressRunnable)
                                moved = true
                                draggingCircle = true
                                beginCircleAnchor(event)
                            }
                        }
                    }
                    when {
                        verticalOnly -> {
                            params.y = (baseWinY + (event.rawY - baseRawY)).coerceIn(minY, maxY).toInt()
                            applyLayout(params)
                        }
                        draggingCircle -> {
                            params.x = (anchorWinX + (event.rawX - anchorRawX)).toInt()
                                .coerceIn((-sizePx * 0.25f).toInt(), (screenW - sizePx * 0.75f).toInt())
                            params.y = (anchorWinY + (event.rawY - anchorRawY)).coerceIn(minY, maxY).toInt()
                            applyLayout(params)
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!pressing) return true
                    mainHandler.removeCallbacks(longPressRunnable)
                    pressing = false
                    val duration = SystemClock.uptimeMillis() - downTime
                    when {
                        !moved && duration < TAP_MAX_MS -> {
                            performClick()
                            mainHandler.post { toggleTakeoverMode() }
                        }
                        verticalOnly -> {
                            persistPosition()
                            refreshState()
                        }
                        moved -> settleAfterDrag()
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    pressing = false
                    if (verticalOnly) persistPosition() else if (moved) settleAfterDrag()
                    invalidate()
                    return true
                }
            }
            return true
        }

        private fun pulledInsideScreen(event: MotionEvent): Boolean =
            if (dockSide == "left") event.rawX > 3 * touchSlop
            else event.rawX < screenW - 3 * touchSlop

        private fun beginCircleAnchor(event: MotionEvent? = null) {
            anchorRawX = event?.rawX ?: baseRawX
            anchorRawY = event?.rawY ?: baseRawY
            anchorWinX = lp?.x?.toFloat() ?: 0f
            anchorWinY = lp?.y?.toFloat() ?: 0f
        }

        private fun expandToCircle() {
            val params = lp ?: return
            if (params.width == sizePx.toInt()) return
            val newW = sizePx.toInt()
            val newX = if (dockSide == "right") params.x + params.width - newW else params.x
            params.width = newW
            params.x = newX.coerceIn(0, (screenW - newW)).toInt()
            applyLayout(params)
        }

        private fun applyLayout(params: WindowManager.LayoutParams) {
            runCatching { wm?.updateViewLayout(this, params) }
            publishBounds()
            invalidate()
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val params = lp ?: return
            GestureModePillDrawing.draw(
                canvas,
                params.width,
                sizePx,
                isLeftDock = params.x < 8f * density,
                enabled = takeoverModeEnabled,
                density = density,
                pressing = pressing,
            )
        }
    }

    private companion object {
        const val KEY_DOCK_SIDE = "dock_side"
        const val KEY_Y_FRAC = "y_frac"
        const val POLL_INTERVAL_MS = 1200L
        const val LONG_PRESS_MS = 380L
        const val TAP_MAX_MS = 350L
    }
}

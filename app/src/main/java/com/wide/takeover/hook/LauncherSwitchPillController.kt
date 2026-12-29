package com.wide.takeover.hook
import android.animation.ValueAnimator
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import com.wide.takeover.BuildConfig
import com.wide.takeover.config.AppConfig
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties
import java.util.concurrent.Executors
/**
 * System-process floating launcher switcher. Draws a docked edge handle or a free-floating
 * circle above any app, toggles TakeOver Home and the other HOME role holder on tap, and
 * exposes touch bounds so filterInputEvent lets pill touch streams reach the window.
 */
internal class LauncherSwitchPillController(
    private val resolveConfig: (String, String) -> String,
    private val reloadConfig: () -> Unit,
    private val log: (String) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "TakeoverPillLaunch").apply { isDaemon = true }
    }
    private val startLock = Any()
    @Volatile private var started = false
    @Volatile private var touchEnabled = true
    @Volatile private var touchVisible = false
    @Volatile private var touchMarginPx = 16f
    @Volatile private var bLeft = 0f
    @Volatile private var bTop = 0f
    @Volatile private var bRight = 0f
    @Volatile private var bBottom = 0f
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
    @Volatile private var octopusComponent: ComponentName? = null
    private val stateFile = File("/data/system/takeover/launcher_switch_pill.properties")
    private fun readSavedState(): Properties = Properties().apply {
        if (stateFile.isFile) {
            runCatching { FileInputStream(stateFile).use { load(it) } }
        }
    }
    private fun writeSavedState(props: Properties) {
        runCatching {
            stateFile.parentFile?.mkdirs()
            val tmp = File(stateFile.parentFile, stateFile.name + ".tmp")
            FileOutputStream(tmp).use { props.store(it, "pill") }
            if (!tmp.renameTo(stateFile)) tmp.copyTo(stateFile, overwrite = true)
        }
    }
    private val pollRunnable = object : Runnable {
        override fun run() {
            runCatching {
                reloadConfig()
                refreshState()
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
                }
            }
            refreshState()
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
                .onFailure { log("LauncherSwitchPill init failed: ${it.message}") }
        }
    }
    fun onConfigChanged() {
        if (!started) return
        mainHandler.post { refreshState() }
    }
    /**
     * Called on the input-filter thread. Returns true when the event belongs to a touch
     * stream that started on the pill, so GestureManager must NOT consume it.
     */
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
    @Volatile private var activeTouchStream = false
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
        val statusBarPx = statusBarHeightPx(ctx)
        minY = statusBarPx + 56f * density
        maxY = screenH - 24f * density - 140f * density
        val saved = readSavedState()
        dockSide = saved.getProperty(KEY_DOCK_SIDE, "right").takeIf { it == "left" || it == "right" }
        val yFrac = (saved.getProperty(KEY_Y_FRAC)?.toFloatOrNull() ?: 0.35f).coerceIn(0.12f, 0.80f)
        val initialW = if (dockSide != null) visibleTabPx.toInt() else sizePx.toInt()
        val initialX = when (dockSide) {
            "left" -> 0
            "right" -> (screenW - initialW)
            else -> ((screenW - initialW) / 2f).toInt()
        }
        val initialY = (yFrac * screenH - sizePx / 2f).coerceIn(minY, maxY)
        val params = WindowManager.LayoutParams(
            initialW,
            sizePx.toInt(),
            WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX.toInt()
            y = initialY.toInt()
            fitInsetsTypes = 0
            alpha = 1f
            setTitle("TakeoverLauncherSwitchPill")
        }
        val pillView = PillView(ctx)
        view = pillView
        lp = params
        runCatching {
            ctx.registerReceiver(
                screenReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                },
            )
        }.onFailure { log("LauncherSwitchPill receiver failed: ${it.message}") }
        refreshState(forceReposition = true)
        mainHandler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
        log("LauncherSwitchPill started dockSide=$dockSide pos=(${params.x},${params.y}) size=$sizePx")
    }
    private fun isEnabledByConfig(): Boolean =
        resolveConfig(AppConfig.LAUNCHER_SWITCH_PILL_ENABLED, "true") != "false"
    private fun isKeyguardLocked(): Boolean {
        val ctx = appContext ?: return false
        return runCatching {
            (ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true
        }.getOrDefault(false)
    }
    private fun isScreenInteractive(): Boolean {
        val ctx = appContext ?: return true
        return runCatching {
            (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive != false
        }.getOrDefault(true)
    }
    private fun refreshState(forceReposition: Boolean = false) {
        val ctx = appContext ?: return
        val wManager = wm ?: return
        val params = lp ?: return
        val pillView = view ?: return
        touchEnabled = isEnabledByConfig()
        val shouldShow = touchEnabled && screenOn && isScreenInteractive() && !isKeyguardLocked()
        if (!shouldShow) {
            if (attached) {
                runCatching { wManager.removeView(pillView) }
                attached = false
            }
            touchVisible = false
            touchEnabled = false
            activeTouchStream = false
            return
        }
        touchEnabled = true
        if (forceReposition && dockSide != null) {
            params.width = visibleTabPx.toInt()
            params.x = if (dockSide == "left") 0 else (screenW - params.width)
        }
        params.y = params.y.toFloat().coerceIn(minY, maxY).toInt()
        if (!attached) {
            runCatching {
                wManager.addView(pillView, params)
                attached = true
            }.onFailure { log("LauncherSwitchPill addView failed: ${it.message}") }
        } else {
            runCatching { wManager.updateViewLayout(pillView, params) }
                .onFailure { log("LauncherSwitchPill updateViewLayout failed: ${it.message}") }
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
    private fun toggleLauncher() {
        val ctx = appContext ?: return
        if (isKeyguardLocked()) return
        executor.execute {
            runCatching {
                val top = topActivityComponent(ctx)
                if (top?.packageName == BuildConfig.APPLICATION_ID &&
                    top.className == "com.wide.takeover.ui.TakeoverHomeActivity"
                ) {
                    val target = octopusComponent ?: resolveOctopusComponent(ctx)
                    if (target != null) {
                        octopusComponent = target
                        val intent = Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_HOME)
                            .setComponent(target)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(intent)
                        log("LauncherSwitchPill -> Octopus $target")
                    } else {
                        log("LauncherSwitchPill: no non-TakeOver HOME activity found")
                    }
                } else {
                    launchTakeoverHome(ctx)
                }
            }.onFailure { log("LauncherSwitchPill toggle failed: ${it.message}") }
        }
    }
    private fun launchTakeoverHome(ctx: Context) {
        val intent = Intent().apply {
            component = ComponentName(
                BuildConfig.APPLICATION_ID,
                "com.wide.takeover.ui.DummyTakeoverActivity",
            )
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        ctx.startActivity(intent)
        log("LauncherSwitchPill -> TakeOver dummy_takeover")
    }
    private fun resolveOctopusComponent(ctx: Context): ComponentName? {
        val pm = ctx.packageManager
        val base = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val roleManager = ctx.getSystemService(RoleManager::class.java)
        val holders = runCatching {
            if (roleManager == null) emptyList()
            else @Suppress("UNCHECKED_CAST") (
                roleManager.javaClass.getMethod("getRoleHolders", String::class.java)
                    .invoke(roleManager, RoleManager.ROLE_HOME) as? List<String>
                ).orEmpty()
        }.getOrDefault(emptyList())
        for (pkg in holders) {
            if (pkg == BuildConfig.APPLICATION_ID) continue
            val info = runCatching {
                pm.resolveActivity(Intent(base).setPackage(pkg), 0)?.activityInfo
            }.getOrNull()
            if (info != null && info.packageName == pkg && !info.name.endsWith("FallbackHome")) {
                val comp = ComponentName(info.packageName, info.name)
                log("LauncherSwitchPill resolved ROLE_HOME holder $comp")
                return comp
            }
        }
        val fallback = runCatching { pm.queryIntentActivities(base, 0) }.getOrNull().orEmpty()
            .firstOrNull {
                it.activityInfo.packageName != BuildConfig.APPLICATION_ID &&
                    !it.activityInfo.name.endsWith("FallbackHome")
            }
        return fallback?.activityInfo?.let {
            ComponentName(it.packageName, it.name).also { comp ->
                log("LauncherSwitchPill resolved fallback HOME $comp")
            }
        }
    }
    @Suppress("DEPRECATION")
    private fun topActivityComponent(ctx: Context): ComponentName? {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        val info = runCatching { am.getRunningTasks(1)?.firstOrNull() }.getOrNull()
        return info?.topActivity ?: info?.baseIntent?.component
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
            centerX < 0.30f * screenW -> "left"
            centerX > 0.70f * screenW -> "right"
            else -> null
        }
        val targetW = if (targetDock != null) visibleTabPx else sizePx
        val targetX = when (targetDock) {
            "left" -> 0f
            "right" -> (screenW - targetW)
            else -> params.x.toFloat().coerceIn(12f * density, screenW - targetW - 12f * density)
        }
        val targetY = params.y.toFloat().coerceIn(minY, maxY)
        animateTo(targetX, targetY, targetW, targetDock)
    }
    private fun animateTo(targetX: Float, targetY: Float, targetW: Float, targetDock: String?) {
        val params = lp ?: return
        val pillView = view ?: return
        val wManager = wm ?: return
        snapAnimator?.cancel()
        val startX = params.x.toFloat()
        val startY = params.y.toFloat()
        val startW = params.width.toFloat()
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
    private fun statusBarHeightPx(ctx: Context): Float {
        val res = ctx.resources
        val id = res.getIdentifier("status_bar_height", "dimen", "android")
        return if (id != 0) res.getDimensionPixelSize(id).toFloat() else 24f * density
    }
    private inner class PillView(context: Context) : View(context) {
        private val touchSlop = 7f * density
        private var baseRawX = 0f
        private var baseRawY = 0f
        private var baseWinX = 0f
        private var baseWinY = 0f
        private var moved = false
        private var pressing = false
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val params = lp ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!touchEnabled || isKeyguardLocked()) return false
                    snapAnimator?.cancel()
                    baseRawX = event.rawX
                    baseRawY = event.rawY
                    baseWinX = params.x.toFloat()
                    baseWinY = params.y.toFloat()
                    moved = false
                    pressing = true
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!pressing) return true
                    val dx = event.rawX - baseRawX
                    val dy = event.rawY - baseRawY
                    if (!moved && kotlin.math.hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        moved = true
                        if (params.width != sizePx.toInt()) {
                            val newW = sizePx.toInt()
                            val newX = if (dockSide == "right") params.x + params.width - newW else params.x
                            dockSide = null
                            params.width = newW
                            params.x = newX.coerceIn(0, (screenW - newW)).toInt()
                        }
                        baseWinX = params.x.toFloat()
                        baseWinY = params.y.toFloat()
                        baseRawX = event.rawX
                        baseRawY = event.rawY
                        dockSide = null
                    }
                    if (moved) {
                        params.x = (baseWinX + (event.rawX - baseRawX)).toInt()
                            .coerceIn(0, (screenW - sizePx).toInt())
                        params.y = (baseWinY + (event.rawY - baseRawY)).coerceIn(minY, maxY).toInt()
                        runCatching { wm?.updateViewLayout(this, params) }
                        publishBounds()
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!pressing) return true
                    pressing = false
                    invalidate()
                    if (!moved) {
                        performClick()
                        mainHandler.post { toggleLauncher() }
                    } else {
                        settleAfterDrag()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pressing = false
                    if (moved) settleAfterDrag()
                    invalidate()
                    return true
                }
            }
            return true
        }
        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val params = lp ?: return
            LauncherSwitchPillDrawing.draw(canvas, params.width, sizePx, params.x < 8f * density, density, pressing)
        }
    }
    private companion object {
        const val KEY_DOCK_SIDE = "launcher_switch_pill_dock_side"
        const val KEY_Y_FRAC = "launcher_switch_pill_y_frac"
        const val POLL_INTERVAL_MS = 1500L
    }
}

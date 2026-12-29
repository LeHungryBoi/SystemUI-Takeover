package com.wide.takeover.hook

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.view.MotionEvent
import android.view.WindowManager
import com.wide.takeover.BuildConfig
import com.wide.takeover.config.AppConfig
import com.wide.takeover.gesture.InkGestureLogic
import de.robv.android.xposed.XposedHelpers
import java.util.concurrent.Executors

/**
 * Bridges raw MotionEvents from GestureManager to the pure InkGestureLogic state machine,
 * vector ink overlay, and route/action dispatchers. Runs stream tracking on input-filter thread
 * and dispatches overlay/navigation work on main thread / IO executor.
 */
internal class InkGestureController(
    private val mainHandler: () -> Handler,
    private val resolveConfig: (String, String) -> String,
    private val dispatchAction: (String, Context) -> Unit,
    private val log: (String) -> Unit,
    private val onLiveDrag: (bottomDragPx: Float?, sideDragPx: Float?) -> Unit = { _, _ -> },
) {
    private val handoff = NativeTouchHandoff(log)
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "TakeoverInkActions").apply { isDaemon = true }
    }
    private val overlay by lazy { InkOverlayController(mainHandler(), log) }

    private var session: InkGestureLogic.Session? = null
    private var handoffSession: NativeTouchHandoff.Session? = null

    fun reset() {
        session = null
        handoffSession?.let { runCatching { handoff.dispose(it) } }
        handoffSession = null
        notifyLiveEnd()
        mainHandler().post { runCatching { overlay.hide() } }
    }

    fun handle(event: MotionEvent, context: Context): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            if (isKeyguardLocked(context)) return false
            if (session != null) clearStream()
        }

        val active = session
        if (active == null) {
            if (action != MotionEvent.ACTION_DOWN) return false
            val cfg = readConfig(context)
            val x = event.rawX
            val y = event.rawY
            val mode = InkGestureLogic.classifyDown(x, y, cfg)
            if (mode == InkGestureLogic.Mode.NONE) return false
            if (mode == InkGestureLogic.Mode.BOTTOM && !isBottomGestureAllowed()) return false
            if (mode == InkGestureLogic.Mode.SIDE && !isSideGestureAllowed(if (x < cfg.screenWidthPx / 2f) true else false)) return false

            val isLeft = x < cfg.screenWidthPx / 2f
            session = InkGestureLogic.Session(mode, x, y, isLeft)
            handoffSession = handoff.begin(event)
            log("[Ink] begin mode=$mode x=${x.toInt()} y=${y.toInt()} bottomTh=${cfg.maxBottomDragPx.toInt()} sideTh=${cfg.sideThresholdPx.toInt()}")
            return true
        }

        return when (action) {
            MotionEvent.ACTION_MOVE -> handleMove(event, active, context)
            MotionEvent.ACTION_UP -> handleUp(event, active, context, canceled = false)
            MotionEvent.ACTION_CANCEL -> handleUp(event, active, context, canceled = true)
            MotionEvent.ACTION_POINTER_DOWN -> {
                clearStream()
                mainHandler().post { runCatching { overlay.hide() } }
                true
            }
            else -> true
        }
    }

    private fun handleMove(event: MotionEvent, s: InkGestureLogic.Session, context: Context): Boolean {
        val cfg = readConfig(context)
        if (s.mode == InkGestureLogic.Mode.SIDE && s.forwardingNative) {
            handoffSession?.let { runCatching { handoff.forwardToNative(it, context, event) } }
            return true
        }
        val now = SystemClock.uptimeMillis()
        val drawInk = s.onMove(event.rawX, event.rawY, now, cfg)
        notifyLiveMove(s, cfg)
        when {
            drawInk -> {
                val drawable = if (s.mode == InkGestureLogic.Mode.BOTTOM) {
                    InkGestureLogic.bottomInk(s, cfg, now)
                } else {
                    InkGestureLogic.sideInk(s, cfg)
                }
                mainHandler().post {
                    runCatching {
                        if (drawable is InkGestureLogic.BottomInk) overlay.updateBottom(context, drawable)
                        else if (drawable is InkGestureLogic.SideInk) overlay.updateSide(context, drawable)
                    }.onFailure { log("[Ink] overlay update failed: ${it.javaClass.simpleName}: ${it.message}") }
                }
                return true
            }
            s.forwardingNative -> {
                handoffSession?.let { runCatching { handoff.forwardToNative(it, context, event) } }
                return true
            }
            else -> return true
        }
    }

    private fun handleUp(event: MotionEvent, s: InkGestureLogic.Session, context: Context, canceled: Boolean): Boolean {
        val cfg = readConfig(context)
        val hSession = handoffSession
        clearStream() // detaches session reference before callbacks run

        if (canceled) {
            hSession?.let { runCatching { handoff.dispose(it) } }
            mainHandler().post { runCatching { overlay.hide() } }
            return true
        }

        when (s.mode) {
            InkGestureLogic.Mode.BOTTOM -> {
                hSession?.let { runCatching { handoff.dispose(it) } }
                s.onMove(event.rawX, event.rawY, SystemClock.uptimeMillis(), cfg)
                mainHandler().post { finishBottom(s, cfg, context) }
            }
            InkGestureLogic.Mode.SIDE -> {
                if (!s.sideSwiping || s.sideSwipePx < cfg.touchSlopPx) {
                    // Tap or sub-slop touch on side strip: deliver original tap cleanly to underlying app.
                    if (hSession != null) {
                        runCatching {
                            if (s.forwardingNative) {
                                handoff.forwardToNative(hSession, context, event)
                            } else {
                                handoff.resume(hSession, context, event)
                            }
                        }
                        runCatching { handoff.dispose(hSession) }
                    }
                    mainHandler().post { runCatching { overlay.hide() } }
                    return true
                }
                hSession?.let { runCatching { handoff.dispose(it) } }
                val release = s.releaseSide(cfg)
                val ink = InkGestureLogic.sideInk(s, cfg)
                log("[Ink] side release outcome=${release.outcome} swipePx=${release.swipePx.toInt()} th=${cfg.sideThresholdPx.toInt()}")
                mainHandler().post {
                    when (release.outcome) {
                        InkGestureLogic.SideOutcome.BACK -> {
                            runCatching { overlay.fadeSide(ink, 130L) }
                            dispatchAction("back", context)
                        }
                        InkGestureLogic.SideOutcome.KILL -> {
                            runCatching { overlay.fadeSide(ink, 220L) }
                            executor.execute { runCatching { killTargetTask(context) }.onFailure { log("[Ink] kill failed: ${it.message}") } }
                        }
                        InkGestureLogic.SideOutcome.BACKGROUND -> {
                            runCatching { overlay.fadeSide(ink, 200L) }
                            executor.execute { runCatching { backgroundTargetTask(context) }.onFailure { log("[Ink] background failed: ${it.message}") } }
                        }
                        InkGestureLogic.SideOutcome.NONE -> overlay.hide()
                    }
                }
            }
            InkGestureLogic.Mode.NONE -> {
                hSession?.let { runCatching { handoff.dispose(it) } }
            }
        }
        return true
    }

    private fun finishBottom(s: InkGestureLogic.Session, cfg: InkGestureLogic.Config, context: Context) {
        val isRecents = RecentTasksController.isForegroundRecents(context)
        val release = s.releaseBottom(isRecents, cfg)
        val ink = InkGestureLogic.bottomInk(s, cfg, SystemClock.uptimeMillis())
        log("[Ink] bottom release outcome=${release.outcome} drag=${release.dragPx.toInt()} th=${release.maxDragPx.toInt()} isRecents=$isRecents")
        when (release.outcome) {
            InkGestureLogic.BottomOutcome.HOME -> {
                overlay.retractBottom(ink, durationMs = 175L) {
                    dispatchAction("home", context)
                }
            }
            InkGestureLogic.BottomOutcome.RECENTS -> {
                val durationMs = resolveConfig(
                    AppConfig.APP_TRANSITION_DURATION_MS,
                    AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS.toString(),
                ).toLongOrNull()?.coerceIn(120L, 8000L) ?: AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS
                overlay.flyBottomToCard(
                    startInk = ink,
                    flightMs = durationMs,
                    resolveTargetPoint = {
                        resolveTargetCardIconPoint(context, cfg)
                    },
                    onStartFlight = {
                        dispatchAction(AppConfig.CUSTOM_RECENTS_ACTION, context)
                    },
                    onDone = {},
                )
            }
        }
    }

    private fun resolveTargetCardIconPoint(context: Context, cfg: InkGestureLogic.Config): Pair<Float, Float> {
        val taskId = TransitionOriginRegistry.getAppToRecentsTaskId()
        val density = context.resources.displayMetrics.density
        val rect = if (taskId >= 0) TransitionOriginRegistry.getRecentsCardBounds(taskId) else null
        if (rect != null && !rect.isEmpty) {
            return (rect.left + 15f * density) to (rect.top - 14f * density)
        }
        return (14f * density + 15f * density) to (96f * density)
    }

    private fun findTargetTask(context: Context): Pair<Int, String?>? {
        val am = context.getSystemService(ActivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        val tasks = runCatching { am.getRunningTasks(5) }.getOrNull().orEmpty()
        val nonTakeover = tasks.firstOrNull {
            val pkg = it.topActivity?.packageName ?: it.baseIntent?.component?.packageName
            pkg != null && pkg != BuildConfig.APPLICATION_ID
        }
        val chosen = nonTakeover ?: tasks.firstOrNull() ?: return null
        val pkg = chosen.topActivity?.packageName ?: chosen.baseIntent?.component?.packageName
        return chosen.taskId to pkg
    }

    private fun killTargetTask(context: Context) {
        val (taskId, pkg) = findTargetTask(context) ?: return
        if (taskId <= 0 || pkg == BuildConfig.APPLICATION_ID) return
        val loader = context.classLoader
        val atmClass = XposedHelpers.findClass("android.app.ActivityTaskManager", loader)
        val atm = XposedHelpers.callStaticMethod(atmClass, "getService")
        runCatching { XposedHelpers.callMethod(atm, "removeTask", taskId) }
        if (!pkg.isNullOrBlank()) {
            val am = context.getSystemService(ActivityManager::class.java)
            if (am != null) runCatching { XposedHelpers.callMethod(am, "forceStopPackage", pkg) }
        }
        log("[Ink] killed task=$taskId pkg=$pkg")
    }

    private fun backgroundTargetTask(context: Context) {
        val target = findTargetTask(context)
        val am = context.getSystemService(ActivityManager::class.java)
        val moved = target != null && am != null && runCatching {
            XposedHelpers.callMethod(am, "moveTaskToBack", target.first) as? Boolean
        }.getOrNull() == true
        if (!moved) {
            GlobalActionHelper.performGlobalAction(context, GlobalActionHelper.GLOBAL_ACTION_HOME)
        }
    }

    private fun clearStream() {
        session = null
        handoffSession = null
        notifyLiveEnd()
    }

    private var lastLiveBottom = 0f
    private var lastLiveSide = 0f

    private fun notifyLiveMove(s: InkGestureLogic.Session, cfg: InkGestureLogic.Config) {
        val bottom = if (s.mode == InkGestureLogic.Mode.BOTTOM) s.bottomDragPx else null
        val side = if (s.mode == InkGestureLogic.Mode.SIDE && s.sideSwiping) s.sideSwipePx else null
        val bVal = bottom ?: 0f
        val sVal = side ?: 0f
        val active = (bottom != null && bVal > 0f) || side != null
        if (!active) return
        val changed = kotlin.math.abs(bVal - lastLiveBottom) >= 4f ||
            kotlin.math.abs(sVal - lastLiveSide) >= 4f
        val crossed = bottom != null &&
            (bVal >= cfg.maxBottomDragPx) != (lastLiveBottom >= cfg.maxBottomDragPx) ||
            side != null && (sVal >= cfg.sideThresholdPx) != (lastLiveSide >= cfg.sideThresholdPx)
        if (changed || crossed || lastLiveBottom == 0f && lastLiveSide == 0f) {
            lastLiveBottom = bVal
            lastLiveSide = sVal
            mainHandler().post { runCatching { onLiveDrag(bottom, side) } }
        }
    }

    private fun notifyLiveEnd() {
        lastLiveBottom = 0f
        lastLiveSide = 0f
        mainHandler().post { runCatching { onLiveDrag(null, null) } }
    }

    private fun isKeyguardLocked(context: Context): Boolean =
        runCatching {
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        }.getOrDefault(false)

    private fun isBottomGestureAllowed(): Boolean {
        val action = resolveBottomAction()
        return action.isEmpty() || action in BOTTOM_ALLOWED_ACTIONS
    }

    private fun isSideGestureAllowed(isLeft: Boolean): Boolean {
        val zone = if (isLeft) "left" else "right"
        val gesture = if (isLeft) "swipe_right" else "swipe_left"
        val direct = resolveConfig(AppConfig.gestureAction(zone, gesture), "")
        if (direct.isNotEmpty() && direct != "none" && direct != "back") return false
        return true
    }

    private fun resolveBottomAction(): String {
        val direct = resolveConfig(AppConfig.gestureAction("bottom", "swipe_up"), "")
        return if (direct.isNotEmpty() && direct != "none") direct else ""
    }

    private fun readConfig(context: Context): InkGestureLogic.Config {
        val wm = context.getSystemService(WindowManager::class.java)
        val bounds = wm?.currentWindowMetrics?.bounds
        val w = bounds?.width()?.toFloat() ?: 1080f
        val h = bounds?.height()?.toFloat() ?: 2400f
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val arrowPct = resolveConfig(AppConfig.RECENTS_ARROW_TRIGGER_HEIGHT_PERCENT, AppConfig.RECENTS_ARROW_TRIGGER_DEFAULT.toString())
            .toFloatOrNull() ?: AppConfig.RECENTS_ARROW_TRIGGER_DEFAULT.toFloat()
        val sidePct = resolveConfig(AppConfig.LONG_SWIPE_BACK_THRESHOLD_PERCENT, AppConfig.LONG_SWIPE_THRESHOLD_DEFAULT.toString())
            .toFloatOrNull() ?: AppConfig.LONG_SWIPE_THRESHOLD_DEFAULT.toFloat()
        return InkGestureLogic.Config(
            bottomEnabled = resolveConfig(AppConfig.RECENTS_ARROW_FEEDBACK_ENABLED, "true") != "false",
            bottomTriggerPercent = arrowPct.coerceIn(10f, 45f),
            sideEnabled = resolveConfig(AppConfig.LONG_SWIPE_BACK_ENABLED, "true") != "false",
            sideThresholdPercent = sidePct.coerceIn(20f, 100f),
            sideAction = resolveConfig(AppConfig.LONG_SWIPE_BACK_ACTION, InkGestureLogic.ACTION_KILL).let {
                if (it == InkGestureLogic.ACTION_BACKGROUND) InkGestureLogic.ACTION_BACKGROUND else InkGestureLogic.ACTION_KILL
            },
            screenWidthPx = w,
            screenHeightPx = h,
            bottomStripPx = 24f * density,
            sideStripPx = 28f * density,
            sideMarginYPx = h * 0.10f,
            touchSlopPx = 11f * density,
        )
    }

    companion object {
        private val BOTTOM_ALLOWED_ACTIONS = setOf(
            "home",
            "custom_recents",
            AppConfig.DUMMY_TAKEOVER_ACTION,
            "back",
            "none",
        )
    }
}

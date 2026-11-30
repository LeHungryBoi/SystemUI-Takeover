package com.wide.takeover.hook

import android.content.Context
import android.content.Intent
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Parcel
import android.os.Parcelable
import android.os.SystemClock
import android.view.Choreographer
import android.view.SurfaceControl
import android.view.WindowManager
import com.wide.takeover.IHomeTransitionCallback
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coordinates interruptible, finger-following bottom-edge transitions across foreground Apps,
 * Grid Recents, and Takeover Launcher inside system_server.
 */
internal object UnifiedGestureTransitionController {
    private const val TAG = "EdgeX"

    const val MODE_LAUNCHER = 0
    const val MODE_RECENTS = 1

    const val OUTCOME_CANCEL_TO_APP = 0
    const val OUTCOME_SETTLE_TO_RECENTS = 1
    const val OUTCOME_SETTLE_TO_LAUNCHER = 2

    private const val RECENTS_START_WATCHDOG_MS = 200L
    private const val SETTLE_DURATION_MS = 210L

    private val animThread by lazy {
        HandlerThread("TakeoverUnifiedScrub").apply { start() }
    }
    private val animHandler by lazy { Handler(animThread.looper) }

    @Volatile
    private var configProvider: (String, String) -> String = { _, def -> def }

    @Volatile
    private var homeCallback: IHomeTransitionCallback? = null

    @Volatile
    private var txSetMatrix: Method? = null

    @Volatile
    private var txSetCornerRadius: Method? = null

    @Volatile
    private var reflectionInitialized = false

    private val sessionSeq = AtomicInteger(0)

    @Volatile
    private var currentSession: ScrubSession? = null

    private data class LeashTarget(
        val leash: SurfaceControl,
        val bounds: Rect,
        val isClosingApp: Boolean,
    )

    private class ScrubSession(
        val id: Int,
        val context: Context,
        val targetMode: Int,
        val downX: Float,
        val downY: Float,
        val screenBounds: Rect,
        val log: (String) -> Unit,
    ) {
        @Volatile var currentX: Float = downX
        @Volatile var currentY: Float = downY
        @Volatile var lastY: Float = downY
        @Volatile var lastEventTimeMs: Long = SystemClock.uptimeMillis()
        @Volatile var velocityY: Float = 0f
        @Volatile var progress: Float = 0f
        @Volatile var ended: Boolean = false
        @Volatile var settled: Boolean = false
        @Volatile var fallbackTriggered: Boolean = false
        @Volatile var controller: Any? = null
        @Volatile var appTargets: List<LeashTarget> = emptyList()
        @Volatile var wallpaperTargets: List<SurfaceControl> = emptyList()
        val runnerStarted = AtomicBoolean(false)
        var watchdogRunnable: Runnable? = null
        var activeFrameCallback: Choreographer.FrameCallback? = null
    }

    fun attachConfigProvider(provider: (String, String) -> String) {
        configProvider = provider
    }

    fun setHomeCallback(callbackBinder: IBinder?) {
        homeCallback = callbackBinder?.let { binder ->
            runCatching { IHomeTransitionCallback.Stub.asInterface(binder) }.getOrNull()
        }
    }

    fun resolveTargetModeForAction(action: String): Int =
        if (action == "home") MODE_LAUNCHER else MODE_RECENTS

    fun startScrub(
        context: Context,
        action: String,
        touchX: Float,
        touchY: Float,
        log: (String) -> Unit,
    ) {
        val targetMode = resolveTargetModeForAction(action)
        AppTransitionHook.cancelAllActiveAnimations()
        cancelPriorSessionIfUnsettled()

        val bounds = runCatching {
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .currentWindowMetrics
                .bounds
        }.getOrElse { Rect(0, 0, 1080, 2400) }

        val session = ScrubSession(
            id = sessionSeq.incrementAndGet(),
            context = context,
            targetMode = targetMode,
            downX = touchX,
            downY = touchY,
            screenBounds = bounds,
            log = log,
        )
        currentSession = session
        notifyHomeStart(targetMode)

        animHandler.post {
            if (currentSession !== session) return@post
            if (session.ended) {
                val quickOutcome = decideOutcome(
                    canceled = false,
                    progress = session.progress,
                    velocityY = session.velocityY,
                    targetMode = session.targetMode,
                )
                if (quickOutcome == OUTCOME_CANCEL_TO_APP) {
                    session.settled = true
                    return@post
                }
            }

            val atm = RecentTasksController.resolveActivityTaskManagerService(log)
            val intent = RecentTasksController.createQuickInteractiveHomeIntent(context, targetMode, log)
            RecentTasksController.preCaptureTopTaskAsync(context, atm, log)

            val started = if (atm != null) {
                startRecentsViaAtm(context.classLoader, atm, intent, session)
            } else {
                false
            }

            if (!started) {
                log("UnifiedGesture: startRecentsActivity unavailable, using home intent fallback")
                session.fallbackTriggered = true
                if (!session.ended || session.progress >= 0.14f) {
                    RecentTasksController.openUnifiedHome(context, targetMode, log)
                }
                return@post
            }

            val watchdog = Runnable {
                if (currentSession !== session) return@Runnable
                if (!session.runnerStarted.get() && !session.fallbackTriggered) {
                    session.fallbackTriggered = true
                    if (!session.ended) {
                        RecentTasksController.openUnifiedHome(context, targetMode, log)
                    }
                }
            }
            session.watchdogRunnable = watchdog
            animHandler.postDelayed(watchdog, RECENTS_START_WATCHDOG_MS)
        }
    }

    fun updateScrub(touchX: Float, touchY: Float) {
        val session = currentSession ?: return
        if (session.ended) return

        val now = SystemClock.uptimeMillis()
        val dtMs = (now - session.lastEventTimeMs).coerceAtLeast(1L)
        val instVelY = ((touchY - session.lastY) / dtMs.toFloat()) * 1000f
        session.velocityY = session.velocityY * 0.45f + instVelY * 0.55f
        session.lastY = touchY
        session.lastEventTimeMs = now
        session.currentX = touchX
        session.currentY = touchY

        val dragDx = touchX - session.downX
        val dragDy = touchY - session.downY
        val dragRange = (session.screenBounds.height() * 0.36f).coerceAtLeast(240f)
        val progress = ((-dragDy) / dragRange).coerceIn(0f, 1.15f)
        session.progress = progress

        notifyHomeProgress(progress, dragDx, dragDy)
        scheduleLiveScrubFrame(session)
    }

    fun endScrub(touchX: Float, touchY: Float, canceled: Boolean) {
        val session = currentSession ?: return
        if (session.ended) return
        session.currentX = touchX
        session.currentY = touchY
        session.ended = true

        val dragDx = touchX - session.downX
        val dragDy = touchY - session.downY
        val dragRange = (session.screenBounds.height() * 0.36f).coerceAtLeast(240f)
        val progress = ((-dragDy) / dragRange).coerceIn(0f, 1.15f)
        session.progress = progress

        val outcome = decideOutcome(
            canceled = canceled,
            progress = progress,
            velocityY = session.velocityY,
            targetMode = session.targetMode,
        )
        notifyHomeSettle(outcome)

        animHandler.post {
            session.watchdogRunnable?.let { animHandler.removeCallbacks(it) }
            session.watchdogRunnable = null

            if (session.runnerStarted.get() && session.controller != null) {
                runSettleAnimation(session, outcome, dragDx, dragDy)
            } else {
                session.settled = true
                if (!session.fallbackTriggered && outcome != OUTCOME_CANCEL_TO_APP) {
                    session.fallbackTriggered = true
                    val mode = if (outcome == OUTCOME_SETTLE_TO_LAUNCHER) MODE_LAUNCHER else MODE_RECENTS
                    RecentTasksController.openUnifiedHome(session.context, mode, session.log)
                }
            }
        }
    }

    fun decideOutcome(
        canceled: Boolean,
        progress: Float,
        velocityY: Float,
        targetMode: Int,
    ): Int {
        if (canceled) return OUTCOME_CANCEL_TO_APP
        val upwardFling = velocityY < -550f
        if (progress < 0.16f && !upwardFling) {
            return OUTCOME_CANCEL_TO_APP
        }
        return if (targetMode == MODE_LAUNCHER) {
            OUTCOME_SETTLE_TO_LAUNCHER
        } else {
            OUTCOME_SETTLE_TO_RECENTS
        }
    }

    private fun cancelPriorSessionIfUnsettled() {
        val previous = currentSession ?: return
        previous.watchdogRunnable?.let { animHandler.removeCallbacks(it) }
        previous.activeFrameCallback?.let { cb ->
            runCatching { Choreographer.getInstance().removeFrameCallback(cb) }
        }
        val ctrl = previous.controller
        if (ctrl != null && !previous.settled) {
            previous.settled = true
            val toHome = previous.targetMode == MODE_LAUNCHER || previous.progress >= 0.35f
            invokeControllerFinish(ctrl, toHome = toHome, sendUserLeaveHint = toHome)
        }
        currentSession = null
    }

    private fun scheduleLiveScrubFrame(session: ScrubSession) {
        if (!session.runnerStarted.get() || session.appTargets.isEmpty()) return
        animHandler.post {
            if (currentSession !== session || session.ended || session.settled) return@post
            applyScrubFrame(
                session = session,
                progress = session.progress,
                dragDx = session.currentX - session.downX,
                dragDy = session.currentY - session.downY,
            )
        }
    }

    private fun applyScrubFrame(
        session: ScrubSession,
        progress: Float,
        dragDx: Float,
        dragDy: Float,
    ) {
        ensureTxReflection()
        val maxAngle = AppTransitionPolicy.resolveRotationDegrees(configProvider)
        val matrix = Matrix()
        val float9 = FloatArray(9)
        val tx = SurfaceControl.Transaction()
        try {
            session.wallpaperTargets.forEach { wp ->
                if (wp.isValid) {
                    tx.setVisibility(wp, true)
                    tx.setAlpha(wp, 1f)
                }
            }
            for (target in session.appTargets) {
                if (!target.leash.isValid || target.bounds.isEmpty) continue
                val full = TransitionOriginRegistry.toBoundsRect(target.bounds)
                val frame = AppTransitionPolicy.computeScrubFrame(
                    progress = progress,
                    dragDxPx = dragDx,
                    dragDyPx = dragDy,
                    fullBounds = full,
                    maxRotationDegrees = maxAngle,
                )
                tx.setVisibility(target.leash, true)
                tx.setLayer(target.leash, 400)
                applyLeashTransform(
                    tx = tx,
                    leash = target.leash,
                    bounds = target.bounds,
                    scale = frame.scale,
                    rotationDeg = frame.rotationDeg,
                    centerX = frame.centerX,
                    centerY = frame.centerY,
                    cornerRadiusPx = frame.cornerRadiusPx,
                    alpha = frame.alpha,
                    matrix = matrix,
                    float9 = float9,
                )
            }
            tx.apply()
        } finally {
            runCatching { tx.close() }
        }
    }

    private fun runSettleAnimation(
        session: ScrubSession,
        outcome: Int,
        startDragDx: Float,
        startDragDy: Float,
    ) {
        ensureTxReflection()
        val ctrl = session.controller ?: return
        val closingApps = session.appTargets
        if (closingApps.isEmpty()) {
            session.settled = true
            val toHome = outcome != OUTCOME_CANCEL_TO_APP
            invokeControllerFinish(ctrl, toHome = toHome, sendUserLeaveHint = toHome)
            return
        }

        val maxAngle = AppTransitionPolicy.resolveRotationDegrees(configProvider)
        val startProgress = session.progress
        val startTimeNs = SystemClock.uptimeMillis() * 1_000_000L
        val durationNs = SETTLE_DURATION_MS * 1_000_000L
        val matrix = Matrix()
        val float9 = FloatArray(9)

        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (currentSession !== session || session.settled) return

                val elapsedNs = (frameTimeNanos - startTimeNs).coerceAtLeast(0L)
                val rawT = (elapsedNs.toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)
                val eased = AppTransitionPolicy.easeOutCubic(rawT)

                val tx = SurfaceControl.Transaction()
                try {
                    for (target in closingApps) {
                        if (!target.leash.isValid || target.bounds.isEmpty) continue
                        val full = TransitionOriginRegistry.toBoundsRect(target.bounds)
                        val startFrame = AppTransitionPolicy.computeScrubFrame(
                            progress = startProgress,
                            dragDxPx = startDragDx,
                            dragDyPx = startDragDy,
                            fullBounds = full,
                            maxRotationDegrees = maxAngle,
                        )
                        val (endScale, endRot, endCx, endCy, endCorner, endAlpha) = when (outcome) {
                            OUTCOME_CANCEL_TO_APP -> SettleTarget(
                                scale = 1f,
                                rotationDeg = 0f,
                                centerX = full.centerX,
                                centerY = full.centerY,
                                cornerRadius = 0f,
                                alpha = 1f,
                            )
                            OUTCOME_SETTLE_TO_RECENTS -> {
                                val cardBounds = TransitionOriginRegistry.getFirstRecentsCardBounds()
                                    ?: AppTransitionPolicy.BoundsRect(
                                        left = full.width * 0.06f,
                                        top = full.height * 0.14f,
                                        right = full.width * 0.48f,
                                        bottom = full.height * 0.44f,
                                    )
                                SettleTarget(
                                    scale = (cardBounds.width / full.width).coerceIn(0.28f, 0.52f),
                                    rotationDeg = 0f,
                                    centerX = cardBounds.centerX,
                                    centerY = cardBounds.centerY,
                                    cornerRadius = 56f,
                                    alpha = if (eased < 0.72f) 1f else AppTransitionPolicy.lerp(1f, 0f, (eased - 0.72f) / 0.28f),
                                )
                            }
                            else -> SettleTarget(
                                scale = 0.22f,
                                rotationDeg = maxAngle.coerceIn(0f, 180f),
                                centerX = full.centerX,
                                centerY = full.centerY,
                                cornerRadius = 92f,
                                alpha = if (eased < 0.55f) 1f else AppTransitionPolicy.lerp(1f, 0f, (eased - 0.55f) / 0.45f),
                            )
                        }

                        val scale = AppTransitionPolicy.lerp(startFrame.scale, endScale, eased)
                        val rot = AppTransitionPolicy.lerp(startFrame.rotationDeg, endRot, eased)
                        val cx = AppTransitionPolicy.lerp(startFrame.centerX, endCx, eased)
                        val cy = AppTransitionPolicy.lerp(startFrame.centerY, endCy, eased)
                        val corner = AppTransitionPolicy.lerp(startFrame.cornerRadiusPx, endCorner, eased)
                        val alpha = if (outcome == OUTCOME_CANCEL_TO_APP) 1f else endAlpha

                        tx.setVisibility(target.leash, true)
                        tx.setLayer(target.leash, 400)
                        applyLeashTransform(
                            tx = tx,
                            leash = target.leash,
                            bounds = target.bounds,
                            scale = scale,
                            rotationDeg = rot,
                            centerX = cx,
                            centerY = cy,
                            cornerRadiusPx = corner,
                            alpha = alpha,
                            matrix = matrix,
                            float9 = float9,
                        )
                    }
                    tx.apply()
                } finally {
                    runCatching { tx.close() }
                }

                if (rawT < 1f) {
                    Choreographer.getInstance().postFrameCallback(this)
                } else {
                    session.settled = true
                    val toHome = outcome != OUTCOME_CANCEL_TO_APP
                    invokeControllerFinish(ctrl, toHome = toHome, sendUserLeaveHint = toHome)
                    if (currentSession === session) {
                        currentSession = null
                    }
                }
            }
        }
        session.activeFrameCallback = callback
        Choreographer.getInstance().postFrameCallback(callback)
    }

    private data class SettleTarget(
        val scale: Float,
        val rotationDeg: Float,
        val centerX: Float,
        val centerY: Float,
        val cornerRadius: Float,
        val alpha: Float,
    )

    private fun applyLeashTransform(
        tx: SurfaceControl.Transaction,
        leash: SurfaceControl,
        bounds: Rect,
        scale: Float,
        rotationDeg: Float,
        centerX: Float,
        centerY: Float,
        cornerRadiusPx: Float,
        alpha: Float,
        matrix: Matrix,
        float9: FloatArray,
    ) {
        val w = bounds.width()
        val h = bounds.height()
        if (w <= 0 || h <= 0) return

        val cx = w / 2f
        val cy = h / 2f
        matrix.reset()
        matrix.postTranslate(-cx, -cy)
        matrix.postScale(scale, scale)
        if (rotationDeg != 0f) {
            matrix.postRotate(rotationDeg)
        }
        matrix.postTranslate(centerX, centerY)
        matrix.getValues(float9)

        txSetMatrix?.invoke(
            tx,
            leash,
            float9[Matrix.MSCALE_X],
            float9[Matrix.MSKEW_Y],
            float9[Matrix.MSKEW_X],
            float9[Matrix.MSCALE_Y],
        )
        tx.setPosition(leash, float9[Matrix.MTRANS_X], float9[Matrix.MTRANS_Y])
        tx.setCrop(leash, Rect(0, 0, w, h))
        txSetCornerRadius?.invoke(tx, leash, cornerRadiusPx)
        tx.setAlpha(leash, alpha)
    }

    private fun startRecentsViaAtm(
        classLoader: ClassLoader,
        atm: Any,
        intent: Intent,
        session: ScrubSession,
    ): Boolean = runCatching {
        val runnerProxy = buildRecentsAnimationRunnerProxy(classLoader, session)
        val method = atm.javaClass.methods.firstOrNull { m ->
            m.name == "startRecentsActivity" &&
                m.parameterTypes.size == 3 &&
                m.parameterTypes[0] == Intent::class.java &&
                m.parameterTypes[2].name == "android.view.IRecentsAnimationRunner"
        } ?: return@runCatching false

        val arg1: Any? = when (method.parameterTypes[1]) {
            Long::class.javaPrimitiveType, Long::class.java -> SystemClock.uptimeMillis()
            else -> null
        }

        val callingId = Binder.clearCallingIdentity()
        try {
            method.invoke(atm, intent, arg1, runnerProxy)
        } finally {
            Binder.restoreCallingIdentity(callingId)
        }
        true
    }.onFailure { t ->
        XposedBridge.log("$TAG: startRecentsActivity failed: ${t.javaClass.simpleName}: ${t.message}")
    }.getOrDefault(false)

    private fun buildRecentsAnimationRunnerProxy(
        classLoader: ClassLoader,
        session: ScrubSession,
    ): Any {
        val runnerClass = Class.forName("android.view.IRecentsAnimationRunner", false, classLoader)
        val stubClass = Class.forName("android.view.IRecentsAnimationRunner\$Stub", false, classLoader)
        val ctrlStubClass = Class.forName("android.view.IRecentsAnimationController\$Stub", false, classLoader)
        val ctrlAsInterface = ctrlStubClass.getMethod("asInterface", IBinder::class.java)
        val remoteTargetClass = Class.forName("android.view.RemoteAnimationTarget", false, classLoader)
        @Suppress("UNCHECKED_CAST")
        val targetCreator = remoteTargetClass.getField("CREATOR").get(null) as Parcelable.Creator<Any>

        val descriptor = readStaticString(stubClass, "DESCRIPTOR", "android.view.IRecentsAnimationRunner")
        val txCancel = readStaticInt(stubClass, "TRANSACTION_onAnimationCanceled", IBinder.FIRST_CALL_TRANSACTION + 1)
        val txStart = readStaticInt(stubClass, "TRANSACTION_onAnimationStart", IBinder.FIRST_CALL_TRANSACTION + 2)

        val binder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                when (code) {
                    txStart -> {
                        data.enforceInterface(descriptor)
                        val ctrlBinder = data.readStrongBinder()
                        val controller = ctrlBinder?.let { runCatching { ctrlAsInterface.invoke(null, it) }.getOrNull() }
                        val apps = data.createTypedArray(targetCreator)
                        val wallpapers = data.createTypedArray(targetCreator)
                        handleRunnerStart(session, controller, apps, wallpapers)
                        return true
                    }
                    txCancel -> {
                        data.enforceInterface(descriptor)
                        handleRunnerCancel(session)
                        return true
                    }
                }
                return super.onTransact(code, data, reply, flags)
            }
        }

        return Proxy.newProxyInstance(classLoader, arrayOf(runnerClass)) { proxy, method, args ->
            when (method.name) {
                "asBinder" -> binder
                "onAnimationStart" -> {
                    val controller = args?.getOrNull(0)
                    val apps = args?.getOrNull(1) as? Array<*>
                    val wallpapers = args?.getOrNull(2) as? Array<*>
                    handleRunnerStart(session, controller, apps, wallpapers)
                    null
                }
                "onAnimationCanceled" -> {
                    handleRunnerCancel(session)
                    null
                }
                "onTasksAppeared" -> null
                "toString" -> "TakeoverRecentsAnimationRunner"
                "hashCode" -> System.identityHashCode(binder)
                "equals" -> args?.getOrNull(0) === proxy
                else -> null
            }
        }
    }

    private fun handleRunnerStart(
        session: ScrubSession,
        controller: Any?,
        apps: Array<*>?,
        wallpapers: Array<*>?,
    ) {
        animHandler.post {
            session.watchdogRunnable?.let { animHandler.removeCallbacks(it) }
            session.watchdogRunnable = null

            if (currentSession !== session) {
                if (controller != null) {
                    invokeControllerFinish(controller, toHome = false, sendUserLeaveHint = false)
                }
                return@post
            }

            session.controller = controller
            session.appTargets = extractAppTargets(apps)
            session.wallpaperTargets = extractWallpaperLeashes(wallpapers)
            session.runnerStarted.set(true)

            runCatching {
                controller?.let { XposedHelpers.callMethod(it, "setInputConsumerEnabled", false) }
            }

            if (session.ended && !session.settled) {
                val outcome = decideOutcome(
                    canceled = false,
                    progress = session.progress,
                    velocityY = session.velocityY,
                    targetMode = session.targetMode,
                )
                runSettleAnimation(
                    session = session,
                    outcome = outcome,
                    startDragDx = session.currentX - session.downX,
                    startDragDy = session.currentY - session.downY,
                )
            } else if (!session.ended) {
                applyScrubFrame(
                    session = session,
                    progress = session.progress,
                    dragDx = session.currentX - session.downX,
                    dragDy = session.currentY - session.downY,
                )
            }
        }
    }

    private fun handleRunnerCancel(session: ScrubSession) {
        animHandler.post {
            session.watchdogRunnable?.let { animHandler.removeCallbacks(it) }
            session.watchdogRunnable = null
            if (currentSession === session && !session.settled) {
                session.settled = true
                notifyHomeSettle(OUTCOME_CANCEL_TO_APP)
                currentSession = null
            }
        }
    }

    private fun extractAppTargets(apps: Array<*>?): List<LeashTarget> {
        if (apps == null) return emptyList()
        val result = ArrayList<LeashTarget>(apps.size)
        for (target in apps) {
            if (target == null) continue
            val leash = runCatching { XposedHelpers.getObjectField(target, "leash") as? SurfaceControl }.getOrNull()
                ?: continue
            val mode = runCatching { XposedHelpers.getIntField(target, "mode") }.getOrDefault(1)
            val bounds = runCatching {
                (XposedHelpers.getObjectField(target, "screenSpaceBounds") as? Rect)
                    ?: (XposedHelpers.getObjectField(target, "sourceContainerBounds") as? Rect)
                    ?: (XposedHelpers.getObjectField(target, "localBounds") as? Rect)
            }.getOrNull() ?: Rect(0, 0, 1080, 2400)
            // Keep closing app targets (MODE_CLOSING = 1), or any non-home app target
            val taskInfo = runCatching { XposedHelpers.getObjectField(target, "taskInfo") }.getOrNull()
            val actType = taskInfo?.let {
                runCatching { (XposedHelpers.callMethod(it, "getActivityType") as? Number)?.toInt() }.getOrNull()
            } ?: AppTransitionPolicy.ACTIVITY_TYPE_STANDARD
            if (actType != AppTransitionPolicy.ACTIVITY_TYPE_HOME) {
                result.add(LeashTarget(leash = leash, bounds = Rect(bounds), isClosingApp = mode == 1))
            }
        }
        return result
    }

    private fun extractWallpaperLeashes(wallpapers: Array<*>?): List<SurfaceControl> {
        if (wallpapers == null) return emptyList()
        return wallpapers.mapNotNull { target ->
            if (target == null) return@mapNotNull null
            runCatching { XposedHelpers.getObjectField(target, "leash") as? SurfaceControl }.getOrNull()
        }
    }

    private fun invokeControllerFinish(controller: Any, toHome: Boolean, sendUserLeaveHint: Boolean) {
        val methods = controller.javaClass.methods.filter { it.name == "finish" }
        methods.firstOrNull { m ->
            val p = m.parameterTypes
            p.size == 2 && p[0] == Boolean::class.javaPrimitiveType && p[1] == Boolean::class.javaPrimitiveType
        }?.let { m ->
            runCatching { m.invoke(controller, toHome, sendUserLeaveHint) }
            return
        }
        methods.firstOrNull { m ->
            val p = m.parameterTypes
            p.size == 3 && p[0] == Boolean::class.javaPrimitiveType && p[1] == Boolean::class.javaPrimitiveType
        }?.let { m ->
            runCatching { m.invoke(controller, toHome, sendUserLeaveHint, null) }
        }
    }

    private fun notifyHomeStart(targetMode: Int) {
        runCatching { homeCallback?.onScrubStart(targetMode) }
    }

    private fun notifyHomeProgress(progress: Float, dx: Float, dy: Float) {
        runCatching { homeCallback?.onScrubProgress(progress, dx, dy) }
    }

    private fun notifyHomeSettle(outcome: Int) {
        runCatching { homeCallback?.onScrubSettle(outcome) }
    }

    private fun ensureTxReflection() {
        if (reflectionInitialized) return
        synchronized(this) {
            if (reflectionInitialized) return
            txSetMatrix = runCatching {
                SurfaceControl.Transaction::class.java.getMethod(
                    "setMatrix",
                    SurfaceControl::class.java,
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                )
            }.getOrNull()
            txSetCornerRadius = runCatching {
                SurfaceControl.Transaction::class.java.getMethod(
                    "setCornerRadius",
                    SurfaceControl::class.java,
                    Float::class.javaPrimitiveType,
                )
            }.getOrNull()
            reflectionInitialized = true
        }
    }

    private fun readStaticInt(cls: Class<*>, name: String, fallback: Int): Int =
        runCatching {
            val f = cls.getDeclaredField(name)
            f.isAccessible = true
            f.getInt(null)
        }.getOrDefault(fallback)

    private fun readStaticString(cls: Class<*>, name: String, fallback: String): String =
        runCatching {
            val f = cls.getDeclaredField(name)
            f.isAccessible = true
            f.get(null) as? String ?: fallback
        }.getOrDefault(fallback)
}

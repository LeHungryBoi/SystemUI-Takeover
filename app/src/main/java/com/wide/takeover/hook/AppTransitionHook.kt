package com.wide.takeover.hook

import android.app.ActivityManager
import android.content.Context
import android.content.ComponentName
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
import com.wide.takeover.BuildConfig
import com.wide.takeover.config.AppConfig
import com.wide.takeover.recents.RecentsGridSpec
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hooks system_server's TransitionController.requestStartTransition on AOSP Android 14-17
 * and supplies a custom IRemoteTransition that animates Task-level App Open/Close transitions
 * with synchronized Scale + Rotation via SurfaceControl.Transaction.
 */
internal object AppTransitionHook {
    private const val TAG = "EdgeX"

    private val installed = AtomicBoolean(false)

    @Volatile
    private var configProvider: (String, String) -> String = { _, def -> def }

    private val animThread by lazy {
        HandlerThread("TakeoverTransitionAnim").apply { start() }
    }
    private val animHandler by lazy { Handler(animThread.looper) }

    private val activeAnimations = ConcurrentHashMap<IBinder, ActiveAnimation>()

    @Volatile
    private var reflectionCache: TransitionReflection? = null

    private data class TransitionReflection(
        val classLoader: ClassLoader,
        val descriptor: String,
        val txStartAnimation: Int,
        val txMergeAnimation: Int,
        val txOnTransitionConsumed: Int,
        val txTakeOverAnimation: Int,
        val infoCreator: Parcelable.Creator<*>,
        val finishAsInterface: Method,
        val finishOnFinished: Method,
        val finishTransactionCode: Int,
        val finishDescriptor: String,
        val infoGetChanges: Method,
        val changeGetLeash: Method,
        val changeGetMode: Method,
        val changeGetFlags: Method,
        val changeGetTaskInfo: Method,
        val changeGetStartAbsBounds: Method,
        val changeGetEndAbsBounds: Method,
        val changeGetParent: Method,
        val changeGetContainer: Method,
        val flagIsWallpaper: Int,
        val flagIsDisplay: Int,
        val txSetMatrix: Method?,
        val txSetCornerRadius: Method?,
    )

    private data class LeashTarget(
        val leash: SurfaceControl,
        val bounds: Rect,
        val baseLayer: Int,
        val taskId: Int,
        val packageName: String,
        val originalParent: SurfaceControl?,
        val parentOffsetX: Float,
        val parentOffsetY: Float,
        val isHome: Boolean = false,
    )

    private data class RemoteRouteHint(
        val appToRecents: TransitionOriginRegistry.PendingAppToRecents? = null,
        val pendingOrigin: TransitionOriginRegistry.PendingOrigin? = null,
    )

    private class ActiveAnimation(
        val token: IBinder,
        val animatedLeash: SurfaceControl,
        val finishBinder: IBinder?,
        val finishCallback: Any?,
        val reflection: TransitionReflection,
        val watchdog: Runnable,
        val previewSurfaces: List<TransitionPreviewSurface>,
        val shellEngine: AppShellTransitionEngine? = null,
        val cardEngine: AppCardTransitionEngine? = null,
        @Volatile var cancelled: Boolean = false,
        @Volatile var finished: Boolean = false,
    ) {
        var frameCallback: Choreographer.FrameCallback? = null
    }

    fun attachConfigProvider(provider: (String, String) -> String) {
        configProvider = provider
    }

    fun cancelAllActiveAnimations() {
        val tokens = activeAnimations.keys().toList()
        tokens.forEach { token -> cancelActiveAnimation(token) }
    }

    fun installHooks(classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return

        try {
            val transitionControllerClass = XposedHelpers.findClass(
                "com.android.server.wm.TransitionController",
                classLoader,
            )

            val recentsFlagMask = resolveWindowManagerFlag(classLoader, "TRANSIT_FLAG_IS_RECENTS", 0x80)
            val keyguardFlagMask = resolveKeyguardFlagMask(classLoader)

            val hooked = XposedBridge.hookAllMethods(
                transitionControllerClass,
                "requestStartTransition",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        handleRequestStartTransition(
                            param = param,
                            classLoader = classLoader,
                            recentsFlagMask = recentsFlagMask,
                            keyguardFlagMask = keyguardFlagMask,
                        )
                    }
                },
            )

            val msg = "AppTransitionHook: hooked TransitionController#requestStartTransition (${hooked.size} overload(s))"
            XposedBridge.log("$TAG: $msg")
            RecentTasksDiagnostics.record(msg)
        } catch (t: Throwable) {
            val msg = "AppTransitionHook: failed to hook TransitionController: ${t.javaClass.simpleName}: ${t.message}"
            XposedBridge.log("$TAG: $msg")
            RecentTasksDiagnostics.record(msg)
        }
    }

    private fun handleRequestStartTransition(
        param: XC_MethodHook.MethodHookParam,
        classLoader: ClassLoader,
        recentsFlagMask: Int,
        keyguardFlagMask: Int,
    ) {
        if (!AppTransitionPolicy.isEnabled(configProvider)) return

        val paramTypes = (param.method as? Method)?.parameterTypes ?: return
        var transitionObj: Any? = null
        var startTaskObj: Any? = null
        var remoteIdx = -1
        var displayChangeObj: Any? = null

        paramTypes.forEachIndexed { index, type ->
            val name = type.name
            when {
                name == "com.android.server.wm.Transition" -> transitionObj = param.args[index]
                name == "com.android.server.wm.Task" -> startTaskObj = param.args[index]
                name == "android.window.RemoteTransition" -> remoteIdx = index
                name.endsWith("DisplayChange") -> displayChangeObj = param.args[index]
            }
        }

        if (transitionObj == null || remoteIdx < 0) return

        val transitionType = extractInt(transitionObj, "getType", "mType", defaultValue = -1)
        val transitionFlags = extractInt(transitionObj, "getFlags", "mFlags", defaultValue = 0)
        val isRecents = (transitionFlags and recentsFlagMask) != 0
        val isKeyguard = (transitionFlags and keyguardFlagMask) != 0

        val (startActivityType, startPkg, startCls) = startTaskObj?.let { extractTaskMeta(it) }
            ?: Triple(AppTransitionPolicy.ACTIVITY_TYPE_UNDEFINED, "", "")
        val participants = extractParticipants(transitionObj)

        val peekTaskIds = participants.map { it.taskId }.filter { it >= 0 }.toMutableSet()
        startTaskObj?.let { task -> extractInt(task, "mTaskId", "mTaskId", -1).takeIf { it >= 0 } }?.let(peekTaskIds::add)
        val peekPkgs = participants.map { it.packageName }.filter { it.isNotBlank() }.toMutableSet()
        if (startPkg.isNotBlank()) peekPkgs.add(startPkg)
        val peekOrigin = TransitionOriginRegistry.peekPendingOriginForCandidates(peekTaskIds, peekPkgs)
        val pendingCardOrigin = peekOrigin?.takeIf { it.kind == TransitionOriginRegistry.OriginKind.RECENTS_CARD }

        val shouldIntercept = AppTransitionPolicy.shouldAttachRemoteTransition(
            transitionType = transitionType,
            hasDisplayChange = displayChangeObj != null,
            // A tracked Recents-card switch must always be intercepted, even when the platform flags
            // the recents-originated transition.
            isRecentsTransition = isRecents && pendingCardOrigin == null,
            isKeyguardTransition = isKeyguard,
            hasStartTask = startTaskObj != null,
            startTaskActivityType = startActivityType,
            startTaskPackage = startPkg,
            startTaskClass = startCls,
            participants = participants,
        )
        if (!shouldIntercept) return

        val candidateTaskIds = peekTaskIds
        val candidatePkgs = peekPkgs

        // Bind origin hints at request time so multi-second WM handoff delays never lose the origin rect.
        // Only peek here: the registry entry is consumed when the remote animation actually starts,
        // because a superseded request must not swallow the hint for the real transition.
        val isHomeOpenRequest = startActivityType == AppTransitionPolicy.ACTIVITY_TYPE_HOME ||
            candidatePkgs.contains(BuildConfig.APPLICATION_ID)
        val appToRecentsHint = if (isHomeOpenRequest) {
            TransitionOriginRegistry.peekPendingAppToRecents()
        } else {
            null
        }
        val originHint = peekOrigin
        val hint = RemoteRouteHint(appToRecents = appToRecentsHint, pendingOrigin = originHint)
        XposedBridge.log(
            "$TAG: AppTransitionHook request transcript type=$transitionType recents=$isRecents " +
                "homeOpen=$isHomeOpenRequest startTask=$startTaskObj startType=$startActivityType startPkg='$startPkg' " +
                "candidates=$candidateTaskIds pkgs=$candidatePkgs appToRecents=${appToRecentsHint != null} " +
                "origin=${originHint?.kind} task=${originHint?.taskId} bounds=${originHint?.bounds}",
        )

        val remote = runCatching { buildRemoteTransition(classLoader, hint) }
            .onFailure { t ->
                XposedBridge.log("$TAG: AppTransitionHook buildRemoteTransition failed: ${t.javaClass.simpleName}: ${t.message}")
            }.getOrNull() ?: return
        param.args[remoteIdx] = remote
    }

    private fun buildRemoteTransition(classLoader: ClassLoader, hint: RemoteRouteHint): Any {
        val reflection = getOrCreateReflection(classLoader)
        val iRemoteTransitionClass = Class.forName("android.window.IRemoteTransition", false, classLoader)
        val remoteTransitionClass = Class.forName("android.window.RemoteTransition", false, classLoader)

        val binder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                when (code) {
                    reflection.txStartAnimation -> {
                        data.enforceInterface(reflection.descriptor)
                        val token = data.readStrongBinder()
                        val info = if (data.readInt() != 0) {
                            reflection.infoCreator.createFromParcel(data)
                        } else {
                            null
                        }
                        val tx = if (data.readInt() != 0) {
                            SurfaceControl.Transaction.CREATOR.createFromParcel(data)
                        } else {
                            null
                        }
                        val finishBinder = data.readStrongBinder()
                        val finishCallback = finishBinder?.let {
                            runCatching { reflection.finishAsInterface.invoke(null, it) }.getOrNull()
                        }
                        startScaleRotateAnimation(token, info, tx, finishBinder, finishCallback, reflection, hint)
                        return true
                    }
                    reflection.txMergeAnimation -> {
                        data.enforceInterface(reflection.descriptor)
                        val mergeToken = data.readStrongBinder()
                        if (data.readInt() != 0) {
                            reflection.infoCreator.createFromParcel(data)
                        }
                        val tx = if (data.readInt() != 0) {
                            SurfaceControl.Transaction.CREATOR.createFromParcel(data)
                        } else {
                            null
                        }
                        data.readStrongBinder() // mergeTarget
                        val finishBinder = data.readStrongBinder()
                        val finishCallback = finishBinder?.let {
                            runCatching { reflection.finishAsInterface.invoke(null, it) }.getOrNull()
                        }
                        runCatching { tx?.close() }
                        animHandler.post {
                            if (mergeToken != null) {
                                activeAnimations.remove(mergeToken)?.let { active ->
                                    active.cancelled = true
                                    cleanupActiveAnimation(active)
                                }
                            }
                            invokeFinishCallback(finishBinder, finishCallback, reflection)
                        }
                        return true
                    }
                    reflection.txOnTransitionConsumed -> {
                        data.enforceInterface(reflection.descriptor)
                        val token = data.readStrongBinder()
                        data.readInt() // aborted
                        if (token != null) {
                            cancelActiveAnimation(token)
                        }
                        return true
                    }
                    reflection.txTakeOverAnimation -> {
                        if (reflection.txTakeOverAnimation > 0) {
                            data.enforceInterface(reflection.descriptor)
                            val token = data.readStrongBinder()
                            val info = if (data.readInt() != 0) {
                                reflection.infoCreator.createFromParcel(data)
                            } else {
                                null
                            }
                            val tx = if (data.readInt() != 0) {
                                SurfaceControl.Transaction.CREATOR.createFromParcel(data)
                            } else {
                                null
                            }
                            val finishBinder = data.readStrongBinder()
                            val finishCallback = finishBinder?.let {
                                runCatching { reflection.finishAsInterface.invoke(null, it) }.getOrNull()
                            }
                            startScaleRotateAnimation(token, info, tx, finishBinder, finishCallback, reflection, hint)
                            return true
                        }
                    }
                }
                return super.onTransact(code, data, reply, flags)
            }
        }

        val iRemoteProxy = Proxy.newProxyInstance(
            classLoader,
            arrayOf(iRemoteTransitionClass),
        ) { proxy, method, args ->
            when (method.name) {
                "asBinder" -> binder
                "toString" -> "TakeoverScaleRotateRemoteTransition"
                "hashCode" -> System.identityHashCode(binder)
                "equals" -> args?.getOrNull(0) === proxy
                else -> null
            }
        }

        return instantiateRemoteTransition(remoteTransitionClass, iRemoteProxy)
    }

    private fun instantiateRemoteTransition(remoteTransitionClass: Class<*>, iRemote: Any): Any {
        val constructors: Array<Constructor<*>> = remoteTransitionClass.declaredConstructors
        constructors.firstOrNull { ctor ->
            val types = ctor.parameterTypes
            types.size == 2 &&
                types[0].name == "android.window.IRemoteTransition" &&
                types[1] == String::class.java
        }?.let { ctor ->
            ctor.isAccessible = true
            return ctor.newInstance(iRemote, "TakeoverScaleRotate")
        }

        constructors.firstOrNull { ctor ->
            val types = ctor.parameterTypes
            types.size == 3 &&
                types[0].name == "android.window.IRemoteTransition" &&
                types[2] == String::class.java
        }?.let { ctor ->
            ctor.isAccessible = true
            return ctor.newInstance(iRemote, null, "TakeoverScaleRotate")
        }

        constructors.firstOrNull { ctor ->
            val types = ctor.parameterTypes
            types.size == 1 && types[0].name == "android.window.IRemoteTransition"
        }?.let { ctor ->
            ctor.isAccessible = true
            return ctor.newInstance(iRemote)
        }

        error("No compatible RemoteTransition constructor found")
    }

    private fun startScaleRotateAnimation(
        token: IBinder?,
        info: Any?,
        startTx: SurfaceControl.Transaction?,
        finishBinder: IBinder?,
        finishCallback: Any?,
        reflection: TransitionReflection,
        hint: RemoteRouteHint,
    ) {
        if (token == null || info == null) {
            runCatching { startTx?.apply() }
            runCatching { startTx?.close() }
            invokeFinishCallback(finishBinder, finishCallback, reflection)
            return
        }

        val rawChanges = runCatching {
            reflection.infoGetChanges.invoke(info) as? List<*>
        }.getOrNull().orEmpty()

        val specs = ArrayList<AppTransitionPolicy.TransitionChangeSpec>(rawChanges.size)
        val targets = HashMap<Int, LeashTarget>(rawChanges.size)
        val wallpaperLeashes = ArrayList<SurfaceControl>()

        rawChanges.forEachIndexed { index, change ->
            if (change == null) return@forEachIndexed
            val leash = runCatching {
                reflection.changeGetLeash.invoke(change) as? SurfaceControl
            }.getOrNull() ?: return@forEachIndexed
            val mode = runCatching {
                (reflection.changeGetMode.invoke(change) as? Number)?.toInt() ?: 0
            }.getOrDefault(0)
            val flags = runCatching {
                (reflection.changeGetFlags.invoke(change) as? Number)?.toInt() ?: 0
            }.getOrDefault(0)
            val isWallpaper = (flags and reflection.flagIsWallpaper) != 0
            val isDisplay = (flags and reflection.flagIsDisplay) != 0
            val parent = runCatching { reflection.changeGetParent.invoke(change) }.getOrNull()
            val taskInfo = runCatching {
                reflection.changeGetTaskInfo.invoke(change) as? ActivityManager.RunningTaskInfo
            }.getOrNull()
            val endBounds = runCatching {
                reflection.changeGetEndAbsBounds.invoke(change) as? Rect
            }.getOrNull()
            val startBounds = runCatching {
                reflection.changeGetStartAbsBounds.invoke(change) as? Rect
            }.getOrNull()

            val effectiveBounds = when {
                endBounds != null && !endBounds.isEmpty -> Rect(endBounds)
                startBounds != null && !startBounds.isEmpty -> Rect(startBounds)
                else -> Rect()
            }

            if (isWallpaper && (mode == AppTransitionPolicy.TRANSIT_OPEN || mode == AppTransitionPolicy.TRANSIT_TO_FRONT)) {
                wallpaperLeashes.add(leash)
            }

            val (actType, pkg, cls) = taskInfo?.let { extractRunningTaskMeta(it) }
                ?: Triple(AppTransitionPolicy.ACTIVITY_TYPE_UNDEFINED, "", "")

            specs.add(
                AppTransitionPolicy.TransitionChangeSpec(
                    index = index,
                    mode = mode,
                    taskId = taskInfo?.taskId ?: -1,
                    activityType = actType,
                    packageName = pkg,
                    className = cls,
                    isWallpaper = isWallpaper,
                    isDisplay = isDisplay,
                    hasParent = parent != null,
                ),
            )
            val origParentInfo = resolveOriginalParent(change, reflection.classLoader, reflection.changeGetContainer)
            targets[index] = LeashTarget(
                leash = leash,
                bounds = effectiveBounds,
                baseLayer = rawChanges.size - index,
                taskId = taskInfo?.taskId ?: -1,
                packageName = pkg,
                originalParent = origParentInfo?.first,
                parentOffsetX = origParentInfo?.second ?: 0f,
                parentOffsetY = origParentInfo?.third ?: 0f,
                isHome = actType == AppTransitionPolicy.ACTIVITY_TYPE_HOME,
            )
        }

        val plan = AppTransitionPolicy.classifyTransition(specs)
        val primary = targets[plan.primaryIndex]
        val secondary = plan.secondaryIndex?.let { targets[it] }

        if (plan.kind == AppTransitionPolicy.TransitionKind.IGNORE || primary == null || primary.bounds.isEmpty) {
            runCatching { startTx?.apply() }
            runCatching { startTx?.close() }
            invokeFinishCallback(finishBinder, finishCallback, reflection)
            return
        }

        val durationMs = AppTransitionPolicy.resolveDurationMs(configProvider)
        val maxAngle = AppTransitionPolicy.resolveRotationDegrees(configProvider)
        val transitionStyle = AppTransitionPolicy.resolveStyle(configProvider)
        val fullBounds = TransitionOriginRegistry.toBoundsRect(primary.bounds)
        val transitionIsOpening =
            plan.kind == AppTransitionPolicy.TransitionKind.OPEN_APP ||
                plan.kind == AppTransitionPolicy.TransitionKind.SWITCH_APP
        // Retain whether this is a launcher-icon origin even if the launcher clears its
        // live bounds immediately after dismissing the drawer to launch the app.
        val hintOrigin = hint.pendingOrigin?.takeIf { transitionIsOpening || it.kind == TransitionOriginRegistry.OriginKind.RECENTS_CARD }
        val pendingOrigin = hintOrigin
            ?: if (transitionIsOpening) {
                TransitionOriginRegistry.consumePendingOriginDetails(primary.packageName, primary.taskId)
            } else {
                null
            }
        if (hintOrigin != null) TransitionOriginRegistry.consumePendingOriginIfSame(hintOrigin)
        val cardSwitchOrigin = pendingOrigin?.takeIf {
            it.kind == TransitionOriginRegistry.OriginKind.RECENTS_CARD &&
                (transitionIsOpening || targets.values.any { t -> t.taskId == it.taskId })
        }

        // App -> Recents: match the recorded foreground app task among closing standard task leashes.
        val hintRecentsEntry = hint.appToRecents?.also { TransitionOriginRegistry.clearPendingAppToRecents() }
        val pendingRecentsEntry = hintRecentsEntry
            ?: TransitionOriginRegistry.peekPendingAppToRecents()?.takeIf { entry ->
                targets.values.any {
                    it.taskId == entry.taskId ||
                        (it.packageName == entry.packageName && it.packageName != BuildConfig.APPLICATION_ID)
                }
            }?.also { TransitionOriginRegistry.clearPendingAppToRecents() }
        val appToRecentsTarget: LeashTarget? = if (pendingRecentsEntry != null) {
            targets.values.firstOrNull { it.taskId == pendingRecentsEntry.taskId }
                ?: targets.values.firstOrNull {
                    it.packageName == pendingRecentsEntry.packageName && it.packageName != BuildConfig.APPLICATION_ID
                }
        } else {
            null
        }
        val appToRecentsTargetIndex = pendingRecentsEntry?.targetIndex ?: 0
        val routeLabel = when {
            appToRecentsTarget != null -> "APP_TO_RECENTS"
            cardSwitchOrigin != null -> "RECENTS_TO_APP"
            transitionIsOpening -> "DEFAULT_OPEN"
            else -> "DEFAULT_CLOSE"
        }
        val anchorBounds = when (plan.kind) {
            AppTransitionPolicy.TransitionKind.OPEN_APP,
            AppTransitionPolicy.TransitionKind.SWITCH_APP ->
                pendingOrigin?.bounds ?: TransitionOriginRegistry.getIconBounds(primary.packageName)
            AppTransitionPolicy.TransitionKind.CLOSE_APP ->
                TransitionOriginRegistry.getIconBounds(primary.packageName)
            AppTransitionPolicy.TransitionKind.IGNORE -> null
        }
        val realAnchor = anchorBounds?.takeUnless { it.isEmpty }
        XposedBridge.log(
            "$TAG: AppTransitionHook route=$routeLabel primary=${primary.packageName} task=${primary.taskId} " +
                "plan=${plan.kind} duration=$durationMs origin=${pendingOrigin?.kind}:${pendingOrigin?.taskId}:" +
                "${pendingOrigin?.bounds} cardOrigin=${cardSwitchOrigin?.bounds} " +
                "anchor=${realAnchor ?: "fallback"} hasHint=${hint.pendingOrigin != null}",
        )
        val hasLauncherIconOrigin =
            (pendingOrigin?.taskId == null && pendingOrigin?.packageName == primary.packageName) ||
                (anchorBounds != null && TransitionOriginRegistry.getIconBounds(primary.packageName) == anchorBounds)

        animHandler.post {
            val previewSurfaces = mutableListOf<TransitionPreviewSurface>()
            var shellEngine: AppShellTransitionEngine? = null
            var registeredAnimation: ActiveAnimation? = null
            var cardEngine: AppCardTransitionEngine? = null
            var cardUnderlay: LeashTarget? = null
            runCatching {
                val matrix = Matrix()
                val float9 = FloatArray(9)
                val density = resolveSystemContext()?.resources?.displayMetrics?.density ?: 2.625f
                val cardCornerPx = RecentsGridSpec.CARD_CORNER_DP * density

                when {
                    appToRecentsTarget != null -> {
                        val appBounds = TransitionOriginRegistry.toBoundsRect(appToRecentsTarget.bounds)
                        val fallback = RecentsGridSpec.fallbackPreviewBounds(
                            index = appToRecentsTargetIndex,
                            fullLeft = appBounds.left,
                            fullTop = appBounds.top,
                            screenWidthPx = appBounds.width,
                            screenHeightPx = appBounds.height,
                            density = density,
                        )
                        val initialCardBounds = AppTransitionPolicy.BoundsRect(
                            fallback.left, fallback.top, fallback.right, fallback.bottom,
                        )
                        cardUnderlay = secondary?.takeIf { it.leash !== appToRecentsTarget.leash }
                            ?: targets.values.firstOrNull {
                                (it.packageName == BuildConfig.APPLICATION_ID || it.isHome) &&
                                    it.leash !== appToRecentsTarget.leash
                            }
                        cardEngine = AppCardTransitionEngine.create(
                            toCard = true,
                            primaryLeash = appToRecentsTarget.leash,
                            fullBounds = appBounds,
                            cardBounds = initialCardBounds,
                            targetTaskId = appToRecentsTarget.taskId,
                            screenCornerRadiusPx = resolveScreenCornerRadiusPx(resolveSystemContext(), appBounds),
                            cardCornerRadiusPx = cardCornerPx,
                            parentOffsetX = appToRecentsTarget.parentOffsetX,
                            parentOffsetY = appToRecentsTarget.parentOffsetY,
                            txSetMatrix = reflection.txSetMatrix,
                            txSetCornerRadius = reflection.txSetCornerRadius,
                        )
                    }
                    cardSwitchOrigin != null -> {
                        cardUnderlay = secondary?.takeIf { it.leash !== primary.leash }
                            ?: targets.values.firstOrNull {
                                (it.packageName == BuildConfig.APPLICATION_ID || it.isHome) &&
                                    it.leash !== primary.leash
                            }
                        cardEngine = AppCardTransitionEngine.create(
                            toCard = false,
                            primaryLeash = primary.leash,
                            fullBounds = fullBounds,
                            cardBounds = cardSwitchOrigin.bounds,
                            targetTaskId = primary.taskId,
                            screenCornerRadiusPx = resolveScreenCornerRadiusPx(resolveSystemContext(), fullBounds),
                            cardCornerRadiusPx = cardCornerPx,
                            parentOffsetX = primary.parentOffsetX,
                            parentOffsetY = primary.parentOffsetY,
                            txSetMatrix = reflection.txSetMatrix,
                            txSetCornerRadius = reflection.txSetCornerRadius,
                        )
                    }
                }

                if (cardEngine == null && transitionStyle == AppTransitionPolicy.TransitionStyle.DEFAULT) {
                    val systemContext = resolveSystemContext()
                    val realIconAnchor = anchorBounds?.takeUnless { it.isEmpty }
                    val iconBounds = realIconAnchor ?: AppShellMorph.fallbackIconAnchor(fullBounds)
                    if (systemContext != null && primary.originalParent != null && primary.packageName.isNotBlank()) {
                        val snapBytes = if (transitionIsOpening) {
                            TaskSnapshotCacheStore.shared.get(primary.taskId)?.encoded?.bytes
                        } else {
                            null
                        }
                        shellEngine = AppShellTransitionEngine.create(
                            context = systemContext,
                            opening = transitionIsOpening,
                            primaryLeash = primary.leash,
                            originalParent = primary.originalParent,
                            parentOffsetX = primary.parentOffsetX,
                            parentOffsetY = primary.parentOffsetY,
                            fullBounds = fullBounds,
                            iconBounds = iconBounds,
                            screenCornerRadiusPx = resolveScreenCornerRadiusPx(systemContext, fullBounds),
                            packageName = primary.packageName,
                            snapshotBytes = snapBytes,
                            dissolveAtEnd = !transitionIsOpening && realIconAnchor == null,
                            closeInnerEndScale = AppTransitionPolicy.resolveCloseInnerScale(configProvider),
                            txSetMatrix = reflection.txSetMatrix,
                            txSetCornerRadius = reflection.txSetCornerRadius,
                        )
                    }
                }

                XposedBridge.log(
                    "$TAG: AppTransitionHook engine route=$routeLabel primary=${primary.packageName} task=${primary.taskId} " +
                        "cardEngine=${cardEngine != null} shellEngine=${shellEngine != null} " +
                        "underlay=${cardUnderlay?.packageName}/${cardUnderlay?.taskId} " +
                        "cardBounds=${cardSwitchOrigin?.bounds} anchor=${realAnchor ?: "fallback"} " +
                        "parentOffset=(${primary.parentOffsetX},${primary.parentOffsetY}) " +
                        "taskSize=${primary.bounds.width()}x${primary.bounds.height()}",
                )
                val activeShell = if (cardEngine == null) shellEngine else null
                if (cardEngine == null && activeShell == null && transitionStyle != AppTransitionPolicy.TransitionStyle.CLASSIC) {
                    val systemContext = if (hasLauncherIconOrigin) resolveSystemContext() else null
                    val iconPreviewLayers = if (hasLauncherIconOrigin && systemContext != null) {
                        val iconSidePx = anchorBounds?.takeUnless { it.isEmpty }
                            ?.let { minOf(it.width, it.height) }
                            ?: (minOf(primary.bounds.width(), primary.bounds.height()) * 0.12f)
                        TransitionPreviewSurface.fromAppIcon(
                            context = systemContext,
                            parent = primary.leash,
                            packageName = primary.packageName,
                            taskWidth = primary.bounds.width(),
                            taskHeight = primary.bounds.height(),
                            iconSidePx = iconSidePx,
                        )
                    } else {
                        emptyList()
                    }

                    iconPreviewLayers
                        .filter { it.imageKind == TransitionPreviewSurface.ImageKind.ICON_BACKGROUND }
                        .forEach(previewSurfaces::add)

                    if (transitionIsOpening) {
                        val cachedSnapshot = TaskSnapshotCacheStore.shared.get(primary.taskId)?.encoded?.bytes
                        if (cachedSnapshot != null) {
                            TransitionPreviewSurface.fromTaskSnapshot(
                                parent = primary.leash,
                                encodedBytes = cachedSnapshot,
                                taskWidth = primary.bounds.width(),
                                taskHeight = primary.bounds.height(),
                            )?.let(previewSurfaces::add)
                        }
                    }

                    iconPreviewLayers
                        .filter { it.imageKind != TransitionPreviewSurface.ImageKind.ICON_BACKGROUND }
                        .forEach(previewSurfaces::add)
                }

                val initialTx = startTx ?: SurfaceControl.Transaction()
                val activeCardEngine = cardEngine
                try {
                    wallpaperLeashes.forEach { wp ->
                        if (wp.isValid) initialTx.setVisibility(wp, true)
                    }
                    if (activeCardEngine != null) {
                        cardUnderlay?.let { underlay ->
                            if (underlay.leash.isValid) {
                                initialTx.setVisibility(underlay.leash, true)
                                initialTx.setLayer(underlay.leash, 100)
                                initialTx.setAlpha(underlay.leash, 1f)
                            }
                        }
                        activeCardEngine.attachInitialHierarchy(initialTx, shellLayer = 200)
                        activeCardEngine.applyFrame(initialTx, 0f)
                    } else if (activeShell != null) {
                        initialTx.setVisibility(primary.leash, true)
                        if (secondary != null && secondary.leash.isValid && (transitionIsOpening || secondary.isHome)) {
                            initialTx.setVisibility(secondary.leash, true)
                            initialTx.setAlpha(secondary.leash, 1f)
                        }
                        activeShell.attachInitialHierarchy(initialTx, shellLayer = 200)
                        activeShell.applyFrame(initialTx, activeShell.computeFrame(0f))
                    } else {
                        val initialFrame = AppTransitionPolicy.computeFrame(
                            kind = plan.kind,
                            rawFraction = 0f,
                            maxRotationDegrees = maxAngle,
                            fullBounds = fullBounds,
                            anchorBounds = anchorBounds,
                            style = transitionStyle,
                        )
                        applyFrameToTransaction(
                            tx = initialTx,
                            plan = plan,
                            primary = primary,
                            secondary = secondary,
                            frame = initialFrame,
                            matrix = matrix,
                            float9 = float9,
                            reflection = reflection,
                        )
                        applyPreviewSurfaces(
                            tx = initialTx,
                            previews = previewSurfaces,
                            kind = plan.kind,
                            fraction = 0f,
                            frame = initialFrame,
                            reflection = reflection,
                        )
                    }
                    initialTx.apply()
                } finally {
                    runCatching { initialTx.close() }
                }

                val watchdog = Runnable {
                    completeActiveAnimation(token)
                }
                val active = ActiveAnimation(
                    token = token,
                    animatedLeash = if (appToRecentsTarget != null) appToRecentsTarget.leash else primary.leash,
                    finishBinder = finishBinder,
                    finishCallback = finishCallback,
                    reflection = reflection,
                    watchdog = watchdog,
                    previewSurfaces = previewSurfaces.toList(),
                    shellEngine = activeShell,
                    cardEngine = activeCardEngine,
                )
                registeredAnimation = active
                // A newer animation owning the same leash cancels any stale overlapping shell on it.
                activeAnimations.entries.toList().forEach { (oldToken, old) ->
                    if (oldToken != token && old.animatedLeash === active.animatedLeash) {
                        activeAnimations.remove(oldToken)
                        old.cancelled = true
                        cleanupActiveAnimation(old)
                    }
                }
                activeAnimations.put(token, active)?.let { previous ->
                    previous.cancelled = true
                    cleanupActiveAnimation(previous)
                }
                animHandler.postDelayed(watchdog, durationMs + 500L)

                var firstFrameTimeNs = 0L
                val durationNs = durationMs * 1_000_000L

                val callback = object : Choreographer.FrameCallback {
                    override fun doFrame(frameTimeNanos: Long) {
                        if (active.cancelled || active.finished) return
                        if (firstFrameTimeNs == 0L) firstFrameTimeNs = frameTimeNanos

                        val elapsedNs = (frameTimeNanos - firstFrameTimeNs).coerceAtLeast(0L)
                        val fraction = (elapsedNs.toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)

                        val frameTx = SurfaceControl.Transaction()
                        try {
                            if (activeCardEngine != null) {
                                wallpaperLeashes.forEach { wp ->
                                    if (wp.isValid) frameTx.setVisibility(wp, true)
                                }
                                cardUnderlay?.let { underlay ->
                                    if (underlay.leash.isValid) {
                                        frameTx.setVisibility(underlay.leash, true)
                                        frameTx.setLayer(underlay.leash, 100)
                                        frameTx.setAlpha(underlay.leash, 1f)
                                    }
                                }
                                activeCardEngine.applyFrame(frameTx, fraction)
                            } else if (activeShell != null) {
                                wallpaperLeashes.forEach { wp ->
                                    if (wp.isValid) frameTx.setVisibility(wp, true)
                                }
                                if (secondary != null && secondary.leash.isValid && (transitionIsOpening || secondary.isHome)) {
                                    frameTx.setVisibility(secondary.leash, true)
                                    frameTx.setAlpha(secondary.leash, 1f)
                                }
                                activeShell.applyFrame(frameTx, activeShell.computeFrame(fraction))
                            } else {
                                val frame = AppTransitionPolicy.computeFrame(
                                    kind = plan.kind,
                                    rawFraction = fraction,
                                    maxRotationDegrees = maxAngle,
                                    fullBounds = fullBounds,
                                    anchorBounds = anchorBounds,
                                    style = transitionStyle,
                                )
                                applyFrameToTransaction(
                                    tx = frameTx,
                                    plan = plan,
                                    primary = primary,
                                    secondary = secondary,
                                    frame = frame,
                                    matrix = matrix,
                                    float9 = float9,
                                    reflection = reflection,
                                )
                                applyPreviewSurfaces(
                                    tx = frameTx,
                                    previews = active.previewSurfaces,
                                    kind = plan.kind,
                                    fraction = fraction,
                                    frame = frame,
                                    reflection = reflection,
                                )
                            }
                            frameTx.apply()
                        } finally {
                            runCatching { frameTx.close() }
                        }

                        if (fraction < 1f && !active.cancelled) {
                            Choreographer.getInstance().postFrameCallback(this)
                        } else {
                            completeActiveAnimation(token)
                        }
                    }
                }
                active.frameCallback = callback
                Choreographer.getInstance().postFrameCallback(callback)
            }.onFailure { t ->
                XposedBridge.log("$TAG: AppTransitionHook animation error: ${t.javaClass.simpleName}: ${t.message}")
                runCatching { startTx?.apply() }
                runCatching { startTx?.close() }
                val registered = registeredAnimation
                when {
                    registered == null -> {
                        cardEngine?.finishAndRelease()
                        shellEngine?.finishAndRelease()
                        releasePreviewSurfaces(previewSurfaces)
                        invokeFinishCallback(finishBinder, finishCallback, reflection)
                    }
                    activeAnimations[token] === registered -> completeActiveAnimation(token)
                    // A replacement or cancellation already owns cleanup and the finish callback.
                    else -> Unit
                }
            }
        }
    }

    private fun applyFrameToTransaction(
        tx: SurfaceControl.Transaction,
        plan: AppTransitionPolicy.TransitionPlan,
        primary: LeashTarget,
        secondary: LeashTarget?,
        frame: AppTransitionPolicy.ScaleRotateFrame,
        matrix: Matrix,
        float9: FloatArray,
        reflection: TransitionReflection,
    ) {
        if (secondary != null && secondary.leash.isValid && !secondary.bounds.isEmpty) {
            tx.setVisibility(secondary.leash, true)
            val secLayer = if (frame.primaryOnTop) 100 else 200
            tx.setLayer(secondary.leash, secLayer)
            applyCenteredTransform(
                tx = tx,
                leash = secondary.leash,
                bounds = secondary.bounds,
                scale = frame.secondaryScale,
                rotationDeg = 0f,
                alpha = frame.secondaryAlpha,
                cornerRadiusPx = 0f,
                matrix = matrix,
                float9 = float9,
                reflection = reflection,
            )
        }

        if (primary.leash.isValid && !primary.bounds.isEmpty) {
            tx.setVisibility(primary.leash, true)
            val priLayer = if (frame.primaryOnTop) 200 else 100
            tx.setLayer(primary.leash, priLayer)
            applyCenteredTransform(
                tx = tx,
                leash = primary.leash,
                bounds = primary.bounds,
                scale = frame.primaryScale,
                scaleX = frame.primaryScaleX ?: frame.primaryScale,
                scaleY = frame.primaryScaleY ?: frame.primaryScale,
                rotationDeg = frame.primaryRotationDeg,
                alpha = frame.primaryAlpha,
                cornerRadiusPx = frame.primaryCornerRadiusPx,
                overrideCenterX = frame.primaryCenterX,
                overrideCenterY = frame.primaryCenterY,
                matrix = matrix,
                float9 = float9,
                reflection = reflection,
            )
        }
    }

    private fun applyCenteredTransform(
        tx: SurfaceControl.Transaction,
        leash: SurfaceControl,
        bounds: Rect,
        scale: Float,
        scaleX: Float = scale,
        scaleY: Float = scale,
        rotationDeg: Float,
        alpha: Float,
        cornerRadiusPx: Float,
        overrideCenterX: Float = Float.NaN,
        overrideCenterY: Float = Float.NaN,
        matrix: Matrix,
        float9: FloatArray,
        reflection: TransitionReflection,
    ) {
        val w = bounds.width()
        val h = bounds.height()
        if (w <= 0 || h <= 0) return

        val cx = w / 2f
        val cy = h / 2f
        val targetCx = if (!overrideCenterX.isNaN()) overrideCenterX else bounds.left + cx
        val targetCy = if (!overrideCenterY.isNaN()) overrideCenterY else bounds.top + cy
        matrix.reset()
        matrix.postTranslate(-cx, -cy)
        matrix.postScale(scaleX, scaleY)
        if (rotationDeg != 0f) {
            matrix.postRotate(rotationDeg)
        }
        matrix.postTranslate(targetCx, targetCy)
        matrix.getValues(float9)

        reflection.txSetMatrix?.invoke(
            tx,
            leash,
            float9[Matrix.MSCALE_X],
            float9[Matrix.MSKEW_Y],
            float9[Matrix.MSKEW_X],
            float9[Matrix.MSCALE_Y],
        )
        tx.setPosition(leash, float9[Matrix.MTRANS_X], float9[Matrix.MTRANS_Y])
        tx.setCrop(leash, Rect(0, 0, w, h))
        reflection.txSetCornerRadius?.invoke(tx, leash, cornerRadiusPx)
        tx.setAlpha(leash, alpha)
    }

    private fun resolveSystemContext(): Context? = runCatching {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val activityThread = XposedHelpers.callStaticMethod(activityThreadClass, "currentActivityThread")
            ?: return@runCatching null
        XposedHelpers.callMethod(activityThread, "getSystemContext") as? Context
    }.getOrNull()

    private fun applyPreviewSurfaces(
        tx: SurfaceControl.Transaction,
        previews: List<TransitionPreviewSurface>,
        kind: AppTransitionPolicy.TransitionKind,
        fraction: Float,
        frame: AppTransitionPolicy.ScaleRotateFrame,
        reflection: TransitionReflection,
    ) {
        if (previews.isEmpty()) return
        val opening =
            kind == AppTransitionPolicy.TransitionKind.OPEN_APP ||
                kind == AppTransitionPolicy.TransitionKind.SWITCH_APP
        val parentScaleX = (frame.primaryScaleX ?: frame.primaryScale).coerceAtLeast(0.001f)
        val parentScaleY = (frame.primaryScaleY ?: frame.primaryScale).coerceAtLeast(0.001f)
        val foregroundGrowth = smoothRamp(fraction / 0.48f)

        previews.forEachIndexed { index, preview ->
            if (!preview.control.isValid) return@forEachIndexed

            val alpha = when (preview.imageKind) {
                TransitionPreviewSurface.ImageKind.ICON_BACKGROUND -> {
                    if (opening) {
                        1f - smoothRamp((fraction - 0.20f) / 0.34f)
                    } else {
                        smoothRamp((fraction - 0.34f) / 0.60f)
                    }
                }
                TransitionPreviewSurface.ImageKind.ICON_FOREGROUND,
                TransitionPreviewSurface.ImageKind.LEGACY_ICON -> {
                    if (opening) {
                        1f - smoothRamp((fraction - 0.12f) / 0.38f)
                    } else {
                        smoothRamp((fraction - 0.44f) / 0.54f)
                    }
                }
                TransitionPreviewSurface.ImageKind.TASK_SNAPSHOT -> {
                    if (opening) {
                        smoothRamp((fraction - 0.14f) / 0.28f) *
                            (1f - smoothRamp((fraction - 0.65f) / 0.29f))
                    } else {
                        0f
                    }
                }
            }.coerceIn(0f, 1f)

            if (
                preview.imageKind == TransitionPreviewSurface.ImageKind.ICON_FOREGROUND ||
                preview.imageKind == TransitionPreviewSurface.ImageKind.LEGACY_ICON
            ) {
                val glyphScale = if (opening) {
                    1f + 0.28f * foregroundGrowth
                } else {
                    1.28f - 0.28f * smoothRamp(fraction)
                }
                preview.setForegroundScreenSize(
                    screenSizePx = preview.iconSidePx * glyphScale,
                    parentScaleX = parentScaleX,
                    parentScaleY = parentScaleY,
                )
            } else {
                preview.resetToTaskBounds()
            }

            tx.setVisibility(preview.control, alpha > 0.001f)
            tx.setLayer(preview.control, 900 + index)
            tx.setPosition(preview.control, preview.positionX, preview.positionY)
            reflection.txSetMatrix?.invoke(
                tx,
                preview.control,
                preview.scaleX,
                0f,
                0f,
                preview.scaleY,
            )
            tx.setCrop(preview.control, Rect(0, 0, preview.bufferWidth, preview.bufferHeight))

            // Adaptive layers carry Android's exact icon-mask path in their buffers. Snapshot
            // and legacy-icon surfaces use the same animated rounded shell as the app leash.
            val cornerRadiusPx = when (preview.imageKind) {
                TransitionPreviewSurface.ImageKind.TASK_SNAPSHOT,
                TransitionPreviewSurface.ImageKind.LEGACY_ICON -> frame.primaryCornerRadiusPx
                else -> 0f
            }
            reflection.txSetCornerRadius?.invoke(tx, preview.control, cornerRadiusPx)
            tx.setAlpha(preview.control, alpha)
        }
    }

    private fun smoothRamp(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun releasePreviewSurfaces(previews: List<TransitionPreviewSurface>) {
        if (previews.isEmpty()) return
        val tx = SurfaceControl.Transaction()
        try {
            previews.forEach { preview ->
                if (preview.control.isValid) {
                    tx.setVisibility(preview.control, false)
                }
            }
            tx.apply()
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: preview surface cleanup failed: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            runCatching { tx.close() }
            previews.forEach(TransitionPreviewSurface::release)
        }
    }

    private fun completeActiveAnimation(token: IBinder) {
        val active = activeAnimations.remove(token) ?: return
        cleanupActiveAnimation(active)
    }

    private fun cancelActiveAnimation(token: IBinder) {
        val active = activeAnimations.remove(token) ?: return
        active.cancelled = true
        cleanupActiveAnimation(active)
    }

    private fun cleanupActiveAnimation(active: ActiveAnimation) {
        synchronized(active) {
            if (active.finished) return
            active.finished = true
        }
        animHandler.removeCallbacks(active.watchdog)
        active.frameCallback?.let { cb ->
            runCatching { Choreographer.getInstance().removeFrameCallback(cb) }
        }
        when {
            active.cardEngine != null -> active.cardEngine.finishAndRelease()
            active.shellEngine != null -> {
                // Reparent leash back and hide shell in one transaction BEFORE finishCallback runs,
                // so WM's prebuilt finish transaction sees the leash back at its original parent.
                active.shellEngine.finishAndRelease()
            }
            else -> releasePreviewSurfaces(active.previewSurfaces)
        }
        invokeFinishCallback(active.finishBinder, active.finishCallback, active.reflection)
    }

    private fun resolveOriginalParent(
        change: Any,
        classLoader: ClassLoader,
        changeGetContainer: Method,
    ): Triple<SurfaceControl, Float, Float>? = runCatching {
        val token = changeGetContainer.invoke(change) ?: return@runCatching null
        val binder = XposedHelpers.callMethod(token, "asBinder") as? IBinder ?: return@runCatching null
        val wcClass = Class.forName("com.android.server.wm.WindowContainer", false, classLoader)
        val wc = XposedHelpers.callStaticMethod(wcClass, "fromBinder", binder) ?: return@runCatching null
        if (XposedHelpers.callMethod(wc, "asDisplayContent") != null) return@runCatching null
        val parentWc = XposedHelpers.callMethod(wc, "getParent") ?: return@runCatching null
        val parentSc = XposedHelpers.callMethod(parentWc, "getSurfaceControl") as? SurfaceControl
            ?: return@runCatching null
        if (!parentSc.isValid) return@runCatching null
        val pb = XposedHelpers.callMethod(parentWc, "getBounds") as? Rect
        Triple(parentSc, (pb?.left ?: 0).toFloat(), (pb?.top ?: 0).toFloat())
    }.getOrNull()

    private fun resolveScreenCornerRadiusPx(
        context: Context?,
        fullBounds: AppTransitionPolicy.BoundsRect,
    ): Float {
        val fallback = minOf(fullBounds.width, fullBounds.height) * 0.10f
        if (context == null) return fallback
        val radius = runCatching {
            val wm = context.getSystemService(WindowManager::class.java) ?: return@runCatching 0f
            val insets = wm.currentWindowMetrics.windowInsets
            val topLeft = insets.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
            val bottomRight = insets.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0
            maxOf(topLeft, bottomRight).toFloat()
        }.getOrDefault(0f)
        return if (radius >= 24f) {
            radius.coerceAtMost(minOf(fullBounds.width, fullBounds.height) * 0.35f)
        } else {
            fallback
        }
    }

    private fun invokeFinishCallback(
        finishBinder: IBinder?,
        finishCallback: Any?,
        reflection: TransitionReflection,
    ) {
        if (finishBinder != null) {
            val data = Parcel.obtain()
            try {
                data.writeInterfaceToken(reflection.finishDescriptor)
                reflection.finishOnFinished.parameterTypes.forEach { type ->
                    when (type) {
                        java.lang.Long::class.javaPrimitiveType -> data.writeLong(0L)
                        java.lang.Double::class.javaPrimitiveType -> data.writeDouble(0.0)
                        java.lang.Float::class.javaPrimitiveType -> data.writeFloat(0f)
                        else -> data.writeInt(0)
                    }
                }
                if (finishBinder.transact(reflection.finishTransactionCode, data, null, IBinder.FLAG_ONEWAY)) {
                    return
                }
            } catch (t: Throwable) {
                XposedBridge.log("$TAG: AppTransitionHook oneway finish failed: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                runCatching { data.recycle() }
            }
        }
        if (finishCallback == null) return
        runCatching {
            val args = arrayOfNulls<Any?>(reflection.finishOnFinished.parameterTypes.size)
            reflection.finishOnFinished.invoke(finishCallback, *args)
        }
    }

    private fun getOrCreateReflection(classLoader: ClassLoader): TransitionReflection {
        reflectionCache?.let { return it }
        synchronized(this) {
            reflectionCache?.let { return it }

            val stubClass = Class.forName("android.window.IRemoteTransition\$Stub", false, classLoader)
            val descriptor = readStaticString(stubClass, "DESCRIPTOR", "android.window.IRemoteTransition")
            val txStart = readStaticInt(stubClass, "TRANSACTION_startAnimation", IBinder.FIRST_CALL_TRANSACTION)
            val txMerge = readStaticInt(stubClass, "TRANSACTION_mergeAnimation", IBinder.FIRST_CALL_TRANSACTION + 1)
            val txConsumed = readStaticInt(stubClass, "TRANSACTION_onTransitionConsumed", IBinder.FIRST_CALL_TRANSACTION + 2)
            val txTakeOver = readStaticInt(stubClass, "TRANSACTION_takeOverAnimation", -1)

            val infoClass = Class.forName("android.window.TransitionInfo", false, classLoader)
            val changeClass = Class.forName("android.window.TransitionInfo\$Change", false, classLoader)
            @Suppress("UNCHECKED_CAST")
            val infoCreator = infoClass.getField("CREATOR").get(null) as Parcelable.Creator<*>

            val finishStubClass = Class.forName(
                "android.window.IRemoteTransitionFinishedCallback\$Stub",
                false,
                classLoader,
            )
            val finishAsInterface = finishStubClass.getMethod("asInterface", IBinder::class.java)
            val finishInterfaceClass = Class.forName(
                "android.window.IRemoteTransitionFinishedCallback",
                false,
                classLoader,
            )
            val finishOnFinished = finishInterfaceClass.methods.first { it.name == "onTransitionFinished" }

            val created = TransitionReflection(
                finishTransactionCode = readStaticInt(finishStubClass, "TRANSACTION_onTransitionFinished", IBinder.FIRST_CALL_TRANSACTION),
                finishDescriptor = readStaticString(finishStubClass, "DESCRIPTOR", "android.window.IRemoteTransitionFinishedCallback"),
                classLoader = classLoader,
                descriptor = descriptor,
                txStartAnimation = txStart,
                txMergeAnimation = txMerge,
                txOnTransitionConsumed = txConsumed,
                txTakeOverAnimation = txTakeOver,
                infoCreator = infoCreator,
                finishAsInterface = finishAsInterface,
                finishOnFinished = finishOnFinished,
                infoGetChanges = infoClass.getMethod("getChanges"),
                changeGetLeash = changeClass.getMethod("getLeash"),
                changeGetMode = changeClass.getMethod("getMode"),
                changeGetFlags = changeClass.getMethod("getFlags"),
                changeGetTaskInfo = changeClass.getMethod("getTaskInfo"),
                changeGetStartAbsBounds = changeClass.getMethod("getStartAbsBounds"),
                changeGetEndAbsBounds = changeClass.getMethod("getEndAbsBounds"),
                changeGetParent = changeClass.getMethod("getParent"),
                changeGetContainer = changeClass.getMethod("getContainer"),
                flagIsWallpaper = readStaticInt(infoClass, "FLAG_IS_WALLPAPER", 0x2),
                flagIsDisplay = readStaticInt(infoClass, "FLAG_IS_DISPLAY", 0x20),
                txSetMatrix = runCatching {
                    SurfaceControl.Transaction::class.java.getMethod(
                        "setMatrix",
                        SurfaceControl::class.java,
                        Float::class.javaPrimitiveType,
                        Float::class.javaPrimitiveType,
                        Float::class.javaPrimitiveType,
                        Float::class.javaPrimitiveType,
                    )
                }.getOrNull(),
                txSetCornerRadius = runCatching {
                    SurfaceControl.Transaction::class.java.getMethod(
                        "setCornerRadius",
                        SurfaceControl::class.java,
                        Float::class.javaPrimitiveType,
                    )
                }.getOrNull(),
            )
            reflectionCache = created
            return created
        }
    }

    private fun extractParticipants(transitionObj: Any): List<AppTransitionPolicy.RequestParticipant> {
        val raw = runCatching {
            XposedHelpers.getObjectField(transitionObj, "mParticipants") as? Collection<*>
        }.getOrNull() ?: return emptyList()

        return raw.mapNotNull { wc ->
            if (wc == null) return@mapNotNull null
            val className = wc.javaClass.name
            val isTask = className.endsWith(".Task")
            if (isTask) {
                val (actType, pkg, cls) = extractTaskMeta(wc)
                val taskId = extractInt(wc, "mTaskId", "mTaskId", defaultValue = -1)
                AppTransitionPolicy.RequestParticipant(
                    isTask = true,
                    activityType = actType,
                    packageName = pkg,
                    className = cls,
                    taskId = taskId,
                    taskHasRemainingActivity = true,
                )
            } else if (className.endsWith(".ActivityRecord")) {
                val task = runCatching { XposedHelpers.callMethod(wc, "getTask") }.getOrNull()
                val actType = extractInt(wc, "getActivityType", "mActivityType", defaultValue = AppTransitionPolicy.ACTIVITY_TYPE_STANDARD)
                val comp = runCatching {
                    XposedHelpers.getObjectField(wc, "mActivityComponent") as? ComponentName
                }.getOrNull()
                val taskId = task?.let { extractInt(it, "mTaskId", "mTaskId", defaultValue = -1) } ?: -1
                val remaining = task?.let {
                    runCatching { XposedHelpers.callMethod(it, "topRunningActivity") != null }.getOrDefault(false)
                } ?: false
                AppTransitionPolicy.RequestParticipant(
                    isTask = false,
                    activityType = actType,
                    packageName = comp?.packageName.orEmpty(),
                    className = comp?.className.orEmpty(),
                    taskId = taskId,
                    taskHasRemainingActivity = remaining,
                )
            } else {
                null
            }
        }
    }

    private fun extractTaskMeta(taskObj: Any): Triple<Int, String, String> {
        val actType = extractInt(
            taskObj,
            "getActivityType",
            "mActivityType",
            defaultValue = AppTransitionPolicy.ACTIVITY_TYPE_STANDARD,
        )
        val comp = runCatching {
            XposedHelpers.getObjectField(taskObj, "realActivity") as? ComponentName
                ?: XposedHelpers.getObjectField(taskObj, "origActivity") as? ComponentName
                ?: (XposedHelpers.getObjectField(taskObj, "intent") as? Intent)?.component
                ?: (XposedHelpers.callMethod(taskObj, "topRunningActivity")
                    ?.let { XposedHelpers.getObjectField(it, "mActivityComponent") as? ComponentName })
        }.getOrNull()
        return Triple(actType, comp?.packageName.orEmpty(), comp?.className.orEmpty())
    }

    private fun extractRunningTaskMeta(taskInfo: ActivityManager.RunningTaskInfo): Triple<Int, String, String> {
        val actType = runCatching {
            (XposedHelpers.callMethod(taskInfo, "getActivityType") as? Number)?.toInt()
        }.getOrNull() ?: runCatching {
            val cfg = XposedHelpers.getObjectField(taskInfo, "configuration")
            val winCfg = XposedHelpers.getObjectField(cfg, "windowConfiguration")
            (XposedHelpers.callMethod(winCfg, "getActivityType") as? Number)?.toInt()
        }.getOrNull() ?: AppTransitionPolicy.ACTIVITY_TYPE_STANDARD

        val comp = taskInfo.topActivity ?: taskInfo.baseActivity ?: taskInfo.baseIntent.component
        return Triple(actType, comp?.packageName.orEmpty(), comp?.className.orEmpty())
    }

    private fun extractInt(
        target: Any,
        methodName: String,
        fieldName: String,
        defaultValue: Int,
    ): Int {
        runCatching {
            (XposedHelpers.callMethod(target, methodName) as? Number)?.toInt()
        }.getOrNull()?.let { return it }

        return runCatching {
            XposedHelpers.getIntField(target, fieldName)
        }.getOrDefault(defaultValue)
    }

    private fun resolveWindowManagerFlag(classLoader: ClassLoader, name: String, fallback: Int): Int =
        runCatching {
            val wm = Class.forName("android.view.WindowManager", false, classLoader)
            readStaticInt(wm, name, fallback)
        }.getOrDefault(fallback)

    private fun resolveKeyguardFlagMask(classLoader: ClassLoader): Int =
        runCatching {
            val wm = Class.forName("android.view.WindowManager", false, classLoader)
            var mask = 0
            for (field in wm.declaredFields) {
                if (field.name.startsWith("TRANSIT_FLAG_KEYGUARD") && field.type == Int::class.javaPrimitiveType) {
                    field.isAccessible = true
                    mask = mask or field.getInt(null)
                }
            }
            mask
        }.getOrDefault(0x100 or 0x200 or 0x400 or 0x800)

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

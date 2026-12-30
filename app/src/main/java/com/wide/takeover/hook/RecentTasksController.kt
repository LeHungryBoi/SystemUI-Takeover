package com.wide.takeover.hook

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.UserHandle
import com.wide.takeover.BuildConfig
import com.wide.takeover.IRecentsSession
import com.wide.takeover.recents.RawRecentTask
import com.wide.takeover.recents.RecentTaskFilter
import com.wide.takeover.recents.RecentTaskItem
import com.wide.takeover.recents.RecentsMotion
import de.robv.android.xposed.XposedHelpers
import java.util.concurrent.ConcurrentHashMap

internal object RecentTasksController {
    const val EXTRA_TASKS = "extra_recent_tasks"
    const val EXTRA_SESSION_BUNDLE = "extra_recents_session_bundle"
    const val EXTRA_SESSION_BINDER = "extra_recents_session_binder"
    const val EXTRA_HOME_MODE = "extra_home_mode"
    const val EXTRA_TRANSITION_ROUTE = "extra_home_transition_route"
    const val EXTRA_TARGET_TASK_ID = "extra_target_task_id"
    const val MODE_LAUNCHER = UnifiedGestureTransitionController.MODE_LAUNCHER
    const val MODE_RECENTS = UnifiedGestureTransitionController.MODE_RECENTS
    private const val HOME_ACTIVITY_CLASS = "com.wide.takeover.ui.TakeoverHomeActivity"
    private const val MAX_TASKS = 20

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val preCapturedSnapshots = ConcurrentHashMap<Int, HardwareBuffer>()
    private val preCapturedEncodedSnapshots = ConcurrentHashMap<Int, EncodedSnapshot>()

    fun openCustomRecents(context: Context, log: (String) -> Unit) {
        if (isForegroundRecents(context)) {
            returnToLauncher(context, log)
            return
        }
        openUnifiedHome(context, MODE_RECENTS, log)
    }

    fun isForegroundHome(context: Context): Boolean =
        resolveTopActivityComponent(context)?.className == HOME_ACTIVITY_CLASS

    fun isForegroundRecents(context: Context): Boolean =
        isForegroundHome(context) && TransitionOriginRegistry.getHomeMode() == MODE_RECENTS

    fun returnToLauncher(context: Context, log: (String) -> Unit) {
        TransitionOriginRegistry.updateHomeMode(MODE_LAUNCHER)
        openUnifiedHome(
            context = context,
            mode = MODE_LAUNCHER,
            log = log,
            explicitRoute = RecentsMotion.ROUTE_RECENTS_TO_LAUNCHER,
        )
    }

    fun openUnifiedHome(
        context: Context,
        mode: Int,
        log: (String) -> Unit,
        explicitRoute: Int? = null,
    ) {
        val diagnosticLog = RecentTasksDiagnostics.beginSession(context, log)
        try {
            val atm = resolveActivityTaskManagerService(diagnosticLog)
            val allowedUid = resolveAppUid(context, diagnosticLog)
            val session = createSession(context, atm, emptyList(), allowedUid, diagnosticLog)

            var route = explicitRoute ?: RecentsMotion.ROUTE_NONE
            var targetTaskId = -1
            if (mode == MODE_RECENTS && (explicitRoute == null || explicitRoute == RecentsMotion.ROUTE_APP_TO_RECENTS)) {
                val foregroundApp = resolveForegroundStandardTask(context)
                if (foregroundApp != null) {
                    val (taskId, pkg) = foregroundApp
                    targetTaskId = taskId
                    route = RecentsMotion.ROUTE_APP_TO_RECENTS
                    TransitionOriginRegistry.recordPendingAppToRecents(pkg, taskId, 0)
                } else if (explicitRoute == null) {
                    route = RecentsMotion.ROUTE_LAUNCHER_TO_RECENTS
                }
            } else if (mode == MODE_RECENTS && explicitRoute == RecentsMotion.ROUTE_LAUNCHER_TO_RECENTS) {
                route = RecentsMotion.ROUTE_LAUNCHER_TO_RECENTS
            }
            TransitionOriginRegistry.updateHomeMode(mode)
            diagnosticLog("RecentTasks: openUnifiedHome mode=$mode route=$route targetTaskId=$targetTaskId")
            val intent = buildHomeIntent(
                mode = mode,
                tasks = null,
                sessionBinder = session.asBinder(),
                route = route,
                targetTaskId = targetTaskId,
            )
            // Start the window transition immediately; tasks and snapshots stream over Binder asynchronously.
            context.startActivity(intent)
            TakeoverHomeBridgeClient.pushSession(context, session.asBinder(), diagnosticLog)
        } catch (t: Throwable) {
            diagnosticLog(
                "openUnifiedHome failed: ${t.javaClass.simpleName}: ${t.message}\n" +
                    t.stackTraceToString().take(8_000),
            )
        }
    }

    fun createQuickInteractiveHomeIntent(context: Context, mode: Int, log: (String) -> Unit): Intent {
        val atm = resolveActivityTaskManagerService(log)
        val allowedUid = resolveAppUid(context, log)
        val session = createSession(context, atm, emptyList(), allowedUid, log)
        val binder = session.asBinder()
        TakeoverHomeBridgeClient.pushSession(context, binder, log)
        return buildHomeIntent(mode = mode, tasks = null, sessionBinder = binder)
    }

    fun preCaptureTopTaskAsync(context: Context, atm: Any?, log: (String) -> Unit) {
        val diagnosticLog = RecentTasksDiagnostics.beginSession(context, log)
        runCatching {
            if (atm != null) {
                TaskSnapshotCaptureHook.tryRegisterTaskSnapshotListener(atm)
            }
            val tasks = queryRecentTasks(context, atm, diagnosticLog)
            TaskSnapshotBridge.resetSessionDiagnostics()
            clearPreCapturedSnapshots()
            preCaptureTopTask(atm, tasks.firstOrNull(), diagnosticLog)
        }.onFailure { t ->
            diagnosticLog("preCaptureTopTaskAsync failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    fun pushPersistentHomeSession(context: Context, log: (String) -> Unit) {
        val atm = resolveActivityTaskManagerService(log)
        if (atm != null) {
            TaskSnapshotCaptureHook.tryRegisterTaskSnapshotListener(atm)
        }
        val allowedUid = resolveAppUid(context, log)
        val session = createSession(context, atm, emptyList(), allowedUid, log)
        TakeoverHomeBridgeClient.pushSession(context, session.asBinder(), log)
    }

    private fun preCaptureTopTask(atm: Any?, topTask: RecentTaskItem?, diagnosticLog: (String) -> Unit) {
        if (topTask == null || atm == null) return
        val encoded = TaskSnapshotBridge.fetchEncodedSnapshot(
            atm = atm,
            taskId = topTask.taskId,
            userId = currentUserId(),
            forceCapture = true,
            log = diagnosticLog,
        )
        if (encoded != null) {
            preCapturedEncodedSnapshots[topTask.taskId] = encoded
            TaskSnapshotCacheStore.shared.put(
                taskId = topTask.taskId,
                encoded = encoded,
                source = "pre-capture",
            )
            diagnosticLog(
                "RecentTasks: pre-captured current task ${topTask.taskId} " +
                    "(${encoded.width}x${encoded.height}, ${encoded.bytes.size}B)",
            )
        } else {
            diagnosticLog("RecentTasks: current task ${topTask.taskId} has no snapshot buffer")
        }
    }

    private fun buildHomeIntent(
        mode: Int,
        tasks: List<RecentTaskItem>?,
        sessionBinder: IBinder,
        route: Int = RecentsMotion.ROUTE_NONE,
        targetTaskId: Int = -1,
    ): Intent {
        val sessionBundle = Bundle().apply {
            putBinder(EXTRA_SESSION_BINDER, sessionBinder)
        }
        return Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            component = ComponentName(BuildConfig.APPLICATION_ID, HOME_ACTIVITY_CLASS)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION,
            )
            putExtra(EXTRA_HOME_MODE, mode)
            putExtra(EXTRA_TRANSITION_ROUTE, route)
            putExtra(EXTRA_TARGET_TASK_ID, targetTaskId)
            if (tasks != null) {
                putParcelableArrayListExtra(EXTRA_TASKS, ArrayList(tasks))
            }
            putExtra(EXTRA_SESSION_BUNDLE, sessionBundle)
        }
    }

    private fun createSession(
        context: Context,
        atm: Any?,
        initialTaskIds: List<Int>,
        allowedUid: Int,
        log: (String) -> Unit,
    ): IRecentsSession.Stub = object : IRecentsSession.Stub() {
        override fun getTaskSnapshotBuffer(taskId: Int): HardwareBuffer? {
            if (!isAllowedCaller(context, allowedUid, "getTaskSnapshotBuffer", log)) return null
            val token = Binder.clearCallingIdentity()
            return try {
                val buffer = preCapturedSnapshots.remove(taskId)
                    ?: atm?.let {
                        TaskSnapshotBridge.fetchTaskSnapshotBuffer(
                            atm = it,
                            taskId = taskId,
                            userId = currentUserId(),
                            forceCapture = false,
                            log = log,
                        )
                    }
                if (buffer == null) {
                    log("RecentTasks: snapshot buffer unavailable for task $taskId")
                } else {
                    log(
                        "RecentTasks: returning snapshot buffer for task $taskId " +
                            "(${buffer.width}x${buffer.height}, format=${buffer.format}, " +
                            "usage=0x${buffer.usage.toString(16)})",
                    )
                }
                buffer
            } catch (t: Throwable) {
                log("RecentTasks: getTaskSnapshotBuffer($taskId) failed: ${t.javaClass.simpleName}: ${t.message}")
                null
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }

        override fun getTaskSnapshotBytes(taskId: Int): ByteArray? {
            if (!isAllowedCaller(context, allowedUid, "getTaskSnapshotBytes", log)) return null
            val token = Binder.clearCallingIdentity()
            return try {
                val preCaptured = preCapturedEncodedSnapshots.remove(taskId)
                if (preCaptured != null) {
                    log(
                        "RecentTasks: serving task $taskId from pre-capture " +
                            "(${preCaptured.width}x${preCaptured.height}, ${preCaptured.bytes.size}B)",
                    )
                    return preCaptured.bytes
                }

                val cached = TaskSnapshotCacheStore.shared.get(taskId)
                if (cached != null) {
                    log(
                        "RecentTasks: serving task $taskId from capture cache (${cached.source}, " +
                            "${cached.encoded.width}x${cached.encoded.height}, ${cached.encoded.bytes.size}B)",
                    )
                    return cached.encoded.bytes
                }

                val onDemand = atm?.let {
                    TaskSnapshotBridge.fetchEncodedSnapshot(
                        atm = it,
                        taskId = taskId,
                        userId = currentUserId(),
                        forceCapture = false,
                        log = log,
                    )
                }
                if (onDemand != null) {
                    TaskSnapshotCacheStore.shared.put(taskId, onDemand, "on-demand")
                    log(
                        "RecentTasks: serving task $taskId from on-demand query " +
                            "(${onDemand.width}x${onDemand.height}, ${onDemand.bytes.size}B)",
                    )
                    return onDemand.bytes
                }

                log("RecentTasks: encoded snapshot unavailable for task $taskId")
                null
            } catch (t: Throwable) {
                log("RecentTasks: getTaskSnapshotBytes($taskId) failed: ${t.javaClass.simpleName}: ${t.message}")
                null
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }

        override fun switchToTask(taskId: Int): Boolean {
            if (!isAllowedCaller(context, allowedUid, "switchToTask", log)) return false
            val token = Binder.clearCallingIdentity()
            return try {
                val startResult = runCatching {
                    (XposedHelpers.callMethod(
                        atm ?: throw IllegalStateException("IActivityTaskManager is unavailable"),
                        "startActivityFromRecents",
                        taskId,
                        Bundle(),
                    ) as? Number)?.toInt()
                }.onFailure {
                    log("RecentTasks: startActivityFromRecents($taskId) threw ${it.javaClass.simpleName}: ${it.message}")
                }.getOrNull()

                if (startResult != null && startResult >= 0) {
                    log("RecentTasks: restored task $taskId via startActivityFromRecents (result=$startResult)")
                    true
                } else {
                    log("RecentTasks: startActivityFromRecents($taskId) returned $startResult; trying verified running-task fallback")
                    moveExistingTaskToFrontAndVerify(context, taskId, log)
                }
            } catch (t: Throwable) {
                log("RecentTasks: switchToTask($taskId) failed: ${t.javaClass.simpleName}: ${t.message}")
                false
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }

        override fun removeTask(taskId: Int): Boolean {
            if (!isAllowedCaller(context, allowedUid, "removeTask", log)) return false
            val token = Binder.clearCallingIdentity()
            return try {
                preCapturedSnapshots.remove(taskId)?.close()
                preCapturedEncodedSnapshots.remove(taskId)
                TaskSnapshotCacheStore.shared.remove(taskId)
                if (atm == null) return false
                val removed = XposedHelpers.callMethod(atm, "removeTask", taskId) as? Boolean
                removed != false
            } catch (t: Throwable) {
                log("removeTask($taskId) failed: ${t.message}")
                false
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }

        override fun clearAllTasks(): Int {
            if (!isAllowedCaller(context, allowedUid, "clearAllTasks", log)) return 0
            val token = Binder.clearCallingIdentity()
            return try {
                clearPreCapturedSnapshots()
                TaskSnapshotCacheStore.shared.clear()
                if (atm == null) return 0
                val liveIds = queryRecentTasks(context, atm, log).map { it.taskId }
                val targetIds = (liveIds + initialTaskIds).distinct()
                var count = 0
                for (id in targetIds) {
                    runCatching {
                        val removed = XposedHelpers.callMethod(atm, "removeTask", id) as? Boolean
                        if (removed != false) count++
                    }.onFailure {
                        log("RecentTasks: removeTask($id) failed: ${it.javaClass.simpleName}: ${it.message}")
                    }
                }
                log("RecentTasks: clearAllTasks removed $count of ${targetIds.size} task(s)")
                count
            } catch (t: Throwable) {
                log("clearAllTasks failed: ${t.javaClass.simpleName}: ${t.message}")
                0
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }

        override fun getDiagnosticsReport(): String {
            if (!isAllowedCaller(context, allowedUid, "getDiagnosticsReport", log)) {
                return "Access denied: caller UID is not the Takeover app."
            }
            RecentTasksDiagnostics.record("Diagnostics report requested by app UID=${Binder.getCallingUid()}")
            return RecentTasksDiagnostics.dump()
        }

        override fun switchToTaskWithBounds(taskId: Int, sourceBounds: Rect?): Boolean {
            if (!isAllowedCaller(context, allowedUid, "switchToTaskWithBounds", log)) return false
            val resolvedBounds = sourceBounds?.takeUnless { it.isEmpty }
                ?: TransitionOriginRegistry.getRecentsCardBounds(taskId)?.let { bounds ->
                    Rect(
                        bounds.left.toInt(),
                        bounds.top.toInt(),
                        bounds.right.toInt(),
                        bounds.bottom.toInt(),
                    )
                }
            TransitionOriginRegistry.recordPendingTaskSwitch(taskId, resolvedBounds)
            TransitionOriginRegistry.updateHomeMode(MODE_LAUNCHER)
            log(
                "RecentTasks: switchToTaskWithBounds task=$taskId " +
                    "sourceBounds=${sourceBounds?.let(::rectShortString) ?: "null"} " +
                    "resolvedBounds=${resolvedBounds?.let(::rectShortString) ?: "null"}",
            )
            return switchToTask(taskId)
        }

        override fun updateRecentsCardBounds(cardBoundsByTaskId: Bundle?) {
            if (!isAllowedCaller(context, allowedUid, "updateRecentsCardBounds", log)) return
            TransitionOriginRegistry.updateRecentsCardBounds(cardBoundsByTaskId)
        }

        override fun reportHomeMode(mode: Int) {
            if (!isAllowedCaller(context, allowedUid, "reportHomeMode", log)) return
            TransitionOriginRegistry.updateHomeMode(mode)
        }

        override fun launchAppWithBounds(packageName: String?, sourceBounds: Rect?): Boolean {
            if (!isAllowedCaller(context, allowedUid, "launchAppWithBounds", log)) return false
            val pkg = packageName?.trim().orEmpty()
            if (pkg.isBlank()) return false
            val resolvedBounds = sourceBounds?.takeUnless { it.isEmpty }
                ?: TransitionOriginRegistry.getIconBounds(pkg)?.let { bounds ->
                    Rect(
                        bounds.left.toInt(),
                        bounds.top.toInt(),
                        bounds.right.toInt(),
                        bounds.bottom.toInt(),
                    )
                }
            TransitionOriginRegistry.recordPendingLaunch(pkg, resolvedBounds)
            TransitionOriginRegistry.updateHomeMode(MODE_LAUNCHER)
            log(
                "RecentTasks: launchAppWithBounds pkg=$pkg " +
                    "sourceBounds=${sourceBounds?.let(::rectShortString) ?: "null"} " +
                    "resolvedBounds=${resolvedBounds?.let(::rectShortString) ?: "null"}",
            )
            val token = Binder.clearCallingIdentity()
            return try {
                mainHandler.post {
                    FreezerAppLauncher.launchOrUnfreeze(
                        context = context,
                        packageName = pkg,
                        handler = mainHandler,
                        log = log,
                    )
                }
                true
            } catch (t: Throwable) {
                log("launchAppWithBounds($pkg) failed: ${t.javaClass.simpleName}: ${t.message}")
                false
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }

        override fun updateHomeLayoutBounds(iconBoundsBundle: Bundle?, firstRecentsCardBounds: Rect?) {
            if (!isAllowedCaller(context, allowedUid, "updateHomeLayoutBounds", log)) return
            TransitionOriginRegistry.updateLayoutBounds(iconBoundsBundle, firstRecentsCardBounds)
        }

        override fun registerHomeCallback(callback: IBinder?) {
            if (!isAllowedCaller(context, allowedUid, "registerHomeCallback", log)) return
            UnifiedGestureTransitionController.setHomeCallback(callback)
        }

        override fun refreshRecentTasks(): List<RecentTaskItem> {
            if (!isAllowedCaller(context, allowedUid, "refreshRecentTasks", log)) return emptyList()
            val token = Binder.clearCallingIdentity()
            return try {
                queryRecentTasks(context, atm, log)
            } catch (t: Throwable) {
                log("refreshRecentTasks failed: ${t.javaClass.simpleName}: ${t.message}")
                emptyList()
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    private fun isAllowedCaller(
        context: Context,
        allowedUid: Int,
        operation: String,
        log: (String) -> Unit,
    ): Boolean {
        val callingUid = Binder.getCallingUid()
        if (allowedUid >= 0 && callingUid == allowedUid) return true

        // The system-server context can belong to user 0 while the app activity runs
        // under another Android user/profile UID. Verify the package as well as exact UID.
        val packageMatches = runCatching {
            context.packageManager.getPackagesForUid(callingUid)
                ?.contains(BuildConfig.APPLICATION_ID) == true
        }.getOrDefault(false)
        if (packageMatches) return true

        log(
            "RecentTasks: rejected $operation caller uid=$callingUid; " +
                "expected uid=$allowedUid and packages did not include ${BuildConfig.APPLICATION_ID}",
        )
        return false
    }

    private fun resolveAppUid(context: Context, log: (String) -> Unit): Int = try {
        context.packageManager.getApplicationInfo(BuildConfig.APPLICATION_ID, 0).uid
    } catch (t: Throwable) {
        log("RecentTasks: could not resolve app UID: ${t.javaClass.simpleName}: ${t.message}")
        -1
    }

    private fun rectShortString(rect: Rect): String =
        "(${rect.left},${rect.top},${rect.right},${rect.bottom})"

    private fun resolveTopActivityComponent(context: Context): ComponentName? {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        return try {
            @Suppress("DEPRECATION")
            val info = am.getRunningTasks(1)?.firstOrNull()
            info?.topActivity ?: info?.baseIntent?.component
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveForegroundStandardTask(context: Context): Pair<Int, String>? {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        return try {
            @Suppress("DEPRECATION")
            val info = am.getRunningTasks(1)?.firstOrNull() ?: return null
            val comp = info.topActivity ?: info.baseIntent?.component ?: return null
            if (comp.packageName == BuildConfig.APPLICATION_ID) return null
            val actType = runCatching {
                (XposedHelpers.callMethod(info, "getActivityType") as? Number)?.toInt()
            }.getOrNull() ?: -1
            if (actType == AppTransitionPolicy.ACTIVITY_TYPE_HOME) return null
            Pair(info.taskId, comp.packageName)
        } catch (_: Throwable) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun moveExistingTaskToFrontAndVerify(
        context: Context,
        taskId: Int,
        log: (String) -> Unit,
    ): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            am.moveTaskToFront(taskId, 0)
            val actualTopTaskId = am.getRunningTasks(1)?.firstOrNull()?.id
            val success = actualTopTaskId == taskId
            log(
                "RecentTasks: moveTaskToFront fallback for $taskId " +
                    "verified=$success actualTopTaskId=$actualTopTaskId",
            )
            success
        } catch (t: Throwable) {
            log("RecentTasks: moveTaskToFront fallback for $taskId failed: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    private fun clearPreCapturedSnapshots() {
        val entries = preCapturedSnapshots.values.toList()
        preCapturedSnapshots.clear()
        preCapturedEncodedSnapshots.clear()
        entries.forEach { buffer -> runCatching { buffer.close() } }
    }

    private fun queryRecentTasks(
        context: Context,
        atm: Any?,
        log: (String) -> Unit,
    ): List<RecentTaskItem> {
        val rawInfos: List<*> = try {
            if (atm != null) {
                val userId = currentUserId()
                val parceled = XposedHelpers.callMethod(
                    atm,
                    "getRecentTasks",
                    MAX_TASKS + 10,
                    ActivityManager.RECENT_IGNORE_UNAVAILABLE,
                    userId,
                )
                extractList(parceled)
            } else {
                emptyList<Any>()
            }
        } catch (t: Throwable) {
            log("ATM.getRecentTasks failed, falling back to AM: ${t.message}")
            emptyList()
        }.ifEmpty {
            try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                @Suppress("DEPRECATION")
                am.getRecentTasks(MAX_TASKS + 10, ActivityManager.RECENT_IGNORE_UNAVAILABLE) ?: emptyList()
            } catch (t: Throwable) {
                log("AM.getRecentTasks failed: ${t.message}")
                emptyList()
            }
        }

        val pm = context.packageManager
        val homePackages = getHomeLauncherPackages(context)
        val homeActivityClasses = getHomeActivityClasses(context)
        val rawTasks = rawInfos.mapNotNull { info ->
            if (info == null) return@mapNotNull null
            val taskId = extractIntField(info, "taskId", "persistentId", "id")
            val topComp = extractComponent(info, "topActivity")
            val baseComp = extractComponent(info, "baseActivity")
            val realComp = extractComponent(info, "realActivity")
            val origComp = extractComponent(info, "origActivity")
            val baseIntent = extractIntent(info)
            val component = topComp ?: baseComp ?: realComp ?: origComp ?: baseIntent?.component
            val pkg = component?.packageName ?: baseIntent?.`package`.orEmpty()
            val cls = component?.className.orEmpty()
            if (pkg.isBlank()) return@mapNotNull null

            val label = runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                appInfo.loadLabel(pm).toString()
            }.getOrDefault(pkg)

            val lastActiveTime = extractLongField(info, "lastActiveTime")
            RawRecentTask(
                taskId = taskId,
                packageName = pkg,
                className = cls,
                label = label,
                lastActiveTime = lastActiveTime,
            )
        }

        val filtered = RecentTaskFilter.filterTasks(rawTasks, homePackages, MAX_TASKS, homeActivityClasses)
        val pinnedTaskId = TransitionOriginRegistry.getAppToRecentsTaskId()
        val pinnedIndex = if (pinnedTaskId >= 0) filtered.indexOfFirst { it.taskId == pinnedTaskId } else -1
        val fg = if (pinnedIndex >= 0) null else resolveForegroundStandardTask(context)
        val foregroundIndex = if (pinnedIndex >= 0) {
            pinnedIndex
        } else if (fg != null) {
            filtered.indexOfFirst { it.taskId == fg.first }.takeIf { it >= 0 }
                ?: filtered.indexOfFirst { it.packageName == fg.second }
        } else {
            -1
        }
        val ordered = if (foregroundIndex > 0) {
            val mutable = filtered.toMutableList()
            val fgItem = mutable.removeAt(foregroundIndex)
            listOf(fgItem) + mutable
        } else {
            filtered
        }
        return ordered.mapIndexed { index, item -> item.copy(isCurrentTask = index == 0) }
    }

    private fun extractList(parceled: Any?): List<*> = when (parceled) {
        is List<*> -> parceled
        null -> emptyList<Any>()
        else -> runCatching {
            XposedHelpers.callMethod(parceled, "getList") as? List<*>
        }.getOrNull() ?: emptyList<Any>()
    }

    private fun extractIntField(target: Any, vararg names: String): Int {
        for (name in names) {
            try {
                val value = XposedHelpers.getIntField(target, name)
                if (value >= 0) return value
            } catch (_: Throwable) {
            }
        }
        return -1
    }

    private fun extractLongField(target: Any, name: String): Long = try {
        XposedHelpers.getLongField(target, name)
    } catch (_: Throwable) {
        0L
    }

    private fun extractComponent(target: Any, name: String): ComponentName? = try {
        XposedHelpers.getObjectField(target, name) as? ComponentName
    } catch (_: Throwable) {
        null
    }

    private fun extractIntent(target: Any): Intent? = try {
        XposedHelpers.getObjectField(target, "baseIntent") as? Intent
    } catch (_: Throwable) {
        null
    }

    fun resolveActivityTaskManagerService(log: (String) -> Unit): Any? {
        runCatching {
            val atmClass = XposedHelpers.findClass(
                "android.app.ActivityTaskManager",
                ClassLoader.getSystemClassLoader(),
            )
            XposedHelpers.callStaticMethod(atmClass, "getService")
        }.getOrNull()?.let { return it }

        runCatching {
            XposedHelpers.callStaticMethod(ActivityManager::class.java, "getTaskService")
        }.getOrNull()?.let { return it }

        return runCatching {
            val sm = XposedHelpers.findClass("android.os.ServiceManager", ClassLoader.getSystemClassLoader())
            val binder = XposedHelpers.callStaticMethod(sm, "getService", "activity_task") as? IBinder ?: return null
            val stub = XposedHelpers.findClass(
                "android.app.IActivityTaskManager\$Stub",
                ClassLoader.getSystemClassLoader(),
            )
            XposedHelpers.callStaticMethod(stub, "asInterface", binder)
        }.onFailure {
            log("resolveActivityTaskManagerService failed: ${it.message}")
        }.getOrNull()
    }

    private fun currentUserId(): Int = runCatching {
        XposedHelpers.callStaticMethod(ActivityManager::class.java, "getCurrentUser") as Int
    }.getOrDefault(0)

    private fun getHomeActivityClasses(context: Context): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return try {
            context.packageManager.queryIntentActivities(intent, 0)
                .mapNotNull { it.activityInfo?.name }
                .toSet()
        } catch (_: Throwable) {
            emptySet()
        }
    }

    private fun getHomeLauncherPackages(context: Context): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return try {
            context.packageManager.queryIntentActivities(intent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .filter { it != BuildConfig.APPLICATION_ID }
                .toSet()
        } catch (_: Throwable) {
            emptySet()
        }
    }
}

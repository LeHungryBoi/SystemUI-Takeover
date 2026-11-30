package com.wide.takeover.hook

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.HardwareBuffer
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.UserHandle
import com.wide.takeover.BuildConfig
import com.wide.takeover.IRecentsSession
import com.wide.takeover.recents.RawRecentTask
import com.wide.takeover.recents.RecentTaskFilter
import com.wide.takeover.recents.RecentTaskItem
import de.robv.android.xposed.XposedHelpers
import java.util.concurrent.ConcurrentHashMap

internal object RecentTasksController {
    const val EXTRA_TASKS = "extra_recent_tasks"
    const val EXTRA_SESSION_BUNDLE = "extra_recents_session_bundle"
    const val EXTRA_SESSION_BINDER = "extra_recents_session_binder"
    private const val MAX_TASKS = 20

    private val preCapturedSnapshots = ConcurrentHashMap<Int, HardwareBuffer>()

    fun openCustomRecents(context: Context, log: (String) -> Unit) {
        try {
            val atm = resolveActivityTaskManagerService(log)
            val tasks = queryRecentTasks(context, atm, log)

            clearPreCapturedSnapshots()
            tasks.firstOrNull()?.let { topTask ->
                if (atm != null) {
                    fetchTaskSnapshotBuffer(atm, topTask.taskId, forceCapture = true, log = log)?.let { buf ->
                        preCapturedSnapshots[topTask.taskId] = buf
                    }
                }
            }

            val allowedUid = resolveAppUid(context)
            val session = createSession(context, atm, tasks.map { it.taskId }, allowedUid, log)

            val sessionBundle = Bundle().apply {
                putBinder(EXTRA_SESSION_BINDER, session.asBinder())
            }
            val intent = Intent().apply {
                component = ComponentName(
                    BuildConfig.APPLICATION_ID,
                    "com.wide.takeover.ui.CustomRecentsActivity",
                )
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION,
                )
                putParcelableArrayListExtra(EXTRA_TASKS, ArrayList(tasks))
                putExtra(EXTRA_SESSION_BUNDLE, sessionBundle)
            }
            context.startActivity(intent)
        } catch (t: Throwable) {
            log("openCustomRecents failed: ${t.message}")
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
            if (!isAllowedCaller(allowedUid)) return null
            val token = Binder.clearCallingIdentity()
            return try {
                preCapturedSnapshots.remove(taskId)
                    ?: atm?.let { fetchTaskSnapshotBuffer(it, taskId, forceCapture = false, log = log) }
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }

        override fun switchToTask(taskId: Int): Boolean {
            if (!isAllowedCaller(allowedUid)) return false
            val token = Binder.clearCallingIdentity()
            return try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) {
                    @Suppress("DEPRECATION")
                    am.moveTaskToFront(taskId, 0)
                    true
                } else {
                    false
                }
            } catch (t: Throwable) {
                log("switchToTask($taskId) failed: ${t.message}")
                false
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }

        override fun removeTask(taskId: Int): Boolean {
            if (!isAllowedCaller(allowedUid)) return false
            val token = Binder.clearCallingIdentity()
            return try {
                preCapturedSnapshots.remove(taskId)?.close()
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
            if (!isAllowedCaller(allowedUid)) return 0
            val token = Binder.clearCallingIdentity()
            return try {
                clearPreCapturedSnapshots()
                if (atm == null) return 0
                val liveIds = queryRecentTasks(context, atm, log).map { it.taskId }
                val targetIds = (liveIds + initialTaskIds).distinct()
                var count = 0
                for (id in targetIds) {
                    runCatching {
                        val removed = XposedHelpers.callMethod(atm, "removeTask", id) as? Boolean
                        if (removed != false) count++
                    }
                }
                count
            } catch (t: Throwable) {
                log("clearAllTasks failed: ${t.message}")
                0
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    private fun isAllowedCaller(allowedUid: Int): Boolean {
        if (allowedUid < 0) return false
        return Binder.getCallingUid() == allowedUid
    }

    private fun resolveAppUid(context: Context): Int = try {
        context.packageManager.getApplicationInfo(BuildConfig.APPLICATION_ID, 0).uid
    } catch (_: Throwable) {
        -1
    }

    private fun clearPreCapturedSnapshots() {
        val entries = preCapturedSnapshots.values.toList()
        preCapturedSnapshots.clear()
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

        return RecentTaskFilter.filterTasks(rawTasks, homePackages, MAX_TASKS)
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

    private fun fetchTaskSnapshotBuffer(
        atm: Any,
        taskId: Int,
        forceCapture: Boolean,
        log: (String) -> Unit,
    ): HardwareBuffer? {
        val snapshot = acquireTaskSnapshot(atm, taskId, forceCapture, log) ?: return null
        return extractHardwareBuffer(snapshot)
    }

    private fun acquireTaskSnapshot(
        atm: Any,
        taskId: Int,
        forceCapture: Boolean,
        log: (String) -> Unit,
    ): Any? {
        if (forceCapture) {
            runCatching {
                XposedHelpers.callMethod(atm, "takeTaskSnapshot", taskId, true)
            }.getOrNull()?.let { return it }
        }

        // Android 15/16: getTaskSnapshot(int taskId, boolean isLowResolution, boolean takeSnapshotIfNeeded)
        runCatching {
            XposedHelpers.callMethod(atm, "getTaskSnapshot", taskId, false, true)
        }.getOrNull()?.let { return it }

        // Android 13/14: getTaskSnapshot(int taskId, boolean isLowResolution)
        runCatching {
            XposedHelpers.callMethod(atm, "getTaskSnapshot", taskId, false)
        }.getOrNull()?.let { return it }

        // Final fallback: takeTaskSnapshot(int taskId, boolean updateCache)
        return runCatching {
            XposedHelpers.callMethod(atm, "takeTaskSnapshot", taskId, false)
        }.onFailure {
            log("acquireTaskSnapshot($taskId) failed: ${it.message}")
        }.getOrNull()
    }

    private fun extractHardwareBuffer(snapshot: Any): HardwareBuffer? {
        runCatching {
            XposedHelpers.callMethod(snapshot, "getHardwareBuffer") as? HardwareBuffer
        }.getOrNull()?.let { return it }

        return runCatching {
            XposedHelpers.callMethod(snapshot, "getSnapshot") as? HardwareBuffer
        }.getOrNull()
    }

    private fun resolveActivityTaskManagerService(log: (String) -> Unit): Any? {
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

    private fun getHomeLauncherPackages(context: Context): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return try {
            context.packageManager.queryIntentActivities(intent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        } catch (_: Throwable) {
            emptySet()
        }
    }
}

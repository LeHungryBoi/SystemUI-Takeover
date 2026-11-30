package com.wide.takeover.hook

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Hooks Android 17 (and legacy) WindowManager snapshot pipelines inside system_server
 * so full-resolution TaskSnapshots / ScreenshotHardwareBuffers are captured right when
 * tasks leave the foreground, before `onlyCacheLowResTaskSnapshot` evicts them.
 */
internal object TaskSnapshotCaptureHook {
    private const val TAG = "EdgeX"
    private const val MAX_EDGE_PX = 1080
    private const val MAX_RUNTIME_TELEMETRY = 24

    private val installed = AtomicBoolean(false)
    private val listenerRegistered = AtomicBoolean(false)
    private val runtimeTelemetryCount = AtomicInteger(0)
    private val encoderExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "TakeoverSnapshotEncoder").apply { isDaemon = true }
    }

    fun installHooks(
        classLoader: ClassLoader,
        store: TaskSnapshotCacheStore = TaskSnapshotCacheStore.shared,
    ) {
        if (!installed.compareAndSet(false, true)) return

        val targets = listOf(
            "com.android.server.wm.TaskSnapshotController" to listOf(
                "recordSnapshot",
                "recordSnapshotInner",
                "prepareTaskSnapshot",
                "snapshot",
                "createSnapshot",
                "lambda\$getRecordSnapshotSupplier\$0",
            ),
            "com.android.server.wm.AbsAppSnapshotController" to listOf(
                "recordSnapshotInner",
                "prepareTaskSnapshot",
                "snapshot",
                "createSnapshot",
                "lambda\$recordSnapshotInner\$0",
            ),
            "com.android.server.wm.TaskSnapshotCache" to listOf(
                "putSnapshot",
            ),
            "com.android.server.wm.SnapshotCache" to listOf(
                "putSnapshot",
            ),
            "com.android.server.wm.SnapshotManagerService" to listOf(
                "notifySnapshotChanged",
                "takeTaskSnapshot",
                "getTaskSnapshot",
            ),
        )

        var totalHooks = 0
        for ((className, methodNames) in targets) {
            val cls = runCatching { XposedHelpers.findClass(className, classLoader) }.getOrNull()
            if (cls == null) {
                record(store, "CaptureHook: class not found: $className")
                continue
            }

            val discovered = describeMethods(cls)
            record(store, "CaptureHook: $className methods=[$discovered]")

            for (methodName in methodNames) {
                val count = runCatching {
                    XposedBridge.hookAllMethods(
                        cls,
                        methodName,
                        createSnapshotHook(className.substringAfterLast('.'), methodName, store),
                    ).size
                }.getOrDefault(0)
                if (count > 0) {
                    totalHooks += count
                    record(store, "CaptureHook: hooked $className#$methodName ($count overloads)")
                }
            }
        }

        if (totalHooks == 0) {
            record(store, "CaptureHook: WARNING - 0 snapshot methods were hooked in system_server")
        } else {
            record(store, "CaptureHook: installed $totalHooks snapshot hook(s)")
        }
    }

    /**
     * Best-effort registration of ITaskSnapshotListener on Android 17 TaskSnapshotManager
     * once system_server services are up.
     */
    fun tryRegisterTaskSnapshotListener(
        atm: Any?,
        store: TaskSnapshotCacheStore = TaskSnapshotCacheStore.shared,
    ) {
        if (!listenerRegistered.compareAndSet(false, true)) return
        try {
            val cl = ClassLoader.getSystemClassLoader()
            val manager = TaskSnapshotBridge.resolveAndroid17SnapshotManagerForHooks(atm)
            if (manager == null) {
                record(store, "CaptureHook: A17 TaskSnapshotManager unavailable for listener registration")
                return
            }

            val listenerInterface = runCatching {
                Class.forName("android.window.ITaskSnapshotListener", false, cl)
            }.getOrNull() ?: runCatching {
                Class.forName("android.window.TaskSnapshotManager\$TaskSnapshotListener", false, cl)
            }.getOrNull()

            if (listenerInterface == null) {
                record(store, "CaptureHook: ITaskSnapshotListener class not found")
                return
            }

            val registerMethod = manager.javaClass.methods.firstOrNull { method ->
                method.name == "registerTaskSnapshotListener" &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0].isAssignableFrom(listenerInterface)
            }
            if (registerMethod == null) {
                record(store, "CaptureHook: registerTaskSnapshotListener not found on ${manager.javaClass.name}")
                return
            }

            val proxy = Proxy.newProxyInstance(
                cl,
                arrayOf(listenerInterface),
            ) { _, method, args ->
                if (method.name == "onTaskSnapshotChanged" && args != null && args.size >= 2) {
                    val taskId = (args[0] as? Number)?.toInt() ?: -1
                    val snapshot = args[1]
                    if (taskId >= 0 && snapshot != null) {
                        captureFromSnapshotObject(
                            taskId = taskId,
                            snapshot = snapshot,
                            source = "ITaskSnapshotListener",
                            store = store,
                        )
                    }
                } else if (method.name == "asBinder") {
                    return@newProxyInstance android.os.Binder()
                }
                null
            }

            registerMethod.invoke(manager, proxy)
            record(store, "CaptureHook: registered ITaskSnapshotListener on ${manager.javaClass.name}")
        } catch (t: Throwable) {
            record(store, "CaptureHook: registerTaskSnapshotListener failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun createSnapshotHook(
        shortClass: String,
        methodName: String,
        store: TaskSnapshotCacheStore,
    ): XC_MethodHook = object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam) {
            val snapshot = findTaskSnapshot(param.result, param.args) ?: return
            val taskId = extractTaskId(param.args)
            if (taskId < 0) {
                recordRuntime(
                    store,
                    "CaptureHook: $shortClass.$methodName returned ${snapshot.javaClass.simpleName} but taskId=-1 " +
                        "(args=${param.args?.joinToString(",") { it?.javaClass?.simpleName ?: "null" }})",
                )
                return
            }

            captureFromSnapshotObject(
                taskId = taskId,
                snapshot = snapshot,
                source = "$shortClass.$methodName",
                store = store,
            )
        }
    }

    internal fun captureFromSnapshotObject(
        taskId: Int,
        snapshot: Any,
        source: String,
        store: TaskSnapshotCacheStore = TaskSnapshotCacheStore.shared,
    ) {
        if (taskId < 0) return
        // Copy HardwareBuffer -> ARGB_8888 synchronously before system_server closes or swaps it,
        // then compress to WebP off the critical WindowManager transition thread.
        val argbBitmap = SnapshotImageCodec.copyToArgbBitmap(
            snapshot = snapshot,
            maxEdgePx = MAX_EDGE_PX,
            log = { msg -> recordRuntime(store, msg) },
        )
        if (argbBitmap == null) {
            recordRuntime(
                store,
                "CaptureHook: $source task=$taskId had null/unreadable buffer (${SnapshotImageCodec.describeSnapshotObject(snapshot)})",
            )
            return
        }

        encoderExecutor.execute {
            val encoded = SnapshotImageCodec.compressArgbBitmap(argbBitmap)
            if (encoded != null) {
                store.put(taskId = taskId, encoded = encoded, source = source)
                recordRuntime(
                    store,
                    "CaptureHook: cached task=$taskId via $source (${encoded.width}x${encoded.height}, ${encoded.bytes.size}B)",
                )
            }
        }
    }

    internal fun findTaskSnapshot(result: Any?, args: Array<Any?>?): Any? {
        if (isTaskSnapshotObject(result)) return result
        if (args == null) return null
        return args.firstOrNull { isTaskSnapshotObject(it) }
    }

    internal fun extractTaskId(args: Array<Any?>?): Int {
        if (args == null) return -1
        for (arg in args) {
            if (arg == null) continue
            if (arg is Int && arg >= 0) {
                return arg
            }
            val fromTask = readTaskIdFromContainer(arg)
            if (fromTask >= 0) return fromTask
        }
        return -1
    }

    private fun isTaskSnapshotObject(obj: Any?): Boolean {
        if (obj == null) return false
        val name = obj.javaClass.name
        return name == "android.window.TaskSnapshot" ||
            name.endsWith(".TaskSnapshot") ||
            name.endsWith("\$TaskSnapshot") ||
            name.endsWith(".ScreenshotHardwareBuffer") ||
            name.endsWith("\$ScreenshotHardwareBuffer")
    }

    private fun readTaskIdFromContainer(target: Any): Int {
        val typeName = target.javaClass.name
        if (target is Boolean || target is Number || target is String) return -1
        if (isTaskSnapshotObject(target)) return -1

        // Prefer explicit Task / WindowContainer fields & methods
        val intField = readIntField(target, "mTaskId", "taskId")
        if (intField >= 0) return intField

        if (typeName.contains("Task") || typeName.contains("ChangeInfo") || typeName.contains("WindowContainer")) {
            val methodValue = runCatching {
                val m = findNoArgMethod(target.javaClass, "getTaskId")
                    ?: findNoArgMethod(target.javaClass, "getTopMostTask")
                    ?: findNoArgMethod(target.javaClass, "getTask")
                when (val res = m?.invoke(target)) {
                    is Int -> res
                    else -> if (res != null) readIntField(res, "mTaskId", "taskId") else -1
                }
            }.getOrDefault(-1)
            if (methodValue >= 0) return methodValue

            // Transition.ChangeInfo may hold mContainer -> Task
            val container = readObjectField(target, "mContainer")
            if (container != null && container !== target) {
                val nested = readTaskIdFromContainer(container)
                if (nested >= 0) return nested
            }
        }
        return -1
    }

    private fun readIntField(target: Any, vararg names: String): Int {
        for (name in names) {
            var current: Class<*>? = target.javaClass
            while (current != null && current != Any::class.java) {
                try {
                    val f: Field = current.getDeclaredField(name)
                    f.isAccessible = true
                    val v = f.getInt(target)
                    if (v >= 0) return v
                } catch (_: Throwable) {
                }
                current = current.superclass
            }
        }
        return -1
    }

    private fun readObjectField(target: Any, name: String): Any? {
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            try {
                val f = current.getDeclaredField(name)
                f.isAccessible = true
                return f.get(target)
            } catch (_: Throwable) {
            }
            current = current.superclass
        }
        return null
    }

    private fun findNoArgMethod(cls: Class<*>, name: String): Method? {
        var current: Class<*>? = cls
        while (current != null && current != Any::class.java) {
            try {
                return current.getDeclaredMethod(name).apply { isAccessible = true }
            } catch (_: NoSuchMethodException) {
            }
            current = current.superclass
        }
        return null
    }

    private fun describeMethods(cls: Class<*>): String {
        val seen = linkedSetOf<String>()
        var current: Class<*>? = cls
        while (current != null && current != Any::class.java) {
            current.declaredMethods
                .filter { m ->
                    val n = m.name.lowercase()
                    n.contains("snapshot") || n.contains("record") || n.contains("capture")
                }
                .forEach { m ->
                    val params = m.parameterTypes.joinToString(",") { it.simpleName }
                    seen += "${m.name}($params)->${m.returnType.simpleName}"
                }
            current = current.superclass
        }
        return if (seen.isEmpty()) "(none)" else seen.take(24).joinToString("; ")
    }

    private fun record(store: TaskSnapshotCacheStore, msg: String) {
        store.recordTelemetry(msg)
        XposedBridge.log("$TAG: $msg")
    }

    private fun recordRuntime(store: TaskSnapshotCacheStore, msg: String) {
        if (runtimeTelemetryCount.incrementAndGet() <= MAX_RUNTIME_TELEMETRY) {
            store.recordTelemetry(msg)
        }
    }
}

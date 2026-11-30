package com.wide.takeover.hook

import android.hardware.HardwareBuffer
import android.os.IBinder
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

internal object TaskSnapshotBridge {
    private val loggedSignaturesThisSession = AtomicBoolean(false)

    fun resetSessionDiagnostics() {
        loggedSignaturesThisSession.set(false)
    }

    fun fetchEncodedSnapshot(
        atm: Any,
        taskId: Int,
        userId: Int,
        forceCapture: Boolean,
        log: (String) -> Unit,
        serviceManagerLookup: () -> Any? = { defaultTaskSnapshotManagerService() },
    ): EncodedSnapshot? {
        val snapshot = acquireTaskSnapshot(
            atm = atm,
            taskId = taskId,
            userId = userId,
            forceCapture = forceCapture,
            log = log,
            serviceManagerLookup = serviceManagerLookup,
        )
        if (snapshot == null) {
            log("RecentTasks: no TaskSnapshot returned for task $taskId")
            return null
        }
        return SnapshotImageCodec.encodeTaskSnapshot(snapshot = snapshot, log = log)
    }

    fun fetchTaskSnapshotBuffer(
        atm: Any,
        taskId: Int,
        userId: Int,
        forceCapture: Boolean,
        log: (String) -> Unit,
        serviceManagerLookup: () -> Any? = { defaultTaskSnapshotManagerService() },
    ): HardwareBuffer? {
        val snapshot = acquireTaskSnapshot(
            atm = atm,
            taskId = taskId,
            userId = userId,
            forceCapture = forceCapture,
            log = log,
            serviceManagerLookup = serviceManagerLookup,
        )
        if (snapshot == null) {
            log("RecentTasks: no TaskSnapshot returned for task $taskId")
            return null
        }

        return extractHardwareBuffer(snapshot, taskId, log)
    }

    internal fun acquireTaskSnapshot(
        atm: Any,
        taskId: Int,
        userId: Int,
        forceCapture: Boolean,
        log: (String) -> Unit,
        serviceManagerLookup: () -> Any? = { defaultTaskSnapshotManagerService() },
        resolutionHighProvider: () -> Int = { resolveResolutionHigh() },
    ): Any? {
        val failures = mutableListOf<String>()
        val resolutionHigh = resolutionHighProvider()

        val a17Manager = resolveAndroid17SnapshotManager(atm, serviceManagerLookup, failures)

        fun tryAndroid17Take(): Any? {
            val manager = a17Manager ?: return null
            val candidates = listOf(
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false, false, false),
                ),
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false, false),
                ),
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false),
                ),
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!),
                    arrayOf(taskId),
                ),
            )
            return invokeFirstMatch("Android17 ITaskSnapshotManager", manager, candidates, failures, log, taskId)
        }

        fun tryAndroid17Get(): Any? {
            val manager = a17Manager ?: return null
            val candidates = listOf(
                CallSpec(
                    "getTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                    arrayOf(taskId, -1L, resolutionHigh),
                ),
                CallSpec(
                    "getTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                    arrayOf(taskId, 0L, resolutionHigh),
                ),
                CallSpec(
                    "getTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                    arrayOf(taskId, resolutionHigh),
                ),
                CallSpec(
                    "getTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false, true),
                ),
                CallSpec(
                    "getTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false),
                ),
            )
            return invokeFirstMatch("Android17 ITaskSnapshotManager", manager, candidates, failures, log, taskId)
        }

        fun tryLegacyAtmTake(): Any? {
            val candidates = listOf(
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false),
                ),
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false, false),
                ),
            )
            return invokeFirstMatch("Legacy ATM", atm, candidates, failures, log, taskId)
        }

        fun tryLegacyAtmGet(): Any? {
            val candidates = listOf(
                CallSpec(
                    "getTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false),
                ),
                CallSpec(
                    "getTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false, false),
                ),
                CallSpec(
                    "getTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                    arrayOf(taskId, 0L, resolutionHigh),
                ),
            )
            return invokeFirstMatch("Legacy ATM", atm, candidates, failures, log, taskId)
        }

        val controller = resolveTaskSnapshotController(atm)
        fun tryControllerGet(): Any? {
            val tsc = controller ?: return null
            val candidates = listOf(
                CallSpec(
                    "getSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, userId, true, false),
                ),
                CallSpec(
                    "getSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                    arrayOf(taskId, userId, true, resolutionHigh),
                ),
                CallSpec(
                    "getSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, userId, true),
                ),
                CallSpec(
                    "getSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false),
                ),
                CallSpec(
                    "getSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                    arrayOf(taskId, resolutionHigh),
                ),
            )
            return invokeFirstMatch("WMS TaskSnapshotController", tsc, candidates, failures, log, taskId)
        }

        if (a17Manager != null) {
            if (forceCapture) {
                tryAndroid17Take()?.let { return it }
                tryAndroid17Get()?.let { return it }
            } else {
                tryAndroid17Get()?.let { return it }
                tryAndroid17Take()?.let { return it }
            }
        }

        if (forceCapture) {
            tryLegacyAtmTake()?.let { return it }
            tryLegacyAtmGet()?.let { return it }
        } else {
            tryLegacyAtmGet()?.let { return it }
            tryLegacyAtmTake()?.let { return it }
        }

        tryControllerGet()?.let { return it }

        log(
            "RecentTasks: snapshot acquisition failed for task $taskId; " +
                "ATM type=${atm.javaClass.name}; " +
                "A17 manager=${a17Manager?.javaClass?.name ?: "null"}; " +
                "controller=${controller?.javaClass?.name ?: "null"}; " +
                "failures=${failures.joinToString(" | ")}",
        )
        if (loggedSignaturesThisSession.compareAndSet(false, true)) {
            log("RecentTasks: ATM snapshot methods: ${describeSnapshotMethods(atm)}")
            a17Manager?.let { log("RecentTasks: A17 manager methods: ${describeSnapshotMethods(it)}") }
            controller?.let { log("RecentTasks: controller snapshot methods: ${describeSnapshotMethods(it)}") }
        }
        return null
    }

    internal fun extractHardwareBuffer(
        snapshot: Any,
        taskId: Int,
        log: (String) -> Unit,
    ): HardwareBuffer? {
        return try {
            val method = findMethod(snapshot.javaClass, "getHardwareBuffer")
                ?: throw NoSuchMethodError("${snapshot.javaClass.name}#getHardwareBuffer()")
            val buffer = method.invoke(snapshot) as? HardwareBuffer
            if (buffer == null) {
                log(
                    "RecentTasks: TaskSnapshot for $taskId returned no HardwareBuffer " +
                        "(snapshotType=${snapshot.javaClass.name})",
                )
            }
            buffer
        } catch (t: Throwable) {
            val root = unwrapReflectionError(t)
            // TaskSnapshot.getSnapshot() returns GraphicBuffer, not HardwareBuffer. Do not
            // cast it as a HardwareBuffer; getHardwareBuffer() is the correct API.
            log(
                "RecentTasks: getHardwareBuffer() failed for task $taskId: " +
                    "${root.javaClass.simpleName}: ${root.message}",
            )
            null
        }
    }

    internal fun resolveAndroid17SnapshotManagerForHooks(atm: Any?): Any? {
        val failures = mutableListOf<String>()
        if (atm != null) {
            resolveAndroid17SnapshotManager(atm, { defaultTaskSnapshotManagerService() }, failures)?.let { return it }
        }
        return runCatching { defaultTaskSnapshotManagerService() }.getOrNull()
    }

    private fun resolveAndroid17SnapshotManager(
        atm: Any,
        serviceManagerLookup: () -> Any?,
        failures: MutableList<String>,
    ): Any? {
        val fromAtm = try {
            val method = findMethod(atm.javaClass, "getTaskSnapshotManager")
            if (method != null) {
                method.invoke(atm)
            } else {
                failures += "ATM.getTaskSnapshotManager: method not found"
                null
            }
        } catch (t: Throwable) {
            val root = unwrapReflectionError(t)
            failures += "ATM.getTaskSnapshotManager: ${root.javaClass.simpleName}: ${root.message}"
            null
        }
        if (fromAtm != null) return fromAtm

        return try {
            serviceManagerLookup()
        } catch (t: Throwable) {
            val root = unwrapReflectionError(t)
            failures += "ServiceManager(task_snapshot): ${root.javaClass.simpleName}: ${root.message}"
            null
        }
    }

    private fun resolveTaskSnapshotController(atm: Any): Any? {
        val wm = readField(atm, "mWindowManager") ?: return null
        return readField(wm, "mTaskSnapshotController")
            ?: readField(wm, "mSnapshotController")
    }

    private fun defaultTaskSnapshotManagerService(): Any? {
        val cl = ClassLoader.getSystemClassLoader()
        runCatching {
            val tsmClass = Class.forName("android.window.TaskSnapshotManager", false, cl)
            val getInstance = findMethod(tsmClass, "getInstance")
            getInstance?.invoke(null)
        }.getOrNull()?.let { return it }

        val smClass = Class.forName("android.os.ServiceManager", false, cl)
        val getService = findMethod(smClass, "getService", String::class.java) ?: return null
        for (serviceName in listOf("task_snapshot", "snapshot", "snapshot_manager")) {
            val binder = getService.invoke(null, serviceName) as? IBinder ?: continue
            val stubClass = runCatching {
                Class.forName("android.window.ITaskSnapshotManager\$Stub", false, cl)
            }.getOrNull() ?: continue
            val asInterface = findMethod(stubClass, "asInterface", IBinder::class.java) ?: continue
            val iface = asInterface.invoke(null, binder)
            if (iface != null) return iface
        }
        return null
    }

    private fun resolveResolutionHigh(): Int {
        return runCatching {
            val cls = Class.forName(
                "android.window.TaskSnapshotManager",
                false,
                ClassLoader.getSystemClassLoader(),
            )
            val field = cls.getDeclaredField("RESOLUTION_HIGH")
            field.isAccessible = true
            field.getInt(null)
        }.getOrDefault(1)
    }

    private data class CallSpec(
        val methodName: String,
        val paramTypes: Array<Class<*>>,
        val args: Array<Any?>,
    ) {
        fun signature(): String = "$methodName(${paramTypes.joinToString(",") { it.simpleName }})"
    }

    private fun invokeFirstMatch(
        label: String,
        target: Any,
        candidates: List<CallSpec>,
        failures: MutableList<String>,
        log: (String) -> Unit,
        taskId: Int,
    ): Any? {
        for (spec in candidates) {
            val method = findMethod(target.javaClass, spec.methodName, *spec.paramTypes)
            if (method == null) {
                failures += "$label.${spec.signature()}: NoSuchMethod"
                continue
            }
            try {
                val result = method.invoke(target, *spec.args)
                if (result != null) {
                    log("RecentTasks: acquired task $taskId via $label.${spec.signature()}")
                    return result
                }
                failures += "$label.${spec.signature()} returned null"
            } catch (t: Throwable) {
                val root = unwrapReflectionError(t)
                failures += "$label.${spec.signature()}: ${root.javaClass.simpleName}: ${root.message}"
            }
        }
        return null
    }

    private fun findMethod(
        startClass: Class<*>,
        name: String,
        vararg paramTypes: Class<*>,
    ): Method? {
        var current: Class<*>? = startClass
        while (current != null) {
            try {
                val method = current.getDeclaredMethod(name, *paramTypes)
                runCatching { method.isAccessible = true }
                return method
            } catch (_: NoSuchMethodException) {
            }
            current = current.superclass
        }
        return runCatching {
            startClass.getMethod(name, *paramTypes).also { m ->
                runCatching { m.isAccessible = true }
            }
        }.getOrNull()
    }

    private fun readField(target: Any, fieldName: String): Any? {
        var current: Class<*>? = target.javaClass
        while (current != null) {
            try {
                val field = current.getDeclaredField(fieldName)
                field.isAccessible = true
                return field.get(target)
            } catch (_: NoSuchFieldException) {
            } catch (_: Throwable) {
                return null
            }
            current = current.superclass
        }
        return null
    }

    private fun unwrapReflectionError(t: Throwable): Throwable =
        if (t is InvocationTargetException) t.targetException ?: t else t

    private fun describeSnapshotMethods(target: Any): String {
        val seen = linkedSetOf<String>()
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            current.declaredMethods
                .filter { it.name.contains("snapshot", ignoreCase = true) }
                .forEach { method ->
                    val params = method.parameterTypes.joinToString(",") { it.simpleName }
                    seen += "${method.name}($params)->${method.returnType.simpleName}"
                }
            current = current.superclass
        }
        return if (seen.isEmpty()) "(none)" else seen.joinToString("; ")
    }
}

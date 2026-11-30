package com.wide.takeover.hook

import android.hardware.HardwareBuffer
import android.os.IBinder
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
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
            log("RecentTasks: no usable TaskSnapshot returned for task $taskId")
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
            log("RecentTasks: no usable TaskSnapshot returned for task $taskId")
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
        snapshotValidator: (Any) -> Boolean = { SnapshotImageCodec.hasUsablePayload(it) },
    ): Any? {
        val failures = mutableListOf<String>()
        val resolutionHigh = resolutionHighProvider()
        val resolutionCandidates = listOf(resolutionHigh, 0, 1, 2).distinct()
        var firstEmptySnapshot: Any? = null

        val a17Manager = resolveAndroid17SnapshotManager(atm, serviceManagerLookup, failures)
        val a17BinderService = a17Manager?.let { resolveUnderlyingITaskSnapshotManager(it) }

        fun recordEmptySnapshot(candidate: Any) {
            if (firstEmptySnapshot == null) {
                firstEmptySnapshot = candidate
            }
        }

        fun tryAndroid17Take(target: Any, label: String): Any? {
            val candidates = listOf(
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, true, false, false),
                ),
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false, false, false),
                ),
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, true, false, true),
                ),
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, false, false, true),
                ),
                CallSpec(
                    "takeTaskSnapshot",
                    arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                    arrayOf(taskId, true, false),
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
            return invokeFirstMatch(
                label = label,
                target = target,
                candidates = candidates,
                failures = failures,
                log = log,
                taskId = taskId,
                validator = snapshotValidator,
                onEmptySnapshot = ::recordEmptySnapshot,
            )
        }

        fun tryAndroid17Get(target: Any, label: String): Any? {
            val candidates = buildList {
                for (res in resolutionCandidates) {
                    add(
                        CallSpec(
                            "getTaskSnapshot",
                            arrayOf(Int::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                            arrayOf(taskId, 0L, res),
                        ),
                    )
                    add(
                        CallSpec(
                            "getTaskSnapshot",
                            arrayOf(Int::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                            arrayOf(taskId, -1L, res),
                        ),
                    )
                }
                for (res in resolutionCandidates) {
                    add(
                        CallSpec(
                            "getTaskSnapshot",
                            arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                            arrayOf(taskId, res),
                        ),
                    )
                }
                add(
                    CallSpec(
                        "getTaskSnapshot",
                        arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                        arrayOf(taskId, false, true),
                    ),
                )
                add(
                    CallSpec(
                        "getTaskSnapshot",
                        arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                        arrayOf(taskId, false),
                    ),
                )
            }
            return invokeFirstMatch(
                label = label,
                target = target,
                candidates = candidates,
                failures = failures,
                log = log,
                taskId = taskId,
                validator = snapshotValidator,
                onEmptySnapshot = ::recordEmptySnapshot,
            )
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
            return invokeFirstMatch("Legacy ATM", atm, candidates, failures, log, taskId, snapshotValidator, ::recordEmptySnapshot)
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
            return invokeFirstMatch("Legacy ATM", atm, candidates, failures, log, taskId, snapshotValidator, ::recordEmptySnapshot)
        }

        val controller = resolveTaskSnapshotController(atm)
        fun tryControllerGet(): Any? {
            val tsc = controller ?: return null
            val candidates = buildList {
                // Legacy AOSP 4-arg and 3-arg signatures
                add(
                    CallSpec(
                        "getSnapshot",
                        arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                        arrayOf(taskId, userId, true, false),
                    ),
                )
                add(
                    CallSpec(
                        "getSnapshot",
                        arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                        arrayOf(taskId, userId, true, resolutionHigh),
                    ),
                )
                add(
                    CallSpec(
                        "getSnapshot",
                        arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                        arrayOf(taskId, userId, true),
                    ),
                )
                // Android 17 TaskSnapshotController signatures: getSnapshot(taskId, userId, resolution) & getSnapshot(taskId, userId)
                for (res in resolutionCandidates) {
                    add(
                        CallSpec(
                            "getSnapshot",
                            arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                            arrayOf(taskId, userId, res),
                        ),
                    )
                }
                add(
                    CallSpec(
                        "getSnapshot",
                        arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                        arrayOf(taskId, userId),
                    ),
                )
                add(
                    CallSpec(
                        "getSnapshot",
                        arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!),
                        arrayOf(taskId, false),
                    ),
                )
                // Android 17 disk restore fallback: getSnapshotFromDisk(taskId, userId, isLowResolution, resolution)
                for (res in resolutionCandidates) {
                    add(
                        CallSpec(
                            "getSnapshotFromDisk",
                            arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                            arrayOf(taskId, userId, false, res),
                        ),
                    )
                }
            }
            return invokeFirstMatch("WMS TaskSnapshotController", tsc, candidates, failures, log, taskId, snapshotValidator, ::recordEmptySnapshot)
        }

        fun tryDirectTaskCapture(): Any? {
            val tsc = controller ?: return null
            val task = resolveWindowContainerTask(atm, taskId) ?: return null
            val wcClass = findWindowContainerClass(task.javaClass) ?: task.javaClass
            val candidates = listOf(
                CallSpec(
                    "snapshot",
                    arrayOf(wcClass),
                    arrayOf(task),
                ),
                CallSpec(
                    "snapshot",
                    arrayOf(wcClass, Float::class.javaPrimitiveType!!),
                    arrayOf(task, 1.0f),
                ),
                CallSpec(
                    "snapshot",
                    arrayOf(wcClass, Boolean::class.javaPrimitiveType!!),
                    arrayOf(task, false),
                ),
            )
            return invokeFirstMatch("WMS Direct Task Capture", tsc, candidates, failures, log, taskId, snapshotValidator, ::recordEmptySnapshot)
        }

        if (a17Manager != null) {
            if (forceCapture) {
                tryAndroid17Take(a17Manager, "Android17 TaskSnapshotManager")?.let { return it }
                a17BinderService?.let { tryAndroid17Take(it, "Android17 ITaskSnapshotManager")?.let { res -> return res } }
                tryAndroid17Get(a17Manager, "Android17 TaskSnapshotManager")?.let { return it }
                a17BinderService?.let { tryAndroid17Get(it, "Android17 ITaskSnapshotManager")?.let { res -> return res } }
            } else {
                tryAndroid17Get(a17Manager, "Android17 TaskSnapshotManager")?.let { return it }
                a17BinderService?.let { tryAndroid17Get(it, "Android17 ITaskSnapshotManager")?.let { res -> return res } }
                tryAndroid17Take(a17Manager, "Android17 TaskSnapshotManager")?.let { return it }
                a17BinderService?.let { tryAndroid17Take(it, "Android17 ITaskSnapshotManager")?.let { res -> return res } }
            }
        }

        if (forceCapture) {
            tryDirectTaskCapture()?.let { return it }
            tryLegacyAtmTake()?.let { return it }
            tryLegacyAtmGet()?.let { return it }
            tryControllerGet()?.let { return it }
        } else {
            tryControllerGet()?.let { return it }
            tryLegacyAtmGet()?.let { return it }
            tryLegacyAtmTake()?.let { return it }
            tryDirectTaskCapture()?.let { return it }
        }

        log(
            "RecentTasks: snapshot acquisition failed for task $taskId; " +
                "ATM type=${atm.javaClass.name}; " +
                "A17 manager=${a17Manager?.javaClass?.name ?: "null"}; " +
                "controller=${controller?.javaClass?.name ?: "null"}; " +
                "failures=${failures.take(20).joinToString(" | ")}",
        )
        if (loggedSignaturesThisSession.compareAndSet(false, true)) {
            log("RecentTasks: ATM snapshot methods: ${describeSnapshotMethods(atm)}")
            a17Manager?.let {
                log("RecentTasks: A17 manager methods: ${describeSnapshotMethods(it)}")
                log("RecentTasks: A17 manager constants: ${describeStaticIntConstants(it.javaClass)}")
            }
            a17BinderService?.let {
                log("RecentTasks: A17 binder methods: ${describeSnapshotMethods(it)}")
            }
            controller?.let { log("RecentTasks: controller snapshot methods: ${describeSnapshotMethods(it)}") }
            firstEmptySnapshot?.let {
                log("RecentTasks: sample empty snapshot dump: ${SnapshotImageCodec.describeSnapshotObject(it)}")
            }
        }
        return null
    }

    internal fun extractHardwareBuffer(
        snapshot: Any,
        taskId: Int,
        log: (String) -> Unit,
    ): HardwareBuffer? {
        return try {
            val quiet = SnapshotImageCodec.extractHardwareBufferQuiet(snapshot)
            if (quiet != null) return quiet

            val method = findMethod(snapshot.javaClass, "getHardwareBuffer")
                ?: throw NoSuchMethodError("${snapshot.javaClass.name}#getHardwareBuffer()")
            val buffer = method.invoke(snapshot) as? HardwareBuffer
            if (buffer == null) {
                log(
                    "RecentTasks: TaskSnapshot for $taskId returned no HardwareBuffer " +
                        "(${SnapshotImageCodec.describeSnapshotObject(snapshot)})",
                )
            }
            buffer
        } catch (t: Throwable) {
            val root = unwrapReflectionError(t)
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

    private fun resolveUnderlyingITaskSnapshotManager(manager: Any): Any? {
        for (fieldName in listOf("mService", "sService", "mTaskSnapshotManagerService")) {
            val value = readField(manager, fieldName)
            if (value != null && value !== manager) return value
        }
        return null
    }

    private fun resolveTaskSnapshotController(atm: Any): Any? {
        val wm = readField(atm, "mWindowManager") ?: return null
        return readField(wm, "mTaskSnapshotController")
            ?: readField(wm, "mSnapshotController")
    }

    private fun resolveWindowContainerTask(atm: Any, taskId: Int): Any? {
        val root = readField(atm, "mRootWindowContainer") ?: return null
        runCatching {
            val m1 = findMethod(root.javaClass, "anyTaskForId", Int::class.javaPrimitiveType!!)
            if (m1 != null) return m1.invoke(root, taskId)
        }
        runCatching {
            val m2 = findMethod(
                root.javaClass,
                "anyTaskForId",
                Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
            )
            if (m2 != null) return m2.invoke(root, taskId, 1)
        }
        return null
    }

    private fun findWindowContainerClass(startClass: Class<*>): Class<*>? {
        var current: Class<*>? = startClass
        while (current != null && current != Any::class.java) {
            if (current.name == "com.android.server.wm.WindowContainer") {
                return current
            }
            current = current.superclass
        }
        return null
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
            for (name in listOf("RESOLUTION_HIGH", "RESOLUTION_FULL", "SNAPSHOT_RESOLUTION_HIGH")) {
                val value = runCatching {
                    val field = cls.getDeclaredField(name)
                    field.isAccessible = true
                    field.getInt(null)
                }.getOrNull()
                if (value != null) return value
            }
            1
        }.getOrDefault(1)
    }

    private data class CallSpec(
        val methodName: String,
        val paramTypes: Array<Class<*>>,
        val args: Array<Any?>,
    ) {
        fun signature(): String = "$methodName(${paramTypes.joinToString(",") { it.simpleName }})[${args.drop(1).joinToString(",")}]"
    }

    private fun invokeFirstMatch(
        label: String,
        target: Any,
        candidates: List<CallSpec>,
        failures: MutableList<String>,
        log: (String) -> Unit,
        taskId: Int,
        validator: (Any) -> Boolean,
        onEmptySnapshot: (Any) -> Unit,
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
                    if (validator(result)) {
                        log("RecentTasks: acquired task $taskId via $label.${spec.signature()}")
                        return result
                    }
                    onEmptySnapshot(result)
                    failures += "$label.${spec.signature()} returned empty payload"
                } else {
                    failures += "$label.${spec.signature()} returned null"
                }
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
                .filter { !it.isSynthetic }
                .filter {
                    it.name.contains("snapshot", ignoreCase = true) ||
                        target.javaClass.name.contains("TaskSnapshotManager")
                }
                .forEach { method ->
                    val params = method.parameterTypes.joinToString(",") { it.simpleName }
                    seen += "${method.name}($params)->${method.returnType.simpleName}"
                }
            current = current.superclass
        }
        return if (seen.isEmpty()) "(none)" else seen.joinToString("; ")
    }

    private fun describeStaticIntConstants(cls: Class<*>): String {
        val seen = linkedSetOf<String>()
        var current: Class<*>? = cls
        while (current != null && current != Any::class.java) {
            current.declaredFields
                .filter {
                    Modifier.isStatic(it.modifiers) &&
                        (it.type == Int::class.javaPrimitiveType || it.type == Long::class.javaPrimitiveType)
                }
                .forEach { f ->
                    val value = runCatching {
                        f.isAccessible = true
                        f.get(null)
                    }.getOrNull()
                    seen += "${f.name}=$value"
                }
            current = current.superclass
        }
        return if (seen.isEmpty()) "(none)" else seen.joinToString(", ")
    }
}

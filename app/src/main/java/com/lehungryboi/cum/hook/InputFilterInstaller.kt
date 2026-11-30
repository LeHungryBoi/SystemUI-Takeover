package com.lehungryboi.cum.hook

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import android.view.WindowManager
import com.lehungryboi.cum.config.GestureConfigStore
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Hooks InputManagerService.filterInputEvent and activates the InputFilter path.
 *
 * The InputFilter activation / pass-through proxy is adapted from EdgeX:
 * references/EdgeX/app/src/main/java/com/fan/edgex/hook/MainHook.kt
 * EdgeX is GPL-3.0; see the repository LICENSE.
 */
internal object InputFilterInstaller {
    private const val TAG = "CuM"
    private const val MODULE_PACKAGE = "com.lehungryboi.cum"
    private const val CONFIG_CACHE_TTL_MS = 300L

    private var installed = false
    private var fakeFilter: Any? = null
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val recognizerLock = Any()
    private val configLock = Any()

    @Volatile
    private var recognizer: BottomSwipeRecognizer? = null

    @Volatile
    private var cachedGestureEnabled = false

    @Volatile
    private var lastConfigReadAt = 0L

    @Volatile
    private var cachedScreenHeight = 0f

    @Synchronized
    fun install(classLoader: ClassLoader) {
        if (installed) return

        try {
            val serviceClass = XposedHelpers.findClass(
                "com.android.server.input.InputManagerService",
                classLoader,
            )

            val filterMethod = findFilterInputEventMethod(serviceClass)
            if (filterMethod == null) {
                XposedBridge.log(TAG + ": No InputManagerService.filterInputEvent overload found")
                return
            }

            val inputHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val event = param.args.firstOrNull() as? MotionEvent ?: return
                    if (!event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)) return

                    val context = runCatching {
                        XposedHelpers.getObjectField(param.thisObject, "mContext") as Context
                    }.getOrNull() ?: return

                    val action = when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> TouchAction.DOWN
                        MotionEvent.ACTION_MOVE -> TouchAction.MOVE
                        MotionEvent.ACTION_UP -> TouchAction.UP
                        MotionEvent.ACTION_CANCEL -> TouchAction.CANCEL
                        else -> TouchAction.OTHER
                    }

                    val enabled = action == TouchAction.DOWN && isGestureEnabled()
                    val height = if (action == TouchAction.DOWN) {
                        readDisplayHeight(context).also { cachedScreenHeight = it }
                    } else {
                        cachedScreenHeight
                    }
                    val detector = getRecognizer(context)

                    if (detector.onEvent(
                            action = action,
                            x = event.rawX,
                            y = event.rawY,
                            screenHeight = height,
                            enabled = enabled,
                        )
                    ) {
                        param.setResult(false)
                    }
                }
            }

            XposedBridge.hookMethod(filterMethod, inputHook)
            installInputFilterActivation(serviceClass, classLoader)
            installed = true
            XposedBridge.log(TAG + ": InputManagerService gesture hook installed")
        } catch (throwable: Throwable) {
            XposedBridge.log(TAG + ": Failed to install gesture hook: " + throwable)
        }
    }

    private fun findFilterInputEventMethod(serviceClass: Class<*>): Method? {
        val candidates = serviceClass.declaredMethods.filter { method ->
            method.name == "filterInputEvent" &&
                method.parameterTypes.firstOrNull()?.let {
                    InputEvent::class.java.isAssignableFrom(it)
                } == true
        }

        return candidates.firstOrNull { method ->
            val types = method.parameterTypes
            types.size == 2 &&
                types[0] == InputEvent::class.java &&
                types[1] == Int::class.javaPrimitiveType
        } ?: candidates.firstOrNull { method ->
            val types = method.parameterTypes
            types.size == 1 && types[0] == InputEvent::class.java
        } ?: candidates.firstOrNull()
    }

    private fun isGestureEnabled(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - lastConfigReadAt >= CONFIG_CACHE_TTL_MS) {
            synchronized(configLock) {
                if (now - lastConfigReadAt >= CONFIG_CACHE_TTL_MS) {
                    cachedGestureEnabled = GestureConfigStore.readForSystemServer()
                    lastConfigReadAt = now
                }
            }
        }
        return cachedGestureEnabled
    }

    private fun getRecognizer(context: Context): BottomSwipeRecognizer {
        recognizer?.let { return it }

        return synchronized(recognizerLock) {
            recognizer ?: BottomSwipeRecognizer(
                density = context.resources.displayMetrics.density,
                onSwipeUp = { launchDummyRecent(context) },
            ).also { recognizer = it }
        }
    }

    private fun readDisplayHeight(context: Context): Float {
        return runCatching {
            val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            windowManager.currentWindowMetrics.bounds.height().toFloat()
        }.getOrElse {
            context.resources.displayMetrics.heightPixels.toFloat()
        }
    }

    private fun launchDummyRecent(context: Context) {
        mainHandler.post {
            val intent = Intent().apply {
                component = ComponentName(
                    MODULE_PACKAGE,
                    MODULE_PACKAGE + ".ui.DummyRecentActivity",
                )
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            }

            runCatching { context.startActivity(intent) }
                .onFailure { XposedBridge.log(TAG + ": Could not open dummy Recents: " + it) }
        }
    }

    /**
     * EdgeX enables the native filter path and registers a pass-through IInputFilter when
     * nothing else (such as an accessibility service) has registered one.
     */
    private fun installInputFilterActivation(
        serviceClass: Class<*>,
        classLoader: ClassLoader,
    ) {
        var modernNativeApi = false

        try {
            val nativeImplClass = XposedHelpers.findClass(
                "com.android.server.input.NativeInputManagerService\$NativeImpl",
                classLoader,
            )
            XposedHelpers.findAndHookMethod(
                nativeImplClass,
                "setInputFilterEnabled",
                Boolean::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        param.args[0] = true
                    }
                },
            )
            modernNativeApi = true
        } catch (throwable: Throwable) {
            XposedBridge.log(TAG + ": Modern InputFilter activation hook unavailable: " + throwable.message)
        }

        try {
            XposedHelpers.findAndHookMethod(
                serviceClass,
                "setInputFilter",
                "android.view.IInputFilter",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (param.args.firstOrNull() == null) {
                            registerFakeInputFilter(param.thisObject, serviceClass.classLoader!!)
                        }
                    }
                },
            )
        } catch (throwable: Throwable) {
            XposedBridge.log(TAG + ": Could not hook setInputFilter: " + throwable.message)
        }

        try {
            XposedHelpers.findAndHookMethod(
                serviceClass,
                "start",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val service = param.thisObject

                        val nativeEnabled = if (modernNativeApi) {
                            runCatching {
                                val native = XposedHelpers.getObjectField(service, "mNative")
                                XposedHelpers.callMethod(native, "setInputFilterEnabled", true)
                            }.isSuccess
                        } else {
                            false
                        }

                        if (!nativeEnabled) {
                            enableLegacyInputFilter(serviceClass, service)
                        }

                        val existingFilter = runCatching {
                            XposedHelpers.getObjectField(service, "mInputFilter")
                        }.getOrNull()

                        if (existingFilter == null) {
                            registerFakeInputFilter(service, classLoader)
                        }
                    }
                },
            )
        } catch (throwable: Throwable) {
            XposedBridge.log(TAG + ": Could not hook InputManagerService.start: " + throwable)
        }
    }

    private fun enableLegacyInputFilter(serviceClass: Class<*>, service: Any) {
        runCatching {
            val nativeMethod = serviceClass.getDeclaredMethod(
                "nativeSetInputFilterEnabled",
                Long::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
            )
            nativeMethod.isAccessible = true
            val pointer = XposedHelpers.getLongField(service, "mPtr")
            nativeMethod.invoke(null, pointer, true)
        }.onFailure {
            XposedBridge.log(TAG + ": Legacy InputFilter activation failed: " + it)
        }
    }

    private fun registerFakeInputFilter(service: Any, classLoader: ClassLoader) {
        try {
            val currentFilter = runCatching {
                XposedHelpers.getObjectField(service, "mInputFilter")
            }.getOrNull()
            if (currentFilter != null) return

            val filterClass = XposedHelpers.findClass("android.view.IInputFilter", classLoader)
            val hostClass = XposedHelpers.findClass("android.view.IInputFilterHost", classLoader)
            val sendInputEvent = hostClass.getMethod(
                "sendInputEvent",
                InputEvent::class.java,
                Int::class.javaPrimitiveType,
            )

            var host: Any? = null
            val filterProxy = Proxy.newProxyInstance(
                classLoader,
                arrayOf(filterClass),
            ) { _, method, args ->
                when (method.name) {
                    "install" -> {
                        host = args?.getOrNull(0)
                        null
                    }
                    "uninstall" -> {
                        host = null
                        null
                    }
                    "filterInputEvent" -> {
                        val currentHost = host
                        val event = args?.getOrNull(0) as? InputEvent
                        val policyFlags = args?.getOrNull(1) as? Int ?: 0
                        if (currentHost != null && event != null) {
                            runCatching {
                                sendInputEvent.invoke(currentHost, event, policyFlags)
                            }.onFailure {
                                XposedBridge.log(TAG + ": InputFilter forwarding failed: " + it)
                            }
                        }
                        null
                    }
                    "asBinder" -> Binder()
                    "toString" -> "CuMInputFilter"
                    else -> null
                }
            }

            fakeFilter = filterProxy
            XposedHelpers.callMethod(service, "setInputFilter", filterProxy)
            XposedBridge.log(TAG + ": Registered pass-through InputFilter")
        } catch (throwable: Throwable) {
            XposedBridge.log(TAG + ": Could not register pass-through InputFilter: " + throwable)
        }
    }
}

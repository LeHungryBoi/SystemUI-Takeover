package com.wide.takeover.hook

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.wide.takeover.BuildConfig
import com.wide.takeover.ITakeoverBridge

/**
 * system_server-side client that binds TakeoverBridgeService inside com.wide.takeover
 * and delivers a live UID-verified IRecentsSession Binder to TakeoverHomeActivity.
 */
internal object TakeoverHomeBridgeClient {
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var bridge: ITakeoverBridge? = null

    @Volatile
    private var bound = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var latestSessionBinder: IBinder? = null

    private var connectionLogger: (String) -> Unit = {}

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val connected = ITakeoverBridge.Stub.asInterface(binder)
            bridge = connected
            val session = latestSessionBinder
            if (session != null && session.isBinderAlive) {
                runCatching { connected.attachRecentsSession(session) }
                    .onFailure { t ->
                        connectionLogger("TakeoverBridge attach failed: ${t.message}")
                    }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            bridge = null
            bound = false
            val ctx = appContext ?: return
            mainHandler.postDelayed({ bind(ctx, connectionLogger) }, 1_500L)
        }
    }

    fun bind(context: Context, log: (String) -> Unit) {
        appContext = context
        connectionLogger = log
        if (bound && bridge != null) return
        val intent = Intent().apply {
            component = ComponentName(
                BuildConfig.APPLICATION_ID,
                "${BuildConfig.APPLICATION_ID}.config.TakeoverBridgeService",
            )
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        }
        runCatching {
            val ok = context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
            if (ok) bound = true
        }.onFailure { t ->
            log("TakeoverBridgeService bind failed: ${t.message}")
        }
    }

    fun pushSession(context: Context, sessionBinder: IBinder, log: (String) -> Unit) {
        latestSessionBinder = sessionBinder
        val activeBridge = bridge
        if (activeBridge != null && activeBridge.asBinder().isBinderAlive) {
            runCatching { activeBridge.attachRecentsSession(sessionBinder) }
                .onSuccess { return }
                .onFailure { t ->
                    log("TakeoverBridge pushSession failed: ${t.message}")
                    bridge = null
                    bound = false
                }
        }
        bind(context, log)
    }
}

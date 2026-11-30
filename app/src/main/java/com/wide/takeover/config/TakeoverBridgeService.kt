package com.wide.takeover.config

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Process
import com.wide.takeover.ITakeoverBridge

class TakeoverBridgeService : Service() {

    private val stub = object : ITakeoverBridge.Stub() {
        override fun attachRecentsSession(sessionBinder: IBinder?) {
            if (!isSystemServerCaller()) return
            TakeoverSessionHolder.attachSessionBinder(sessionBinder)
        }
    }

    override fun onBind(intent: Intent): IBinder = stub

    private fun isSystemServerCaller(): Boolean {
        val callerUid = Binder.getCallingUid()
        if (callerUid != Process.SYSTEM_UID) return false
        val callerPackages = packageManager.getPackagesForUid(callerUid)
        return callerPackages?.contains("android") == true
    }
}

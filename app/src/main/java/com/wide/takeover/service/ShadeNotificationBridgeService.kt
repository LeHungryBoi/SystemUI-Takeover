package com.wide.takeover.service

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Process
import com.wide.takeover.IShadeNotificationBridge

class ShadeNotificationBridgeService : Service() {
    private val binder = object : IShadeNotificationBridge.Stub() {
        override fun getNotifications(): MutableList<android.os.Bundle> {
            enforceSystemServer()
            return ArrayList(NotificationEdgeService.currentShadeService()?.shadeSnapshot().orEmpty())
        }
        override fun isConnected(): Boolean {
            enforceSystemServer()
            return NotificationEdgeService.currentShadeService() != null
        }
        override fun openNotification(key: String): Boolean {
            enforceSystemServer()
            return NotificationEdgeService.currentShadeService()?.shadeOpen(key) == true
        }
        override fun dismissNotification(key: String): Boolean {
            enforceSystemServer()
            return NotificationEdgeService.currentShadeService()?.shadeDismiss(key) == true
        }
        override fun clearAll(): Boolean {
            enforceSystemServer()
            return NotificationEdgeService.currentShadeService()?.shadeClearAll() == true
        }
    }
    override fun onBind(intent: Intent): IBinder = binder
    private fun enforceSystemServer() {
        val uid = Binder.getCallingUid()
        if (uid != Process.SYSTEM_UID || packageManager.getPackagesForUid(uid)?.contains("android") != true) {
            throw SecurityException("Shade bridge is restricted to system_server")
        }
    }
}

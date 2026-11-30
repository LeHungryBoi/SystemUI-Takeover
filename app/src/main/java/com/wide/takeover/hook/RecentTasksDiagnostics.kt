package com.wide.takeover.hook

import android.content.Context
import android.os.Build
import android.os.UserHandle
import com.wide.takeover.BuildConfig
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** Bounded, in-memory diagnostics for one custom-Recent session in system_server. */
internal object RecentTasksDiagnostics {
    private const val MAX_ENTRIES = 600
    private val lock = Any()
    private val entries = ArrayDeque<String>()

    fun beginSession(context: Context, delegate: (String) -> Unit): (String) -> Unit {
        synchronized(lock) { entries.clear() }
        val appUid = runCatching {
            context.packageManager.getApplicationInfo(BuildConfig.APPLICATION_ID, 0).uid
        }.getOrDefault(-1)
        append(
            "Session started: package=${BuildConfig.APPLICATION_ID}, version=${BuildConfig.VERSION_NAME}, " +
                "appUid=$appUid, sdk=${Build.VERSION.SDK_INT}, release=${Build.VERSION.RELEASE}, " +
                "device=${Build.MANUFACTURER} ${Build.MODEL}, userId=${UserHandle.myUserId()}",
        )
        return { message ->
            append(message)
            runCatching { delegate(message) }
        }
    }

    fun record(message: String) = append(message)

    fun dump(): String = synchronized(lock) { entries.joinToString("\n") }

    private fun append(message: String) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        synchronized(lock) {
            entries.addLast("$timestamp [system_server] $message")
            while (entries.size > MAX_ENTRIES) entries.removeFirst()
        }
    }
}

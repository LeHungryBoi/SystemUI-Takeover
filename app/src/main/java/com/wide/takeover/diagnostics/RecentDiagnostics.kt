package com.wide.takeover.diagnostics

import android.content.Context
import android.os.Build
import android.util.Log
import com.wide.takeover.BuildConfig
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** Bounded in-memory diagnostics. Nothing is persisted unless the user exports a report. */
object RecentDiagnostics {
    private const val TAG = "CustomRecents"
    private const val MAX_ENTRIES = 800
    private val lock = Any()
    private val entries = ArrayDeque<String>()

    fun beginSession() {
        synchronized(lock) { entries.clear() }
        info(
            "Session started: package=${BuildConfig.APPLICATION_ID}, version=${BuildConfig.VERSION_NAME}, " +
                "sdk=${Build.VERSION.SDK_INT}, release=${Build.VERSION.RELEASE}, " +
                "device=${Build.MANUFACTURER} ${Build.MODEL}, uid=${android.os.Process.myUid()}",
        )
    }

    fun debug(message: String) = record("D", message)
    fun info(message: String) = record("I", message)
    fun warning(message: String) = record("W", message)
    fun error(message: String, throwable: Throwable? = null) = record("E", message, throwable)

    fun buildReport(context: Context, systemServerReport: String): String {
        val appEntries = synchronized(lock) { entries.toList() }
        return buildString {
            appendLine("Takeover Recent Diagnostics")
            appendLine("Generated: ${timestamp()}")
            appendLine("Package: ${BuildConfig.APPLICATION_ID}")
            appendLine("Version: ${BuildConfig.VERSION_NAME}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Build: ${Build.DISPLAY}")
            appendLine("Fingerprint: ${Build.FINGERPRINT}")
            appendLine("App UID: ${android.os.Process.myUid()}")
            appendLine("Process: ${android.app.Application.getProcessName()}")
            appendLine("App label: ${runCatching { context.applicationInfo.loadLabel(context.packageManager) }.getOrDefault("unknown")}")
            appendLine()
            appendLine("===== APP PROCESS =====")
            if (appEntries.isEmpty()) appendLine("(no app-side diagnostic events)")
            else appEntries.forEach { appendLine(it) }
            appendLine()
            appendLine("===== SYSTEM SERVER / RECENTS BACKEND =====")
            if (systemServerReport.isBlank()) appendLine("(backend returned an empty diagnostic report)")
            else appendLine(systemServerReport)
        }
    }

    private fun record(level: String, message: String, throwable: Throwable? = null) {
        val detail = throwable?.let { "\n" + it.stackTraceToString().take(12_000) }.orEmpty()
        val line = "${timestamp()} [$level] $message$detail"
        synchronized(lock) {
            entries.addLast(line)
            while (entries.size > MAX_ENTRIES) entries.removeFirst()
        }
        when (level) {
            "E" -> Log.e(TAG, message, throwable)
            "W" -> Log.w(TAG, message)
            "I" -> Log.i(TAG, message)
            else -> Log.d(TAG, message)
        }
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
}

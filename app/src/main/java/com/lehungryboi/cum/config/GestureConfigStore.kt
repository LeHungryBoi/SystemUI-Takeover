package com.lehungryboi.cum.config

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

/**
 * Stores the toggle in device-protected app storage.
 *
 * The file and its parent directories are made traversable/readable so the
 * system_server Xposed hook can read the single boolean without a Binder bridge.
 */
object GestureConfigStore {
    private const val MODULE_PACKAGE = "com.lehungryboi.cum"
    private const val FILE_NAME = "gesture_config.properties"
    private const val KEY_INTERCEPT_ENABLED = "intercept_system_gesture"

    fun isEnabled(context: Context): Boolean = read(fileFor(context))

    fun write(context: Context, enabled: Boolean): Boolean = runCatching {
        val file = fileFor(context)
        val parent = file.parentFile ?: error("Config directory is unavailable")
        parent.mkdirs()

        val properties = Properties().apply {
            setProperty(KEY_INTERCEPT_ENABLED, enabled.toString())
        }

        val temporary = File(parent, FILE_NAME + ".tmp")
        FileOutputStream(temporary).use { output ->
            properties.store(output, "CuM gesture configuration")
            output.fd.sync()
        }

        if (!temporary.renameTo(file)) {
            temporary.copyTo(file, overwrite = true)
            temporary.delete()
        }

        file.setReadable(true, false)
        file.setWritable(true, true)
        parent.setReadable(true, false)
        parent.setExecutable(true, false)
        parent.parentFile?.setExecutable(true, false)
    }.isSuccess

    /**
     * Called from system_server. Only read on ACTION_DOWN, never on every move event.
     */
    fun readForSystemServer(): Boolean {
        val file = File(
            "/data/user_de/0/" + MODULE_PACKAGE + "/files/" + FILE_NAME,
        )
        return read(file)
    }

    private fun fileFor(context: Context): File {
        val deviceContext = context.createDeviceProtectedStorageContext()
        return File(deviceContext.filesDir, FILE_NAME)
    }

    private fun read(file: File): Boolean {
        if (!file.isFile || !file.canRead()) return false

        return runCatching {
            val properties = Properties()
            FileInputStream(file).use(properties::load)
            properties.getProperty(KEY_INTERCEPT_ENABLED, "false").toBoolean()
        }.getOrDefault(false)
    }
}

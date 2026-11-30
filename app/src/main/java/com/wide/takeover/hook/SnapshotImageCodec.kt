package com.wide.takeover.hook

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.hardware.HardwareBuffer
import java.io.ByteArrayOutputStream
import java.lang.reflect.Method
import kotlin.math.max
import kotlin.math.roundToInt

internal data class EncodedSnapshot(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)

internal object SnapshotImageCodec {
    private const val DEFAULT_MAX_EDGE_PX = 1080
    private const val DEFAULT_WEBP_QUALITY = 85

    fun encodeTaskSnapshot(
        snapshot: Any,
        maxEdgePx: Int = DEFAULT_MAX_EDGE_PX,
        log: (String) -> Unit = {},
    ): EncodedSnapshot? {
        val buffer = extractHardwareBuffer(snapshot, log) ?: return null
        val colorSpace = extractColorSpace(snapshot)
        return encodeHardwareBuffer(
            buffer = buffer,
            colorSpace = colorSpace,
            maxEdgePx = maxEdgePx,
            log = log,
        )
    }

    fun encodeHardwareBuffer(
        buffer: HardwareBuffer,
        colorSpace: ColorSpace?,
        maxEdgePx: Int = DEFAULT_MAX_EDGE_PX,
        log: (String) -> Unit = {},
    ): EncodedSnapshot? {
        var hardwareBitmap: Bitmap? = null
        var softwareBitmap: Bitmap? = null
        var scaledBitmap: Bitmap? = null
        return try {
            hardwareBitmap = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
            if (hardwareBitmap == null) {
                log(
                    "RecentTasks: Bitmap.wrapHardwareBuffer returned null " +
                        "(${buffer.width}x${buffer.height}, format=${buffer.format}, " +
                        "usage=0x${buffer.usage.toString(16)}, colorSpace=${colorSpace?.name ?: "null"})",
                )
                return null
            }

            softwareBitmap = hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false)
            if (softwareBitmap == null) {
                log("RecentTasks: Bitmap.copy(ARGB_8888) returned null")
                return null
            }

            val targetBitmap = downscaleIfNeeded(softwareBitmap, maxEdgePx)
            if (targetBitmap !== softwareBitmap) {
                scaledBitmap = targetBitmap
            }

            val out = ByteArrayOutputStream()
            @Suppress("DEPRECATION")
            val format = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
            val compressed = targetBitmap.compress(format, DEFAULT_WEBP_QUALITY, out)
            if (!compressed) {
                log("RecentTasks: Bitmap.compress($format) returned false")
                return null
            }
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) {
                log("RecentTasks: compressed snapshot bytes were empty")
                return null
            }
            EncodedSnapshot(
                bytes = bytes,
                width = targetBitmap.width,
                height = targetBitmap.height,
            )
        } catch (t: Throwable) {
            log("RecentTasks: encodeHardwareBuffer failed: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            runCatching { scaledBitmap?.recycle() }
            runCatching { softwareBitmap?.recycle() }
            runCatching { hardwareBitmap?.recycle() }
        }
    }

    /**
     * Copies a HardwareBuffer into an ARGB_8888 software Bitmap synchronously so the
     * caller's HardwareBuffer does not need to stay open during asynchronous compression.
     */
    fun copyToArgbBitmap(
        snapshot: Any,
        maxEdgePx: Int = DEFAULT_MAX_EDGE_PX,
        log: (String) -> Unit = {},
    ): Bitmap? {
        val buffer = extractHardwareBuffer(snapshot, log) ?: return null
        val colorSpace = extractColorSpace(snapshot)
        var hardwareBitmap: Bitmap? = null
        var softwareBitmap: Bitmap? = null
        return try {
            hardwareBitmap = Bitmap.wrapHardwareBuffer(buffer, colorSpace) ?: return null
            softwareBitmap = hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            val scaled = downscaleIfNeeded(softwareBitmap, maxEdgePx)
            if (scaled !== softwareBitmap) {
                runCatching { softwareBitmap.recycle() }
                softwareBitmap = null
            }
            scaled
        } catch (t: Throwable) {
            runCatching { softwareBitmap?.recycle() }
            log("RecentTasks: copyToArgbBitmap failed: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            runCatching { hardwareBitmap?.recycle() }
        }
    }

    fun compressArgbBitmap(bitmap: Bitmap): EncodedSnapshot? {
        return try {
            val out = ByteArrayOutputStream()
            @Suppress("DEPRECATION")
            val format = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
            if (!bitmap.compress(format, DEFAULT_WEBP_QUALITY, out)) return null
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) return null
            EncodedSnapshot(bytes = bytes, width = bitmap.width, height = bitmap.height)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { bitmap.recycle() }
        }
    }

    internal fun computeScaledDimensions(
        width: Int,
        height: Int,
        maxEdgePx: Int,
    ): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxEdgePx <= 0) return width to height
        val longest = max(width, height)
        if (longest <= maxEdgePx) return width to height
        val scale = maxEdgePx.toFloat() / longest.toFloat()
        val scaledW = (width * scale).roundToInt().coerceAtLeast(1)
        val scaledH = (height * scale).roundToInt().coerceAtLeast(1)
        return scaledW to scaledH
    }

    private fun downscaleIfNeeded(bitmap: Bitmap, maxEdgePx: Int): Bitmap {
        val (targetW, targetH) = computeScaledDimensions(bitmap.width, bitmap.height, maxEdgePx)
        if (targetW == bitmap.width && targetH == bitmap.height) return bitmap
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun extractHardwareBuffer(snapshot: Any, log: (String) -> Unit): HardwareBuffer? {
        return try {
            val method = findMethod(snapshot.javaClass, "getHardwareBuffer")
                ?: throw NoSuchMethodError("${snapshot.javaClass.name}#getHardwareBuffer()")
            method.invoke(snapshot) as? HardwareBuffer
        } catch (t: Throwable) {
            log("RecentTasks: getHardwareBuffer() failed: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    private fun extractColorSpace(snapshot: Any): ColorSpace? {
        return runCatching {
            val method = findMethod(snapshot.javaClass, "getColorSpace") ?: return null
            method.invoke(snapshot) as? ColorSpace
        }.getOrNull()
    }

    private fun findMethod(startClass: Class<*>, name: String): Method? {
        var current: Class<*>? = startClass
        while (current != null && current != Any::class.java) {
            try {
                val method = current.getDeclaredMethod(name)
                runCatching { method.isAccessible = true }
                return method
            } catch (_: NoSuchMethodException) {
            }
            current = current.superclass
        }
        return runCatching {
            startClass.getMethod(name).also { m -> runCatching { m.isAccessible = true } }
        }.getOrNull()
    }
}

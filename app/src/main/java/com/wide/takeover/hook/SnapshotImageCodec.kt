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

    fun hasUsablePayload(snapshot: Any): Boolean {
        return extractHardwareBufferQuiet(snapshot) != null ||
            extractBitmapQuiet(snapshot) != null
    }

    fun encodeTaskSnapshot(
        snapshot: Any,
        maxEdgePx: Int = DEFAULT_MAX_EDGE_PX,
        log: (String) -> Unit = {},
    ): EncodedSnapshot? {
        val directBitmap = extractBitmapQuiet(snapshot)
        if (directBitmap != null) {
            return encodeSoftwareBitmap(directBitmap, recycleSource = false, maxEdgePx = maxEdgePx, log = log)
        }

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

            encodeSoftwareBitmap(softwareBitmap, recycleSource = true, maxEdgePx = maxEdgePx, log = log)
        } catch (t: Throwable) {
            runCatching { softwareBitmap?.recycle() }
            log("RecentTasks: encodeHardwareBuffer failed: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            runCatching { hardwareBitmap?.recycle() }
        }
    }

    private fun encodeSoftwareBitmap(
        sourceBitmap: Bitmap,
        recycleSource: Boolean,
        maxEdgePx: Int,
        log: (String) -> Unit,
    ): EncodedSnapshot? {
        var scaledBitmap: Bitmap? = null
        return try {
            val targetBitmap = downscaleIfNeeded(sourceBitmap, maxEdgePx)
            if (targetBitmap !== sourceBitmap) {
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
            log("RecentTasks: encodeSoftwareBitmap failed: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            runCatching { scaledBitmap?.recycle() }
            if (recycleSource) {
                runCatching { sourceBitmap.recycle() }
            }
        }
    }

    /**
     * Copies a TaskSnapshot / ScreenshotHardwareBuffer into an ARGB_8888 software Bitmap
     * synchronously so the system's HardwareBuffer does not need to stay open during async compression.
     */
    fun copyToArgbBitmap(
        snapshot: Any,
        maxEdgePx: Int = DEFAULT_MAX_EDGE_PX,
        log: (String) -> Unit = {},
    ): Bitmap? {
        val directBitmap = extractBitmapQuiet(snapshot)
        if (directBitmap != null) {
            return runCatching {
                val copy = directBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
                val scaled = downscaleIfNeeded(copy, maxEdgePx)
                if (scaled !== copy) runCatching { copy.recycle() }
                scaled
            }.getOrNull()
        }

        val buffer = extractHardwareBuffer(snapshot, log) ?: return null
        val colorSpace = extractColorSpace(snapshot)
        var hardwareBitmap: Bitmap? = null
        var softwareBitmap: Bitmap? = null
        return try {
            hardwareBitmap = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
            if (hardwareBitmap == null) {
                log(
                    "RecentTasks: copyToArgbBitmap wrapHardwareBuffer returned null " +
                        "(${buffer.width}x${buffer.height}, format=${buffer.format}, colorSpace=${colorSpace?.name ?: "null"})",
                )
                return null
            }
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

    internal fun extractHardwareBufferQuiet(snapshot: Any): HardwareBuffer? {
        for (methodName in listOf("getHardwareBuffer", "getSnapshotBuffer")) {
            val method = findMethod(snapshot.javaClass, methodName) ?: continue
            val value = runCatching { method.invoke(snapshot) }.getOrNull()
            if (value is HardwareBuffer) return value
        }
        for (fieldName in listOf("mSnapshot", "mHardwareBuffer")) {
            val fieldValue = readFieldValue(snapshot, fieldName)
            if (fieldValue is HardwareBuffer) return fieldValue
        }
        return null
    }

    internal fun extractBitmapQuiet(snapshot: Any): Bitmap? {
        for (methodName in listOf("getBitmap", "asBitmap")) {
            val method = findMethod(snapshot.javaClass, methodName) ?: continue
            val value = runCatching { method.invoke(snapshot) }.getOrNull()
            if (value is Bitmap && !value.isRecycled) return value
        }
        for (fieldName in listOf("mBitmap")) {
            val fieldValue = readFieldValue(snapshot, fieldName)
            if (fieldValue is Bitmap && !fieldValue.isRecycled) return fieldValue
        }
        return null
    }

    internal fun describeSnapshotObject(snapshot: Any): String {
        val fields = mutableListOf<String>()
        var current: Class<*>? = snapshot.javaClass
        while (current != null && current != Any::class.java) {
            current.declaredFields.forEach { f ->
                if (!java.lang.reflect.Modifier.isStatic(f.modifiers)) {
                    val value = runCatching {
                        f.isAccessible = true
                        f.get(snapshot)
                    }.getOrNull()
                    val summary = when (value) {
                        null -> "null"
                        is HardwareBuffer -> "HB(${value.width}x${value.height})"
                        is Bitmap -> "Bitmap(${value.width}x${value.height})"
                        is Number, is Boolean -> value.toString()
                        else -> value.javaClass.simpleName
                    }
                    fields += "${f.name}=$summary"
                }
            }
            current = current.superclass
        }
        val methods = snapshot.javaClass.declaredMethods
            .filter { !it.isSynthetic }
            .joinToString(",") { "${it.name}(${it.parameterTypes.joinToString(",") { p -> p.simpleName }})->${it.returnType.simpleName}" }
        return "class=${snapshot.javaClass.name}; fields=[${fields.joinToString(", ")}]; methods=[$methods]"
    }

    private fun downscaleIfNeeded(bitmap: Bitmap, maxEdgePx: Int): Bitmap {
        val (targetW, targetH) = computeScaledDimensions(bitmap.width, bitmap.height, maxEdgePx)
        if (targetW == bitmap.width && targetH == bitmap.height) return bitmap
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun extractHardwareBuffer(snapshot: Any, log: (String) -> Unit): HardwareBuffer? {
        return try {
            val quiet = extractHardwareBufferQuiet(snapshot)
            if (quiet != null) return quiet

            val method = findMethod(snapshot.javaClass, "getHardwareBuffer")
                ?: throw NoSuchMethodError("${snapshot.javaClass.name}#getHardwareBuffer()")
            val buffer = method.invoke(snapshot) as? HardwareBuffer
            if (buffer == null) {
                log("RecentTasks: ${snapshot.javaClass.simpleName}#getHardwareBuffer() returned null")
            }
            buffer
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

    private fun readFieldValue(target: Any, fieldName: String): Any? {
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            try {
                val field = current.getDeclaredField(fieldName)
                field.isAccessible = true
                return field.get(target)
            } catch (_: Throwable) {
            }
            current = current.superclass
        }
        return null
    }
}

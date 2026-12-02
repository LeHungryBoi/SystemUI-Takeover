package com.wide.takeover.hook

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.view.Surface
import android.view.SurfaceControl
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A one-shot image layer attached to an app transition leash.
 *
 * Its buffer is deliberately rendered at a bounded resolution, then scaled to the
 * task leash's local bounds by AppTransitionHook. The child inherits the app leash
 * transform, so an icon image follows the exact same icon-to-window path as the app.
 */
internal class TransitionPreviewSurface private constructor(
    val control: SurfaceControl,
    private val producer: Surface,
    val bufferWidth: Int,
    val bufferHeight: Int,
    val imageKind: ImageKind,
) {
    enum class ImageKind {
        APP_ICON,
        TASK_SNAPSHOT,
    }

    val scaleX: Float
        get() = bufferWidth.coerceAtLeast(1).let { localWidth -> localBoundsWidth / localWidth.toFloat() }

    val scaleY: Float
        get() = bufferHeight.coerceAtLeast(1).let { localHeight -> localBoundsHeight / localHeight.toFloat() }

    private var localBoundsWidth: Float = bufferWidth.toFloat()
    private var localBoundsHeight: Float = bufferHeight.toFloat()
    private val released = AtomicBoolean(false)

    fun setLocalBounds(width: Int, height: Int) {
        localBoundsWidth = width.toFloat().coerceAtLeast(1f)
        localBoundsHeight = height.toFloat().coerceAtLeast(1f)
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        runCatching { producer.release() }
        runCatching { control.release() }
    }

    companion object {
        private const val MAX_BUFFER_EDGE_PX = 1600

        fun fromAppIcon(
            context: Context,
            parent: SurfaceControl,
            packageName: String,
            taskWidth: Int,
            taskHeight: Int,
        ): TransitionPreviewSurface? = runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            create(parent, taskWidth, taskHeight, ImageKind.APP_ICON) { canvas, width, height ->
                drawable.setBounds(0, 0, width, height)
                drawable.draw(canvas)
            }
        }.getOrNull()

        fun fromTaskSnapshot(
            parent: SurfaceControl,
            encodedBytes: ByteArray,
            taskWidth: Int,
            taskHeight: Int,
        ): TransitionPreviewSurface? {
            if (encodedBytes.isEmpty()) return null
            val bitmap = runCatching {
                BitmapFactory.decodeByteArray(encodedBytes, 0, encodedBytes.size)
            }.getOrNull() ?: return null
            return try {
                runCatching {
                    create(parent, taskWidth, taskHeight, ImageKind.TASK_SNAPSHOT) { canvas, width, height ->
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), paint)
                    }
                }.getOrNull()
            } finally {
                runCatching { bitmap.recycle() }
            }
        }

        private fun create(
            parent: SurfaceControl,
            taskWidth: Int,
            taskHeight: Int,
            kind: ImageKind,
            draw: (Canvas, Int, Int) -> Unit,
        ): TransitionPreviewSurface {
            require(taskWidth > 0 && taskHeight > 0)
            val scale = minOf(1f, MAX_BUFFER_EDGE_PX.toFloat() / maxOf(taskWidth, taskHeight))
            val bufferWidth = (taskWidth * scale).toInt().coerceAtLeast(1)
            val bufferHeight = (taskHeight * scale).toInt().coerceAtLeast(1)

            val control = SurfaceControl.Builder()
                .setName("TakeoverTransitionPreview-$kind")
                .setParent(parent)
                .setBufferSize(bufferWidth, bufferHeight)
                .setFormat(PixelFormat.RGBA_8888)
                .setOpaque(false)
                .build()
            val producer = Surface(control)
            try {
                val canvas = producer.lockCanvas(null)
                try {
                    canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    draw(canvas, bufferWidth, bufferHeight)
                } finally {
                    producer.unlockCanvasAndPost(canvas)
                }
                return TransitionPreviewSurface(
                    control = control,
                    producer = producer,
                    bufferWidth = bufferWidth,
                    bufferHeight = bufferHeight,
                    imageKind = kind,
                ).apply {
                    setLocalBounds(taskWidth, taskHeight)
                }
            } catch (t: Throwable) {
                runCatching { producer.release() }
                runCatching { control.release() }
                throw t
            }
        }
    }
}

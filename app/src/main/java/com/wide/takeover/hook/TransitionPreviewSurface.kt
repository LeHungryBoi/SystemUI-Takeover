package com.wide.takeover.hook

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.view.Surface
import android.view.SurfaceControl
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A short-lived image layer attached to an app transition leash.
 *
 * Adaptive icons are deliberately split into their platform background and foreground layers.
 * The background follows the expanding app shell. The foreground is a separate square surface
 * whose per-frame transform compensates for the app leash's non-uniform scale, so the logo never
 * gets stretched into the app's portrait/landscape aspect ratio.
 */
internal class TransitionPreviewSurface private constructor(
    val control: SurfaceControl,
    private val producer: Surface,
    val bufferWidth: Int,
    val bufferHeight: Int,
    val imageKind: ImageKind,
    private val taskWidthPx: Int,
    private val taskHeightPx: Int,
    val iconSidePx: Float = 0f,
) {
    enum class ImageKind {
        ICON_BACKGROUND,
        ICON_FOREGROUND,
        LEGACY_ICON,
        TASK_SNAPSHOT,
    }

    private var localBoundsWidth: Float = bufferWidth.toFloat()
    private var localBoundsHeight: Float = bufferHeight.toFloat()
    private var localPositionX: Float = 0f
    private var localPositionY: Float = 0f

    val scaleX: Float
        get() = localBoundsWidth / bufferWidth.coerceAtLeast(1).toFloat()

    val scaleY: Float
        get() = localBoundsHeight / bufferHeight.coerceAtLeast(1).toFloat()

    val positionX: Float
        get() = localPositionX

    val positionY: Float
        get() = localPositionY

    private val released = AtomicBoolean(false)

    /**
     * Keep the foreground glyph square in display space while its parent app leash expands with
     * different X/Y scales. Its size is animated independently from the outer app shell.
     */
    fun setForegroundScreenSize(screenSizePx: Float, parentScaleX: Float, parentScaleY: Float) {
        if (imageKind != ImageKind.ICON_FOREGROUND && imageKind != ImageKind.LEGACY_ICON) return

        val desiredScreenSize = screenSizePx.coerceAtLeast(1f)
        val safeParentScaleX = abs(parentScaleX).coerceAtLeast(0.001f)
        val safeParentScaleY = abs(parentScaleY).coerceAtLeast(0.001f)
        localBoundsWidth = desiredScreenSize / safeParentScaleX
        localBoundsHeight = desiredScreenSize / safeParentScaleY
        localPositionX = (taskWidthPx - localBoundsWidth) / 2f
        localPositionY = (taskHeightPx - localBoundsHeight) / 2f
    }

    fun resetToTaskBounds() {
        localBoundsWidth = taskWidthPx.toFloat()
        localBoundsHeight = taskHeightPx.toFloat()
        localPositionX = 0f
        localPositionY = 0f
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        runCatching { producer.release() }
        runCatching { control.release() }
    }

    companion object {
        private const val MAX_BUFFER_EDGE_PX = 1600

        /**
         * Returns layers in background-then-foreground order. The caller inserts the task
         * snapshot between them so the snapshot fills the shell without covering the logo.
         */
        fun fromAppIcon(
            context: Context,
            parent: SurfaceControl,
            packageName: String,
            taskWidth: Int,
            taskHeight: Int,
            iconSidePx: Float,
        ): List<TransitionPreviewSurface> {
            val created = mutableListOf<TransitionPreviewSurface>()
            return try {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                val adaptive = drawable as? AdaptiveIconDrawable

                if (adaptive != null) {
                    adaptive.background?.let { background ->
                        created += create(
                            parent = parent,
                            taskWidth = taskWidth,
                            taskHeight = taskHeight,
                            imageKind = ImageKind.ICON_BACKGROUND,
                            logicalWidth = taskWidth,
                            logicalHeight = taskHeight,
                        ) { canvas, width, height ->
                            drawAdaptiveLayer(adaptive, background, canvas, width, height)
                        }
                    }

                    adaptive.foreground?.let { foreground ->
                        val side = min(taskWidth, taskHeight).coerceAtLeast(1)
                        created += create(
                            parent = parent,
                            taskWidth = taskWidth,
                            taskHeight = taskHeight,
                            imageKind = ImageKind.ICON_FOREGROUND,
                            logicalWidth = side,
                            logicalHeight = side,
                            iconSidePx = iconSidePx,
                        ) { canvas, width, height ->
                            drawAdaptiveLayer(adaptive, foreground, canvas, width, height)
                        }
                    }
                }

                if (created.isEmpty()) {
                    val side = min(taskWidth, taskHeight).coerceAtLeast(1)
                    created += create(
                        parent = parent,
                        taskWidth = taskWidth,
                        taskHeight = taskHeight,
                        imageKind = ImageKind.LEGACY_ICON,
                        logicalWidth = side,
                        logicalHeight = side,
                        iconSidePx = iconSidePx,
                    ) { canvas, width, height ->
                        drawDrawableFit(drawable, canvas, width, height)
                    }
                }

                created
            } catch (_: Throwable) {
                created.forEach { it.release() }
                emptyList()
            }
        }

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
                    create(
                        parent = parent,
                        taskWidth = taskWidth,
                        taskHeight = taskHeight,
                        imageKind = ImageKind.TASK_SNAPSHOT,
                        logicalWidth = taskWidth,
                        logicalHeight = taskHeight,
                    ) { canvas, width, height ->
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
            imageKind: ImageKind,
            logicalWidth: Int,
            logicalHeight: Int,
            iconSidePx: Float = 0f,
            draw: (Canvas, Int, Int) -> Unit,
        ): TransitionPreviewSurface {
            require(taskWidth > 0 && taskHeight > 0)
            require(logicalWidth > 0 && logicalHeight > 0)

            val bufferScale = min(1f, MAX_BUFFER_EDGE_PX.toFloat() / max(logicalWidth, logicalHeight))
            val bufferWidth = (logicalWidth * bufferScale).toInt().coerceAtLeast(1)
            val bufferHeight = (logicalHeight * bufferScale).toInt().coerceAtLeast(1)

            val control = SurfaceControl.Builder()
                .setName("TakeoverTransitionPreview-$imageKind")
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
                    imageKind = imageKind,
                    taskWidthPx = taskWidth,
                    taskHeightPx = taskHeight,
                    iconSidePx = iconSidePx,
                ).apply {
                    localBoundsWidth = logicalWidth.toFloat()
                    localBoundsHeight = logicalHeight.toFloat()
                    localPositionX = (taskWidth - logicalWidth) / 2f
                    localPositionY = (taskHeight - logicalHeight) / 2f
                }
            } catch (t: Throwable) {
                runCatching { producer.release() }
                runCatching { control.release() }
                throw t
            }
        }

        /**
         * Creates unclipped square background and foreground layers for the shell-morph engine.
         * Neither layer is pre-clipped to AdaptiveIconDrawable.iconMask: the outer shell's live
         * setCrop + setCornerRadius supplies the single continuous mask from circle to screen rect.
         * Returns (background, foreground) or null when neither can be created.
         */
        fun fromShellAppIcon(
            context: Context,
            parent: SurfaceControl,
            packageName: String,
        ): Pair<TransitionPreviewSurface, TransitionPreviewSurface>? {
            val square = 384
            var bg: TransitionPreviewSurface? = null
            var fg: TransitionPreviewSurface? = null
            try {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                val adaptive = drawable as? AdaptiveIconDrawable
                if (adaptive != null) {
                    val bgDrawable = adaptive.background
                    bg = create(
                        parent = parent,
                        taskWidth = square,
                        taskHeight = square,
                        imageKind = ImageKind.ICON_BACKGROUND,
                        logicalWidth = square,
                        logicalHeight = square,
                    ) { canvas, width, height ->
                        drawLayerUnclipped(adaptive, bgDrawable, canvas, width, height)
                    }
                    val fgDrawable = adaptive.foreground
                    if (fgDrawable != null) {
                        fg = create(
                            parent = parent,
                            taskWidth = square,
                            taskHeight = square,
                            imageKind = ImageKind.ICON_FOREGROUND,
                            logicalWidth = square,
                            logicalHeight = square,
                        ) { canvas, width, height ->
                            drawLayerUnclipped(adaptive, fgDrawable, canvas, width, height)
                        }
                    }
                }

                if (fg == null) {
                    fg = create(
                        parent = parent,
                        taskWidth = square,
                        taskHeight = square,
                        imageKind = ImageKind.LEGACY_ICON,
                        logicalWidth = square,
                        logicalHeight = square,
                    ) { canvas, width, height ->
                        drawDrawableFit(drawable, canvas, width, height)
                    }
                }
                if (bg == null) {
                    bg = create(
                        parent = parent,
                        taskWidth = square,
                        taskHeight = square,
                        imageKind = ImageKind.ICON_BACKGROUND,
                        logicalWidth = square,
                        logicalHeight = square,
                    ) { canvas, width, height ->
                        canvas.drawColor(Color.rgb(28, 30, 34))
                    }
                }

                val bgReady = bg
                val fgReady = fg
                if (bgReady != null && fgReady != null) {
                    return bgReady to fgReady
                }
            } catch (_: Throwable) {
                // fall through to cleanup
            }
            bg?.release()
            fg?.release()
            return null
        }

        private fun drawLayerUnclipped(
            adaptive: AdaptiveIconDrawable,
            layer: Drawable?,
            canvas: Canvas,
            width: Int,
            height: Int,
        ) {
            if (layer == null) return
            adaptive.setBounds(0, 0, width, height)
            layer.draw(canvas)
        }

        private fun drawAdaptiveLayer(
            adaptive: AdaptiveIconDrawable,
            layer: Drawable,
            canvas: Canvas,
            width: Int,
            height: Int,
        ) {
            // Setting bounds makes AdaptiveIconDrawable lay out both child layers with Android's
            // standard 25% reveal inset and updates the device-specific adaptive-icon mask.
            adaptive.setBounds(0, 0, width, height)
            val mask = Path(adaptive.iconMask)
            val save = canvas.save()
            try {
                canvas.clipPath(mask)
                layer.draw(canvas)
            } finally {
                canvas.restoreToCount(save)
            }
        }

        private fun drawDrawableFit(drawable: Drawable, canvas: Canvas, width: Int, height: Int) {
            val intrinsicWidth = drawable.intrinsicWidth.takeIf { it > 0 }?.toFloat() ?: width.toFloat()
            val intrinsicHeight = drawable.intrinsicHeight.takeIf { it > 0 }?.toFloat() ?: height.toFloat()
            val fitScale = min(width / intrinsicWidth, height / intrinsicHeight)
            val drawWidth = (intrinsicWidth * fitScale).toInt().coerceAtLeast(1)
            val drawHeight = (intrinsicHeight * fitScale).toInt().coerceAtLeast(1)
            val left = (width - drawWidth) / 2
            val top = (height - drawHeight) / 2
            drawable.setBounds(left, top, left + drawWidth, top + drawHeight)
            drawable.draw(canvas)
        }
    }
}

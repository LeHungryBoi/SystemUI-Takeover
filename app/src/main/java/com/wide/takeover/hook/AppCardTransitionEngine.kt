package com.wide.takeover.hook

import android.graphics.Rect
import android.view.SurfaceControl
import com.wide.takeover.recents.RecentsMotion
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Direct in-place live leash <-> Recents card preview morph (no reparent, no icon crossfade).
 * Scales the original app leash uniformly and clips it via local crop (propagates to child
 * surfaces) + cornerRadius, so the display rect and content scale match the card thumbnail
 * (ContentScale.Crop + Alignment.TopCenter) at handoff.
 */
internal class AppCardTransitionEngine private constructor(
    private val toCard: Boolean,
    private val primaryLeash: SurfaceControl,
    private val fullBounds: AppTransitionPolicy.BoundsRect,
    private val cardBounds: AppTransitionPolicy.BoundsRect,
    private val targetTaskId: Int,
    private val screenCornerRadiusPx: Float,
    private val cardCornerRadiusPx: Float,
    private val parentOffsetX: Float,
    private val parentOffsetY: Float,
    private val txSetMatrix: Method?,
    private val txSetCornerRadius: Method?,
    private val txSetScale: Method?,
) {
    private val cleanedUp = AtomicBoolean(false)

    data class Frame(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
        val cornerRadiusPx: Float,
        val liveScale: Float,
        val cropRightLocal: Float,
        val cropBottomLocal: Float,
    )

    fun attachInitialHierarchy(tx: SurfaceControl.Transaction, shellLayer: Int) {
        tx.setLayer(primaryLeash, shellLayer)
        tx.setVisibility(primaryLeash, true)
        tx.setAlpha(primaryLeash, 1f)
        txSetCornerRadius?.invoke(tx, primaryLeash, 0f)
    }

    fun applyFrame(tx: SurfaceControl.Transaction, rawFraction: Float) {
        val end = if (toCard) resolveTargetBounds() else fullBounds
        val start = if (toCard) fullBounds else cardBounds
        val frame = computeFrame(
            rawFraction = rawFraction,
            startBounds = start,
            endBounds = end,
            startRadius = if (toCard) screenCornerRadiusPx else cardCornerRadiusPx,
            endRadius = if (toCard) cardCornerRadiusPx else screenCornerRadiusPx,
            fullBounds = fullBounds,
        )

        // Screen-space rect converted into the leash parent's local coordinates.
        tx.setPosition(primaryLeash, frame.left - parentOffsetX, frame.top - parentOffsetY)
        applyMatrix(tx, primaryLeash, frame.liveScale)
        txSetLocalCrop?.invoke(tx, primaryLeash, 0f, 0f, frame.cropRightLocal, frame.cropBottomLocal)
        txSetCornerRadius?.invoke(tx, primaryLeash, frame.cornerRadiusPx.coerceAtLeast(0f))
        tx.setAlpha(primaryLeash, 1f)
        tx.setVisibility(primaryLeash, true)
    }

    private fun resolveTargetBounds(): AppTransitionPolicy.BoundsRect {
        val live = TransitionOriginRegistry.getRecentsCardBounds(targetTaskId)
        return if (live != null && !live.isEmpty) live else cardBounds
    }

    fun finishAndRelease() {
        if (!cleanedUp.compareAndSet(false, true)) return
        // Reset transform/crop in one transaction and let WM's finish transaction apply final
        // visibility/parent state after finishCallback.
        val restoreTx = SurfaceControl.Transaction()
        try {
            runCatching {
                if (primaryLeash.isValid) {
                    restoreTx.setPosition(primaryLeash, fullBounds.left - parentOffsetX, fullBounds.top - parentOffsetY)
                    applyMatrix(restoreTx, primaryLeash, 1f)
                    txSetLocalCrop?.invoke(restoreTx, primaryLeash, 0f, 0f, 0f, 0f)
                    restoreTx.setCrop(primaryLeash, null as Rect?)
                    txSetCornerRadius?.invoke(restoreTx, primaryLeash, 0f)
                    restoreTx.setAlpha(primaryLeash, 1f)
                    // App -> Card: card preview underneath is already at exact final rect; hide leash
                    // atomically so it never flashes a restored full-size frame before WM finish.
                    restoreTx.setVisibility(primaryLeash, !toCard)
                }
            }
            restoreTx.apply()
        } catch (_: Throwable) {
            runCatching { restoreTx.apply() }
        } finally {
            runCatching { restoreTx.close() }
        }
    }

    private fun applyMatrix(tx: SurfaceControl.Transaction, sc: SurfaceControl, scale: Float) {
        if (txSetMatrix != null) {
            txSetMatrix.invoke(tx, sc, scale, 0f, 0f, scale)
        } else {
            txSetScale?.invoke(tx, sc, scale, scale)
        }
    }

    companion object {
        private val txSetLocalCrop: Method? by lazy {
            runCatching {
                SurfaceControl.Transaction::class.java.getMethod(
                    "setCrop",
                    SurfaceControl::class.java,
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                )
            }.getOrNull()
        }

        fun computeFrame(
            rawFraction: Float,
            startBounds: AppTransitionPolicy.BoundsRect,
            endBounds: AppTransitionPolicy.BoundsRect,
            startRadius: Float,
            endRadius: Float,
            fullBounds: AppTransitionPolicy.BoundsRect,
        ): Frame {
            val e = RecentsMotion.easeInOutCubic(rawFraction)
            val left = AppTransitionPolicy.lerp(startBounds.left, endBounds.left, e)
            val top = AppTransitionPolicy.lerp(startBounds.top, endBounds.top, e)
            val width = AppTransitionPolicy.lerp(startBounds.width, endBounds.width, e).coerceAtLeast(1f)
            val height = AppTransitionPolicy.lerp(startBounds.height, endBounds.height, e).coerceAtLeast(1f)
            val fullW = fullBounds.width.coerceAtLeast(1f)
            val fullH = fullBounds.height.coerceAtLeast(1f)
            val liveScale = maxOf(width / fullW, height / fullH).coerceAtLeast(0.0001f)
            return Frame(
                left = left,
                top = top,
                width = width,
                height = height,
                cornerRadiusPx = AppTransitionPolicy.lerp(startRadius, endRadius, e),
                liveScale = liveScale,
                cropRightLocal = width / liveScale,
                cropBottomLocal = height / liveScale,
            )
        }

        fun create(
            toCard: Boolean,
            primaryLeash: SurfaceControl,
            fullBounds: AppTransitionPolicy.BoundsRect,
            cardBounds: AppTransitionPolicy.BoundsRect,
            targetTaskId: Int,
            screenCornerRadiusPx: Float,
            cardCornerRadiusPx: Float,
            parentOffsetX: Float = 0f,
            parentOffsetY: Float = 0f,
            txSetMatrix: Method?,
            txSetCornerRadius: Method?,
        ): AppCardTransitionEngine? {
            return runCatching {
                val txSetScale = runCatching {
                    SurfaceControl.Transaction::class.java.getMethod(
                        "setScale",
                        SurfaceControl::class.java,
                        Float::class.javaPrimitiveType,
                        Float::class.javaPrimitiveType,
                    )
                }.getOrNull()
                AppCardTransitionEngine(
                    toCard = toCard,
                    primaryLeash = primaryLeash,
                    fullBounds = fullBounds,
                    cardBounds = cardBounds,
                    targetTaskId = targetTaskId,
                    screenCornerRadiusPx = screenCornerRadiusPx,
                    cardCornerRadiusPx = cardCornerRadiusPx,
                    parentOffsetX = parentOffsetX,
                    parentOffsetY = parentOffsetY,
                    txSetMatrix = txSetMatrix,
                    txSetCornerRadius = txSetCornerRadius,
                    txSetScale = txSetScale,
                )
            }.getOrNull()
        }
    }
}

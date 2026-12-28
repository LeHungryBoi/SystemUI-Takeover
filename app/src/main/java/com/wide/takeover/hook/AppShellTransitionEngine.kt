package com.wide.takeover.hook

import android.content.Context
import android.graphics.Rect
import android.view.SurfaceControl
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Runtime SurfaceControl session for the layered icon-shell App open/close transition.
 *
 * - [shellContainer] is never scaled (identity matrix). It is moved with setPosition, clipped with
 *   setCrop in shell-local pixels, and rounded with setCornerRadius, so corners stay circular as the
 *   mask morphs from icon circle to the phone's screen corner radius.
 * - All preview layers and the live app leash are children of [shellContainer] and positioned in
 *   shell-local coordinates, so they are always clipped by the outer morphing border.
 * - Z-order inside shell (bottom -> top): iconBg < snapshot < live app leash < iconFg.
 */
internal class AppShellTransitionEngine private constructor(
    private val opening: Boolean,
    private val primaryLeash: SurfaceControl,
    private val originalParent: SurfaceControl,
    private val parentOffsetX: Float,
    private val parentOffsetY: Float,
    private val fullLeft: Float,
    private val fullTop: Float,
    private val taskWidth: Int,
    private val taskHeight: Int,
    private val fullBounds: AppTransitionPolicy.BoundsRect,
    private val iconBounds: AppTransitionPolicy.BoundsRect,
    private val screenCornerRadiusPx: Float,
    private val hasSnapshot: Boolean,
    private val shellContainer: SurfaceControl,
    private val iconBg: TransitionPreviewSurface,
    private val snapshot: TransitionPreviewSurface?,
    private val iconFg: TransitionPreviewSurface,
    private val dissolveAtEnd: Boolean,
    private val closeInnerEndScale: Float,
    private val txSetMatrix: Method?,
    private val txSetCornerRadius: Method?,
    private val txSetScale: Method?,
) {
    private val cleanedUp = AtomicBoolean(false)

    fun computeFrame(rawFraction: Float): AppShellMorph.Frame =
        if (opening) {
            AppShellMorph.computeOpen(rawFraction, iconBounds, fullBounds, screenCornerRadiusPx, hasSnapshot)
        } else {
            AppShellMorph.computeClose(
                rawFraction,
                iconBounds,
                fullBounds,
                screenCornerRadiusPx,
                hasSnapshot,
                dissolveAtEnd,
                closeInnerEndScale,
            )
        }

    /** One-time hierarchy setup applied together with the starting transaction. */
    fun attachInitialHierarchy(tx: SurfaceControl.Transaction, shellLayer: Int) {
        tx.setLayer(shellContainer, shellLayer)
        tx.setVisibility(shellContainer, true)
        tx.setAlpha(shellContainer, 1f)
        tx.reparent(primaryLeash, shellContainer)
        tx.setLayer(iconBg.control, LAYER_ICON_BG)
        if (snapshot != null) {
            tx.setLayer(snapshot.control, LAYER_SNAPSHOT)
        }
        tx.setLayer(primaryLeash, LAYER_LIVE_APP)
        tx.setLayer(iconFg.control, LAYER_ICON_FG)
    }

    fun applyFrame(tx: SurfaceControl.Transaction, frame: AppShellMorph.Frame) {
        val shellW = frame.shellWidth.coerceAtLeast(1f)
        val shellH = frame.shellHeight.coerceAtLeast(1f)

        tx.setPosition(shellContainer, frame.shellLeft - parentOffsetX, frame.shellTop - parentOffsetY)
        // Float overload uses nativeSetCrop (local crop), which propagates to child surfaces;
        // setCrop(Rect) sets windowCrop which does NOT clip children of a container layer.
        setLocalCrop(tx, shellContainer, 0f, 0f, shellW, shellH)
        txSetCornerRadius?.invoke(tx, shellContainer, frame.shellCornerRadiusPx.coerceAtLeast(0f))
        tx.setAlpha(shellContainer, 1f)
        tx.setVisibility(shellContainer, true)

        // Background fills the entire outer shell so no mask corner is ever transparent.
        applySurfacePlacement(
            tx = tx,
            sc = iconBg.control,
            bufferW = iconBg.bufferWidth,
            bufferH = iconBg.bufferHeight,
            localLeft = 0f,
            localTop = 0f,
            displayW = shellW,
            displayH = shellH,
            alpha = frame.iconBgAlpha,
        )
        if (frame.iconBgAlpha <= 0.001f && frame.fgAlpha <= 0.001f && frame.liveAlpha <= 0.001f && frame.snapshotAlpha <= 0.001f) {
            tx.setVisibility(shellContainer, false)
        }

        snapshot?.let { snap ->
            val sw = frame.innerWidth.coerceAtLeast(1f)
            val sh = frame.innerHeight.coerceAtLeast(1f)
            applySurfacePlacement(
                tx = tx,
                sc = snap.control,
                bufferW = snap.bufferWidth,
                bufferH = snap.bufferHeight,
                localLeft = frame.innerLeft - frame.shellLeft,
                localTop = frame.innerTop - frame.shellTop,
                displayW = sw,
                displayH = sh,
                alpha = frame.snapshotAlpha,
            )
        }

        // Live app leash is scaled uniformly (identical X and Y scale) inside the shell.
        val liveScale = (frame.innerWidth / fullBounds.width.coerceAtLeast(1f)).coerceAtLeast(0.001f)
        val liveLeft = frame.innerLeft - frame.shellLeft
        val liveTop = frame.innerTop - frame.shellTop
        tx.setPosition(primaryLeash, liveLeft, liveTop)
        applyMatrix(tx, primaryLeash, liveScale, liveScale)
        setLocalCrop(tx, primaryLeash, 0f, 0f, taskWidth.toFloat(), taskHeight.toFloat())
        txSetCornerRadius?.invoke(tx, primaryLeash, 0f)
        tx.setAlpha(primaryLeash, frame.liveAlpha.coerceIn(0f, 1f))
        tx.setVisibility(primaryLeash, frame.liveAlpha > 0.001f)

        // Foreground logo scales uniformly in shell-local (= screen) pixels, never stretched.
        val fgSide = frame.fgSidePx.coerceAtLeast(1f)
        applySurfacePlacement(
            tx = tx,
            sc = iconFg.control,
            bufferW = iconFg.bufferWidth,
            bufferH = iconFg.bufferHeight,
            localLeft = (frame.fgCenterX - frame.shellLeft) - fgSide / 2f,
            localTop = (frame.fgCenterY - frame.shellTop) - fgSide / 2f,
            displayW = fgSide,
            displayH = fgSide,
            alpha = frame.fgAlpha,
        )
    }

    private fun applySurfacePlacement(
        tx: SurfaceControl.Transaction,
        sc: SurfaceControl,
        bufferW: Int,
        bufferH: Int,
        localLeft: Float,
        localTop: Float,
        displayW: Float,
        displayH: Float,
        alpha: Float,
    ) {
        if (!sc.isValid) return
        val sx = (displayW / bufferW.coerceAtLeast(1)).coerceAtLeast(0.0001f)
        val sy = (displayH / bufferH.coerceAtLeast(1)).coerceAtLeast(0.0001f)
        tx.setPosition(sc, localLeft, localTop)
        applyMatrix(tx, sc, sx, sy)
        setLocalCrop(tx, sc, 0f, 0f, bufferW.toFloat(), bufferH.toFloat())
        txSetCornerRadius?.invoke(tx, sc, 0f)
        tx.setAlpha(sc, alpha.coerceIn(0f, 1f))
        tx.setVisibility(sc, alpha > 0.001f)
    }

    private fun setLocalCrop(tx: SurfaceControl.Transaction, sc: SurfaceControl, l: Float, t: Float, r: Float, b: Float) {
        txSetLocalCrop?.invoke(tx, sc, l, t, r, b)
    }

    private fun applyMatrix(tx: SurfaceControl.Transaction, sc: SurfaceControl, sx: Float, sy: Float) {
        if (txSetMatrix != null) {
            txSetMatrix.invoke(tx, sc, sx, 0f, 0f, sy)
        } else {
            txSetScale?.invoke(tx, sc, sx, sy)
        }
    }

    /**
     * Restores the live leash to its original parent and baseline transform and hides shell layers
     * in one transaction, then releases shell-owned surfaces. Idempotent and safe on any thread.
     * Call BEFORE invoking IRemoteTransitionFinishedCallback.
     */
    fun finishAndRelease() {
        if (!cleanedUp.compareAndSet(false, true)) return
        val restoreTx = SurfaceControl.Transaction()
        try {
            runCatching {
                restoreTx.reparent(primaryLeash, originalParent)
                val restoreLeft = fullLeft - parentOffsetX
                val restoreTop = fullTop - parentOffsetY
                restoreTx.setPosition(primaryLeash, restoreLeft, restoreTop)
                applyMatrix(restoreTx, primaryLeash, 1f, 1f)
                setLocalCrop(restoreTx, primaryLeash, 0f, 0f, 0f, 0f)
                restoreTx.setCrop(primaryLeash, null as Rect?)
                txSetCornerRadius?.invoke(restoreTx, primaryLeash, 0f)
                restoreTx.setAlpha(primaryLeash, 1f)
                restoreTx.setVisibility(primaryLeash, opening)

                if (shellContainer.isValid) {
                    restoreTx.setVisibility(shellContainer, false)
                }
                listOfNotNull(iconBg, snapshot, iconFg).forEach { p ->
                    if (p.control.isValid) restoreTx.setVisibility(p.control, false)
                }
            }
            restoreTx.apply()
        } catch (_: Throwable) {
            runCatching { restoreTx.apply() }
        } finally {
            runCatching { restoreTx.close() }
            iconBg.release()
            snapshot?.release()
            iconFg.release()
            runCatching { shellContainer.release() }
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

        private const val LAYER_ICON_BG = 10
        private const val LAYER_SNAPSHOT = 20
        private const val LAYER_LIVE_APP = 30
        private const val LAYER_ICON_FG = 40

        fun create(
            context: Context,
            opening: Boolean,
            primaryLeash: SurfaceControl,
            originalParent: SurfaceControl,
            parentOffsetX: Float,
            parentOffsetY: Float,
            fullBounds: AppTransitionPolicy.BoundsRect,
            iconBounds: AppTransitionPolicy.BoundsRect,
            screenCornerRadiusPx: Float,
            packageName: String,
            snapshotBytes: ByteArray?,
            dissolveAtEnd: Boolean = false,
            closeInnerEndScale: Float = AppShellMorph.DEFAULT_CLOSE_INNER_END_SCALE,
            txSetMatrix: Method?,
            txSetCornerRadius: Method?,
        ): AppShellTransitionEngine? {
            var shell: SurfaceControl? = null
            var bgPair: Pair<TransitionPreviewSurface, TransitionPreviewSurface>? = null
            var snap: TransitionPreviewSurface? = null
            try {
                shell = SurfaceControl.Builder()
                    .setName("TakeoverIconShell")
                    .setParent(originalParent)
                    .setOpaque(false)
                    .build()

                val taskW = fullBounds.width.roundToInt().coerceAtLeast(1)
                val taskH = fullBounds.height.roundToInt().coerceAtLeast(1)

                bgPair = TransitionPreviewSurface.fromShellAppIcon(context, shell, packageName)
                    ?: run {
                        shell.release()
                        return null
                    }

                if (snapshotBytes != null && snapshotBytes.isNotEmpty()) {
                    snap = TransitionPreviewSurface.fromTaskSnapshot(
                        parent = shell,
                        encodedBytes = snapshotBytes,
                        taskWidth = taskW,
                        taskHeight = taskH,
                    )
                }
                val hasSnap = snap != null

                val txSetScale = runCatching {
                    SurfaceControl.Transaction::class.java.getMethod(
                        "setScale",
                        SurfaceControl::class.java,
                        Float::class.javaPrimitiveType,
                        Float::class.javaPrimitiveType,
                    )
                }.getOrNull()

                return AppShellTransitionEngine(
                    opening = opening,
                    primaryLeash = primaryLeash,
                    originalParent = originalParent,
                    parentOffsetX = parentOffsetX,
                    parentOffsetY = parentOffsetY,
                    fullLeft = fullBounds.left,
                    fullTop = fullBounds.top,
                    taskWidth = taskW,
                    taskHeight = taskH,
                    fullBounds = fullBounds,
                    iconBounds = iconBounds,
                    screenCornerRadiusPx = screenCornerRadiusPx,
                    hasSnapshot = hasSnap,
                    shellContainer = shell,
                    iconBg = bgPair.first,
                    snapshot = snap,
                    iconFg = bgPair.second,
                    dissolveAtEnd = dissolveAtEnd,
                    closeInnerEndScale = closeInnerEndScale,
                    txSetMatrix = txSetMatrix,
                    txSetCornerRadius = txSetCornerRadius,
                    txSetScale = txSetScale,
                )
            } catch (_: Throwable) {
                bgPair?.first?.release()
                bgPair?.second?.release()
                snap?.release()
                runCatching { shell?.release() }
                return null
            }
        }
    }
}

package com.wide.takeover.hook

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.os.Handler
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.wide.takeover.gesture.InkGestureLogic
import java.util.concurrent.atomic.AtomicInteger

/**
 * System-process pure-vector ink overlay above apps and window transition leashes.
 * All public methods run on main thread.
 */
internal class InkOverlayController(
    private val handler: Handler,
    private val log: (String) -> Unit,
) {
    private var windowManager: WindowManager? = null
    private var overlayView: InkView? = null
    private val animationToken = AtomicInteger(0)

    fun updateBottom(context: Context, ink: InkGestureLogic.BottomInk) {
        val view = ensureView(context) ?: return
        cancelRunning()
        view.bottom = ink
        view.side = null
        view.invalidate()
    }

    fun retractBottom(ink: InkGestureLogic.BottomInk, durationMs: Long = 175L, onDone: () -> Unit) {
        if (overlayView == null) {
            onDone()
            return
        }
        val token = beginAnim()
        animate(token, durationMs, onFrame = { p, view ->
            val q = InkGestureLogic.easeOutCubic(p)
            view.bottom = ink.copy(alpha = 1f - q, translateY = q * 42f * ink.unit)
        }, onDone = {
            hide()
            onDone()
        })
    }

    fun flyBottomToCard(
        startInk: InkGestureLogic.BottomInk,
        growMs: Long = 140L,
        flightMs: Long,
        resolveTargetPoint: () -> Pair<Float, Float>,
        onStartFlight: () -> Unit,
        onDone: () -> Unit,
    ) {
        val view = overlayView ?: run {
            onStartFlight()
            onDone()
            return
        }
        val token = beginAnim()
        val startNs = SystemClock.uptimeMillis() * 1_000_000L
        var flightLaunched = false
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (token != animationToken.get()) return
                val elapsedMs = ((frameTimeNanos - startNs) / 1_000_000L).coerceAtLeast(0L)
                if (!flightLaunched) {
                    val q = InkGestureLogic.clamp01(elapsedMs.toFloat() / growMs.coerceAtLeast(1L))
                    view.bottom = startInk.copy(scale = 1f + 0.06f * InkGestureLogic.easeInOutCubic(q), alpha = 1f)
                    view.invalidate()
                    if (q < 1f) {
                        Choreographer.getInstance().postFrameCallback(this)
                    } else {
                        flightLaunched = true
                        onStartFlight()
                        Choreographer.getInstance().postFrameCallback(this)
                    }
                    return
                }
                val p = InkGestureLogic.clamp01((elapsedMs - growMs).toFloat() / flightMs.coerceAtLeast(1L))
                val e = InkGestureLogic.easeInOutCubic(p)
                val (tx, ty) = resolveTargetPoint()
                val dx = (startInk.tipX + (tx - startInk.tipX) * e) - startInk.tipX
                val dy = (startInk.tipY + (ty - startInk.tipY) * e) - startInk.tipY
                val alpha = if (p < 0.72f) 1f else (1f - (p - 0.72f) / 0.28f).coerceIn(0f, 1f)
                view.bottom = startInk.copy(
                    scale = 1f + (0.32f - 1f) * e,
                    alpha = alpha,
                    translateX = dx,
                    translateY = dy,
                )
                view.invalidate()
                if (p < 1f) {
                    Choreographer.getInstance().postFrameCallback(this)
                } else {
                    hide()
                    onDone()
                }
            }
        }
        Choreographer.getInstance().postFrameCallback(cb)
    }

    fun updateSide(context: Context, ink: InkGestureLogic.SideInk) {
        val view = ensureView(context) ?: return
        cancelRunning()
        view.bottom = null
        view.side = ink
        view.invalidate()
    }

    fun fadeSide(ink: InkGestureLogic.SideInk, durationMs: Long = 140L, onDone: () -> Unit = {}) {
        if (overlayView == null) {
            onDone()
            return
        }
        val token = beginAnim()
        animate(token, durationMs, onFrame = { p, view ->
            val q = InkGestureLogic.easeOutCubic(p)
            view.side = ink.copy(alpha = 1f - q)
        }, onDone = {
            hide()
            onDone()
        })
    }

    private fun animate(
        token: Int,
        durationMs: Long,
        onFrame: (Float, InkView) -> Unit,
        onDone: () -> Unit,
    ) {
        val startNs = SystemClock.uptimeMillis() * 1_000_000L
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val view = overlayView
                if (token != animationToken.get() || view == null) return
                val elapsedMs = ((frameTimeNanos - startNs) / 1_000_000L).coerceAtLeast(0L)
                val p = InkGestureLogic.clamp01(elapsedMs.toFloat() / durationMs.coerceAtLeast(1L))
                onFrame(p, view)
                view.invalidate()
                if (p < 1f) Choreographer.getInstance().postFrameCallback(this) else onDone()
            }
        }
        Choreographer.getInstance().postFrameCallback(cb)
    }

    fun hide() {
        cancelRunning()
        overlayView?.let { view ->
            runCatching { windowManager?.removeViewImmediate(view) }
        }
        overlayView = null
    }

    private fun cancelRunning() {
        animationToken.incrementAndGet()
    }

    private fun beginAnim(): Int = animationToken.incrementAndGet()

    private fun ensureView(context: Context): InkView? {
        overlayView?.let { return it }
        val wm = context.getSystemService(WindowManager::class.java) ?: return null
        val view = InkView(context)
        return try {
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_SYSTEM_ERROR, // proven visible system_server overlay type
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
                fitInsetsTypes = 0
                alpha = 1f
                setTitle("TakeoverGestureInk")
            }
            wm.addView(view, lp)
            windowManager = wm
            overlayView = view
            log("Ink overlay window attached")
            view
        } catch (t: Throwable) {
            log("Ink overlay unavailable: ${t.message}")
            null
        }
    }

    private class InkView(context: Context) : View(context) {
        var bottom: InkGestureLogic.BottomInk? = null
        var side: InkGestureLogic.SideInk? = null
        private val loc = IntArray(2)

        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            getLocationOnScreen(loc)
            canvas.save()
            canvas.translate(-loc[0].toFloat(), -loc[1].toFloat())

            bottom?.let { b ->
                canvas.save()
                canvas.translate(b.translateX, b.translateY)
                canvas.scale(b.scale, b.scale, b.tipX, b.tipY)
                drawPoly(canvas, b.stem, b.color, 5.5f * b.unit, 17f * b.unit, b.alpha)
                drawPoly(canvas, b.head, b.color, 5.5f * b.unit, 0f, b.alpha)
                drawPoly(canvas, b.chev1, b.color, 4.7f * b.unit, 0f, b.alpha)
                drawPoly(canvas, b.chev2, b.color, 4.7f * b.unit, 0f, b.alpha)
                canvas.restore()
            }
            side?.let { s ->
                drawPoly(canvas, s.stem, s.color, 5.5f * s.unit, 16f * s.unit, s.alpha)
                s.heads.forEach { drawPoly(canvas, it, s.color, 5.5f * s.unit, 0f, s.alpha) }
                drawPoly(canvas, s.extraChevron, s.color, 5.5f * s.unit, 0f, s.alpha)
                s.sparks.forEach { sp ->
                    if (sp.alpha > 0.001f && sp.points.size >= 4) {
                        stroke.pathEffect = null
                        stroke.color = s.color
                        stroke.alpha = (sp.alpha * s.alpha * 255f).toInt().coerceIn(0, 255)
                        stroke.strokeWidth = 2.8f * s.unit
                        drawPathOnly(sp.points)
                        canvas.drawPath(path, stroke)
                    }
                }
            }
            canvas.restore()
        }

        private fun drawPoly(
            canvas: Canvas,
            p: InkGestureLogic.Polyline,
            color: Int,
            strokeW: Float,
            glowW: Float,
            groupAlpha: Float,
        ) {
            if (p.points.size < 4 || p.reveal <= 0.001f) return
            val alphaF = (groupAlpha * p.alpha).coerceIn(0f, 1f)
            if (alphaF <= 0.002f) return
            val pathEffect = if (p.reveal < 0.999f) {
                drawPathOnly(p.points)
                val len = PathMeasure(path, false).length.coerceAtLeast(1f)
                val seg = (len * p.reveal).coerceAtLeast(1f)
                DashPathEffect(floatArrayOf(seg, len + seg + 10f), 0f)
            } else {
                null
            }

            drawPathOnly(p.points)
            if (glowW > 0f) {
                glow.color = color
                glow.alpha = (alphaF * 0.22f * 255f).toInt().coerceIn(0, 255)
                glow.strokeWidth = glowW
                glow.pathEffect = pathEffect
                canvas.drawPath(path, glow)
            }

            stroke.color = color
            stroke.alpha = (alphaF * 255f).toInt().coerceIn(0, 255)
            stroke.strokeWidth = strokeW
            stroke.pathEffect = pathEffect
            canvas.drawPath(path, stroke)
            stroke.pathEffect = null
        }

        private fun drawPathOnly(points: List<Float>) {
            path.reset()
            path.moveTo(points[0], points[1])
            var i = 2
            while (i + 1 < points.size) {
                path.lineTo(points[i], points[i + 1])
                i += 2
            }
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            bottom = null
            side = null
        }
    }
}

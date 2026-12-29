package com.wide.takeover.hook

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

internal object GestureModePillDrawing {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shapeRect = RectF()
    private val arcRect = RectF()
    private val path = Path()

    fun draw(
        canvas: Canvas,
        widthPx: Int,
        sizePx: Float,
        isLeftDock: Boolean,
        enabled: Boolean,
        density: Float,
        pressing: Boolean,
    ) {
        val borderColor = if (enabled) Color.rgb(0x5C, 0xC8, 0xFF) else Color.rgb(0x6B, 0x72, 0x80)
        fillPaint.color = if (enabled) 0xE6102838.toInt() else 0xCC10131A.toInt()
        strokePaint.color = borderColor
        iconPaint.color = borderColor
        strokePaint.strokeWidth = 2.4f * density
        iconPaint.strokeWidth = 2.6f * density

        val scale = if (pressing) 0.94f else 1f
        val isTab = widthPx < sizePx * 0.85f
        canvas.save()
        canvas.scale(scale, scale, widthPx / 2f, sizePx / 2f)
        if (isTab) {
            val vPad = 7f * density
            val off = 30f * density
            if (isLeftDock) {
                shapeRect.set(-off, vPad, widthPx - 3f * density, sizePx - vPad)
            } else {
                shapeRect.set(3f * density, vPad, widthPx + off, sizePx - vPad)
            }
            canvas.drawRoundRect(shapeRect, shapeRect.height() / 2f, shapeRect.height() / 2f, fillPaint)
            canvas.drawRoundRect(shapeRect, shapeRect.height() / 2f, shapeRect.height() / 2f, strokePaint)
            drawChevron(canvas, widthPx * 0.46f, sizePx / 2f - (if (enabled) 3f * density else 0f), isLeftDock, density)
            if (enabled) {
                dotPaint.color = Color.rgb(0x4A, 0xDE, 0x80)
                canvas.drawCircle(widthPx * 0.46f, sizePx / 2f + 10f * density, 2f * density, dotPaint)
            }
        } else {
            val pad = 6f * density
            val r = (sizePx - 2 * pad) / 2f
            val cx = sizePx / 2f
            val cy = sizePx / 2f
            if (enabled) {
                glowPaint.color = Color.argb(0x38, 0x5C, 0xC8, 0xFF)
                glowPaint.strokeWidth = 5f * density
                canvas.drawCircle(cx, cy, r + 1.5f * density, glowPaint)
            }
            canvas.drawCircle(cx, cy, r, fillPaint)
            canvas.drawCircle(cx, cy, r, strokePaint)
            drawPowerIcon(canvas, cx, cy, density, enabled)
        }
        canvas.restore()
    }

    private fun drawChevron(canvas: Canvas, cx: Float, cy: Float, isLeftDock: Boolean, density: Float) {
        val s = 5f * density
        val dir = if (isLeftDock) 1f else -1f
        path.reset()
        path.moveTo(cx - dir * s * 0.6f, cy - s)
        path.lineTo(cx + dir * s * 0.5f, cy)
        path.lineTo(cx - dir * s * 0.6f, cy + s)
        canvas.drawPath(path, iconPaint)
    }

    private fun drawPowerIcon(canvas: Canvas, cx: Float, cy: Float, density: Float, enabled: Boolean) {
        val r = 11f * density
        arcRect.set(cx - r, cy - r + 1f * density, cx + r, cy + r + 1f * density)
        canvas.drawArc(arcRect, -65f, 310f, false, iconPaint)
        canvas.drawLine(cx, cy - 12f * density, cx, cy - 1f * density, iconPaint)
        if (enabled) {
            dotPaint.color = Color.rgb(0x4A, 0xDE, 0x80)
            canvas.drawCircle(cx + 13f * density, cy - 12f * density, 2.8f * density, dotPaint)
        }
    }
}

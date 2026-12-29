package com.wide.takeover.hook

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

internal object LauncherSwitchPillDrawing {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6101724.toInt() }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF5CC8FF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF5CC8FF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB388FF.toInt() }
    private val shapeRect = RectF()
    private val path = Path()

    fun draw(canvas: Canvas, widthPx: Int, sizePx: Float, isLeftDock: Boolean, density: Float, pressing: Boolean) {
        strokePaint.strokeWidth = 2.2f * density
        accentPaint.strokeWidth = 3f * density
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
            drawChevron(canvas, widthPx * 0.46f, sizePx / 2f, pointRight = isLeftDock, density)
        } else {
            val pad = 5f * density
            canvas.drawCircle(sizePx / 2f, sizePx / 2f, (sizePx - 2 * pad) / 2f, fillPaint)
            canvas.drawCircle(sizePx / 2f, sizePx / 2f, (sizePx - 2 * pad) / 2f, strokePaint)
            drawSwitchIcon(canvas, sizePx / 2f, sizePx / 2f, density)
        }
        canvas.restore()
    }

    private fun drawChevron(canvas: Canvas, cx: Float, cy: Float, pointRight: Boolean, density: Float) {
        val s = 5.5f * density
        val dir = if (pointRight) 1f else -1f
        path.reset()
        path.moveTo(cx - dir * s * 0.6f, cy - s)
        path.lineTo(cx + dir * s * 0.5f, cy)
        path.lineTo(cx - dir * s * 0.6f, cy + s)
        canvas.drawPath(path, accentPaint)
    }

    private fun drawSwitchIcon(canvas: Canvas, cx: Float, cy: Float, density: Float) {
        val half = 12f * density
        val gap = 5f * density
        val head = 5f * density
        val yTop = cy - gap
        val yBot = cy + gap
        canvas.drawLine(cx - half, yTop, cx + half, yTop, accentPaint)
        canvas.drawLine(cx + half, yTop, cx + half - head, yTop - head, accentPaint)
        canvas.drawLine(cx + half, yTop, cx + half - head, yTop + head, accentPaint)
        canvas.drawLine(cx + half, yBot, cx - half, yBot, accentPaint)
        canvas.drawLine(cx - half, yBot, cx - half + head, yBot - head, accentPaint)
        canvas.drawLine(cx - half, yBot, cx - half + head, yBot + head, accentPaint)
        canvas.drawCircle(cx, cy + 19f * density, 2.2f * density, dotPaint)
    }
}

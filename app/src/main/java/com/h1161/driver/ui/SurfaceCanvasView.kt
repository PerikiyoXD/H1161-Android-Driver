package com.h1161.driver.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.h1161.driver.protocol.PenReport

/**
 * 2D visualization of raw HID tablet coordinates, live stylus cursor,
 * and observed [minX..maxX], [minY..maxY] bounds to verify full-surface vs. phone mode.
 */
class SurfaceCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class BoundsSnapshot(
        val minX: Int,
        val maxX: Int,
        val minY: Int,
        val maxY: Int,
        val maxPressure: Int,
        val expectedMaxX: Int,
        val expectedMaxY: Int
    )

    private var expectedMaxX: Int = 0
    private var expectedMaxY: Int = 0

    private var currentReport: PenReport? = null
    private var minX: Int = Int.MAX_VALUE
    private var maxX: Int = Int.MIN_VALUE
    private var minY: Int = Int.MAX_VALUE
    private var maxY: Int = Int.MIN_VALUE
    private var maxPressure: Int = 0

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#455A64")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val observedBoundsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334CAF50")
        style = Paint.Style.FILL
    }

    private val observedBoundsStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4CAF50")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2196F3")
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#78909C")
        textSize = 28f
    }

    fun setExpectedRange(maxX: Int, maxY: Int) {
        expectedMaxX = maxX.coerceAtLeast(0)
        expectedMaxY = maxY.coerceAtLeast(0)
        invalidate()
    }

    fun updatePenReport(report: PenReport): BoundsSnapshot {
        currentReport = report
        if (report.x < minX) minX = report.x
        if (report.x > maxX) maxX = report.x
        if (report.y < minY) minY = report.y
        if (report.y > maxY) maxY = report.y
        if (report.pressure > maxPressure) maxPressure = report.pressure
        invalidate()
        return getBoundsSnapshot()
    }

    fun getBoundsSnapshot(): BoundsSnapshot = BoundsSnapshot(
        minX = if (minX == Int.MAX_VALUE) 0 else minX,
        maxX = if (maxX == Int.MIN_VALUE) 0 else maxX,
        minY = if (minY == Int.MAX_VALUE) 0 else minY,
        maxY = if (maxY == Int.MIN_VALUE) 0 else maxY,
        maxPressure = maxPressure,
        expectedMaxX = expectedMaxX,
        expectedMaxY = expectedMaxY
    )

    fun resetBounds() {
        currentReport = null
        minX = Int.MAX_VALUE
        maxX = Int.MIN_VALUE
        minY = Int.MAX_VALUE
        maxY = Int.MIN_VALUE
        maxPressure = 0
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(2f, 2f, w - 2f, h - 2f, borderPaint)

        val scaleMaxX = maxOf(expectedMaxX, if (maxX > 0) maxX else 1).toFloat()
        val scaleMaxY = maxOf(expectedMaxY, if (maxY > 0) maxY else 1).toFloat()

        if (minX <= maxX && minY <= maxY) {
            val left = (minX / scaleMaxX).coerceIn(0f, 1f) * w
            val right = (maxX / scaleMaxX).coerceIn(0f, 1f) * w
            val top = (minY / scaleMaxY).coerceIn(0f, 1f) * h
            val bottom = (maxY / scaleMaxY).coerceIn(0f, 1f) * h
            canvas.drawRect(left, top, right, bottom, observedBoundsPaint)
            canvas.drawRect(left, top, right, bottom, observedBoundsStroke)
        } else {
            canvas.drawText("HID Coordinate Range Visualizer (sweep all 4 corners)", 16f, 40f, textPaint)
        }

        currentReport?.let { rep ->
            val cx = (rep.x / scaleMaxX).coerceIn(0f, 1f) * w
            val cy = (rep.y / scaleMaxY).coerceIn(0f, 1f) * h
            cursorPaint.color = when {
                rep.tipDown -> Color.parseColor("#E91E63")
                rep.inRange -> Color.parseColor("#2196F3")
                else -> Color.parseColor("#9E9E9E")
            }
            val radius = if (rep.tipDown) 11f else 7f
            canvas.drawCircle(cx, cy, radius, cursorPaint)
        }
    }
}

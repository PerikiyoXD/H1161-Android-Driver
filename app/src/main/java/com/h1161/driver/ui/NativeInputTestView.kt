package com.h1161.driver.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View

/**
 * Stage 03 Native Input Gate Test Pad:
 * Captures Android MotionEvents (hover + touch) after releasing the USB interface
 * to verify whether Android 14 handles H1161 full-surface input natively.
 */
class NativeInputTestView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class NativeInputSnapshot(
        val actionLabel: String,
        val toolType: String,
        val sourceLabel: String,
        val x: Float,
        val y: Float,
        val pressure: Float,
        val tilt: Float,
        val buttonState: Int,
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float
    )

    var onSnapshot: ((NativeInputSnapshot) -> Unit)? = null

    private var lastX: Float = -1f
    private var lastY: Float = -1f
    private var minX: Float = Float.POSITIVE_INFINITY
    private var maxX: Float = Float.NEGATIVE_INFINITY
    private var minY: Float = Float.POSITIVE_INFINITY
    private var maxY: Float = Float.NEGATIVE_INFINITY
    private var isPressed: Boolean = false

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#607D8B")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val boundsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#442196F3")
        style = Paint.Style.FILL
    }

    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E91E63")
        style = Paint.Style.FILL
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#90A4AE")
        textSize = 28f
    }

    fun resetBounds() {
        lastX = -1f
        lastY = -1f
        minX = Float.POSITIVE_INFINITY
        maxX = Float.NEGATIVE_INFINITY
        minY = Float.POSITIVE_INFINITY
        maxY = Float.NEGATIVE_INFINITY
        isPressed = false
        invalidate()
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        recordEvent(event, pressed = false)
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val down = event.actionMasked != MotionEvent.ACTION_UP &&
            event.actionMasked != MotionEvent.ACTION_CANCEL
        recordEvent(event, pressed = down)
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun recordEvent(event: MotionEvent, pressed: Boolean) {
        lastX = event.x
        lastY = event.y
        isPressed = pressed
        if (lastX < minX) minX = lastX
        if (lastX > maxX) maxX = lastX
        if (lastY < minY) minY = lastY
        if (lastY > maxY) maxY = lastY

        val snapshot = NativeInputSnapshot(
            actionLabel = MotionEvent.actionToString(event.actionMasked),
            toolType = toolTypeName(event.getToolType(0)),
            sourceLabel = sourceName(event.source),
            x = event.x,
            y = event.y,
            pressure = event.pressure,
            tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
            buttonState = event.buttonState,
            minX = minX,
            maxX = maxX,
            minY = minY,
            maxY = maxY
        )
        onSnapshot?.invoke(snapshot)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(2f, 2f, width - 2f, height - 2f, borderPaint)

        if (minX.isFinite() && maxX.isFinite() && minY.isFinite() && maxY.isFinite()) {
            canvas.drawRect(minX, minY, maxX, maxY, boundsPaint)
        } else {
            canvas.drawText("Stage 03 Native Input Pad (hover/draw here)", 16f, 40f, labelPaint)
        }

        if (lastX >= 0f && lastY >= 0f) {
            cursorPaint.color = if (isPressed) Color.parseColor("#4CAF50") else Color.parseColor("#FF9800")
            canvas.drawCircle(lastX, lastY, if (isPressed) 12f else 8f, cursorPaint)
        }
    }

    private fun toolTypeName(toolType: Int): String = when (toolType) {
        MotionEvent.TOOL_TYPE_STYLUS -> "STYLUS"
        MotionEvent.TOOL_TYPE_ERASER -> "ERASER"
        MotionEvent.TOOL_TYPE_MOUSE -> "MOUSE"
        MotionEvent.TOOL_TYPE_FINGER -> "FINGER"
        else -> "UNKNOWN($toolType)"
    }

    private fun sourceName(source: Int): String = buildList {
        if ((source and InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS) add("STYLUS")
        if ((source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE) add("MOUSE")
        if ((source and InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN) add("TOUCH")
    }.ifEmpty { listOf("0x%X".format(source)) }.joinToString("|")
}

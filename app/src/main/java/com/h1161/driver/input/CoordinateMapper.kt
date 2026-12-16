package com.h1161.driver.input

/**
 * Transforms raw H1161 coordinates and tilt into virtual HID coordinates according to
 * tablet rotation (0°/90°/180°/270°) and mapping mode (Absolute, Proportional, Relative).
 */
class CoordinateMapper(
    private val tabletMaxX: Int,
    private val tabletMaxY: Int,
    private val screenWidth: Int,
    private val screenHeight: Int
) {

    enum class Mode {
        ABSOLUTE,
        RELATIVE,
        PROPORTIONAL
    }

    data class ScreenPoint(val x: Float, val y: Float)
    data class TabletPoint(val x: Int, val y: Int)
    data class RotatedInput(val x: Int, val y: Int, val tiltX: Int, val tiltY: Int)

    private var lastRawX: Int? = null
    private var lastRawY: Int? = null
    private var relX: Float = tabletMaxX / 2f
    private var relY: Float = tabletMaxY / 2f

    fun mapAbsolute(rawX: Int, rawY: Int): ScreenPoint {
        val normX = (rawX.toFloat() / tabletMaxX.coerceAtLeast(1)).coerceIn(0f, 1f)
        val normY = (rawY.toFloat() / tabletMaxY.coerceAtLeast(1)).coerceIn(0f, 1f)
        return ScreenPoint(normX * screenWidth, normY * screenHeight)
    }

    fun resetRelativeAnchor() {
        lastRawX = null
        lastRawY = null
    }

    /**
     * Rotates raw tablet coordinates and tilt by 0°, 90° CW, 180° (left-handed), or 270° CW.
     */
    fun applyRotation(
        rawX: Int,
        rawY: Int,
        tiltX: Int,
        tiltY: Int,
        rotationDegrees: Int
    ): RotatedInput {
        val cx = rawX.coerceIn(0, tabletMaxX)
        val cy = rawY.coerceIn(0, tabletMaxY)
        val maxXf = tabletMaxX.coerceAtLeast(1).toFloat()
        val maxYf = tabletMaxY.coerceAtLeast(1).toFloat()

        return when (rotationDegrees) {
            180 -> RotatedInput(
                x = (tabletMaxX - cx).coerceIn(0, tabletMaxX),
                y = (tabletMaxY - cy).coerceIn(0, tabletMaxY),
                tiltX = -tiltX,
                tiltY = -tiltY
            )

            90 -> RotatedInput(
                x = ((1f - cy / maxYf) * maxXf).toInt().coerceIn(0, tabletMaxX),
                y = ((cx / maxXf) * maxYf).toInt().coerceIn(0, tabletMaxY),
                tiltX = -tiltY,
                tiltY = tiltX
            )

            270 -> RotatedInput(
                x = ((cy / maxYf) * maxXf).toInt().coerceIn(0, tabletMaxX),
                y = ((1f - cx / maxXf) * maxYf).toInt().coerceIn(0, tabletMaxY),
                tiltX = tiltY,
                tiltY = -tiltX
            )

            else -> RotatedInput(cx, cy, tiltX, tiltY)
        }
    }

    /**
     * Maps rotated tablet coordinates into [0..tabletMaxX, 0..tabletMaxY] for /dev/uhid output.
     */
    fun mapToVirtualTablet(
        rawX: Int,
        rawY: Int,
        inRange: Boolean,
        mode: Mode,
        sensitivity: Float,
        rotationDegrees: Int = 0
    ): TabletPoint {
        if (!inRange) {
            resetRelativeAnchor()
            return TabletPoint(
                x = rawX.coerceIn(0, tabletMaxX),
                y = rawY.coerceIn(0, tabletMaxY)
            )
        }

        return when (mode) {
            Mode.ABSOLUTE -> TabletPoint(
                x = rawX.coerceIn(0, tabletMaxX),
                y = rawY.coerceIn(0, tabletMaxY)
            )

            Mode.PROPORTIONAL -> {
                val swapped = rotationDegrees == 90 || rotationDegrees == 270
                val tabletAspect = if (swapped) {
                    tabletMaxY.toFloat() / tabletMaxX.coerceAtLeast(1).toFloat()
                } else {
                    tabletMaxX.toFloat() / tabletMaxY.coerceAtLeast(1).toFloat()
                }
                val screenAspect = screenWidth.toFloat() / screenHeight.coerceAtLeast(1).toFloat()
                val mappedX: Int
                val mappedY: Int
                if (tabletAspect > screenAspect) {
                    val scale = tabletAspect / screenAspect
                    mappedX = (rawX * scale).toInt().coerceIn(0, tabletMaxX)
                    mappedY = rawY.coerceIn(0, tabletMaxY)
                } else {
                    val scale = screenAspect / tabletAspect
                    mappedX = rawX.coerceIn(0, tabletMaxX)
                    mappedY = (rawY * scale).toInt().coerceIn(0, tabletMaxY)
                }
                TabletPoint(mappedX, mappedY)
            }

            Mode.RELATIVE -> {
                val prevX = lastRawX
                val prevY = lastRawY
                lastRawX = rawX
                lastRawY = rawY
                if (prevX != null && prevY != null) {
                    val sens = sensitivity.coerceIn(0.25f, 3.0f)
                    relX = (relX + (rawX - prevX) * sens).coerceIn(0f, tabletMaxX.toFloat())
                    relY = (relY + (rawY - prevY) * sens).coerceIn(0f, tabletMaxY.toFloat())
                }
                TabletPoint(relX.toInt(), relY.toInt())
            }
        }
    }
}

package com.h1161.driver.input

/**
 * Transforms raw H1161 coordinates into virtual HID coordinates according to
 * Absolute, Proportional (aspect-ratio preserving), or Relative (trackpad-like) mode.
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
     * Maps raw tablet coordinates into [0..tabletMaxX, 0..tabletMaxY] for /dev/uhid output.
     */
    fun mapToVirtualTablet(
        rawX: Int,
        rawY: Int,
        inRange: Boolean,
        mode: Mode,
        sensitivity: Float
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
                val tabletAspect = tabletMaxX.toFloat() / tabletMaxY.coerceAtLeast(1).toFloat()
                val screenAspect = screenWidth.toFloat() / screenHeight.coerceAtLeast(1).toFloat()
                val mappedX: Int
                val mappedY: Int
                if (tabletAspect > screenAspect) {
                    // Tablet is wider than screen: use active sub-width so circles stay round
                    val activeWidth = (tabletMaxY * screenAspect).coerceAtLeast(1f)
                    mappedX = ((rawX.toFloat() / activeWidth) * tabletMaxX).toInt().coerceIn(0, tabletMaxX)
                    mappedY = rawY.coerceIn(0, tabletMaxY)
                } else {
                    // Tablet is taller than screen: use active sub-height
                    val activeHeight = (tabletMaxX / screenAspect).coerceAtLeast(1f)
                    mappedX = rawX.coerceIn(0, tabletMaxX)
                    mappedY = ((rawY.toFloat() / activeHeight) * tabletMaxY).toInt().coerceIn(0, tabletMaxY)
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

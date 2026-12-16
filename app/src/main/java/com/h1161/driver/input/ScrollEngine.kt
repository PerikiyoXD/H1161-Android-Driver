package com.h1161.driver.input

/**
 * Converts H1161 touch strip deltas into scroll events.
 */
class ScrollEngine {
    private var lastPosition: Int? = null

    fun computeDelta(currentPosition: Int?): Int {
        if (currentPosition == null) {
            lastPosition = null
            return 0
        }
        val prev = lastPosition
        lastPosition = currentPosition
        return if (prev == null) 0 else currentPosition - prev
    }
}

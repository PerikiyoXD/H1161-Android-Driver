package com.h1161.driver.input

import org.junit.Assert.assertEquals
import org.junit.Test

class CoordinateMapperTest {

    private val mapper = CoordinateMapper(
        tabletMaxX = 55880,
        tabletMaxY = 34925,
        screenWidth = 1920,
        screenHeight = 1136
    )

    @Test
    fun applyRotation_180_invertsCoordinatesAndTiltForLeftHanded() {
        val r = mapper.applyRotation(1000, 2000, tiltX = 20, tiltY = -15, rotationDegrees = 180)
        assertEquals(54880, r.x)
        assertEquals(32925, r.y)
        assertEquals(-20, r.tiltX)
        assertEquals(15, r.tiltY)
    }

    @Test
    fun applyRotation_90_and_270_mapCornersAndRotateTilt() {
        // Top-left (0, 0) rotated 90° CW -> Top-right (maxX, 0)
        val r90 = mapper.applyRotation(0, 0, tiltX = 10, tiltY = 25, rotationDegrees = 90)
        assertEquals(55880, r90.x)
        assertEquals(0, r90.y)
        assertEquals(-25, r90.tiltX)
        assertEquals(10, r90.tiltY)

        // Top-left (0, 0) rotated 270° CW -> Bottom-left (0, maxY)
        val r270 = mapper.applyRotation(0, 0, tiltX = 10, tiltY = 25, rotationDegrees = 270)
        assertEquals(0, r270.x)
        assertEquals(34925, r270.y)
        assertEquals(25, r270.tiltX)
        assertEquals(-10, r270.tiltY)
    }
}

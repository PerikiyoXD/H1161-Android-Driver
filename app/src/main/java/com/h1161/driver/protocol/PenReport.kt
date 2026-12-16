package com.h1161.driver.protocol

/**
 * Normalized stylus report decoded from raw H1161 HID packets.
 */
data class PenReport(
    val x: Int,
    val y: Int,
    val pressure: Int,
    val tiltX: Int = 0,
    val tiltY: Int = 0,
    val tipDown: Boolean = false,
    val button1: Boolean = false,
    val button2: Boolean = false,
    val inRange: Boolean = false
)

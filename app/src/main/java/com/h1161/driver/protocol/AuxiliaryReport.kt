package com.h1161.driver.protocol

/**
 * Normalized hardware key (K1-K10) and touch strip report decoded from raw H1161 HID packets.
 */
data class AuxiliaryReport(
    val pressedKeyMask: Int = 0,
    val touchStripPosition: Int? = null
)

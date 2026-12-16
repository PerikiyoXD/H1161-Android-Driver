package com.h1161.driver.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HuionInitializerTest {

    @Test
    fun parseParametersDescriptorV2_decodes24BitAxesAndPressure() {
        // Synthetic H1161-like 0xC8 descriptor:
        // maxX = 55880 (0x00DA48), maxY = 34925 (0x00886D), maxPressure = 8191 (0x1FFF), LPI = 5080 (0x13D8)
        val raw = byteArrayOf(
            0x12, 0x03,
            0x48, 0xDA.toByte(), 0x00,
            0x6D, 0x88.toByte(), 0x00,
            0xFF.toByte(), 0x1F,
            0xD8.toByte(), 0x13,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00
        )

        val params = HuionInitializer.parseParametersDescriptorV2(raw)
        assertNotNull(params)
        assertEquals(55880, params!!.maxX)
        assertEquals(34925, params.maxY)
        assertEquals(8191, params.maxPressure)
        assertEquals(5080, params.resolutionLpi)
    }

    @Test
    fun parseParametersDescriptorV2_returnsNullWhenTooShort() {
        assertNull(HuionInitializer.parseParametersDescriptorV2(byteArrayOf(0x04, 0x03, 0x01, 0x02)))
    }
}

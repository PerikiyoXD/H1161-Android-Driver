package com.h1161.driver.protocol

import com.h1161.driver.usb.HuionInitializer
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureSessionLogTest {

    @Test
    fun toLogText_containsAllSectionsAndCapturedValues() {
        val log = CaptureSessionLog(
            timestampUtc = "2026-12-16T17:30:00Z",
            deviceModel = "SM-X200",
            androidVersion = "14 (API 34)",
            screenMetrics = "1920x1200 density=1.5",
            uinputStatus = "exists=true writable=false",
            usbDescriptorDump = "VID: 0x256C PID: 0x006D",
            initResult = HuionInitializer.InitResult(
                success = true,
                parameters = HuionInitializer.TabletParameters(55880, 34925, 8191, 5080, "HUION_T191"),
                message = "ok"
            ),
            penMinX = 12,
            penMaxX = 55870,
            penMinY = 5,
            penMaxY = 34920,
            penMaxPressure = 8191,
            totalPenPackets = 420,
            sampleHoverHex = "08 80 10 00 20 00 00 00 00 00 00 00",
            keyCaptures = mapOf(
                "K1" to CaptureSessionLog.KeyCapture("K1", "08 E0 01 01 01 00 00 00", "08 E0 01 01 00 00 00 00", "0x0001")
            ),
            touchStripPackets = listOf("08 F0 01 01 00 01 00 00", "08 F0 01 01 00 07 00 00"),
            touchStripMin = 1,
            touchStripMax = 7
        )

        val text = log.toLogText()
        assertTrue(text.contains("SM-X200"))
        assertTrue(text.contains("observed_x_range: [12 .. 55870]"))
        assertTrue(text.contains("K1: mask=0x0001"))
        assertTrue(text.contains("observed_strip_range: [1 .. 7]"))
        assertTrue(text.contains("HUION_T191"))
    }
}

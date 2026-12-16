package com.h1161.driver.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportDecoderTest {

    private val decoder = ReportDecoder()

    private fun hexToBytes(hex: String): ByteArray =
        hex.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun replay_h1161CapturedHoverTipAndBarrelButtons() {
        // Real captured packets from SM-X200 + H1161 log
        val hover = decoder.decode(hexToBytes("08 80 8A 27 AF 4B 00 00 00 00 00 18"))
        assertTrue(hover is ReportDecoder.DecodedReport.Pen)
        val h = (hover as ReportDecoder.DecodedReport.Pen).report
        assertTrue(h.inRange)
        assertFalse(h.tipDown)
        assertEquals(0x278A, h.x)
        assertEquals(0x4BAF, h.y)
        assertEquals(0, h.pressure)
        assertEquals(0, h.tiltX)
        assertEquals(24, h.tiltY)

        val tip = decoder.decode(hexToBytes("08 81 3B 5C C4 49 1F 01 00 00 10 0E"))
        val t = (tip as ReportDecoder.DecodedReport.Pen).report
        assertTrue(t.tipDown)
        assertEquals(0x011F, t.pressure)
        assertEquals(16, t.tiltX)
        assertEquals(14, t.tiltY)

        val btn1 = decoder.decode(hexToBytes("08 82 09 5E DA 49 00 00 00 00 3C 0D"))
        val b1 = (btn1 as ReportDecoder.DecodedReport.Pen).report
        assertTrue(b1.button1)
        assertFalse(b1.button2)

        val btn2 = decoder.decode(hexToBytes("08 84 69 5E C9 50 00 00 00 00 12 1A"))
        val b2 = (btn2 as ReportDecoder.DecodedReport.Pen).report
        assertFalse(b2.button1)
        assertTrue(b2.button2)
    }

    @Test
    fun replay_h1161OutOfRangePacketAndVendorBytesIgnored() {
        // Real out-of-range packet from log
        val oor = decoder.decode(hexToBytes("08 00 07 1A BD 56 00 00 00 00 16 10"))
        assertTrue(oor is ReportDecoder.DecodedReport.Pen)
        val p = (oor as ReportDecoder.DecodedReport.Pen).report
        assertFalse(p.inRange)
        assertFalse(p.tipDown)

        // Ensure byte[8]=0x4C / byte[9]=0xCB do not inflate 16-bit H1161 coordinates
        val spiked = decoder.decode(hexToBytes("08 80 59 5C 66 89 00 00 4C CB 00 00"))
        val sp = (spiked as ReportDecoder.DecodedReport.Pen).report
        assertEquals(0x5C59, sp.x)
        assertEquals(0x8966, sp.y)
    }

    @Test
    fun replay_h1161CapturedKeysK1ToK10AndTouchStrip() {
        val k1 = decoder.decode(hexToBytes("08 E0 01 01 01 00 00 00 00 00 19 F0"))
        assertEquals(0x0001, (k1 as ReportDecoder.DecodedReport.Auxiliary).report.pressedKeyMask)

        val k10 = decoder.decode(hexToBytes("08 E0 01 01 00 02 00 00 00 00 19 F0"))
        assertEquals(0x0200, (k10 as ReportDecoder.DecodedReport.Auxiliary).report.pressedKeyMask)

        val strip7 = decoder.decode(hexToBytes("08 F0 01 01 00 07 00 00 00 00 19 F0"))
        assertEquals(7, (strip7 as ReportDecoder.DecodedReport.Auxiliary).report.touchStripPosition)

        val stripLift = decoder.decode(hexToBytes("08 F0 01 01 00 00 00 00 00 00 19 F0"))
        assertNull((stripLift as ReportDecoder.DecodedReport.Auxiliary).report.touchStripPosition)
    }

    @Test
    fun decode_doesNotMisclassifyOtherHighBitStatusBytesAsPen() {
        val weirdPacket = hexToBytes("08 C0 10 20 30 40 50 60 4C CB 00 00")
        assertTrue(decoder.decode(weirdPacket) is ReportDecoder.DecodedReport.Unknown)
    }
}

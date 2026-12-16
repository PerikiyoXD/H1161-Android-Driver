package com.h1161.driver.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class UhidProtocolTest {

    @Test
    fun buildCreate2Event_hasExactKernelStructSizeAndHeaderFields() {
        val desc = UhidProtocol.buildHidReportDescriptor(55880, 34925, 8191)
        assertTrue(desc.size > 60)

        val ev = UhidProtocol.buildCreate2Event("Huion H1161", 0x256C, 0x0064, desc)
        assertEquals(UhidProtocol.UHID_EVENT_SIZE, ev.size)

        val bb = ByteBuffer.wrap(ev).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(UhidProtocol.UHID_CREATE2, bb.getInt(0))
        assertEquals(desc.size, bb.getShort(260).toInt() and 0xFFFF)
        assertEquals(UhidProtocol.BUS_USB, bb.getShort(262).toInt() and 0xFFFF)
        assertEquals(0x256C, bb.getInt(264))
        assertEquals(0x0064, bb.getInt(268))
    }

    @Test
    fun encodeStylusWheelAndKeyboardReports_haveExpectedLengthsAndValues() {
        val stylus = UhidProtocol.encodeStylusReport(
            x = 55880, y = 34925, pressure = 8191,
            tiltX = -30, tiltY = 45,
            inRange = true, tipDown = true, btn1 = false, btn2 = true
        )
        assertEquals(10, stylus.size)
        assertEquals(1, stylus[0].toInt())
        // flags: tip(1) | btn2(4) | inRange(8) = 0x0D
        assertEquals(0x0D, stylus[1].toInt() and 0xFF)
        assertEquals(-30, stylus[8].toInt())
        assertEquals(45, stylus[9].toInt())

        val wheel = UhidProtocol.encodeWheelReport(-3)
        assertEquals(5, wheel.size)
        assertEquals(2, wheel[0].toInt())
        assertEquals(-3, wheel[4].toInt())

        val key = UhidProtocol.encodeKeyboardReport(modifiers = 0x01, hidKeyCode = 0x1D) // Ctrl+Z
        assertEquals(9, key.size)
        assertEquals(3, key[0].toInt())
        assertEquals(0x01, key[1].toInt())
        assertEquals(0x1D, key[3].toInt())
    }
}

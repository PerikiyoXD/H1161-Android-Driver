package com.h1161.driver.backend

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin Linux /dev/uhid binary struct encoder + standard USB HID Report Descriptor
 * exposing a native Stylus (Report ID 1), Mouse Wheel (Report ID 2), and Keyboard (Report ID 3).
 *
 * No JNI/NDK required: /dev/uhid operates purely via write() of struct uhid_event (4376 bytes LE).
 */
object UhidProtocol {

    const val UHID_DESTROY = 1
    const val UHID_CREATE2 = 11
    const val UHID_INPUT2 = 12

    const val BUS_USB = 0x0003
    const val UHID_EVENT_SIZE = 4376

    const val REPORT_ID_STYLUS = 1
    const val REPORT_ID_MOUSE = 2
    const val REPORT_ID_KEYBOARD = 3

    /**
     * Builds a 3-collection USB HID Report Descriptor:
     * - ID 1: Digitizer Pen (Tip, B1, B2, InRange, X 16-bit, Y 16-bit, Pressure 16-bit, TiltX/Y 8-bit signed)
     * - ID 2: Mouse (Buttons 1..3, Rel X, Rel Y, Rel Wheel)
     * - ID 3: Keyboard (Modifiers, Reserved, 6-Key array)
     */
    fun buildHidReportDescriptor(maxX: Int, maxY: Int, maxPressure: Int): ByteArray {
        val out = ArrayList<Byte>(200)
        fun put(vararg bytes: Int) {
            for (b in bytes) out.add((b and 0xFF).toByte())
        }
        fun putInt32LE(v: Int) {
            put(v and 0xFF, (v ushr 8) and 0xFF, (v ushr 16) and 0xFF, (v ushr 24) and 0xFF)
        }

        // --- Collection 1: Digitizer Pen (Report ID 1, 10 bytes total) ---
        put(0x05, 0x0D)             // Usage Page (Digitizers)
        put(0x09, 0x02)             // Usage (Pen)
        put(0xA1, 0x01)             // Collection (Application)
        put(0x85, REPORT_ID_STYLUS) //   Report ID (1)
        put(0x09, 0x20)             //   Usage (Stylus)
        put(0xA1, 0x00)             //   Collection (Physical)
        put(0x09, 0x42)             //     Usage (Tip Switch)
        put(0x09, 0x44)             //     Usage (Barrel Switch)
        put(0x09, 0x5A)             //     Usage (Secondary Barrel Switch)
        put(0x09, 0x32)             //     Usage (In Range)
        put(0x15, 0x00)             //     Logical Minimum (0)
        put(0x25, 0x01)             //     Logical Maximum (1)
        put(0x75, 0x01)             //     Report Size (1)
        put(0x95, 0x04)             //     Report Count (4)
        put(0x81, 0x02)             //     Input (Data, Var, Abs)
        put(0x75, 0x01)             //     Report Size (1)
        put(0x95, 0x04)             //     Report Count (4) — padding
        put(0x81, 0x03)             //     Input (Const, Var, Abs)

        // X Axis (16-bit unsigned via 32-bit positive Logical Maximum)
        put(0x05, 0x01)             //     Usage Page (Generic Desktop)
        put(0x09, 0x30)             //     Usage (X)
        put(0x15, 0x00)             //     Logical Minimum (0)
        put(0x27); putInt32LE(maxX) //     Logical Maximum (maxX)
        put(0x75, 0x10)             //     Report Size (16)
        put(0x95, 0x01)             //     Report Count (1)
        put(0x81, 0x02)             //     Input (Data, Var, Abs)

        // Y Axis (16-bit unsigned via 32-bit positive Logical Maximum)
        put(0x09, 0x31)             //     Usage (Y)
        put(0x15, 0x00)             //     Logical Minimum (0)
        put(0x27); putInt32LE(maxY) //     Logical Maximum (maxY)
        put(0x75, 0x10)             //     Report Size (16)
        put(0x95, 0x01)             //     Report Count (1)
        put(0x81, 0x02)             //     Input (Data, Var, Abs)

        // Tip Pressure (16-bit unsigned)
        put(0x05, 0x0D)             //     Usage Page (Digitizers)
        put(0x09, 0x30)             //     Usage (Tip Pressure)
        put(0x15, 0x00)             //     Logical Minimum (0)
        put(0x27); putInt32LE(maxPressure) // Logical Maximum (maxPressure)
        put(0x75, 0x10)             //     Report Size (16)
        put(0x95, 0x01)             //     Report Count (1)
        put(0x81, 0x02)             //     Input (Data, Var, Abs)

        // Tilt X & Tilt Y (8-bit signed, -60..+60 degrees)
        put(0x09, 0x3D)             //     Usage (X Tilt)
        put(0x09, 0x3E)             //     Usage (Y Tilt)
        put(0x15, 0xC4)             //     Logical Minimum (-60)
        put(0x25, 0x3C)             //     Logical Maximum (+60)
        put(0x75, 0x08)             //     Report Size (8)
        put(0x95, 0x02)             //     Report Count (2)
        put(0x81, 0x02)             //     Input (Data, Var, Abs)
        put(0xC0)                   //   End Collection (Physical)
        put(0xC0)                   // End Collection (Application)

        // --- Collection 2: Mouse / Scroll Wheel (Report ID 2, 5 bytes total) ---
        put(0x05, 0x01)             // Usage Page (Generic Desktop)
        put(0x09, 0x02)             // Usage (Mouse)
        put(0xA1, 0x01)             // Collection (Application)
        put(0x85, REPORT_ID_MOUSE)  //   Report ID (2)
        put(0x09, 0x01)             //   Usage (Pointer)
        put(0xA1, 0x00)             //   Collection (Physical)
        put(0x05, 0x09)             //     Usage Page (Button)
        put(0x19, 0x01)             //     Usage Minimum (1)
        put(0x29, 0x03)             //     Usage Maximum (3)
        put(0x15, 0x00)             //     Logical Minimum (0)
        put(0x25, 0x01)             //     Logical Maximum (1)
        put(0x75, 0x01)             //     Report Size (1)
        put(0x95, 0x03)             //     Report Count (3)
        put(0x81, 0x02)             //     Input (Data, Var, Abs)
        put(0x75, 0x05)             //     Report Size (5) — padding
        put(0x95, 0x01)             //     Report Count (1)
        put(0x81, 0x03)             //     Input (Const, Var, Abs)
        put(0x05, 0x01)             //     Usage Page (Generic Desktop)
        put(0x09, 0x30)             //     Usage (X)
        put(0x09, 0x31)             //     Usage (Y)
        put(0x09, 0x38)             //     Usage (Wheel)
        put(0x15, 0x81)             //     Logical Minimum (-127)
        put(0x25, 0x7F)             //     Logical Maximum (+127)
        put(0x75, 0x08)             //     Report Size (8)
        put(0x95, 0x03)             //     Report Count (3)
        put(0x81, 0x06)             //     Input (Data, Var, Rel)
        put(0xC0)                   //   End Collection (Physical)
        put(0xC0)                   // End Collection (Application)

        // --- Collection 3: Keyboard for K1-K10 Shortcuts (Report ID 3, 9 bytes total) ---
        put(0x05, 0x01)             // Usage Page (Generic Desktop)
        put(0x09, 0x06)             // Usage (Keyboard)
        put(0xA1, 0x01)             // Collection (Application)
        put(0x85, REPORT_ID_KEYBOARD) // Report ID (3)
        put(0x05, 0x07)             //   Usage Page (Keyboard/Keypad)
        put(0x19, 0xE0)             //   Usage Minimum (Left Control)
        put(0x29, 0xE7)             //   Usage Maximum (Right GUI)
        put(0x15, 0x00)             //   Logical Minimum (0)
        put(0x25, 0x01)             //   Logical Maximum (1)
        put(0x75, 0x01)             //   Report Size (1)
        put(0x95, 0x08)             //   Report Count (8)
        put(0x81, 0x02)             //   Input (Data, Var, Abs) — modifiers
        put(0x75, 0x08)             //   Report Size (8)
        put(0x95, 0x01)             //   Report Count (1)
        put(0x81, 0x01)             //   Input (Const) — reserved
        put(0x15, 0x00)             //   Logical Minimum (0)
        put(0x26, 0xFF, 0x00)       //   Logical Maximum (255)
        put(0x19, 0x00)             //   Usage Minimum (0)
        put(0x29, 0xFF)             //   Usage Maximum (255)
        put(0x75, 0x08)             //   Report Size (8)
        put(0x95, 0x06)             //   Report Count (6)
        put(0x81, 0x00)             //   Input (Data, Array) — 6-key rollover
        put(0xC0)                   // End Collection (Application)

        return out.toByteArray()
    }

    fun buildCreate2Event(
        name: String,
        vendorId: Int = 0x256C,
        productId: Int = 0x0064,
        reportDescriptor: ByteArray
    ): ByteArray {
        val buf = ByteBuffer.allocate(UHID_EVENT_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0, UHID_CREATE2)

        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        val nameLen = minOf(nameBytes.size, 127)
        for (i in 0 until nameLen) buf.put(4 + i, nameBytes[i])

        // struct uhid_create2_req starts at offset 4:
        // rd_size @ 4 + 256 = 260
        // bus     @ 4 + 258 = 262
        // vendor  @ 4 + 260 = 264
        // product @ 4 + 264 = 268
        // version @ 4 + 268 = 272
        // country @ 4 + 272 = 276
        // rd_data @ 4 + 276 = 280
        buf.putShort(260, reportDescriptor.size.toShort())
        buf.putShort(262, BUS_USB.toShort())
        buf.putInt(264, vendorId)
        buf.putInt(268, productId)
        buf.putInt(272, 0x0100)
        buf.putInt(276, 0)

        for (i in reportDescriptor.indices) {
            buf.put(280 + i, reportDescriptor[i])
        }
        return buf.array()
    }

    fun buildInput2Event(report: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(UHID_EVENT_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0, UHID_INPUT2)
        buf.putShort(4, report.size.toShort())
        for (i in report.indices) {
            buf.put(6 + i, report[i])
        }
        return buf.array()
    }

    fun buildDestroyEvent(): ByteArray {
        val buf = ByteBuffer.allocate(UHID_EVENT_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0, UHID_DESTROY)
        return buf.array()
    }

    fun encodeStylusReport(
        x: Int,
        y: Int,
        pressure: Int,
        tiltX: Int,
        tiltY: Int,
        inRange: Boolean,
        tipDown: Boolean,
        btn1: Boolean,
        btn2: Boolean
    ): ByteArray {
        var flags = 0
        if (tipDown && inRange) flags = flags or 0x01
        if (btn1 && inRange) flags = flags or 0x02
        if (btn2 && inRange) flags = flags or 0x04
        if (inRange) flags = flags or 0x08

        val clampedX = x.coerceIn(0, 65535)
        val clampedY = y.coerceIn(0, 65535)
        val clampedP = if (inRange) pressure.coerceIn(0, 65535) else 0
        val clampedTx = tiltX.coerceIn(-60, 60)
        val clampedTy = tiltY.coerceIn(-60, 60)

        return byteArrayOf(
            REPORT_ID_STYLUS.toByte(),
            flags.toByte(),
            (clampedX and 0xFF).toByte(),
            ((clampedX ushr 8) and 0xFF).toByte(),
            (clampedY and 0xFF).toByte(),
            ((clampedY ushr 8) and 0xFF).toByte(),
            (clampedP and 0xFF).toByte(),
            ((clampedP ushr 8) and 0xFF).toByte(),
            clampedTx.toByte(),
            clampedTy.toByte()
        )
    }

    fun encodeWheelReport(wheelDelta: Int): ByteArray {
        val clamped = wheelDelta.coerceIn(-127, 127)
        return byteArrayOf(
            REPORT_ID_MOUSE.toByte(),
            0x00, // buttons
            0x00, // dx
            0x00, // dy
            clamped.toByte()
        )
    }

    fun encodeKeyboardReport(modifiers: Int, hidKeyCode: Int): ByteArray {
        return byteArrayOf(
            REPORT_ID_KEYBOARD.toByte(),
            (modifiers and 0xFF).toByte(),
            0x00, // reserved
            (hidKeyCode and 0xFF).toByte(),
            0x00, 0x00, 0x00, 0x00, 0x00
        )
    }
}

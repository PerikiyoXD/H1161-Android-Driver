package com.h1161.driver.protocol

/**
 * Stage 05 (Hardware-Verified for H1161 / HUION_T191_211207):
 * Decodes 12-byte Report ID 0x08 HID packets from EP 0x81 into normalized
 * PenReport and AuxiliaryReport events.
 *
 * Verified H1161 limits from 0xC8 descriptor: maxX=55880, maxY=34925 (strictly 16-bit LE).
 * Bytes 8..9 are intentionally NOT OR'd as 24-bit high bytes because H1161 occasionally
 * places vendor bytes (e.g. 0x4C / 0xCB) there.
 */
class ReportDecoder(
    private val useExtended24BitCoords: Boolean = false
) {

    sealed interface DecodedReport {
        data class Pen(val report: PenReport, val rawHex: String) : DecodedReport
        data class Auxiliary(val report: AuxiliaryReport, val rawHex: String) : DecodedReport
        data class Unknown(val rawHex: String) : DecodedReport
    }

    fun decode(raw: ByteArray, length: Int = raw.size): DecodedReport {
        val len = length.coerceAtMost(raw.size)
        if (len <= 0) return DecodedReport.Unknown("")
        val hex = (0 until len).joinToString(" ") { "%02X".format(raw[it]) }

        val reportId = raw[0].toInt() and 0xFF
        if (len >= 8 && (reportId == REPORT_ID_HUION_V2 || reportId == REPORT_ID_HUION_V3)) {
            val status = raw[1].toInt() and 0xFF
            return when {
                // Physical keys (0xE0) and soft keys (0xE1)
                (status and 0xF0) == STATUS_PAD_KEYS_PREFIX -> decodePadKeys(raw, len, hex)
                // Touch strip (0xF0) and dial/wheel (0xF1)
                (status and 0xF0) == STATUS_TOUCH_STRIP_PREFIX -> decodeTouchStrip(raw, len, hex)
                // Pen out-of-range (0x00)
                status == STATUS_OUT_OF_RANGE -> decodePen(raw, len, status, inRange = false, hex = hex)
                // Pen in-range status bytes: 0x80..0x87 (bits 0..2 = tip/B1/B2)
                (status and 0xF8) == STATUS_IN_RANGE_MASK -> decodePen(raw, len, status, inRange = true, hex = hex)
                else -> DecodedReport.Unknown(hex)
            }
        }

        return DecodedReport.Unknown(hex)
    }

    private fun decodePen(
        raw: ByteArray,
        len: Int,
        status: Int,
        inRange: Boolean,
        hex: String
    ): DecodedReport.Pen {
        var x = readUInt16LE(raw, 2)
        var y = readUInt16LE(raw, 4)
        val pressure = readUInt16LE(raw, 6)

        if (useExtended24BitCoords && len >= 10) {
            x = x or ((raw[8].toInt() and 0xFF) shl 16)
            y = y or ((raw[9].toInt() and 0xFF) shl 16)
        }
        val tiltX = if (len >= 11) raw[10].toInt() else 0
        val tiltY = if (len >= 12) raw[11].toInt() else 0

        val report = PenReport(
            x = x,
            y = y,
            pressure = if (inRange) pressure else 0,
            tiltX = tiltX,
            tiltY = tiltY,
            inRange = inRange,
            tipDown = inRange && (status and STATUS_TIP_MASK) != 0,
            button1 = inRange && (status and STATUS_BTN1_MASK) != 0,
            button2 = inRange && (status and STATUS_BTN2_MASK) != 0
        )
        return DecodedReport.Pen(report, hex)
    }

    private fun decodePadKeys(raw: ByteArray, len: Int, hex: String): DecodedReport.Auxiliary {
        val mask = if (len >= 6) readUInt16LE(raw, 4) else 0
        return DecodedReport.Auxiliary(
            AuxiliaryReport(pressedKeyMask = mask, touchStripPosition = null),
            hex
        )
    }

    private fun decodeTouchStrip(raw: ByteArray, len: Int, hex: String): DecodedReport.Auxiliary {
        val stripPos = if (len >= 6) (raw[5].toInt() and 0xFF).takeIf { it > 0 } else null
        return DecodedReport.Auxiliary(
            AuxiliaryReport(pressedKeyMask = 0, touchStripPosition = stripPos),
            hex
        )
    }

    private fun readUInt16LE(buf: ByteArray, offset: Int): Int {
        return (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8)
    }

    companion object {
        const val REPORT_ID_HUION_V2 = 0x08
        const val REPORT_ID_HUION_V3 = 0x0A

        const val STATUS_OUT_OF_RANGE = 0x00
        const val STATUS_TIP_MASK = 0x01
        const val STATUS_BTN1_MASK = 0x02
        const val STATUS_BTN2_MASK = 0x04
        const val STATUS_IN_RANGE_MASK = 0x80
        const val STATUS_PAD_KEYS_PREFIX = 0xE0
        const val STATUS_TOUCH_STRIP_PREFIX = 0xF0
    }
}

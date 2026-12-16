package com.h1161.driver.protocol

import com.h1161.driver.usb.HuionInitializer

/**
 * Structured hardware capture log produced by the Guided Capture Wizard
 * and exported as a human- & machine-readable .log file for offline analysis.
 */
data class CaptureSessionLog(
    val timestampUtc: String = "",
    val deviceModel: String = "",
    val androidVersion: String = "",
    val screenMetrics: String = "",
    val uinputStatus: String = "",
    val stage03GateResult: String = "CONFIRMED_NEGATIVE_ON_SM_X200_ANDROID_14",
    val usbDescriptorDump: String = "",
    val initResult: HuionInitializer.InitResult? = null,
    val penMinX: Int = 0,
    val penMaxX: Int = 0,
    val penMinY: Int = 0,
    val penMaxY: Int = 0,
    val penMaxPressure: Int = 0,
    val penMinTiltX: Int = 0,
    val penMaxTiltX: Int = 0,
    val penMinTiltY: Int = 0,
    val penMaxTiltY: Int = 0,
    val totalPenPackets: Long = 0,
    val sampleHoverHex: String = "",
    val sampleTipDownHex: String = "",
    val samplePenBtn1Hex: String = "",
    val samplePenBtn2Hex: String = "",
    val penStageSamples: List<String> = emptyList(),
    val keyCaptures: Map<String, KeyCapture> = emptyMap(),
    val touchStripPackets: List<String> = emptyList(),
    val touchStripMin: Int? = null,
    val touchStripMax: Int? = null,
    val unknownPacketSamples: List<String> = emptyList()
) {
    data class KeyCapture(
        val label: String,
        val pressHex: String = "",
        val releaseHex: String = "",
        val decodedMaskHex: String = "",
        val skipped: Boolean = false
    )

    fun toLogText(): String = buildString {
        appendLine("============================================================")
        appendLine("H1161 ANDROID DRIVER - GUIDED CAPTURE WIZARD LOG")
        appendLine("============================================================")
        appendLine("timestamp_utc: $timestampUtc")
        appendLine("device_model: $deviceModel")
        appendLine("android_version: $androidVersion")
        appendLine("screen_metrics: $screenMetrics")
        appendLine("uinput_status: $uinputStatus")
        appendLine("stage03_native_gate: $stage03GateResult")
        appendLine()

        appendLine("------------------------------------------------------------")
        appendLine("[1] USB & HID DESCRIPTORS")
        appendLine("------------------------------------------------------------")
        appendLine(usbDescriptorDump.ifBlank { "(not captured)" })
        appendLine()

        appendLine("------------------------------------------------------------")
        appendLine("[2] STAGE 02 RAW-MODE INITIALIZATION")
        appendLine("------------------------------------------------------------")
        appendLine(initResult?.formatReport() ?: "(not run)")
        appendLine()

        appendLine("------------------------------------------------------------")
        appendLine("[3] PEN SURFACE, PRESSURE, TILT & BARREL BUTTONS")
        appendLine("------------------------------------------------------------")
        appendLine("total_pen_packets: $totalPenPackets")
        appendLine("observed_x_range: [$penMinX .. $penMaxX]")
        appendLine("observed_y_range: [$penMinY .. $penMaxY]")
        appendLine("observed_max_pressure: $penMaxPressure")
        appendLine("observed_tilt_x_range: [$penMinTiltX .. $penMaxTiltX]")
        appendLine("observed_tilt_y_range: [$penMinTiltY .. $penMaxTiltY]")
        appendLine("sample_hover_hex: ${sampleHoverHex.ifBlank { "(none)" }}")
        appendLine("sample_tip_down_hex: ${sampleTipDownHex.ifBlank { "(none)" }}")
        appendLine("sample_pen_btn1_hex: ${samplePenBtn1Hex.ifBlank { "(none)" }}")
        appendLine("sample_pen_btn2_hex: ${samplePenBtn2Hex.ifBlank { "(none)" }}")
        appendLine("pen_stage_samples (${penStageSamples.size}):")
        penStageSamples.forEachIndexed { idx, hex ->
            appendLine("  [%02d] %s".format(idx + 1, hex))
        }
        appendLine()

        appendLine("------------------------------------------------------------")
        appendLine("[4] HARDWARE KEYS (K1 - K10)")
        appendLine("------------------------------------------------------------")
        if (keyCaptures.isEmpty()) {
            appendLine("(none captured)")
        } else {
            for ((key, cap) in keyCaptures) {
                if (cap.skipped) {
                    appendLine("$key: SKIPPED")
                } else {
                    appendLine(
                        "$key: mask=${cap.decodedMaskHex.ifBlank { "n/a" }} | " +
                            "press=[${cap.pressHex.ifBlank { "none" }}] | " +
                            "release=[${cap.releaseHex.ifBlank { "none" }}]"
                    )
                }
            }
        }
        appendLine()

        appendLine("------------------------------------------------------------")
        appendLine("[5] TOUCH STRIP SWEEP")
        appendLine("------------------------------------------------------------")
        appendLine("observed_strip_range: [${touchStripMin ?: "n/a"} .. ${touchStripMax ?: "n/a"}]")
        appendLine("captured_packets (${touchStripPackets.size}):")
        if (touchStripPackets.isEmpty()) {
            appendLine("  (none)")
        } else {
            touchStripPackets.forEachIndexed { idx, hex ->
                appendLine("  [%02d] %s".format(idx + 1, hex))
            }
        }
        appendLine()

        appendLine("------------------------------------------------------------")
        appendLine("[6] UNKNOWN / UNCLASSIFIED PACKET SAMPLES")
        appendLine("------------------------------------------------------------")
        if (unknownPacketSamples.isEmpty()) {
            appendLine("(none)")
        } else {
            unknownPacketSamples.forEachIndexed { idx, hex ->
                appendLine("  [%02d] %s".format(idx + 1, hex))
            }
        }
        appendLine("============================================================")
    }
}

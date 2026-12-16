package com.h1161.driver.input

import com.h1161.driver.config.DeviceProfile
import com.h1161.driver.protocol.AuxiliaryReport

/**
 * Translates H1161 K1-K10 hardware buttons into key identifiers and configured HID shortcuts.
 */
class KeyMapper {

    fun resolvePressedKeys(report: AuxiliaryReport): List<Int> {
        val keys = mutableListOf<Int>()
        for (bit in 0 until MAX_BITS) {
            if ((report.pressedKeyMask and (1 shl bit)) != 0) {
                keys.add(bit + 1)
            }
        }
        return keys
    }

    fun resolvePreset(report: AuxiliaryReport, profile: DeviceProfile): DeviceProfile.ActionPreset? {
        val firstKey = resolvePressedKeys(report).firstOrNull() ?: return null
        val mappedKey = if (profile.invertKeyOrder && firstKey in 1..10) {
            11 - firstKey
        } else {
            firstKey
        }
        val actionId = profile.keyBindings["K$mappedKey"] ?: return null
        val preset = DeviceProfile.ActionPreset.fromId(actionId)
        return preset.takeIf { it.type == DeviceProfile.ActionType.KEYBOARD }
    }

    fun formatActiveKeys(report: AuxiliaryReport): String {
        val keys = resolvePressedKeys(report)
        return if (keys.isEmpty()) {
            "none (mask=0x%04X)".format(report.pressedKeyMask)
        } else {
            val labels = keys.joinToString("+") { "K$it" }
            "$labels (mask=0x%04X)".format(report.pressedKeyMask)
        }
    }

    companion object {
        private const val MAX_BITS = 16
    }
}

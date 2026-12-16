package com.h1161.driver.config

import com.h1161.driver.input.CoordinateMapper
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceProfileTest {

    @Test
    fun toJsonAndFromJson_roundTripsAllFields() {
        val original = DeviceProfile(
            name = "Clip Studio Profile",
            pointerMode = CoordinateMapper.Mode.PROPORTIONAL,
            pointerSensitivity = 1.45f,
            rotationDegrees = 180,
            invertKeyOrder = true,
            autoStartOnUsbAttach = true,
            touchStripMode = DeviceProfile.TouchStripMode.BRUSH_SIZE,
            penB1Action = DeviceProfile.ActionPreset.UNDO.id,
            penB2Action = DeviceProfile.ActionPreset.NATIVE_B2.id,
            keyBindings = DeviceProfile.defaultKeyBindings().toMutableMap().apply {
                put("K1", DeviceProfile.ActionPreset.SAVE.id)
                put("K10", DeviceProfile.ActionPreset.TAB.id)
            }
        )

        val json = original.toJson()
        val parsed = DeviceProfile.fromJson(json)

        assertEquals(original.name, parsed.name)
        assertEquals(original.pointerMode, parsed.pointerMode)
        assertEquals(original.pointerSensitivity, parsed.pointerSensitivity, 0.001f)
        assertEquals(180, parsed.rotationDegrees)
        assertEquals(true, parsed.invertKeyOrder)
        assertEquals(true, parsed.autoStartOnUsbAttach)
        assertEquals(original.touchStripMode, parsed.touchStripMode)
        assertEquals(original.penB1Action, parsed.penB1Action)
        assertEquals(original.penB2Action, parsed.penB2Action)
        assertEquals(DeviceProfile.ActionPreset.SAVE.id, parsed.keyBindings["K1"])
        assertEquals(DeviceProfile.ActionPreset.TAB.id, parsed.keyBindings["K10"])
    }
}

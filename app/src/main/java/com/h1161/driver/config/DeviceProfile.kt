package com.h1161.driver.config

import com.h1161.driver.input.CoordinateMapper

/**
 * Stage 08-09: Serializable profile for H1161 pointer mapping, sensitivity,
 * K1-K10 bindings, pen B1/B2 bindings, and touch strip mode.
 */
data class DeviceProfile(
    val name: String = "Default H1161",
    val pointerMode: CoordinateMapper.Mode = CoordinateMapper.Mode.ABSOLUTE,
    val pointerSensitivity: Float = 1.0f,
    val rotationDegrees: Int = 0,
    val invertKeyOrder: Boolean = false,
    val autoStartOnUsbAttach: Boolean = false,
    val touchStripMode: TouchStripMode = TouchStripMode.VERTICAL_SCROLL,
    val penB1Action: String = ActionPreset.EYEDROPPER.id,
    val penB2Action: String = ActionPreset.PAN.id,
    val keyBindings: Map<String, String> = defaultKeyBindings()
) {

    enum class TouchStripMode(val id: String, val label: String) {
        VERTICAL_SCROLL("vertical_scroll", "Vertical Scroll"),
        VERTICAL_SCROLL_INVERTED("vertical_scroll_inverted", "Vertical Scroll (Inverted)"),
        BRUSH_SIZE("brush_size", "Brush Size ([ / ])"),
        ZOOM_KEYS("zoom_keys", "Zoom (Ctrl+= / Ctrl+-)"),
        DISABLED("disabled", "Disabled");

        companion object {
            fun fromId(id: String?): TouchStripMode =
                entries.firstOrNull { it.id == id } ?: VERTICAL_SCROLL
        }
    }

    enum class ActionType {
        NONE,
        KEYBOARD,
        NATIVE_STYLUS_B1,
        NATIVE_STYLUS_B2
    }

    enum class ActionPreset(
        val id: String,
        val label: String,
        val type: ActionType,
        val modifiers: Int = 0,
        val hidKeyCode: Int = 0
    ) {
        NONE("none", "Disabled", ActionType.NONE),
        NATIVE_B1("native_b1", "Native Stylus B1", ActionType.NATIVE_STYLUS_B1),
        NATIVE_B2("native_b2", "Native Stylus B2", ActionType.NATIVE_STYLUS_B2),
        UNDO("undo", "Undo (Ctrl+Z)", ActionType.KEYBOARD, MOD_LCTRL, 0x1D),
        REDO("redo", "Redo (Ctrl+Shift+Z)", ActionType.KEYBOARD, MOD_LCTRL or MOD_LSHIFT, 0x1D),
        BRUSH("brush", "Brush (B)", ActionType.KEYBOARD, 0, 0x05),
        ERASER("eraser", "Eraser (E)", ActionType.KEYBOARD, 0, 0x08),
        SIZE_DOWN("size_down", "Brush Size - ([)", ActionType.KEYBOARD, 0, 0x2F),
        SIZE_UP("size_up", "Brush Size + (])", ActionType.KEYBOARD, 0, 0x30),
        PAN("pan", "Pan (Space)", ActionType.KEYBOARD, 0, 0x2C),
        ZOOM_IN("zoom_in", "Zoom + (Ctrl+=)", ActionType.KEYBOARD, MOD_LCTRL, 0x2E),
        ZOOM_OUT("zoom_out", "Zoom - (Ctrl+-)", ActionType.KEYBOARD, MOD_LCTRL, 0x2D),
        EYEDROPPER("eyedropper", "Eyedropper (Alt)", ActionType.KEYBOARD, MOD_LALT, 0x00),
        ROTATE("rotate", "Rotate Canvas (R)", ActionType.KEYBOARD, 0, 0x15),
        SAVE("save", "Save (Ctrl+S)", ActionType.KEYBOARD, MOD_LCTRL, 0x16),
        DESELECT("deselect", "Deselect (Ctrl+D)", ActionType.KEYBOARD, MOD_LCTRL, 0x07),
        COPY("copy", "Copy (Ctrl+C)", ActionType.KEYBOARD, MOD_LCTRL, 0x06),
        PASTE("paste", "Paste (Ctrl+V)", ActionType.KEYBOARD, MOD_LCTRL, 0x19),
        SHIFT("shift", "Shift (Straight Line)", ActionType.KEYBOARD, MOD_LSHIFT, 0x00),
        CTRL("ctrl", "Ctrl", ActionType.KEYBOARD, MOD_LCTRL, 0x00),
        TAB("tab", "Toggle UI (Tab)", ActionType.KEYBOARD, 0, 0x2B),
        DELETE("delete", "Clear (Delete)", ActionType.KEYBOARD, 0, 0x4C),
        ESC("esc", "Escape", ActionType.KEYBOARD, 0, 0x29);

        companion object {
            fun fromId(id: String?): ActionPreset =
                entries.firstOrNull { it.id == id } ?: NONE
        }
    }

    fun toJson(): String = buildString {
        appendLine("{")
        appendLine("  \"name\": \"${escapeJson(name)}\",")
        appendLine("  \"pointerMode\": \"${pointerMode.name}\",")
        appendLine("  \"pointerSensitivity\": $pointerSensitivity,")
        appendLine("  \"rotationDegrees\": $rotationDegrees,")
        appendLine("  \"invertKeyOrder\": $invertKeyOrder,")
        appendLine("  \"autoStartOnUsbAttach\": $autoStartOnUsbAttach,")
        appendLine("  \"touchStripMode\": \"${touchStripMode.id}\",")
        appendLine("  \"penB1Action\": \"${escapeJson(penB1Action)}\",")
        appendLine("  \"penB2Action\": \"${escapeJson(penB2Action)}\",")
        appendLine("  \"keyBindings\": {")
        val orderedKeys = (1..10).map { "K$it" }
        orderedKeys.forEachIndexed { idx, key ->
            val value = escapeJson(keyBindings[key] ?: ActionPreset.NONE.id)
            val comma = if (idx < orderedKeys.lastIndex) "," else ""
            appendLine("    \"$key\": \"$value\"$comma")
        }
        appendLine("  }")
        append("}")
    }

    companion object {
        const val MOD_LCTRL = 0x01
        const val MOD_LSHIFT = 0x02
        const val MOD_LALT = 0x04

        fun defaultKeyBindings(): Map<String, String> = linkedMapOf(
            "K1" to ActionPreset.UNDO.id,
            "K2" to ActionPreset.REDO.id,
            "K3" to ActionPreset.BRUSH.id,
            "K4" to ActionPreset.ERASER.id,
            "K5" to ActionPreset.SIZE_DOWN.id,
            "K6" to ActionPreset.SIZE_UP.id,
            "K7" to ActionPreset.PAN.id,
            "K8" to ActionPreset.ZOOM_IN.id,
            "K9" to ActionPreset.ZOOM_OUT.id,
            "K10" to ActionPreset.EYEDROPPER.id
        )

        fun fromJson(json: String): DeviceProfile {
            fun extractString(key: String, default: String): String {
                val regex = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"")
                return regex.find(json)?.groupValues?.get(1) ?: default
            }

            fun extractFloat(key: String, default: Float): Float {
                val regex = Regex("\"$key\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)")
                return regex.find(json)?.groupValues?.get(1)?.toFloatOrNull() ?: default
            }

            fun extractInt(key: String, default: Int): Int {
                val regex = Regex("\"$key\"\\s*:\\s*(-?[0-9]+)")
                return regex.find(json)?.groupValues?.get(1)?.toIntOrNull() ?: default
            }

            fun extractBoolean(key: String, default: Boolean): Boolean {
                val regex = Regex("\"$key\"\\s*:\\s*(true|false)")
                return regex.find(json)?.groupValues?.get(1)?.toBooleanStrictOrNull() ?: default
            }

            val name = extractString("name", "Default H1161")
            val modeName = extractString("pointerMode", CoordinateMapper.Mode.ABSOLUTE.name)
            val mode = runCatching { CoordinateMapper.Mode.valueOf(modeName) }
                .getOrDefault(CoordinateMapper.Mode.ABSOLUTE)
            val sensitivity = extractFloat("pointerSensitivity", 1.0f).coerceIn(0.25f, 3.0f)
            val rawRot = extractInt("rotationDegrees", 0)
            val rotation = if (rawRot in setOf(0, 90, 180, 270)) rawRot else 0
            val invertKeys = extractBoolean("invertKeyOrder", false)
            val autoStart = extractBoolean("autoStartOnUsbAttach", false)
            val stripMode = TouchStripMode.fromId(extractString("touchStripMode", TouchStripMode.VERTICAL_SCROLL.id))
            val penB1 = extractString("penB1Action", ActionPreset.EYEDROPPER.id)
            val penB2 = extractString("penB2Action", ActionPreset.PAN.id)

            val defaults = defaultKeyBindings()
            val keys = LinkedHashMap<String, String>()
            for (i in 1..10) {
                val k = "K$i"
                keys[k] = extractString(k, defaults[k] ?: ActionPreset.NONE.id)
            }

            return DeviceProfile(
                name = name,
                pointerMode = mode,
                pointerSensitivity = sensitivity,
                rotationDegrees = rotation,
                invertKeyOrder = invertKeys,
                autoStartOnUsbAttach = autoStart,
                touchStripMode = stripMode,
                penB1Action = penB1,
                penB2Action = penB2,
                keyBindings = keys
            )
        }

        private fun escapeJson(value: String): String =
            value.replace("\\", "\\\\").replace("\"", "\\\"")
    }
}

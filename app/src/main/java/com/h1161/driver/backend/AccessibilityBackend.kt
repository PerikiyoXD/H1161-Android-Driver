package com.h1161.driver.backend

/**
 * Rootless input backend using Android AccessibilityService gesture dispatch (API 24+).
 */
class AccessibilityBackend : InputBackend {
    override val name: String = "Accessibility"
    override val isAvailable: Boolean = false

    override fun movePointer(x: Float, y: Float) = Unit
    override fun click(x: Float, y: Float, pressed: Boolean) = Unit
    override fun scroll(deltaY: Float) = Unit
    override fun sendKey(keyCode: Int, pressed: Boolean) = Unit
}

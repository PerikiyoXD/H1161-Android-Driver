package com.h1161.driver.backend

/**
 * Privileged/root input backend targeting Linux /dev/uinput via JNI/C.
 */
class UInputBackend : InputBackend {
    override val name: String = "Linux uinput"
    override val isAvailable: Boolean = false

    override fun movePointer(x: Float, y: Float) = Unit
    override fun click(x: Float, y: Float, pressed: Boolean) = Unit
    override fun scroll(deltaY: Float) = Unit
    override fun sendKey(keyCode: Int, pressed: Boolean) = Unit
}

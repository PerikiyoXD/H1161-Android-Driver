package com.h1161.driver.backend

/**
 * Stage 07: Abstraction for system-wide input event delivery.
 */
interface InputBackend {
    val name: String
    val isAvailable: Boolean

    fun movePointer(x: Float, y: Float)
    fun click(x: Float, y: Float, pressed: Boolean)
    fun scroll(deltaY: Float)
    fun sendKey(keyCode: Int, pressed: Boolean)
}

package com.h1161.driver.backend

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.h1161.driver.BuildConfig
import rikka.shizuku.Shizuku

/**
 * Client-side manager for binding to UhidUserService via Shizuku.
 */
class ShizukuUhidBackend {

    @Volatile
    private var uhidService: IUhidService? = null

    @Volatile
    private var bound: Boolean = false

    private var onStateChanged: ((Boolean, String) -> Unit)? = null

    private val userServiceArgs = Shizuku.UserServiceArgs(
        ComponentName(BuildConfig.APPLICATION_ID, UhidUserService::class.java.name)
    )
        .daemon(false)
        .processNameSuffix("uhid")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service != null && service.pingBinder()) {
                uhidService = IUhidService.Stub.asInterface(service)
                bound = true
                onStateChanged?.invoke(true, "Shizuku /dev/uhid service connected.")
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            uhidService = null
            bound = false
            onStateChanged?.invoke(false, "Shizuku /dev/uhid service disconnected.")
        }
    }

    fun isShizukuRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasShizukuPermission(): Boolean {
        if (!isShizukuRunning()) return false
        return runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun requestShizukuPermission(requestCode: Int = REQUEST_CODE_SHIZUKU) {
        if (isShizukuRunning() && !hasShizukuPermission()) {
            Shizuku.requestPermission(requestCode)
        }
    }

    fun isConnected(): Boolean = bound && uhidService != null

    fun bind(callback: (Boolean, String) -> Unit) {
        onStateChanged = callback
        if (!hasShizukuPermission()) {
            callback(false, "Shizuku permission not granted.")
            return
        }
        if (isConnected()) {
            callback(true, "Shizuku /dev/uhid service already connected.")
            return
        }
        runCatching {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        }.onFailure { err ->
            callback(false, "Failed to bind Shizuku UserService: ${err.message}")
        }
    }

    fun rebind(callback: (Boolean, String) -> Unit) {
        uhidService = null
        bound = false
        bind(callback)
    }

    fun createVirtualTablet(maxX: Int, maxY: Int, maxPressure: Int): Boolean {
        val svc = uhidService ?: return false
        return runCatching { svc.createDevice(maxX, maxY, maxPressure) }.getOrDefault(false)
    }

    fun sendStylus(
        x: Int,
        y: Int,
        pressure: Int,
        tiltX: Int,
        tiltY: Int,
        inRange: Boolean,
        tipDown: Boolean,
        btn1: Boolean,
        btn2: Boolean
    ) {
        runCatching {
            uhidService?.sendStylusReport(x, y, pressure, tiltX, tiltY, inRange, tipDown, btn1, btn2)
        }
    }

    fun sendWheel(wheelDelta: Int) {
        if (wheelDelta == 0) return
        runCatching { uhidService?.sendWheelReport(wheelDelta) }
    }

    fun sendKey(modifiers: Int, hidKeyCode: Int) {
        runCatching { uhidService?.sendKeyboardReport(modifiers, hidKeyCode) }
    }

    fun unbind() {
        runCatching { uhidService?.destroyDevice() }
        if (bound) {
            runCatching { Shizuku.unbindUserService(userServiceArgs, serviceConnection, true) }
        }
        uhidService = null
        bound = false
    }

    companion object {
        const val REQUEST_CODE_SHIZUKU = 1161
    }
}

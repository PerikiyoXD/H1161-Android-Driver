package com.h1161.driver.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.h1161.driver.backend.ShizukuUhidBackend
import com.h1161.driver.config.DeviceProfile
import com.h1161.driver.config.ProfileStore
import com.h1161.driver.input.CoordinateMapper
import com.h1161.driver.input.KeyMapper
import com.h1161.driver.input.ScrollEngine
import com.h1161.driver.protocol.ReportDecoder
import com.h1161.driver.ui.MainActivity
import com.h1161.driver.usb.DeviceDiscovery
import com.h1161.driver.usb.HuionInitializer
import com.h1161.driver.usb.UsbTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Foreground service coordinating H1161 USB EP 0x81 acquisition, Stage 02 raw-mode init,
 * live DeviceProfile mapping (Absolute/Relative/Proportional, K1-K10, Pen B1/B2, Touch Strip),
 * and native kernel /dev/uhid injection via Shizuku.
 */
class TabletService : Service() {

    data class DriverState(
        val running: Boolean = false,
        val statusMessage: String = "Driver stopped"
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var discovery: DeviceDiscovery
    private lateinit var transport: UsbTransport
    private lateinit var profileStore: ProfileStore
    private val uhidBackend = ShizukuUhidBackend()
    private val decoder = ReportDecoder()
    private val keyMapper = KeyMapper()
    private val scrollEngine = ScrollEngine()

    private var readerJob: Job? = null
    private var rebindJob: Job? = null
    private var detachReceiver: BroadcastReceiver? = null
    private var lastKeyMask: Int = 0
    private var lastPenB1Down: Boolean = false
    private var lastPenB2Down: Boolean = false

    @Volatile
    private var userStopped: Boolean = false

    @Volatile
    private var activeMaxX: Int = DEFAULT_MAX_X

    @Volatile
    private var activeMaxY: Int = DEFAULT_MAX_Y

    @Volatile
    private var activeMaxPressure: Int = DEFAULT_MAX_PRESSURE

    private var rebindAttempts: Int = 0

    override fun onCreate() {
        super.onCreate()
        discovery = DeviceDiscovery(this)
        transport = UsbTransport(discovery.usbManager)
        profileStore = ProfileStore(this)
        profileStore.load()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                userStopped = true
                stopDriver("Driver stopped by user (${nowTime()})")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                userStopped = false
                rebindAttempts = 0
                val deviceName = intent?.getStringExtra(EXTRA_DEVICE_NAME)
                startForegroundWithNotification("Starting H1161 driver...")
                startDriver(deviceName)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        stopDriver("Driver stopped")
        serviceScope.cancel()
    }

    private fun startDriver(deviceName: String?) {
        if (readerJob?.isActive == true) return

        val device = discovery.findDeviceByName(deviceName) ?: discovery.findPreferredDevice()
        if (device == null) {
            failAndStop("No H1161 tablet connected.")
            return
        }
        if (!discovery.hasPermission(device)) {
            failAndStop("USB permission not granted.")
            return
        }
        if (!uhidBackend.hasShizukuPermission()) {
            failAndStop("Shizuku is not running or permission not granted.")
            return
        }

        updateState(running = false, message = "Binding Shizuku /dev/uhid service...")

        detachReceiver = discovery.registerAttachDetachReceiver(
            onAttached = { },
            onDetached = { detached ->
                if (detached == null || detached.deviceName == device.deviceName) {
                    stopDriver("H1161 detached — virtual device destroyed.")
                    stopSelf()
                }
            }
        )

        uhidBackend.bind { connected, msg ->
            handleShizukuState(device, connected, msg)
        }
    }

    private fun handleShizukuState(device: UsbDevice, connected: Boolean, msg: String) {
        if (userStopped) return

        if (connected) {
            rebindJob?.cancel()
            rebindJob = null
            rebindAttempts = 0

            if (readerJob?.isActive == true && transport.isOpen) {
                // USB loop is already alive: only recreate /dev/uhid without touching USB.
                serviceScope.launch(Dispatchers.IO) {
                    val recreated = uhidBackend.createVirtualTablet(activeMaxX, activeMaxY, activeMaxPressure)
                    if (recreated) {
                        val recoveredMsg = "Active: H1161 recovered /dev/uhid at ${nowTime()}"
                        updateState(running = true, message = recoveredMsg)
                        updateNotification(recoveredMsg)
                    } else {
                        failAndStop("Failed to recreate /dev/uhid after rebind (${nowTime()})")
                    }
                }
            } else {
                launchUsbReaderLoop(device)
            }
            return
        }

        // Disconnected: attempt bounded auto-rebind only if USB is still attached and Shizuku is permitted.
        if (transport.isOpen && rebindAttempts < MAX_REBIND_ATTEMPTS && uhidBackend.hasShizukuPermission()) {
            rebindAttempts++
            val attempt = rebindAttempts
            val warnMsg = "Shizuku dropped at ${nowTime()}; rebinding ($attempt/$MAX_REBIND_ATTEMPTS)..."
            updateState(running = true, message = warnMsg)
            updateNotification(warnMsg)
            rebindJob?.cancel()
            rebindJob = serviceScope.launch {
                delay(REBIND_BACKOFF_MS)
                if (!userStopped && transport.isOpen) {
                    uhidBackend.rebind { reconnected, rebindMsg ->
                        handleShizukuState(device, reconnected, rebindMsg)
                    }
                }
            }
        } else {
            failAndStop("$msg (${nowTime()})")
        }
    }

    private fun launchUsbReaderLoop(device: UsbDevice) {
        readerJob?.cancel()
        readerJob = serviceScope.launch(Dispatchers.IO) {
            val intfIdx = findHidInterfaceIndex(device)
            if (!transport.open(device, interfaceIndex = intfIdx, forceClaim = true)) {
                failAndStop("Failed to claim USB interface $intfIdx.")
                return@launch
            }

            val initResult = HuionInitializer(transport).attemptRawModeInit()
            val maxX = initResult.parameters?.maxX ?: DEFAULT_MAX_X
            val maxY = initResult.parameters?.maxY ?: DEFAULT_MAX_Y
            val maxPressure = initResult.parameters?.maxPressure ?: DEFAULT_MAX_PRESSURE
            activeMaxX = maxX
            activeMaxY = maxY
            activeMaxPressure = maxPressure

            val created = uhidBackend.createVirtualTablet(maxX, maxY, maxPressure)
            if (!created) {
                failAndStop("Failed to create /dev/uhid virtual tablet.")
                return@launch
            }

            val endpoint = transport.findInterruptInEndpoint()
            if (endpoint == null) {
                failAndStop("No Interrupt-IN endpoint on interface $intfIdx.")
                return@launch
            }

            val dm = resources.displayMetrics
            val coordMapper = CoordinateMapper(
                tabletMaxX = maxX,
                tabletMaxY = maxY,
                screenWidth = dm.widthPixels,
                screenHeight = dm.heightPixels
            )

            val activeMsg = "Active: H1161 (${maxX}x${maxY}, P=$maxPressure) via /dev/uhid"
            updateState(running = true, message = activeMsg)
            updateNotification(activeMsg)

            val buffer = ByteArray(endpoint.maxPacketSize.coerceAtLeast(16))
            while (isActive && transport.isOpen) {
                val n = transport.readInterrupt(endpoint, buffer, timeoutMs = 150)
                if (n <= 0) continue

                val profile = ProfileStore.activeProfile.value

                when (val decoded = decoder.decode(buffer, n)) {
                    is ReportDecoder.DecodedReport.Pen -> {
                        val r = decoded.report
                        val rotated = coordMapper.applyRotation(
                            rawX = r.x,
                            rawY = r.y,
                            tiltX = r.tiltX,
                            tiltY = r.tiltY,
                            rotationDegrees = profile.rotationDegrees
                        )
                        val mapped = coordMapper.mapToVirtualTablet(
                            rawX = rotated.x,
                            rawY = rotated.y,
                            inRange = r.inRange,
                            mode = profile.pointerMode,
                            sensitivity = profile.pointerSensitivity,
                            rotationDegrees = profile.rotationDegrees
                        )

                        val b1Preset = DeviceProfile.ActionPreset.fromId(profile.penB1Action)
                        val b2Preset = DeviceProfile.ActionPreset.fromId(profile.penB2Action)

                        val b1Down = r.inRange && r.button1
                        val b2Down = r.inRange && r.button2

                        handlePenButtonShortcut(b1Down, lastPenB1Down, b1Preset)
                        lastPenB1Down = b1Down

                        handlePenButtonShortcut(b2Down, lastPenB2Down, b2Preset)
                        lastPenB2Down = b2Down

                        val sendNativeB1 = b1Down && b1Preset.type == DeviceProfile.ActionType.NATIVE_STYLUS_B1
                        val sendNativeB2 = b2Down && b2Preset.type == DeviceProfile.ActionType.NATIVE_STYLUS_B2

                        uhidBackend.sendStylus(
                            x = mapped.x,
                            y = mapped.y,
                            pressure = r.pressure.coerceIn(0, maxPressure),
                            tiltX = rotated.tiltX,
                            tiltY = rotated.tiltY,
                            inRange = r.inRange,
                            tipDown = r.tipDown,
                            btn1 = sendNativeB1,
                            btn2 = sendNativeB2
                        )
                    }

                    is ReportDecoder.DecodedReport.Auxiliary -> {
                        val aux = decoded.report
                        // Touch strip handling per profile mode
                        if (aux.touchStripPosition != null || aux.pressedKeyMask == 0) {
                            val delta = scrollEngine.computeDelta(aux.touchStripPosition)
                            if (delta != 0) {
                                dispatchTouchStrip(delta, profile.touchStripMode)
                            }
                        }
                        // Hardware keys K1-K10
                        if (aux.pressedKeyMask != lastKeyMask) {
                            lastKeyMask = aux.pressedKeyMask
                            val preset = keyMapper.resolvePreset(aux, profile)
                            if (preset != null) {
                                uhidBackend.sendKey(preset.modifiers, preset.hidKeyCode)
                            } else {
                                uhidBackend.sendKey(0, 0)
                            }
                        }
                    }

                    is ReportDecoder.DecodedReport.Unknown -> Unit
                }
            }
        }
    }

    private fun handlePenButtonShortcut(
        isDown: Boolean,
        wasDown: Boolean,
        preset: DeviceProfile.ActionPreset
    ) {
        if (preset.type != DeviceProfile.ActionType.KEYBOARD) return
        if (isDown && !wasDown) {
            uhidBackend.sendKey(preset.modifiers, preset.hidKeyCode)
        } else if (!isDown && wasDown) {
            uhidBackend.sendKey(0, 0)
        }
    }

    private fun dispatchTouchStrip(delta: Int, mode: DeviceProfile.TouchStripMode) {
        when (mode) {
            DeviceProfile.TouchStripMode.VERTICAL_SCROLL -> uhidBackend.sendWheel(-delta)
            DeviceProfile.TouchStripMode.VERTICAL_SCROLL_INVERTED -> uhidBackend.sendWheel(delta)
            DeviceProfile.TouchStripMode.BRUSH_SIZE -> {
                val preset = if (delta < 0) DeviceProfile.ActionPreset.SIZE_UP else DeviceProfile.ActionPreset.SIZE_DOWN
                tapShortcut(preset)
            }
            DeviceProfile.TouchStripMode.ZOOM_KEYS -> {
                val preset = if (delta < 0) DeviceProfile.ActionPreset.ZOOM_IN else DeviceProfile.ActionPreset.ZOOM_OUT
                tapShortcut(preset)
            }
            DeviceProfile.TouchStripMode.DISABLED -> Unit
        }
    }

    private fun tapShortcut(preset: DeviceProfile.ActionPreset) {
        uhidBackend.sendKey(preset.modifiers, preset.hidKeyCode)
        uhidBackend.sendKey(0, 0)
    }

    private fun failAndStop(reason: String) {
        stopDriver(reason)
        stopSelf()
    }

    private fun stopDriver(message: String) {
        rebindJob?.cancel()
        rebindJob = null
        readerJob?.cancel()
        readerJob = null
        discovery.unregisterReceiverSafely(detachReceiver)
        detachReceiver = null
        uhidBackend.unbind()
        transport.close()
        lastKeyMask = 0
        lastPenB1Down = false
        lastPenB2Down = false
        updateState(running = false, message = message)
    }

    private fun nowTime(): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

    private fun updateState(running: Boolean, message: String) {
        _driverState.value = DriverState(running = running, statusMessage = message)
    }

    private fun findHidInterfaceIndex(device: UsbDevice): Int {
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_HID) return i
        }
        return 0
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "H1161 Tablet Driver",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("H1161 HID Driver")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun startForegroundWithNotification(contentText: String) {
        val notif = buildNotification(contentText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
    }

    private fun updateNotification(contentText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    companion object {
        const val ACTION_START = "com.h1161.driver.ACTION_START_DRIVER"
        const val ACTION_STOP = "com.h1161.driver.ACTION_STOP_DRIVER"
        const val EXTRA_DEVICE_NAME = "extra_device_name"

        private const val CHANNEL_ID = "h1161_driver_channel"
        private const val NOTIFICATION_ID = 1161

        private const val DEFAULT_MAX_X = 55880
        private const val DEFAULT_MAX_Y = 34925
        private const val DEFAULT_MAX_PRESSURE = 8191
        private const val MAX_REBIND_ATTEMPTS = 3
        private const val REBIND_BACKOFF_MS = 1000L

        private val _driverState = MutableStateFlow(DriverState())
        val driverState: StateFlow<DriverState> = _driverState
    }
}

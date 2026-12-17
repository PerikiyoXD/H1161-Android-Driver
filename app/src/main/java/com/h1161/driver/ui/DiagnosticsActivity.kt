package com.h1161.driver.ui

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.h1161.driver.R
import com.h1161.driver.databinding.ActivityDiagnosticsBinding
import com.h1161.driver.input.KeyMapper
import com.h1161.driver.input.ScrollEngine
import com.h1161.driver.protocol.ReportDecoder
import com.h1161.driver.usb.DeviceDiscovery
import com.h1161.driver.usb.HuionInitializer
import com.h1161.driver.usb.UsbTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * MVP diagnostics screen for Stage 02 raw-mode init, Stage 03 native input gate test,
 * live hexadecimal packet monitoring, coordinate range inspection, and button identification.
 */
class DiagnosticsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDiagnosticsBinding
    private lateinit var discovery: DeviceDiscovery
    private lateinit var transport: UsbTransport
    private val decoder = ReportDecoder()
    private val keyMapper = KeyMapper()
    private val scrollEngine = ScrollEngine()
    private val seenKeyMasks = LinkedHashSet<Int>()
    private var lastKeysLabel = "none"
    private var lastStripLabel = "idle"
    private var lastPenButtonsLabel = "none"
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var targetDevice: UsbDevice? = null
    private var usbLifecycleReceiver: BroadcastReceiver? = null
    private var permissionReceiver: BroadcastReceiver? = null
    private var monitorJob: Job? = null
    private val monitorPaused = AtomicBoolean(false)
    private val totalPackets = AtomicLong(0L)
    private val packetLines = ArrayDeque<String>(MAX_VISIBLE_LINES)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDiagnosticsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        discovery = DeviceDiscovery(this)
        transport = UsbTransport(discovery.usbManager)
        binding.diagnosticsToolbar.setNavigationOnClickListener { finish() }

        val deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME)
        targetDevice = discovery.findDeviceByName(deviceName) ?: discovery.findPreferredDevice()

        updateHeader()
        wireControls()
    }

    override fun onStart() {
        super.onStart()
        usbLifecycleReceiver = discovery.registerAttachDetachReceiver(
            onAttached = { device ->
                val attached = device ?: discovery.findPreferredDevice()
                targetDevice = attached
                updateHeader()
                if (attached != null && !discovery.hasPermission(attached)) {
                    binding.packetMonitorText.text =
                        "USB reconnected (${attached.deviceName}). Requesting permission..."
                    discovery.requestPermission(attached)
                } else if (attached != null) {
                    binding.packetMonitorText.text =
                        "USB reconnected (${attached.deviceName}) with permission. Ready."
                }
            },
            onDetached = { device ->
                if (device == null || targetDevice?.deviceName == device.deviceName) {
                    stopPacketMonitor(closeTransport = true)
                    targetDevice = null
                    updateHeader()
                    binding.packetMonitorText.text =
                        "USB device detached. Interface safely released."
                }
            }
        )
        permissionReceiver = discovery.registerPermissionReceiver { device, granted ->
            if (device != null) {
                targetDevice = device
            }
            updateHeader()
            binding.packetMonitorText.text = if (granted) {
                "USB permission granted on reconnect. Ready."
            } else {
                "USB permission denied on reconnect."
            }
        }
        // Refresh device reference on resume/start in case state changed while backgrounded.
        if (targetDevice == null) {
            targetDevice = discovery.findPreferredDevice()
        }
        updateHeader()
    }

    override fun onStop() {
        super.onStop()
        stopPacketMonitor(closeTransport = true)
        discovery.unregisterReceiverSafely(usbLifecycleReceiver)
        discovery.unregisterReceiverSafely(permissionReceiver)
        usbLifecycleReceiver = null
        permissionReceiver = null
    }

    override fun onDestroy() {
        super.onDestroy()
        stopPacketMonitor(closeTransport = true)
        uiScope.cancel()
    }

    private fun updateHeader() {
        val dev = targetDevice
        val permitted = dev != null && discovery.hasPermission(dev)
        binding.initRawModeButton.isEnabled = permitted
        binding.monitorToggleButton.isEnabled = permitted
        binding.diagnosticsHeader.text = if (dev != null) {
            val permLabel = if (permitted) "Permitted" else "Permission needed"
            "Target: %s (0x%04X:0x%04X) — %s".format(dev.deviceName, dev.vendorId, dev.productId, permLabel)
        } else {
            "No USB device connected"
        }
    }

    private fun wireControls() {
        binding.initRawModeButton.setOnClickListener { runRawModeInit() }
        binding.releaseNativeButton.setOnClickListener { releaseForNativeTest() }
        binding.monitorToggleButton.setOnClickListener {
            if (monitorJob?.isActive == true) {
                stopPacketMonitor(closeTransport = false)
            } else {
                startPacketMonitor()
            }
        }
        binding.pauseMonitorButton.setOnClickListener {
            val nowPaused = !monitorPaused.get()
            monitorPaused.set(nowPaused)
            binding.pauseMonitorButton.setText(
                if (nowPaused) R.string.btn_resume_monitor else R.string.btn_pause_monitor
            )
        }
        binding.clearMonitorButton.setOnClickListener {
            synchronized(packetLines) { packetLines.clear() }
            seenKeyMasks.clear()
            lastKeysLabel = "none"
            lastStripLabel = "idle"
            lastPenButtonsLabel = "none"
            totalPackets.set(0L)
            binding.packetMonitorText.text = ""
            binding.packetStatsText.text = "Packets: 0 | Rate: 0 Hz | Active keys: none"
            binding.hardwareControlsText.text = "Keys: none | Strip: idle | Pen buttons: none"
        }
        binding.copyPacketsButton.setOnClickListener {
            val text = binding.packetMonitorText.text?.toString().orEmpty()
            if (text.isNotBlank()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("H1161 HID Packets", text))
                Toast.makeText(this, "Packet log copied.", Toast.LENGTH_SHORT).show()
            }
        }
        binding.resetBoundsButton.setOnClickListener {
            binding.surfaceCanvasView.resetBounds()
            binding.coordBoundsText.text = "HID Coords: bounds reset"
        }

        binding.nativeInputTestView.onSnapshot = { snap ->
            binding.nativeStatusText.text =
                "Native [${snap.toolType}/${snap.sourceLabel}] ${snap.actionLabel} " +
                    "pos=(%.1f, %.1f) P=%.2f tilt=%.2f btn=0x%X\n" +
                    "Observed Native Bounds: X[%.0f..%.0f] Y[%.0f..%.0f]"
                        .format(
                            snap.x, snap.y, snap.pressure, snap.tilt, snap.buttonState,
                            snap.minX, snap.maxX, snap.minY, snap.maxY
                        )
        }
    }

    private fun findHidInterfaceIndex(device: UsbDevice): Int {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_HID) {
                return i
            }
        }
        return 0
    }

    private fun runRawModeInit() {
        val dev = targetDevice
        if (dev == null) {
            binding.packetMonitorText.text = "No target USB device connected."
            return
        }
        if (!discovery.hasPermission(dev)) {
            binding.packetMonitorText.text = "USB permission not granted. Return to Main screen to grant permission."
            return
        }

        stopPacketMonitor(closeTransport = false)
        binding.initRawModeButton.isEnabled = false
        binding.packetMonitorText.text = "Opening HID interface and running Stage 02 raw-mode init..."
        uiScope.launch {
            val initResult = withContext(Dispatchers.IO) {
                val intfIdx = findHidInterfaceIndex(dev)
                val opened = transport.isOpen || transport.open(dev, interfaceIndex = intfIdx, forceClaim = true)
                if (!opened) {
                    HuionInitializer.InitResult(
                        success = false,
                        message = "Failed to open/claim USB interface $intfIdx."
                    )
                } else {
                    HuionInitializer(transport).attemptRawModeInit()
                }
            }
            initResult.parameters?.let { p ->
                binding.surfaceCanvasView.setExpectedRange(p.maxX, p.maxY)
            }
            binding.packetMonitorText.text = initResult.formatReport()
            binding.initRawModeButton.isEnabled = true
        }
    }

    private fun releaseForNativeTest() {
        stopPacketMonitor(closeTransport = true)
        binding.nativeInputTestView.resetBounds()
        binding.nativeStatusText.text =
            "Stage 03: USB interface released. Move stylus over pad below to test Android 14 native input."
    }

    private fun startPacketMonitor() {
        val dev = targetDevice
        if (dev == null) {
            binding.packetMonitorText.text = "No target USB device connected."
            return
        }
        if (!discovery.hasPermission(dev)) {
            binding.packetMonitorText.text = "USB permission not granted."
            return
        }

        monitorPaused.set(false)
        binding.pauseMonitorButton.setText(R.string.btn_pause_monitor)
        binding.pauseMonitorButton.isEnabled = true
        binding.monitorToggleButton.setText(R.string.btn_stop_monitor)

        monitorJob = uiScope.launch(Dispatchers.IO) {
            val intfIdx = findHidInterfaceIndex(dev)
            val opened = transport.isOpen || transport.open(dev, interfaceIndex = intfIdx, forceClaim = true)
            if (!opened) {
                withContext(Dispatchers.Main) {
                    binding.packetMonitorText.text = "Failed to open USB interface $intfIdx."
                    resetMonitorButtons()
                }
                return@launch
            }

            val endpoint = transport.findInterruptInEndpoint()
            if (endpoint == null) {
                withContext(Dispatchers.Main) {
                    binding.packetMonitorText.text = "No Interrupt-IN endpoint found on interface $intfIdx."
                    resetMonitorButtons()
                }
                return@launch
            }

            val buffer = ByteArray(endpoint.maxPacketSize.coerceAtLeast(16))
            var windowCount = 0
            var windowStartMs = SystemClock.elapsedRealtime()
            var currentHz = 0
            var lastUiPushMs = 0L

            while (isActive && transport.isOpen) {
                val bytesRead = transport.readInterrupt(endpoint, buffer, timeoutMs = 150)
                if (bytesRead <= 0) continue

                val seq = totalPackets.incrementAndGet()
                windowCount++
                val nowMs = SystemClock.elapsedRealtime()
                val elapsed = nowMs - windowStartMs
                if (elapsed >= 1000L) {
                    currentHz = ((windowCount * 1000L) / elapsed).toInt()
                    windowCount = 0
                    windowStartMs = nowMs
                }

                val packetCopy = buffer.copyOf(bytesRead)
                val decoded = decoder.decode(packetCopy, bytesRead)

                if (!monitorPaused.get()) {
                    val reportId = packetCopy[0].toInt() and 0xFF
                    val hex = packetCopy.joinToString(" ") { "%02X".format(it) }
                    val line = "#%05d [%02dB ID=0x%02X] %s".format(seq, bytesRead, reportId, hex)
                    synchronized(packetLines) {
                        if (packetLines.size >= MAX_VISIBLE_LINES) {
                            packetLines.removeFirst()
                        }
                        packetLines.addLast(line)
                    }
                }

                if (nowMs - lastUiPushMs >= UI_THROTTLE_MS) {
                    lastUiPushMs = nowMs
                    val snapshotText = synchronized(packetLines) { packetLines.joinToString("\n") }
                    val hzSnapshot = currentHz
                    withContext(Dispatchers.Main) {
                        binding.packetStatsText.text =
                            "Packets: $seq | Rate: $hzSnapshot Hz | Last: ${decoded.javaClass.simpleName}"
                        when (decoded) {
                            is ReportDecoder.DecodedReport.Pen -> {
                                val rep = decoded.report
                                val bounds = binding.surfaceCanvasView.updatePenReport(rep)
                                binding.coordBoundsText.text =
                                    "X=${rep.x} Y=${rep.y} P=${rep.pressure} Tip=${rep.tipDown}\n" +
                                        "Bounds X[${bounds.minX}..${bounds.maxX}] Y[${bounds.minY}..${bounds.maxY}] MaxP=${bounds.maxPressure}"
                                lastPenButtonsLabel = buildList {
                                    if (rep.tipDown) add("Tip")
                                    if (rep.button1) add("B1")
                                    if (rep.button2) add("B2")
                                }.ifEmpty { listOf("none") }.joinToString("+")
                            }
                            is ReportDecoder.DecodedReport.Auxiliary -> {
                                val aux = decoded.report
                                if (aux.pressedKeyMask != 0) {
                                    seenKeyMasks.add(aux.pressedKeyMask)
                                }
                                lastKeysLabel = keyMapper.formatActiveKeys(aux)
                                val delta = scrollEngine.computeDelta(aux.touchStripPosition)
                                lastStripLabel = aux.touchStripPosition?.let { "pos=$it (delta=$delta)" } ?: "idle"
                            }
                            is ReportDecoder.DecodedReport.Unknown -> Unit
                        }
                        binding.hardwareControlsText.text =
                            "Keys: $lastKeysLabel | Strip: $lastStripLabel | Pen: $lastPenButtonsLabel\n" +
                                "Seen key masks: ${seenKeyMasks.joinToString(", ") { "0x%04X".format(it) }.ifEmpty { "none" }}"
                        if (!monitorPaused.get()) {
                            binding.packetMonitorText.text = snapshotText
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                resetMonitorButtons()
            }
        }
    }

    private fun stopPacketMonitor(closeTransport: Boolean) {
        monitorJob?.cancel()
        monitorJob = null
        if (closeTransport) {
            transport.close()
        }
        resetMonitorButtons()
    }

    private fun resetMonitorButtons() {
        binding.monitorToggleButton.setText(R.string.btn_start_monitor)
        binding.pauseMonitorButton.isEnabled = false
        binding.pauseMonitorButton.setText(R.string.btn_pause_monitor)
        monitorPaused.set(false)
    }

    companion object {
        const val EXTRA_DEVICE_NAME = "extra_device_name"
        private const val MAX_VISIBLE_LINES = 24
        private const val UI_THROTTLE_MS = 50L
    }
}

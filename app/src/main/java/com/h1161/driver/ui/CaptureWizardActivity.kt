package com.h1161.driver.ui

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.h1161.driver.databinding.ActivityCaptureWizardBinding
import com.h1161.driver.protocol.CaptureSessionLog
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
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Guided 5-step hardware capture wizard that collects all USB descriptors,
 * Stage 02 init data, pen extents/pressure/tilt/buttons, K1-K10 keys,
 * and touch strip packets into a pullable .log file.
 */
class CaptureWizardActivity : AppCompatActivity() {

    private enum class Step {
        INIT_AND_DESCRIPTORS,
        PEN_SWEEP,
        HARDWARE_KEYS,
        TOUCH_STRIP,
        EXPORT_DONE
    }

    private lateinit var binding: ActivityCaptureWizardBinding
    private lateinit var discovery: DeviceDiscovery
    private lateinit var transport: UsbTransport
    private val decoder = ReportDecoder()
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var targetDevice: UsbDevice? = null
    private var usbLifecycleReceiver: BroadcastReceiver? = null
    private var currentStep: Step = Step.INIT_AND_DESCRIPTORS
    private val readerJobs = mutableListOf<Job>()
    private var livePenStateLabel = "Live: out of range"

    // Accumulated capture state
    private var usbDescriptorDump: String = ""
    private var initResult: HuionInitializer.InitResult? = null
    private var penPackets: Long = 0
    private var penMinX = Int.MAX_VALUE
    private var penMaxX = Int.MIN_VALUE
    private var penMinY = Int.MAX_VALUE
    private var penMaxY = Int.MIN_VALUE
    private var penMaxPressure = 0
    private var penMinTiltX = Int.MAX_VALUE
    private var penMaxTiltX = Int.MIN_VALUE
    private var penMinTiltY = Int.MAX_VALUE
    private var penMaxTiltY = Int.MIN_VALUE
    private var sampleHoverHex = ""
    private var sampleTipDownHex = ""
    private var samplePenBtn1Hex = ""
    private var samplePenBtn2Hex = ""
    private val penStageSamples = mutableListOf<String>()

    private var currentKeyIndex = 1 // K1..K10
    private var currentKeyPressHex = ""
    private var currentKeyReleaseHex = ""
    private var currentKeyMaskHex = ""
    private val keyCaptures = LinkedHashMap<String, CaptureSessionLog.KeyCapture>()

    private val touchStripPackets = mutableListOf<String>()
    private var touchStripMin: Int? = null
    private var touchStripMax: Int? = null
    private val unknownPacketSamples = LinkedHashSet<String>()
    private var finalLogText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCaptureWizardBinding.inflate(layoutInflater)
        setContentView(binding.root)

        discovery = DeviceDiscovery(this)
        transport = UsbTransport(discovery.usbManager)
        binding.wizardToolbar.setNavigationOnClickListener { finish() }

        val deviceName = intent.getStringExtra(DiagnosticsActivity.EXTRA_DEVICE_NAME)
        targetDevice = discovery.findDeviceByName(deviceName) ?: discovery.findPreferredDevice()

        renderStep()
        // Auto-start Step 1 immediately on open so the wizard never stalls on "Ready."
        runStep1Init()
    }

    override fun onStart() {
        super.onStart()
        usbLifecycleReceiver = discovery.registerAttachDetachReceiver(
            onAttached = { device ->
                if (targetDevice == null) {
                    targetDevice = device ?: discovery.findPreferredDevice()
                }
            },
            onDetached = { device ->
                if (device == null || targetDevice?.deviceName == device.deviceName) {
                    stopReader(closeTransport = true)
                    targetDevice = null
                    binding.wizardLiveStatus.text = "USB device detached. Driver interface safely released."
                }
            }
        )
    }

    override fun onStop() {
        super.onStop()
        stopReader(closeTransport = true)
        discovery.unregisterReceiverSafely(usbLifecycleReceiver)
        usbLifecycleReceiver = null
    }

    override fun onDestroy() {
        super.onDestroy()
        stopReader(closeTransport = true)
        uiScope.cancel()
    }

    private fun renderStep() {
        when (currentStep) {
            Step.INIT_AND_DESCRIPTORS -> {
                binding.wizardStepTitle.text = "Step 1/5 — Descriptors & Raw-Mode Init"
                binding.wizardInstruction.text =
                    "Captures SM-X200 system capabilities, USB/HID descriptors, and runs Stage 02 raw-mode init."
                binding.wizardSurfaceCanvas.visibility = View.GONE
                binding.wizardSecondaryButton.visibility = View.GONE
                binding.wizardPrimaryButton.isEnabled = true
                binding.wizardPrimaryButton.text = if (initResult == null) "Run Step 1" else "Next: Pen Sweep"
                binding.wizardPrimaryButton.setOnClickListener {
                    if (initResult == null) {
                        runStep1Init()
                    } else {
                        currentStep = Step.PEN_SWEEP
                        renderStep()
                    }
                }
            }

            Step.PEN_SWEEP -> {
                binding.wizardStepTitle.text = "Step 2/5 — Pen Surface, Pressure, Tilt & Buttons"
                binding.wizardInstruction.text =
                    "Sweep all 4 corners, press firmly, tilt the pen, and click both pen barrel buttons (B1 & B2). Tap Next when ready."
                binding.wizardSurfaceCanvas.visibility = View.VISIBLE
                binding.wizardSecondaryButton.visibility = View.VISIBLE
                binding.wizardSecondaryButton.text = "Reset Bounds"
                binding.wizardSecondaryButton.setOnClickListener {
                    resetPenStats()
                    binding.wizardSurfaceCanvas.resetBounds()
                    updatePenStatusUi()
                }
                binding.wizardPrimaryButton.isEnabled = true
                binding.wizardPrimaryButton.text = "Next: K1–K10 Keys"
                binding.wizardPrimaryButton.setOnClickListener {
                    currentKeyIndex = 1
                    clearCurrentKeyBuffer()
                    currentStep = Step.HARDWARE_KEYS
                    renderStep()
                }
                ensureReaderRunning()
                updatePenStatusUi()
            }

            Step.HARDWARE_KEYS -> {
                val keyLabel = "K$currentKeyIndex"
                binding.wizardStepTitle.text = "Step 3/5 — Hardware Key $keyLabel ($currentKeyIndex/10)"
                binding.wizardInstruction.text =
                    "Press and release physical button $keyLabel on the H1161, then tap Confirm & Next."
                binding.wizardSurfaceCanvas.visibility = View.GONE
                binding.wizardSecondaryButton.visibility = View.VISIBLE
                binding.wizardSecondaryButton.text = "Skip $keyLabel"
                binding.wizardSecondaryButton.setOnClickListener {
                    keyCaptures[keyLabel] = CaptureSessionLog.KeyCapture(keyLabel, skipped = true)
                    advanceKeyStep()
                }
                binding.wizardPrimaryButton.isEnabled = true
                binding.wizardPrimaryButton.text =
                    if (currentKeyIndex < TOTAL_KEYS) "Confirm $keyLabel & Next" else "Confirm K10 & Go to Strip"
                binding.wizardPrimaryButton.setOnClickListener {
                    keyCaptures[keyLabel] = CaptureSessionLog.KeyCapture(
                        label = keyLabel,
                        pressHex = currentKeyPressHex,
                        releaseHex = currentKeyReleaseHex,
                        decodedMaskHex = currentKeyMaskHex,
                        skipped = false
                    )
                    advanceKeyStep()
                }
                ensureReaderRunning()
                updateKeyStatusUi()
            }

            Step.TOUCH_STRIP -> {
                binding.wizardStepTitle.text = "Step 4/5 — Touch Strip Sweep"
                binding.wizardInstruction.text =
                    "Slide your finger smoothly along the touch strip (top-to-bottom and back), then tap Finish & Save .log."
                binding.wizardSurfaceCanvas.visibility = View.GONE
                binding.wizardSecondaryButton.visibility = View.VISIBLE
                binding.wizardSecondaryButton.text = "Clear Strip"
                binding.wizardSecondaryButton.setOnClickListener {
                    touchStripPackets.clear()
                    touchStripMin = null
                    touchStripMax = null
                    updateStripStatusUi()
                }
                binding.wizardPrimaryButton.isEnabled = true
                binding.wizardPrimaryButton.text = "Finish & Save .log"
                binding.wizardPrimaryButton.setOnClickListener {
                    currentStep = Step.EXPORT_DONE
                    renderStep()
                }
                ensureReaderRunning()
                updateStripStatusUi()
            }

            Step.EXPORT_DONE -> {
                stopReader(closeTransport = true)
                binding.wizardStepTitle.text = "Step 5/5 — Capture Complete (.log Saved)"
                binding.wizardSurfaceCanvas.visibility = View.GONE
                binding.wizardSecondaryButton.visibility = View.VISIBLE
                binding.wizardSecondaryButton.text = "Copy Log"
                binding.wizardSecondaryButton.setOnClickListener {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("H1161 Capture Log", finalLogText))
                    Toast.makeText(this, "Capture log copied.", Toast.LENGTH_SHORT).show()
                }
                binding.wizardPrimaryButton.isEnabled = true
                binding.wizardPrimaryButton.text = "Done"
                binding.wizardPrimaryButton.setOnClickListener { finish() }
                exportLogFile()
            }
        }
    }

    private fun runStep1Init() {
        val dev = targetDevice ?: discovery.findPreferredDevice().also { targetDevice = it }
        if (dev == null) {
            binding.wizardLiveStatus.text = "No USB device detected. Plug in H1161 and return to Main to grant permission."
            return
        }
        if (!discovery.hasPermission(dev)) {
            binding.wizardLiveStatus.text = "USB permission not granted. Grant permission on Main screen first."
            return
        }

        binding.wizardPrimaryButton.isEnabled = false
        binding.wizardLiveStatus.text = "[1/3] Opening primary HID interface..."

        uiScope.launch {
            val summary = discovery.formatDescriptorSummary(dev)
            val result = withTimeoutOrNull(STEP1_TIMEOUT_MS) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val intfIdx = findHidInterfaceIndex(dev)
                        val opened = transport.isOpen || transport.open(dev, interfaceIndex = intfIdx, forceClaim = true)
                        if (!opened) {
                            return@runCatching Pair(
                                summary,
                                HuionInitializer.InitResult(false, message = "Failed to open/claim HID interface $intfIdx.")
                            )
                        }

                        withContext(Dispatchers.Main) {
                            binding.wizardLiveStatus.text = "[2/3] Reading cached USB descriptors..."
                        }
                        val cachedDump = transport.formatOpenConnectionDescriptors(dev, summary)

                        withContext(Dispatchers.Main) {
                            binding.wizardLiveStatus.text = "[3/3] Probing Huion raw-mode descriptors (0xC8/0xC9/0xCA/0x64)..."
                        }
                        val init = HuionInitializer(transport).attemptRawModeInit()
                        Pair(cachedDump, init)
                    }.getOrElse { err ->
                        Pair(
                            summary,
                            HuionInitializer.InitResult(false, message = "Init error: ${err.message}")
                        )
                    }
                }
            }

            if (result == null) {
                usbDescriptorDump = summary
                initResult = HuionInitializer.InitResult(
                    success = false,
                    message = "Timed out after ${STEP1_TIMEOUT_MS}ms waiting for USB response."
                )
            } else {
                usbDescriptorDump = result.first
                initResult = result.second
            }

            val finalInit = initResult!!
            finalInit.parameters?.let { p ->
                binding.wizardSurfaceCanvas.setExpectedRange(p.maxX, p.maxY)
            }
            binding.wizardLiveStatus.text =
                "Step 1 complete: ${if (finalInit.success) "SUCCESS" else "WARNING"} — ${finalInit.message}"
            binding.wizardLogPreview.text = finalInit.formatReport() + "\n" + usbDescriptorDump
            renderStep()
        }
    }

    private fun ensureReaderRunning() {
        if (readerJobs.any { it.isActive }) return
        val dev = targetDevice ?: return
        if (!discovery.hasPermission(dev)) return

        val intfIdx = findHidInterfaceIndex(dev)
        if (!transport.isOpen && !transport.open(dev, interfaceIndex = intfIdx, forceClaim = true)) {
            binding.wizardLiveStatus.text = "Failed to open HID interface $intfIdx."
            return
        }

        val endpoints = transport.claimAllHidInterruptEndpoints(dev)
        if (endpoints.isEmpty()) {
            binding.wizardLiveStatus.text = "No Interrupt-IN endpoints found on HID interfaces."
            return
        }

        for (endpoint in endpoints) {
            val epTag = "EP0x%02X".format(endpoint.address)
            val job = uiScope.launch(Dispatchers.IO) {
                val buffer = ByteArray(endpoint.maxPacketSize.coerceAtLeast(16))
                var lastUiMs = 0L

                while (isActive && transport.isOpen) {
                    val n = transport.readInterrupt(endpoint, buffer, timeoutMs = 120)
                    if (n <= 0) continue

                    val pkt = buffer.copyOf(n)
                    val hex = pkt.joinToString(" ") { "%02X".format(it) }
                    val taggedHex = "[$epTag] $hex"
                    val decoded = decoder.decode(pkt, n)
                    val now = SystemClock.elapsedRealtime()

                    withContext(Dispatchers.Main) {
                        handleWizardPacket(decoded, taggedHex, now - lastUiMs >= UI_THROTTLE_MS)
                        if (now - lastUiMs >= UI_THROTTLE_MS) {
                            lastUiMs = now
                        }
                    }
                }
            }
            readerJobs.add(job)
        }
    }

    private fun handleWizardPacket(
        decoded: ReportDecoder.DecodedReport,
        rawHex: String,
        allowUiRefresh: Boolean
    ) {
        if (decoded is ReportDecoder.DecodedReport.Unknown && unknownPacketSamples.size < MAX_UNKNOWN_SAMPLES) {
            unknownPacketSamples.add(rawHex)
        }

        when (currentStep) {
            Step.PEN_SWEEP -> {
                if (decoded is ReportDecoder.DecodedReport.Pen) {
                    val r = decoded.report
                    penPackets++
                    if (r.x < penMinX) penMinX = r.x
                    if (r.x > penMaxX) penMaxX = r.x
                    if (r.y < penMinY) penMinY = r.y
                    if (r.y > penMaxY) penMaxY = r.y
                    if (r.pressure > penMaxPressure) penMaxPressure = r.pressure
                    if (r.tiltX < penMinTiltX) penMinTiltX = r.tiltX
                    if (r.tiltX > penMaxTiltX) penMaxTiltX = r.tiltX
                    if (r.tiltY < penMinTiltY) penMinTiltY = r.tiltY
                    if (r.tiltY > penMaxTiltY) penMaxTiltY = r.tiltY

                    if (sampleHoverHex.isEmpty() && r.inRange && !r.tipDown && !r.button1 && !r.button2) {
                        sampleHoverHex = rawHex
                    }
                    if (sampleTipDownHex.isEmpty() && r.tipDown && r.pressure > 0) sampleTipDownHex = rawHex
                    if (samplePenBtn1Hex.isEmpty() && r.button1) samplePenBtn1Hex = rawHex
                    if (samplePenBtn2Hex.isEmpty() && r.button2) samplePenBtn2Hex = rawHex

                    livePenStateLabel = buildList {
                        add(if (r.tipDown) "TIP" else "HOVER")
                        if (r.button1) add("B1")
                        if (r.button2) add("B2")
                    }.joinToString("+")

                    if (penStageSamples.size < MAX_PEN_STAGE_SAMPLES &&
                        (penPackets == 1L || penPackets % 25L == 0L)
                    ) {
                        penStageSamples.add(rawHex)
                    }
                    if (allowUiRefresh) {
                        binding.wizardSurfaceCanvas.updatePenReport(r)
                        updatePenStatusUi()
                    }
                }
            }

            Step.HARDWARE_KEYS -> {
                // Capture ANY non-pen packet during key step so non-standard key formats are never missed.
                if (decoded !is ReportDecoder.DecodedReport.Pen) {
                    if (decoded is ReportDecoder.DecodedReport.Auxiliary) {
                        val mask = decoded.report.pressedKeyMask
                        if (mask != 0) {
                            currentKeyPressHex = rawHex
                            currentKeyMaskHex = "0x%04X".format(mask)
                        } else if (currentKeyPressHex.isNotEmpty()) {
                            currentKeyReleaseHex = rawHex
                        }
                    } else {
                        if (currentKeyPressHex.isEmpty()) {
                            currentKeyPressHex = rawHex
                        } else if (rawHex != currentKeyPressHex) {
                            currentKeyReleaseHex = rawHex
                        }
                    }
                    updateKeyStatusUi()
                }
            }

            Step.TOUCH_STRIP -> {
                if (decoded !is ReportDecoder.DecodedReport.Pen) {
                    if (touchStripPackets.size < MAX_STRIP_SAMPLES &&
                        (touchStripPackets.isEmpty() || touchStripPackets.last() != rawHex)
                    ) {
                        touchStripPackets.add(rawHex)
                    }
                    if (decoded is ReportDecoder.DecodedReport.Auxiliary) {
                        decoded.report.touchStripPosition?.let { pos ->
                            touchStripMin = minOf(touchStripMin ?: pos, pos)
                            touchStripMax = maxOf(touchStripMax ?: pos, pos)
                        }
                    }
                    updateStripStatusUi()
                }
            }

            else -> Unit
        }
    }

    private fun updatePenStatusUi() {
        val minX = if (penMinX == Int.MAX_VALUE) 0 else penMinX
        val maxX = if (penMaxX == Int.MIN_VALUE) 0 else penMaxX
        val minY = if (penMinY == Int.MAX_VALUE) 0 else penMinY
        val maxY = if (penMaxY == Int.MIN_VALUE) 0 else penMaxY
        val checks = buildString {
            append(if (sampleHoverHex.isNotEmpty()) "[x] Hover  " else "[ ] Hover  ")
            append(if (sampleTipDownHex.isNotEmpty()) "[x] Tip/Pressure  " else "[ ] Tip/Pressure  ")
            append(if (samplePenBtn1Hex.isNotEmpty()) "[x] B1  " else "[ ] B1  ")
            append(if (samplePenBtn2Hex.isNotEmpty()) "[x] B2" else "[ ] B2")
        }
        binding.wizardLiveStatus.text =
            "Packets: $penPackets | X[$minX..$maxX] Y[$minY..$maxY] MaxP=$penMaxPressure\n" +
                "Live: $livePenStateLabel\n" +
                "Captured: $checks"
        binding.wizardLogPreview.text = buildString {
            appendLine("Hover: ${sampleHoverHex.ifBlank { "(pending)" }}")
            appendLine("TipDown: ${sampleTipDownHex.ifBlank { "(pending)" }}")
            appendLine("Pen B1: ${samplePenBtn1Hex.ifBlank { "(pending)" }}")
            appendLine("Pen B2: ${samplePenBtn2Hex.ifBlank { "(pending)" }}")
        }
    }

    private fun updateKeyStatusUi() {
        val keyLabel = "K$currentKeyIndex"
        binding.wizardLiveStatus.text =
            "$keyLabel mask=${currentKeyMaskHex.ifBlank { "waiting..." }}\n" +
                "Press:   ${currentKeyPressHex.ifBlank { "(press $keyLabel now)" }}\n" +
                "Release: ${currentKeyReleaseHex.ifBlank { "(release $keyLabel)" }}"
        binding.wizardLogPreview.text = keyCaptures.values.joinToString("\n") { cap ->
            if (cap.skipped) "${cap.label}: SKIPPED"
            else "${cap.label}: mask=${cap.decodedMaskHex.ifBlank { "n/a" }} press=[${cap.pressHex}]"
        }
    }

    private fun updateStripStatusUi() {
        binding.wizardLiveStatus.text =
            "Captured ${touchStripPackets.size} strip packets | Range: [${touchStripMin ?: "n/a"}..${touchStripMax ?: "n/a"}]"
        binding.wizardLogPreview.text = touchStripPackets.takeLast(16).joinToString("\n")
    }

    private fun advanceKeyStep() {
        clearCurrentKeyBuffer()
        if (currentKeyIndex < TOTAL_KEYS) {
            currentKeyIndex++
        } else {
            currentStep = Step.TOUCH_STRIP
        }
        renderStep()
    }

    private fun clearCurrentKeyBuffer() {
        currentKeyPressHex = ""
        currentKeyReleaseHex = ""
        currentKeyMaskHex = ""
    }

    private fun resetPenStats() {
        penPackets = 0
        penMinX = Int.MAX_VALUE
        penMaxX = Int.MIN_VALUE
        penMinY = Int.MAX_VALUE
        penMaxY = Int.MIN_VALUE
        penMaxPressure = 0
        penMinTiltX = Int.MAX_VALUE
        penMaxTiltX = Int.MIN_VALUE
        penMinTiltY = Int.MAX_VALUE
        penMaxTiltY = Int.MIN_VALUE
        sampleHoverHex = ""
        sampleTipDownHex = ""
        samplePenBtn1Hex = ""
        samplePenBtn2Hex = ""
        penStageSamples.clear()
        livePenStateLabel = "Live: out of range"
    }

    private fun exportLogFile() {
        val utcFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val fileStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val dm = resources.displayMetrics
        val uinputFile = File("/dev/uinput")
        val uinputInfo = "exists=${uinputFile.exists()} readable=${uinputFile.canRead()} writable=${uinputFile.canWrite()}"

        val sessionLog = CaptureSessionLog(
            timestampUtc = utcFmt.format(Date()),
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})",
            androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            screenMetrics = "${dm.widthPixels}x${dm.heightPixels} density=${dm.density} dpi=${dm.densityDpi}",
            uinputStatus = uinputInfo,
            usbDescriptorDump = usbDescriptorDump,
            initResult = initResult,
            penMinX = if (penMinX == Int.MAX_VALUE) 0 else penMinX,
            penMaxX = if (penMaxX == Int.MIN_VALUE) 0 else penMaxX,
            penMinY = if (penMinY == Int.MAX_VALUE) 0 else penMinY,
            penMaxY = if (penMaxY == Int.MIN_VALUE) 0 else penMaxY,
            penMaxPressure = penMaxPressure,
            penMinTiltX = if (penMinTiltX == Int.MAX_VALUE) 0 else penMinTiltX,
            penMaxTiltX = if (penMaxTiltX == Int.MIN_VALUE) 0 else penMaxTiltX,
            penMinTiltY = if (penMinTiltY == Int.MAX_VALUE) 0 else penMinTiltY,
            penMaxTiltY = if (penMaxTiltY == Int.MIN_VALUE) 0 else penMaxTiltY,
            totalPenPackets = penPackets,
            sampleHoverHex = sampleHoverHex,
            sampleTipDownHex = sampleTipDownHex,
            samplePenBtn1Hex = samplePenBtn1Hex,
            samplePenBtn2Hex = samplePenBtn2Hex,
            penStageSamples = penStageSamples.toList(),
            keyCaptures = keyCaptures,
            touchStripPackets = touchStripPackets,
            touchStripMin = touchStripMin,
            touchStripMax = touchStripMax,
            unknownPacketSamples = unknownPacketSamples.toList()
        )

        finalLogText = sessionLog.toLogText()

        val outDir = getExternalFilesDir(null) ?: filesDir
        val timestampedFile = File(outDir, "h1161_capture_$fileStamp.log")
        val latestFile = File(outDir, LATEST_LOG_FILENAME)

        val savedPath = runCatching {
            timestampedFile.writeText(finalLogText)
            latestFile.writeText(finalLogText)
            latestFile.absolutePath
        }.getOrElse { err ->
            "Failed to save file: ${err.message}"
        }

        binding.wizardInstruction.text =
            "Saved .log! Pull via ADB:\nadb pull $savedPath"
        binding.wizardLiveStatus.text = "Latest file: $savedPath\nArchive: ${timestampedFile.name}"
        binding.wizardLogPreview.text = finalLogText
    }

    private fun stopReader(closeTransport: Boolean) {
        for (job in readerJobs) {
            job.cancel()
        }
        readerJobs.clear()
        if (closeTransport) {
            transport.close()
        }
    }

    private fun findHidInterfaceIndex(device: UsbDevice): Int {
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_HID) return i
        }
        return 0
    }

    companion object {
        const val LATEST_LOG_FILENAME = "h1161_capture_latest.log"
        private const val TOTAL_KEYS = 10
        private const val MAX_PEN_STAGE_SAMPLES = 20
        private const val MAX_STRIP_SAMPLES = 40
        private const val MAX_UNKNOWN_SAMPLES = 30
        private const val UI_THROTTLE_MS = 50L
        private const val STEP1_TIMEOUT_MS = 6000L
    }
}

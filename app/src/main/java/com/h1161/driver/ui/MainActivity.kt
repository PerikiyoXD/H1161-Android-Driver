package com.h1161.driver.ui

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.h1161.driver.R
import com.h1161.driver.backend.ShizukuUhidBackend
import com.h1161.driver.config.DeviceProfile
import com.h1161.driver.config.ProfileStore
import com.h1161.driver.databinding.ActivityMainBinding
import com.h1161.driver.service.TabletService
import com.h1161.driver.usb.DeviceDiscovery
import com.h1161.driver.usb.UsbTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var discovery: DeviceDiscovery
    private val shizukuBackend = ShizukuUhidBackend()
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var usbLifecycleReceiver: BroadcastReceiver? = null
    private var permissionReceiver: BroadcastReceiver? = null
    private var activeDevice: UsbDevice? = null

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == ShizukuUhidBackend.REQUEST_CODE_SHIZUKU) {
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            Toast.makeText(
                this,
                if (granted) "Shizuku permission granted." else "Shizuku permission denied.",
                Toast.LENGTH_SHORT
            ).show()
            updateDriverControls()
        }
    }

    private val shizukuBinderReceivedListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread { updateDriverControls() }
    }

    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener {
        runOnUiThread { updateDriverControls() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        discovery = DeviceDiscovery(this)
        ProfileStore(this).load()
        Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceivedListener)
        Shizuku.addBinderDeadListener(shizukuBinderDeadListener)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)

        binding.shizukuPermissionButton.setOnClickListener {
            if (!shizukuBackend.isShizukuRunning()) {
                Toast.makeText(this, "Shizuku service is not running.", Toast.LENGTH_SHORT).show()
            } else if (!shizukuBackend.hasShizukuPermission()) {
                shizukuBackend.requestShizukuPermission()
            } else {
                Toast.makeText(this, "Shizuku already permitted.", Toast.LENGTH_SHORT).show()
            }
            updateDriverControls()
        }

        binding.driverToggleButton.setOnClickListener {
            if (TabletService.driverState.value.running) {
                val stopIntent = Intent(this, TabletService::class.java).apply {
                    action = TabletService.ACTION_STOP
                }
                startService(stopIntent)
            } else {
                val dev = activeDevice
                val startIntent = Intent(this, TabletService::class.java).apply {
                    action = TabletService.ACTION_START
                    dev?.let { putExtra(TabletService.EXTRA_DEVICE_NAME, it.deviceName) }
                }
                ContextCompat.startForegroundService(this, startIntent)
            }
        }

        binding.scanButton.setOnClickListener { scanDevices("Manual scan") }
        binding.permissionButton.setOnClickListener {
            val device = activeDevice ?: return@setOnClickListener
            if (!discovery.hasPermission(device)) {
                discovery.requestPermission(device)
            } else {
                scanDevices("Permission already granted")
            }
        }
        binding.inspectButton.setOnClickListener { inspectActiveDevice() }
        binding.copyLogButton.setOnClickListener { copyLogToClipboard() }
        binding.configButton.setOnClickListener {
            startActivity(Intent(this, ConfigActivity::class.java))
        }
        binding.wizardButton.setOnClickListener {
            val intent = Intent(this, CaptureWizardActivity::class.java).apply {
                activeDevice?.let { putExtra(DiagnosticsActivity.EXTRA_DEVICE_NAME, it.deviceName) }
            }
            startActivity(intent)
        }
        binding.diagnosticsButton.setOnClickListener {
            val intent = Intent(this, DiagnosticsActivity::class.java).apply {
                activeDevice?.let { putExtra(DiagnosticsActivity.EXTRA_DEVICE_NAME, it.deviceName) }
            }
            startActivity(intent)
        }

        uiScope.launch {
            TabletService.driverState.collectLatest {
                updateDriverControls()
            }
        }
        uiScope.launch {
            ProfileStore.activeProfile.collectLatest { profile ->
                updateProfileSummary(profile)
            }
        }

        handleIntentDevice(intent)
        scanDevices("Startup")
    }

    override fun onDestroy() {
        super.onDestroy()
        Shizuku.removeBinderReceivedListener(shizukuBinderReceivedListener)
        Shizuku.removeBinderDeadListener(shizukuBinderDeadListener)
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        uiScope.cancel()
    }

    override fun onStart() {
        super.onStart()
        usbLifecycleReceiver = discovery.registerAttachDetachReceiver(
            onAttached = { device ->
                activeDevice = device ?: discovery.findPreferredDevice()
                scanDevices("USB attached: ${device?.deviceName ?: "unknown"}")
                maybeAutoStartDriver(activeDevice)
            },
            onDetached = { device ->
                if (device != null && activeDevice?.deviceName == device.deviceName) {
                    activeDevice = null
                }
                scanDevices("USB detached: ${device?.deviceName ?: "unknown"}")
            }
        )
        permissionReceiver = discovery.registerPermissionReceiver { device, granted ->
            if (device != null) {
                activeDevice = device
            }
            val resultLabel = if (granted) "Permission GRANTED" else "Permission DENIED"
            scanDevices("$resultLabel (${device?.deviceName ?: "unknown"})")
            if (granted) {
                maybeAutoStartDriver(activeDevice)
            }
        }
        updateDriverControls()
    }

    override fun onStop() {
        super.onStop()
        discovery.unregisterReceiverSafely(usbLifecycleReceiver)
        discovery.unregisterReceiverSafely(permissionReceiver)
        usbLifecycleReceiver = null
        permissionReceiver = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentDevice(intent)
        scanDevices("USB intent received")
    }

    private fun updateProfileSummary(profile: DeviceProfile) {
        val b1 = DeviceProfile.ActionPreset.fromId(profile.penB1Action).label
        val b2 = DeviceProfile.ActionPreset.fromId(profile.penB2Action).label
        val rotSuffix = if (profile.invertKeyOrder) " (K10↔K1)" else ""
        val autoLabel = if (profile.autoStartOnUsbAttach) "On" else "Off"
        binding.profileSummaryText.text =
            "Mode: ${profile.pointerMode.name.lowercase().replaceFirstChar { it.uppercase() }} · " +
                "Rotation: ${profile.rotationDegrees}°$rotSuffix · Auto-start: $autoLabel\n" +
                "Strip: ${profile.touchStripMode.label} · B1: $b1 · B2: $b2"
    }

    private fun updateDriverControls() {
        val shizukuRunning = shizukuBackend.isShizukuRunning()
        val shizukuPermitted = shizukuBackend.hasShizukuPermission()
        val driverState = TabletService.driverState.value
        val usbAttached = activeDevice != null
        val usbPermitted = activeDevice != null && discovery.hasPermission(activeDevice!!)

        binding.usbBadgeText.text = when {
            usbPermitted -> "● USB Ready"
            usbAttached -> "● USB Permission Needed"
            else -> "○ USB Waiting"
        }
        binding.usbBadgeText.setTextColor(
            ContextCompat.getColor(
                this,
                when {
                    usbPermitted -> R.color.status_ok
                    usbAttached -> R.color.status_warn
                    else -> R.color.status_idle
                }
            )
        )

        binding.shizukuBadgeText.text = when {
            shizukuPermitted -> "● Shizuku Ready"
            shizukuRunning -> "● Shizuku Permission Needed"
            else -> "○ Shizuku Stopped"
        }
        binding.shizukuBadgeText.setTextColor(
            ContextCompat.getColor(
                this,
                when {
                    shizukuPermitted -> R.color.status_ok
                    shizukuRunning -> R.color.status_warn
                    else -> R.color.status_idle
                }
            )
        )

        binding.driverStatusText.text = driverState.statusMessage
        binding.shizukuPermissionButton.isEnabled = shizukuRunning && !shizukuPermitted
        binding.driverToggleButton.isEnabled = driverState.running || (usbPermitted && shizukuPermitted)
        binding.driverToggleButton.setText(
            if (driverState.running) R.string.btn_stop_driver else R.string.btn_start_driver
        )
    }

    private fun inspectActiveDevice() {
        val device = activeDevice ?: return
        if (!discovery.hasPermission(device)) {
            Toast.makeText(this, "Grant USB permission first.", Toast.LENGTH_SHORT).show()
            return
        }
        binding.inspectButton.isEnabled = false
        binding.deviceLogText.text = "Inspecting USB & HID descriptors..."
        uiScope.launch {
            val dump = withContext(Dispatchers.IO) {
                UsbTransport(discovery.usbManager).inspectDeviceDescriptors(device)
            }
            binding.deviceLogText.text = dump
            binding.inspectButton.isEnabled = true
        }
    }

    private fun copyLogToClipboard() {
        val text = binding.deviceLogText.text?.toString().orEmpty()
        if (text.isBlank()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("H1161 USB Log", text))
        Toast.makeText(this, "Log copied to clipboard.", Toast.LENGTH_SHORT).show()
    }

    private fun handleIntentDevice(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            DeviceDiscovery.extractUsbDevice(intent)?.let { dev ->
                activeDevice = dev
                maybeAutoStartDriver(dev)
            }
        }
    }

    private fun maybeAutoStartDriver(device: UsbDevice?) {
        if (device == null || device.vendorId != DeviceDiscovery.HUION_VENDOR_ID) return
        if (!ProfileStore.activeProfile.value.autoStartOnUsbAttach) return
        if (TabletService.driverState.value.running) return

        if (!discovery.hasPermission(device)) {
            discovery.requestPermission(device)
            return
        }
        if (!shizukuBackend.hasShizukuPermission()) return

        val startIntent = Intent(this, TabletService::class.java).apply {
            action = TabletService.ACTION_START
            putExtra(TabletService.EXTRA_DEVICE_NAME, device.deviceName)
        }
        ContextCompat.startForegroundService(this, startIntent)
        Toast.makeText(this, "Auto-starting H1161 driver...", Toast.LENGTH_SHORT).show()
    }

    private fun scanDevices(reason: String) {
        val all = discovery.listAllDevices()
        val huion = discovery.findHuionDevices()
        activeDevice = huion.firstOrNull() ?: activeDevice?.takeIf { d ->
            all.any { it.deviceName == d.deviceName }
        } ?: all.firstOrNull()

        val selected = activeDevice
        val permitted = selected != null && discovery.hasPermission(selected)
        binding.permissionButton.isEnabled = selected != null && !permitted
        binding.inspectButton.isEnabled = permitted
        binding.wizardButton.isEnabled = true
        binding.diagnosticsButton.isEnabled = true

        binding.statusText.text = when {
            huion.isNotEmpty() -> {
                val dev = huion.first()
                val perm = if (discovery.hasPermission(dev)) "Permitted" else "Permission needed"
                "Huion detected (0x%04X:0x%04X) — %s".format(dev.vendorId, dev.productId, perm)
            }
            all.isNotEmpty() -> "No Huion tablet found (${all.size} other USB device(s) connected)."
            else -> getString(R.string.status_idle)
        }

        val header = "[$reason]\n"
        binding.deviceLogText.text = if (all.isEmpty()) {
            "${header}No USB devices attached."
        } else {
            header + all.joinToString("\n") { discovery.formatDescriptorSummary(it) }
        }

        updateDriverControls()
    }
}

package com.h1161.driver.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Stage 01: Discovers connected USB devices, identifies Huion H1161 hardware,
 * and observes USB attach/detach lifecycle events.
 */
class DeviceDiscovery(private val context: Context) {

    val usbManager: UsbManager =
        context.getSystemService(Context.USB_SERVICE) as UsbManager

    fun listAllDevices(): List<UsbDevice> = usbManager.deviceList.values.toList()

    fun findHuionDevices(): List<UsbDevice> =
        listAllDevices().filter { it.vendorId == HUION_VENDOR_ID }

    fun findPreferredDevice(): UsbDevice? =
        findHuionDevices().firstOrNull() ?: listAllDevices().firstOrNull()

    fun findDeviceByName(deviceName: String?): UsbDevice? {
        if (deviceName.isNullOrBlank()) return null
        return usbManager.deviceList[deviceName]
    }

    fun hasPermission(device: UsbDevice): Boolean = usbManager.hasPermission(device)

    fun requestPermission(device: UsbDevice) {
        val explicitIntent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(context.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(context, 0, explicitIntent, flags)
        usbManager.requestPermission(device, pendingIntent)
    }

    fun registerPermissionReceiver(
        onResult: (UsbDevice?, Boolean) -> Unit
    ): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != ACTION_USB_PERMISSION) return
                val device = extractUsbDevice(intent)
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                onResult(device, granted)
            }
        }
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        return receiver
    }

    fun registerAttachDetachReceiver(
        onAttached: (UsbDevice?) -> Unit,
        onDetached: (UsbDevice?) -> Unit
    ): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val device = extractUsbDevice(intent)
                when (action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED -> onAttached(device)
                    UsbManager.ACTION_USB_DEVICE_DETACHED -> onDetached(device)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        // Android 14 (API 34) requires explicit exported/not-exported flag.
        // System USB broadcasts are delivered to RECEIVER_EXPORTED receivers on API 33+.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        return receiver
    }

    fun unregisterReceiverSafely(receiver: BroadcastReceiver?) {
        if (receiver == null) return
        runCatching { context.unregisterReceiver(receiver) }
    }

    fun formatDescriptorSummary(device: UsbDevice): String = buildString {
        appendLine("Device: ${device.deviceName}")
        appendLine("  VID: 0x%04X  PID: 0x%04X".format(device.vendorId, device.productId))
        appendLine("  Product: ${device.productName ?: "unknown"} (${device.manufacturerName ?: "unknown"})")
        appendLine("  Class: ${device.deviceClass}/${device.deviceSubclass}/${device.deviceProtocol}")
        appendLine("  Permission: ${if (hasPermission(device)) "GRANTED" else "DENIED"}")
        appendLine("  Interfaces: ${device.interfaceCount}")
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            appendLine(
                "    [$i] id=${intf.id} alt=${intf.alternateSetting} " +
                    "class=${intf.interfaceClass}/${intf.interfaceSubclass}/${intf.interfaceProtocol} " +
                    "endpoints=${intf.endpointCount}"
            )
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                appendLine(
                    "      EP[$e] addr=0x%02X dir=%d type=%d maxPkt=%d interval=%d".format(
                        ep.address,
                        ep.direction,
                        ep.type,
                        ep.maxPacketSize,
                        ep.interval
                    )
                )
            }
        }
    }

    companion object {
        const val HUION_VENDOR_ID = 0x256C
        const val ACTION_USB_PERMISSION = "com.h1161.driver.USB_PERMISSION"

        fun extractUsbDevice(intent: Intent?): UsbDevice? {
            if (intent == null) return null
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
        }
    }
}

package com.h1161.driver.backend

import java.io.RandomAccessFile

/**
 * Runs inside Shizuku's privileged shell process (uid=2000, group uhid=3011).
 * Opens /dev/uhid in read/write mode, drains kernel uhid events on a daemon thread,
 * and injects native kernel Stylus, Wheel, and Keyboard HID reports.
 */
class UhidUserService : IUhidService.Stub() {

    private val writeLock = Any()

    @Volatile
    private var uhidFile: RandomAccessFile? = null

    @Volatile
    private var drainThread: Thread? = null

    @Volatile
    private var active: Boolean = false

    override fun createDevice(maxX: Int, maxY: Int, maxPressure: Int): Boolean {
        destroyDevice()
        return runCatching {
            val raf = RandomAccessFile("/dev/uhid", "rw")
            val descriptor = UhidProtocol.buildHidReportDescriptor(maxX, maxY, maxPressure)
            val createEv = UhidProtocol.buildCreate2Event(
                name = "Huion H1161 Virtual Driver",
                vendorId = 0x256C,
                productId = 0x0064,
                reportDescriptor = descriptor
            )
            synchronized(writeLock) {
                raf.write(createEv)
            }
            uhidFile = raf
            active = true
            startEventDrainThread(raf)
            true
        }.getOrElse {
            destroyDevice()
            false
        }
    }

    private fun startEventDrainThread(raf: RandomAccessFile) {
        val thread = Thread({
            val buf = ByteArray(UhidProtocol.UHID_EVENT_SIZE)
            while (active) {
                val n = runCatching { raf.read(buf) }.getOrElse { -1 }
                if (n <= 0) break
            }
        }, "uhid-event-drain").apply {
            isDaemon = true
            start()
        }
        drainThread = thread
    }

    override fun sendStylusReport(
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
        val raf = uhidFile ?: return
        val report = UhidProtocol.encodeStylusReport(
            x, y, pressure, tiltX, tiltY, inRange, tipDown, btn1, btn2
        )
        writeEvent(raf, UhidProtocol.buildInput2Event(report))
    }

    override fun sendWheelReport(wheelDelta: Int) {
        val raf = uhidFile ?: return
        val report = UhidProtocol.encodeWheelReport(wheelDelta)
        writeEvent(raf, UhidProtocol.buildInput2Event(report))
    }

    override fun sendKeyboardReport(modifiers: Int, hidKeyCode: Int) {
        val raf = uhidFile ?: return
        val report = UhidProtocol.encodeKeyboardReport(modifiers, hidKeyCode)
        writeEvent(raf, UhidProtocol.buildInput2Event(report))
    }

    private fun writeEvent(raf: RandomAccessFile, eventBytes: ByteArray) {
        synchronized(writeLock) {
            if (!active) return
            runCatching { raf.write(eventBytes) }
        }
    }

    override fun destroyDevice() {
        active = false
        val raf = uhidFile
        uhidFile = null
        if (raf != null) {
            synchronized(writeLock) {
                // Writing UHID_DESTROY wakes the blocked kernel drain thread cleanly before close().
                runCatching { raf.write(UhidProtocol.buildDestroyEvent()) }
                runCatching { raf.close() }
            }
        }
        drainThread?.interrupt()
        drainThread = null
    }

    override fun isDeviceActive(): Boolean = active
}

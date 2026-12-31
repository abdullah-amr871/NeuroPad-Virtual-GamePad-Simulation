package io.github.abdullahamr871.neuropad.usb

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConfiguration
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Parcelable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowUsbManager
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter.from

/** A USB port with simulated gamepads: what they are sent is kept, what they say is up to the test. */
object FakeUsb {
    val sent = CopyOnWriteArrayList<ByteArray>()
    val incoming = LinkedBlockingQueue<ByteArray>()
    val claimed = CopyOnWriteArrayList<Int>()
    @Volatile var refuseClaim = false
    @Volatile var refuseWrites = false
    @Volatile var permissionRequest: PendingIntent? = null

    fun reset() {
        sent.clear()
        incoming.clear()
        claimed.clear()
        refuseClaim = false
        refuseWrites = false
        permissionRequest = null
    }

    fun plug(app: Application, device: UsbDevice, allowed: Boolean = true) =
        shadowOf(app.getSystemService(Context.USB_SERVICE) as UsbManager).addOrUpdateUsbDevice(device, allowed)

    /** The user's answer to Android's "Allow NeuroPad to access ...?". */
    fun answer(app: Application, device: UsbDevice, allowed: Boolean) {
        if (allowed) plug(app, device)
        permissionRequest!!.send(
            app, 0,
            Intent().putExtra(UsbManager.EXTRA_DEVICE, device).putExtra(UsbManager.EXTRA_PERMISSION_GRANTED, allowed),
        )
    }

    private const val IN = 0x81
    private const val OUT = 0x02
    private const val INTERRUPT = 3
    private const val BULK = 2

    /** As in the report: three interfaces of the same kind with 2, 0 and 2 endpoints. */
    fun ultimateC() = device(
        0x2DC8, 0x2027, "8BitDo", "8BitDo Ultimate C Wired Controller for Xbox",
        intf(0, 0xFF, 0x47, 0xD0, endpoint(OUT, INTERRUPT), endpoint(IN, INTERRUPT)),
        intf(1, 0xFF, 0x47, 0xD0),
        intf(2, 0xFF, 0x47, 0xD0, endpoint(0x03, BULK), endpoint(0x83, BULK)),
    )

    fun xinputPad() = device(
        0x3537, 0x1015, "GameSir", "GameSir-G8 Plus",
        intf(0, 0xFF, 0x5D, 1, endpoint(IN, INTERRUPT), endpoint(OUT, INTERRUPT)),
        intf(1, 3, 0, 0, endpoint(0x84, INTERRUPT)),
    )

    fun device(vendor: Int, product: Int, maker: String, name: String, vararg interfaces: UsbInterface): UsbDevice {
        val configuration = ReflectionHelpers.callConstructor(
            UsbConfiguration::class.java, from(Int::class.java, 1), from(String::class.java, null),
            from(Int::class.java, 0), from(Int::class.java, 250),
        )
        ReflectionHelpers.setField(configuration, "mInterfaces", arrayOf<Parcelable>(*interfaces))
        val serialReader = Class.forName("android.hardware.usb.IUsbSerialReader")
        return ReflectionHelpers.callConstructor(
            UsbDevice::class.java,
            from(String::class.java, "/dev/bus/usb/001/%03d".format(product % 100)),
            from(Int::class.java, vendor), from(Int::class.java, product),
            from(Int::class.java, 0xFF), from(Int::class.java, 0x47), from(Int::class.java, 0xD0),
            from(String::class.java, maker), from(String::class.java, name), from(String::class.java, "1.00"),
            from(Array<UsbConfiguration>::class.java, arrayOf(configuration)),
            from(serialReader, ReflectionHelpers.createNullProxy(serialReader)),
            from(Boolean::class.java, false), from(Boolean::class.java, false), from(Boolean::class.java, false),
            from(Boolean::class.java, false), from(Boolean::class.java, false),
        )
    }

    fun intf(id: Int, cls: Int, sub: Int, protocol: Int, vararg endpoints: UsbEndpoint): UsbInterface {
        val intf = ReflectionHelpers.callConstructor(
            UsbInterface::class.java, from(Int::class.java, id), from(Int::class.java, 0), from(String::class.java, null),
            from(Int::class.java, cls), from(Int::class.java, sub), from(Int::class.java, protocol),
        )
        ReflectionHelpers.setField(intf, "mEndpoints", arrayOf<Parcelable>(*endpoints))
        return intf
    }

    fun endpoint(address: Int, type: Int): UsbEndpoint = ReflectionHelpers.callConstructor(
        UsbEndpoint::class.java, from(Int::class.java, address), from(Int::class.java, type),
        from(Int::class.java, 64), from(Int::class.java, 4),
    )

    @Implements(UsbManager::class)
    class Manager : ShadowUsbManager() {
        @Implementation
        fun requestPermission(device: UsbDevice, answer: PendingIntent) {
            permissionRequest = answer
        }
    }

    @Implements(UsbDeviceConnection::class)
    class Connection {
        @Implementation
        fun claimInterface(intf: UsbInterface, force: Boolean): Boolean {
            if (refuseClaim) return false
            claimed += intf.id
            return true
        }

        @Implementation
        fun releaseInterface(intf: UsbInterface): Boolean = claimed.remove(intf.id)

        @Implementation
        fun close() = Unit

        @Implementation
        fun bulkTransfer(endpoint: UsbEndpoint, buffer: ByteArray, length: Int, timeout: Int): Int {
            if (endpoint.address == OUT) {
                if (refuseWrites) return -1
                sent += buffer.copyOf(length)
                return length
            }
            val packet = incoming.poll(minOf(timeout, 20).toLong(), TimeUnit.MILLISECONDS) ?: return -1
            packet.copyInto(buffer)
            return packet.size
        }
    }
}

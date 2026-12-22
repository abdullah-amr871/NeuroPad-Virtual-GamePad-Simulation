package io.github.abdullahamr871.neuropad.usb

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build

/**
 * Rumble for GameSir pads on USB in **Android mode** (for example the G8+ MFi, 3537:0112).
 *
 * In that mode the pad has two HID interfaces: the gamepad (read by Android itself, no rumble
 * output) and a vendor interface (usage page 0xFF7A, 64-byte reports, no report ID) that takes
 * GameSir's own commands. Rumble is
 *
 *     04 <left strength> <left duration> <right strength> <right duration>, zero-padded to 64
 *
 * strength 0..255, duration in steps of about 0.25 s after which the motors stop by themselves.
 * Documented and tested from Linux in RamazanKara/nightjar#307. Only the vendor interface is
 * claimed, so Android keeps reading input from the gamepad interface.
 */
class GameSirVendorRumble private constructor(
    private val connection: UsbDeviceConnection,
    private val intf: UsbInterface,
    private val out: UsbEndpoint,
) {
    private val lock = Any()
    private var left = 0
    private var right = 0

    /** 0..255 per motor; 0/0 stops. Returns false if the pad refused the transfer. */
    fun set(left: Int, right: Int): Boolean = synchronized(lock) {
        this.left = left
        this.right = right
        send()
    }

    /** Re-sends a rumble that is still held, before the pad's own timeout stops the motors. */
    fun refresh() {
        synchronized(lock) { if (left > 0 || right > 0) send() }
    }

    private fun send(): Boolean {
        val packet = packet(left, right)
        return try {
            connection.bulkTransfer(out, packet, packet.size, TIMEOUT_MS) >= 0
        } catch (_: Exception) {
            false
        }
    }

    fun close() {
        synchronized(lock) {
            try {
                set(0, 0)
                connection.releaseInterface(intf)
            } catch (_: Exception) {
            }
            try {
                connection.close()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        const val VENDOR_GAMESIR = 0x3537
        private const val CMD_RUMBLE: Byte = 0x04
        private const val PACKET_SIZE = 64
        private const val TIMEOUT_MS = 100

        /**
         * About 2 s. The app re-sends while a rumble lasts (see [refreshIntervalMs]), and the
         * pad's own timeout stops the motors if NeuroPad dies mid-rumble.
         */
        private const val DURATION_STEPS = 8
        const val refreshIntervalMs = 1000L

        /** The 64-byte rumble command; a stopped motor gets the shortest duration. */
        fun packet(left: Int, right: Int): ByteArray {
            val packet = ByteArray(PACKET_SIZE)
            packet[0] = CMD_RUMBLE
            val l = left.coerceIn(0, 255)
            val r = right.coerceIn(0, 255)
            packet[1] = l.toByte()
            packet[2] = (if (l > 0) DURATION_STEPS else 1).toByte()
            packet[3] = r.toByte()
            packet[4] = (if (r > 0) DURATION_STEPS else 1).toByte()
            return packet
        }

        /**
         * A GameSir pad on USB with no XInput interface but a second HID interface with an
         * interrupt OUT endpoint: the layout of Android mode.
         */
        fun findVendorInterface(dev: UsbDevice): Pair<UsbInterface, UsbEndpoint>? {
            if (dev.vendorId != VENDOR_GAMESIR || UsbGamepadManager.hasXInputInterface(dev)) return null
            val hid = (0 until dev.interfaceCount).map(dev::getInterface)
                .filter { it.interfaceClass == UsbConstants.USB_CLASS_HID }
            if (hid.size < 2) return null
            // The gamepad is the first HID interface; the vendor one comes after it.
            for (intf in hid.drop(1)) {
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    if (ep.direction == UsbConstants.USB_DIR_OUT && ep.type == UsbConstants.USB_ENDPOINT_XFER_INT) {
                        return intf to ep
                    }
                }
            }
            return null
        }

        /**
         * Opens the vendor interface, or asks for USB permission (then returns null; the next
         * start works). Claiming with force detaches the kernel's HID driver from that interface only.
         */
        fun open(context: Context, dev: UsbDevice, log: (String) -> Unit): GameSirVendorRumble? {
            val (intf, out) = findVendorInterface(dev) ?: return null
            val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
            if (!manager.hasPermission(dev)) {
                log("Asking for USB permission to drive the GameSir rumble motors")
                val intent = Intent(UsbGamepadManager.ACTION_USB_PERMISSION).setPackage(context.packageName)
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                manager.requestPermission(dev, PendingIntent.getBroadcast(context, 1, intent, flags))
                return null
            }
            val connection = manager.openDevice(dev) ?: return null.also { log("Could not open the GameSir vendor interface") }
            if (!connection.claimInterface(intf, true)) {
                connection.close()
                log("Could not claim the GameSir vendor interface")
                return null
            }
            log("GameSir vendor rumble ready (interface ${intf.id}, endpoint 0x%02X)".format(out.address))
            return GameSirVendorRumble(connection, intf, out)
        }
    }
}

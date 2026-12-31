package io.github.abdullahamr871.neuropad.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import io.github.abdullahamr871.neuropad.core.GipProtocol
import io.github.abdullahamr871.neuropad.core.PadState
import io.github.abdullahamr871.neuropad.core.UsbProtocol
import io.github.abdullahamr871.neuropad.core.XInputParser
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Talks to the physical gamepad through the Android USB host API.
 *
 * The gamepad's interface is claimed with `force = true`, which detaches the kernel's own
 * `xpad` driver. That is what stops games from seeing the controller twice, and Android
 * re-attaches the driver by itself when the interface is released.
 *
 * NeuroPad 1.0 additionally tried to hide the pad by deleting `/dev/input/event*` nodes
 * that merely *looked* like a gamepad (root only). That could remove unrelated input
 * devices until the next reboot and is intentionally not part of this rewrite.
 */
class UsbGamepadManager(context: Context, private val listener: Listener) {

    interface Listener {
        fun onConnected(device: UsbDevice, name: String)
        fun onDisconnected()
        /** The gamepad is there but cannot be used over USB. [denied]: the user did not allow it. */
        fun onUnavailable(reason: String, denied: Boolean)
        /** Called on the polling thread for every report of the pad; [state] is null when it made no sense. */
        fun onPacket(state: PadState?, data: ByteArray, length: Int)
        fun onMessage(message: String)
    }

    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val lock = Any()

    private var device: UsbDevice? = null
    private var connection: UsbDeviceConnection? = null
    private var usbInterface: UsbInterface? = null
    private var endpointIn: UsbEndpoint? = null
    private var endpointOut: UsbEndpoint? = null
    /** Set while the connected pad speaks the Xbox One / Series protocol. */
    @Volatile private var gip: GipProtocol? = null
    private var pollThread: Thread? = null
    @Volatile private var polling = false
    private var registered = false

    // How rumble reaches the pad. Some phones refuse bulkTransfer() on the pad's interrupt
    // OUT endpoint; UsbRequest is Android's documented way for interrupt endpoints.
    @Volatile private var useRequest = false
    @Volatile private var writeFailures = 0
    @Volatile private var reportedNoEndpoint = false
    /** Kinds of messages already logged; only used by the polling thread. */
    private val seenMessages = HashSet<Byte>()

    val isConnected: Boolean get() = synchronized(lock) { connection != null }

    /** True when the connected pad has an OUT endpoint to send rumble to. */
    val hasRumbleEndpoint: Boolean get() = synchronized(lock) { connection != null && endpointOut != null }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val dev: UsbDevice? = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    // The extra can be missing on some builds; fall back to a fresh scan.
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) ||
                        (dev != null && usbManager.hasPermission(dev))
                    if (granted) {
                        if (dev != null) connect(dev) else scanAndConnect()
                    } else {
                        unavailable("USB permission denied", denied = true)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED ->
                    if (dev != null && isCompatible(dev) && !isConnected) {
                        if (usbManager.hasPermission(dev)) connect(dev) else requestPermission(dev)
                    }
                UsbManager.ACTION_USB_DEVICE_DETACHED ->
                    if (dev != null && dev.deviceId == synchronized(lock) { device?.deviceId }) {
                        listener.onMessage("Gamepad unplugged")
                        disconnect()
                    }
            }
        }
    }

    fun register() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        // All three broadcasts come from the system (the permission result through our own
        // package-scoped PendingIntent), so the receiver does not need to be exported.
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        registered = true
    }

    fun unregister() {
        if (!registered) return
        try {
            appContext.unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
        registered = false
    }

    /** Looks for a compatible pad that is already plugged in. */
    fun scanAndConnect() {
        if (isConnected) return
        val devices = usbManager.deviceList.values
        listener.onMessage("Scanning ${devices.size} USB device(s)")
        for (dev in devices) {
            listener.onMessage(
                "Found ${dev.productName ?: "unknown"} VID=0x%04X PID=0x%04X".format(dev.vendorId, dev.productId),
            )
            if (isCompatible(dev)) {
                if (usbManager.hasPermission(dev)) connect(dev) else requestPermission(dev)
                return
            }
        }
        listener.onMessage("No compatible gamepad found. Plug it in and it will be picked up.")
    }

    private fun requestPermission(dev: UsbDevice) {
        listener.onMessage("Asking for USB permission")
        // Explicit (package-scoped) intent: Android 14 rejects a mutable PendingIntent that
        // wraps an implicit intent, which is what 1.0 created here.
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(appContext.packageName)
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        usbManager.requestPermission(dev, PendingIntent.getBroadcast(appContext, 0, intent, flags))
    }

    private fun unavailable(reason: String, denied: Boolean = false) {
        listener.onMessage(reason)
        listener.onUnavailable(reason, denied)
    }

    private fun connect(dev: UsbDevice) {
        val problem = synchronized(lock) {
            if (connection != null) return
            val conn = try {
                usbManager.openDevice(dev)
            } catch (e: Exception) {
                null
            }
            val picked = pickInterface(dev)
            when {
                conn == null -> "Could not open the USB device"
                picked == null -> {
                    conn.close()
                    "The device has no usable input endpoint"
                }
                !conn.claimInterface(picked.first, true) -> {
                    conn.close()
                    "Could not claim the gamepad's USB interface"
                }
                else -> {
                    device = dev
                    connection = conn
                    usbInterface = picked.first
                    endpointIn = picked.second
                    endpointOut = picked.third
                    gip = if (protocol(dev) == UsbProtocol.GIP) GipProtocol(dev.vendorId, dev.productId) else null
                    null
                }
            }
        }
        if (problem != null) {
            unavailable(problem)
            return
        }
        val name = displayName(dev)
        listener.onMessage("Connected to $name" + if (endpointOut == null) " (no rumble endpoint)" else "")
        useRequest = false
        writeFailures = 0
        reportedNoEndpoint = false
        val xboxOne = gip
        if (xboxOne != null) {
            // Without these it would never report a button, so it goes back to Android if it refuses them.
            if (!xboxOne.startPackets().all { packet -> (1..START_ATTEMPTS).any { writeOut(packet) } }) {
                close()
                unavailable("The gamepad did not accept the start-up commands")
                return
            }
            listener.onMessage("Gamepad initialised")
        } else if (endpointOut != null) {
            // Same start-up command as the kernel's xpad driver; harmless for pads that do not need it.
            listener.onMessage(if (writeOut(XInputParser.ledPacket())) "Gamepad initialised" else "Gamepad did not accept the start-up command")
        }
        listener.onConnected(dev, name)
        startPolling()
    }

    /**
     * Prefers the XInput control interface (vendor class 0xFF, subclass 0x5D, protocol 1), then
     * the data interface of an Xbox One / Series pad. Otherwise falls back to the first interface
     * that has an IN endpoint; 1.0 took the *last* interface with any endpoint, which on composite
     * devices is rarely the gamepad.
     */
    private fun pickInterface(dev: UsbDevice): Triple<UsbInterface, UsbEndpoint, UsbEndpoint?>? {
        if (protocol(dev) == UsbProtocol.GIP) return gipInterface(dev)
        var fallback: Triple<UsbInterface, UsbEndpoint, UsbEndpoint?>? = null
        for (i in 0 until dev.interfaceCount) {
            val intf = dev.getInterface(i)
            var epIn: UsbEndpoint? = null
            var epOut: UsbEndpoint? = null
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                if (ep.type != UsbConstants.USB_ENDPOINT_XFER_INT && ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
                if (ep.direction == UsbConstants.USB_DIR_IN) {
                    if (epIn == null) epIn = ep
                } else if (epOut == null) {
                    epOut = ep
                }
            }
            if (epIn == null) continue
            val candidate = Triple(intf, epIn, epOut)
            val isXInput = intf.interfaceClass == 0xFF && intf.interfaceSubclass == XINPUT_SUBCLASS &&
                intf.interfaceProtocol == 1
            if (isXInput) return candidate
            if (fallback == null) fallback = candidate
        }
        return fallback
    }

    private fun startPolling() {
        polling = true
        pollThread = thread(name = "NeuroPad-USB", priority = Thread.MAX_PRIORITY) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val conn = synchronized(lock) { connection }
            val ep = synchronized(lock) { endpointIn }
            if (conn == null || ep == null) return@thread
            val buffer = ByteArray(maxOf(ep.maxPacketSize, 64))
            while (polling) {
                val n = try {
                    conn.bulkTransfer(ep, buffer, buffer.size, 100)
                } catch (e: Exception) {
                    -1
                }
                if (n > 0) {
                    onReceived(buffer, n)
                } else if (n < 0 && polling) {
                    // Timeout (the pad only reports changes) or error; either way do not spin.
                    try {
                        Thread.sleep(1)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }
    }

    private fun onReceived(buffer: ByteArray, length: Int) {
        val xboxOne = gip
        if (xboxOne == null) {
            listener.onPacket(XInputParser.parse(buffer, length), buffer, length)
            return
        }
        val state = xboxOne.receive(buffer, length) { writeOut(it) }
        if (state != null) {
            listener.onPacket(state, buffer, length)
        } else if (seenMessages.add(buffer[0])) {
            // Not input, but the only sign of life of a pad that does not start: once per kind, for the
            // report. Without the contents, which can include the id of this very gamepad.
            listener.onMessage("Gamepad sent message type 0x%02X (%d bytes)".format(buffer[0], length))
        }
    }

    /** Drives the two rumble motors of the physical pad (0..255 each). */
    fun writeRumble(left: Int, right: Int): Boolean {
        val hasEndpoint = synchronized(lock) { connection != null && endpointOut != null }
        if (!hasEndpoint) {
            if (synchronized(lock) { connection != null } && !reportedNoEndpoint) {
                reportedNoEndpoint = true
                listener.onMessage("This gamepad offers no rumble endpoint in its current mode. Set its mode switch to Xbox / XInput.")
            }
            return false
        }
        return writeOut(gip?.rumblePacket(left, right) ?: XInputParser.rumblePacket(left, right))
    }

    /** Sends one packet to the pad's OUT endpoint; tries both transfer methods before giving up. */
    private fun writeOut(packet: ByteArray): Boolean {
        val conn: UsbDeviceConnection
        val ep: UsbEndpoint
        synchronized(lock) {
            conn = connection ?: return false
            ep = endpointOut ?: return false
        }
        if (!useRequest) {
            val sent = try {
                synchronized(conn) { conn.bulkTransfer(ep, packet, packet.size, WRITE_TIMEOUT_MS) }
            } catch (_: Exception) {
                -1
            }
            if (sent >= 0) {
                writeFailures = 0
                return true
            }
        }
        if (sendWithRequest(conn, ep, packet)) {
            if (!useRequest) {
                useRequest = true
                listener.onMessage("Rumble now sent with USB requests (bulk transfer was refused)")
            }
            writeFailures = 0
            return true
        }
        val failures = ++writeFailures
        if (failures == 1 || failures % 100 == 0) {
            listener.onMessage("The gamepad did not accept a rumble command ($failures failed so far)")
        }
        return false
    }

    private fun sendWithRequest(conn: UsbDeviceConnection, ep: UsbEndpoint, packet: ByteArray): Boolean {
        // Waiting with a time limit needs Android 8. Without one, a gamepad that never answers would block us.
        if (Build.VERSION.SDK_INT < 26) return false
        val request = UsbRequest()
        return try {
            if (!request.initialize(conn, ep)) return false
            if (!request.queue(ByteBuffer.wrap(packet))) return false
            // Only this request is ever queued on the connection; input is read with bulkTransfer.
            synchronized(conn) { conn.requestWait(WRITE_TIMEOUT_MS.toLong()) } != null
        } catch (_: Exception) {
            false
        } finally {
            try {
                request.cancel()
            } catch (_: Exception) {
            }
            try {
                request.close()
            } catch (_: Exception) {
            }
        }
    }

    fun disconnect() {
        if (close()) listener.onDisconnected()
    }

    /** @return true when a pad was connected. */
    private fun close(): Boolean {
        val wasConnected: Boolean
        polling = false
        val t = pollThread
        pollThread = null
        if (t != null && t !== Thread.currentThread()) {
            try {
                t.join(400)
            } catch (_: InterruptedException) {
            }
        }
        synchronized(lock) {
            wasConnected = connection != null
            try {
                usbInterface?.let { connection?.releaseInterface(it) }
            } catch (_: Exception) {
            }
            try {
                connection?.close()
            } catch (_: Exception) {
            }
            connection = null
            usbInterface = null
            endpointIn = null
            endpointOut = null
            device = null
            gip = null
        }
        return wasConnected
    }

    companion object {
        const val ACTION_USB_PERMISSION = "io.github.abdullahamr871.neuropad.USB_PERMISSION"
        private const val XINPUT_SUBCLASS = 0x5D
        private const val WRITE_TIMEOUT_MS = 100
        private const val START_ATTEMPTS = 3

        /** Vendors whose pads are known to speak XInput (Microsoft, GameSir, Logitech, ...). */
        private val KNOWN_VENDORS = setOf(
            0x045E, 0x3537, 0x046D, 0x0738, 0x0E6F, 0x24C6, 0x0F0D, 0x1532, 0x1038, 0x044F,
            0x2DC8, 0x146B, 0x1206, 0x2F24,
        )
        private const val VENDOR_GAMESIR = 0x3537
        private val NAME_HINTS = listOf("xbox", "360", "controller", "gamepad", "2.4g")

        fun displayName(dev: UsbDevice): String =
            listOfNotNull(dev.manufacturerNameOrNull(), dev.productNameOrNull())
                .joinToString(" ").ifBlank { "Gamepad" }

        private fun UsbDevice.productNameOrNull(): String? = try {
            productName?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }

        private fun UsbDevice.manufacturerNameOrNull(): String? = try {
            manufacturerName?.trim()?.takeIf { it.isNotEmpty() && productName?.contains(it, true) != true }
        } catch (_: Exception) {
            null
        }

        /**
         * Acceptance rules, in order: an interface NeuroPad has a protocol for, a GameSir device,
         * a known gamepad vendor, or a telling product name.
         *
         * 1.0 accepted *any* device from the vendor list, so a Logitech or Razer mouse was
         * treated as a gamepad and had its interface claimed. Vendors that also make other
         * peripherals now need a vendor-specific interface, and hubs are never accepted.
         */
        fun isCompatible(dev: UsbDevice): Boolean {
            if (dev.deviceClass == UsbConstants.USB_CLASS_HUB) return false
            if (protocol(dev) != null) return true
            val hasVendorInterface = (0 until dev.interfaceCount).any { dev.getInterface(it).interfaceClass == 0xFF }
            val product = (dev.productNameOrNull() ?: "").lowercase(Locale.ROOT)
            val maker = try {
                (dev.manufacturerName ?: "").lowercase(Locale.ROOT)
            } catch (_: Exception) {
                ""
            }
            if (dev.vendorId == VENDOR_GAMESIR || "gamesir" in maker || "gamesir" in product || "g8" in product) {
                return true
            }
            if (dev.vendorId in KNOWN_VENDORS && hasVendorInterface) return true
            return NAME_HINTS.any { it in product } || "xbox" in maker
        }

        /** Vendors whose pads usually have an XInput (Xbox) mode, so a pad of theirs without one is in another mode. */
        fun hasXInputMode(dev: UsbDevice): Boolean = dev.vendorId in KNOWN_VENDORS

        const val VENDOR_NINTENDO = 0x057E
        const val PID_SWITCH_PRO = 0x2009

        /** How NeuroPad can talk to the device over USB, or null when it cannot. XInput comes first. */
        fun protocol(dev: UsbDevice): UsbProtocol? = when {
            (0 until dev.interfaceCount).any { protocolOf(dev.getInterface(it)) == UsbProtocol.XINPUT } -> UsbProtocol.XINPUT
            gipInterface(dev) != null -> UsbProtocol.GIP
            else -> null
        }

        private fun protocolOf(intf: UsbInterface) =
            UsbProtocol.of(intf.interfaceClass, intf.interfaceSubclass, intf.interfaceProtocol)

        /**
         * An Xbox One / Series pad has up to three interfaces of the same kind: the pad itself, its
         * headset socket and one for updates. Only the first has an interrupt endpoint each way.
         */
        private fun gipInterface(dev: UsbDevice): Triple<UsbInterface, UsbEndpoint, UsbEndpoint?>? {
            for (i in 0 until dev.interfaceCount) {
                val intf = dev.getInterface(i)
                if (protocolOf(intf) != UsbProtocol.GIP) continue
                val endpoints = (0 until intf.endpointCount).map(intf::getEndpoint)
                    .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_INT }
                val epIn = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_IN } ?: continue
                val epOut = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT } ?: continue
                return Triple(intf, epIn, epOut)
            }
            return null
        }

        /**
         * The name to show for a pad that Android drives: the one on its USB plug if it is on a cable.
         * Android's driver calls every pad it has no entry for "Generic X-Box pad".
         */
        fun nameFor(usbPad: UsbDevice?, androidName: String, vendorId: Int, productId: Int): String =
            if (usbPad != null && usbPad.vendorId == vendorId && usbPad.productId == productId) displayName(usbPad)
            else androidName

        fun findCompatible(context: Context): UsbDevice? {
            val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
            return manager.deviceList.values.firstOrNull(::isCompatible)
        }
    }
}

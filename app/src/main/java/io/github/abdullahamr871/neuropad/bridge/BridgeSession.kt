package io.github.abdullahamr871.neuropad.bridge

import android.content.Context
import android.hardware.usb.UsbDevice
import android.util.Log
import io.github.abdullahamr871.neuropad.adb.AdbConnectionManager
import io.github.abdullahamr871.neuropad.adb.PhoneVirtualPcHost
import io.github.abdullahamr871.neuropad.core.ButtonLayout
import io.github.abdullahamr871.neuropad.core.EmulationProfile
import io.github.abdullahamr871.neuropad.core.EvdevMapper
import io.github.abdullahamr871.neuropad.core.HapticSplitter
import io.github.abdullahamr871.neuropad.core.HidProtocol
import io.github.abdullahamr871.neuropad.core.PadState
import io.github.abdullahamr871.neuropad.core.ReportBuilder
import io.github.abdullahamr871.neuropad.core.RumbleParser
import io.github.abdullahamr871.neuropad.core.UsbProtocol
import io.github.abdullahamr871.neuropad.haptics.PhoneRumble
import io.github.abdullahamr871.neuropad.haptics.PhoneVibrationMirror
import io.github.abdullahamr871.neuropad.input.InputGamepads
import io.github.abdullahamr871.neuropad.usb.UsbGamepadManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * One run of the bridge:
 *
 *     USB gamepad --XInput--> [this class] --JSON--> uinput_proto --/dev/uhid--> Android
 *     USB gamepad <--rumble-- [this class] <--JSON-- uinput_proto <--output reports-- games
 *
 * A Bluetooth (or USB HID) controller, which Android drives itself, is read by the driver
 * from /dev/input instead and its events come back over the same pipe:
 *
 *     controller --/dev/input--> uinput_proto --JSON--> [this class] --JSON--> uinput_proto
 *
 * @param onLost called once if the session dies on its own (driver pipe closed).
 */
class BridgeSession(
    private val context: Context,
    private val settings: Settings,
    private val onLost: (reason: String) -> Unit,
    /** Called once when the gamepad is unplugged while the session is running. */
    private val onGamepadGone: () -> Unit,
    private val shell: Shell = Shell(context, settings.accessMode == AccessMode.ROOT),
) : UsbGamepadManager.Listener {

    val profile: EmulationProfile = settings.profile
    private val usb = UsbGamepadManager(context, this)
    private val splitter = HapticSplitter()
    @Volatile private var builder = newBuilder()
    @Volatile private var gain = settings.rumbleGain
    @Volatile private var rumbleTimeoutMs = settings.rumbleTimeoutMs
    @Volatile private var minPulseMs = settings.minPulseMs
    @Volatile private var muteSystem = settings.muteSystemHaptics
    @Volatile private var swapMotors = settings.swapMotors
    private val phoneRumble = PhoneRumble(context)
    @Volatile private var phoneRumbleOn = false

    // Controller-rumble state (guarded by rumbleLock).
    private val rumbleLock = Any()
    private var nativeActive = false
    private var pulseStartNanos = 0L
    private var delayedStop: ScheduledFuture<*>? = null
    private var systemCallerAtNanos = 0L
    private var held: IntArray? = null
    private var heldAtNanos = 0L

    @Volatile private var process: ShellProcess? = null
    @Volatile private var stdin: OutputStream? = null
    private val writeLock = Any()
    @Volatile private var mirror: PhoneVibrationMirror? = null
    private val scheduler = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "NeuroPad-Watchdog") }
    private var watchdog: ScheduledFuture<*>? = null

    /** Set by [stop], which can come from another thread while [start] is still busy. */
    @Volatile private var stopping = false
    private val stopLock = Any()
    @Volatile private var lostReported = false
    @Volatile private var registered = false

    @Volatile private var ready = CountDownLatch(1)
    private val registeredLatch = CountDownLatch(1)
    /** Set when the daemon itself reported a fatal problem. */
    @Volatile private var daemonError: String? = null
    @Volatile private var greeted = false
    @Volatile private var exitedEarly = false
    private val strayOutput = StringBuilder()

    // Controllers read through /dev/input (Bluetooth, USB HID).
    private enum class Source { NONE, USB, INPUT }
    @Volatile private var source = Source.NONE
    /** The pad on the cable, while Android can still take over if USB does not work out. */
    @Volatile private var androidFallback: UsbDevice? = null
    private class Candidate(val path: String, val name: String, val vendorId: Int, val productId: Int, val bus: Int)
    private val candidates = mutableListOf<Candidate>()
    @Volatile private var scanLatch = CountDownLatch(1)
    @Volatile private var openLatch = CountDownLatch(1)
    @Volatile private var mapper: EvdevMapper? = null
    @Volatile private var inputHasRumble = false
    @Volatile private var inputOpenError: String? = null
    private var reportedNoInputRumble = false
    /** Set when the kernel refused a force-feedback effect (EVIOCSFF); the pipe write alone says nothing. */
    @Volatile private var inputRumbleFailed = false

    // Statistics, published to the UI at most ten times a second.
    private var usbPackets = 0L
    private var reportsSent = 0L
    private var rumbleReports = 0L
    private var latencyMs = 0f
    private var lastPublishNanos = 0L
    private var lastRaw = ""
    @Volatile private var lastOutput = ""

    private fun newBuilder() = ReportBuilder(
        settings.profile,
        ButtonLayout.of(settings.layoutMode, settings.customMapping()),
        settings.homeCombo,
    )

    /** Blocking; call from a worker thread. Throws with a user-readable message on failure. */
    fun start() {
        try {
            open()
        } finally {
            // Turned off meanwhile: what was opened after stop() had cleaned up would stay behind,
            // a virtual controller without a gamepad.
            if (stopping) release()
        }
    }

    private fun open() {
        BridgeState.resetSession()
        applyHapticSettings()

        if (!shell.root) {
            step("Connecting to ADB")
            connectAdb()
        } else {
            step("Requesting root")
            if (!shell.isRootGranted()) throw IllegalStateException("Root access was denied.")
        }

        step("Checking the driver")
        BridgeState.log("Bridge", DaemonInstaller.ensureInstalled(context, shell))
        // A daemon left behind by a crash would keep a second virtual controller alive.
        try {
            shell.run("killall uinput_proto 2>/dev/null", 3000)
        } catch (_: Exception) {
        }

        step("Starting the driver")
        var raw = true
        if (!launchDaemon(raw = true) && daemonError == null && !shell.root) {
            // adbd without the raw exec service, or a 1.0 daemon that prints no greeting:
            // retry over the terminal-backed transport that 1.0 used.
            closeProcess()
            raw = false
            launchDaemon(raw = false)
        }
        daemonError?.let { throw IllegalStateException(it) }
        if (!greeted && exitedEarly) throw IllegalStateException(explainSilentExit())
        if (!greeted) BridgeState.log("Bridge", "Driver sent no greeting, assuming a 1.0 driver")

        step("Creating ${profile.shortLabel} controller")
        write(HidProtocol.register(profile, VIRTUAL_UNIQ))
        val confirmed = registeredLatch.await(if (greeted) 3000 else 1200, TimeUnit.MILLISECONDS)
        daemonError?.let { throw IllegalStateException(it) }
        if (stopping) throw turnedOff()
        if (exitedEarly) throw IllegalStateException(explainSilentExit())
        if (greeted && !confirmed) throw IllegalStateException("The driver did not confirm the virtual controller.")
        registered = true

        // Always runs: besides the optional fallback it tells us who asked for a vibration.
        mirror = PhoneVibrationMirror(
            shell, raw, context.packageName, splitter,
            replayEffects = settings.phoneVibrationFallback,
            onCaller = ::onVibrationCaller,
        ) { l, r -> applyRumble(l, r, RumbleSource.PHONE_VIBRATION) }.also { it.start() }

        // The raw USB path only understands the two Xbox protocols. A USB pad in HID mode that merely
        // has a gamepad-like name goes through /dev/input like a Bluetooth pad, when Android sees it.
        val usbPad = UsbGamepadManager.findCompatible(context)
        val protocol = usbPad?.let(UsbGamepadManager::protocol)
        val androidPad = InputGamepads.first(context)
        when {
            protocol != null -> {
                source = Source.USB
                // Up to 3.0.1 these were always read through Android.
                if (protocol == UsbProtocol.GIP) androidFallback = usbPad
                BridgeState.inputPath.value = protocol.label
                usb.register()
                usb.scanAndConnect()
            }
            androidPad != null -> {
                step("Opening the gamepad")
                openInputController(usbPad)
                BridgeState.inputPath.value = ANDROID_INPUT
                if (usbPad != null && UsbGamepadManager.hasXInputMode(usbPad) && !inputHasRumble) {
                    // A pad on a cable that is not in XInput mode, such as a GameSir G8+ MFi
                    // left in Android / HID mode: input works, rumble needs XInput mode.
                    BridgeState.padNote.value = "Your gamepad is in Android mode, which has no rumble. " +
                        "Switch it to Xbox (XInput) mode with its mode button or key combination, then reconnect it."
                    BridgeState.log("Bridge", "${UsbGamepadManager.displayName(usbPad)} is not in XInput mode")
                }
            }
            usbPad != null -> {
                // 2.1.2 and earlier read such a pad as XInput anyway, and no input worked.
                throw IllegalStateException(unreadableUsbPad(usbPad))
            }
            else -> {
                step("Opening the gamepad")
                openInputController()
                BridgeState.inputPath.value = ANDROID_INPUT
            }
        }
        publish(BridgeStatus.Running(profile.deviceName))
        BridgeState.log("Bridge", "Virtual ${profile.label} is live")
    }

    /**
     * Asks the driver for the controllers Android sees and reads one of them exclusively.
     * Exclusive access (EVIOCGRAB) also takes the pad away from Android, so games only see
     * the virtual controller and no press arrives twice.
     *
     * @param usbPad the gamepad on the cable, if there is one.
     * @param only take that one, not another controller that is connected as well.
     */
    private fun openInputController(usbPad: UsbDevice? = null, only: Boolean = false) {
        synchronized(candidates) { candidates.clear() }
        scanLatch = CountDownLatch(1)
        write(HidProtocol.EVDEV_SCAN)
        scanLatch.await(3000, TimeUnit.MILLISECONDS)
        val found = synchronized(candidates) { candidates.toList() }
            .filter { !only || usbPad == null || it.vendorId == usbPad.vendorId && it.productId == usbPad.productId }
        if (found.isEmpty()) {
            throw IllegalStateException(
                if (greeted) "No gamepad found. Connect it by USB or Bluetooth, then try again."
                else "The driver on this device is too old for this gamepad. Reinstall the app, then try again.",
            )
        }
        // Prefer the controller Android lists first (the one shown on the Home screen).
        val wanted = InputGamepads.first(context)
        val pick = found.firstOrNull { wanted != null && it.name == wanted.name && it.vendorId == wanted.vendorId } ?: found.first()
        BridgeState.log("Bridge", "Found ${found.size} controller(s), using ${pick.name} (${busName(pick.bus)})")

        inputOpenError = null
        openLatch = CountDownLatch(1)
        write(HidProtocol.evdevOpen(pick.path))
        openLatch.await(3000, TimeUnit.MILLISECONDS)
        inputOpenError?.let { throw IllegalStateException("Could not read ${pick.name}: $it") }
        if (mapper == null) throw IllegalStateException("The driver did not open ${pick.name}.")
        source = Source.INPUT
        BridgeState.usbDeviceName.value = UsbGamepadManager.nameFor(usbPad, pick.name, pick.vendorId, pick.productId)
        if (!inputHasRumble && pick.bus == BUS_USB) BridgeState.padNote.value = NO_RUMBLE_ON_CABLE
    }

    /**
     * Reads a pad that is out of reach over USB the way NeuroPad did up to 3.0.1: its buttons work,
     * its rumble does not. The session goes on either way; starting over would only ask for the
     * refused access again.
     */
    private fun readThroughAndroid(usbPad: UsbDevice, reason: String, denied: Boolean) {
        usb.unregister()
        val way = if (denied) "Turn NeuroPad off and on again, and allow the USB access." else "Reconnect it and turn NeuroPad on again."
        try {
            // Given back over USB, the pad needs a moment to show up in Android again.
            var attempts = if (denied) 1 else GIVEN_BACK_ATTEMPTS
            while (true) {
                try {
                    openInputController(usbPad, only = true)
                    break
                } catch (e: IllegalStateException) {
                    if (stopping || --attempts == 0) throw e
                    Thread.sleep(GIVEN_BACK_WAIT_MS)
                }
            }
        } catch (e: Exception) {
            if (stopping) return
            BridgeState.log("Bridge", "Android does not offer the gamepad either: ${e.message}")
            BridgeState.padNote.value =
                (if (denied) "NeuroPad cannot read this gamepad without USB access. " else "This gamepad did not answer over USB. ") + way
            return
        }
        BridgeState.inputPath.value = ANDROID_INPUT
        BridgeState.log("Bridge", "Reading the gamepad through Android, without rumble ($reason)")
        if (!inputHasRumble) {
            BridgeState.padNote.value =
                (if (denied) "Without USB access this gamepad has no rumble. " else "This gamepad did not answer over USB, so it has no rumble. ") + way
        }
    }

    private fun unreadableUsbPad(dev: UsbDevice): String {
        val name = UsbGamepadManager.displayName(dev)
        val ids = "%04X:%04X".format(dev.vendorId, dev.productId)
        return if (dev.vendorId == UsbGamepadManager.VENDOR_NINTENDO && dev.productId == UsbGamepadManager.PID_SWITCH_PRO) {
            "The Switch Pro Controller needs a Switch controller driver that this device's system does not have. " +
                "Try it over Bluetooth; wired support without that driver is planned."
        } else {
            "$name ($ids) is connected in a mode NeuroPad can't read yet. If it has a mode switch, set it to " +
                "XInput / Xbox (X) mode and reconnect it. Otherwise please send the report from Settings > Something not working?, " +
                "so support can be added."
        }
    }

    private fun busName(bus: Int) = when (bus) {
        BUS_BLUETOOTH -> "Bluetooth"
        BUS_USB -> "USB"
        else -> "bus $bus"
    }

    private fun onInputOpened(obj: JSONObject) {
        val abs = obj.optJSONArray("abs")
        val absInfo = IntArray(abs?.length() ?: 0) { abs!!.optInt(it) }
        mapper = EvdevMapper(absInfo, obj.optInt("vid"))
        inputHasRumble = obj.optInt("ff") == 1
        BridgeState.padRumble.value = inputHasRumble
        val name = obj.optString("name")
        if (obj.optInt("grabbed") != 1) {
            BridgeState.log("Bridge", "Android did not give up $name, so games may see it next to the virtual controller")
        }
        BridgeState.log("Bridge", "Reading $name" + if (inputHasRumble) "" else " (it offers no rumble to Android)")
        openLatch.countDown()
    }

    private fun onInputEvents(obj: JSONObject) {
        val m = mapper ?: return
        val e = obj.optJSONArray("e") ?: return
        val t0 = System.nanoTime()
        val events = IntArray(e.length()) { e.optInt(it) }
        usbPackets++
        onState(m.apply(events), t0) {
            buildString(48) {
                var i = 0
                while (i + 2 < events.size && length < 40) {
                    append(if (events[i] == EvdevMapper.EV_KEY) "K" else "A")
                    append(Integer.toHexString(events[i + 1])).append('=').append(events[i + 2]).append(' ')
                    i += 3
                }
            }.trim()
        }
    }

    private fun onInputLost() {
        mapper = null
        BridgeState.log("Bridge", "The gamepad disconnected")
        onDisconnected()
    }

    private fun step(text: String) {
        publish(BridgeStatus.Starting(text))
        BridgeState.log("Bridge", text)
    }

    /** Shows how far the start is, or ends it when NeuroPad was turned off in the meantime. */
    private fun publish(status: BridgeStatus) = synchronized(stopLock) {
        if (stopping) throw turnedOff()
        BridgeState.status.value = status
    }

    private fun turnedOff() = IllegalStateException("Turned off while starting")

    private fun connectAdb() {
        val manager = AdbConnectionManager.get(context)
        if (manager.isConnected) {
            if (BridgeState.adb.value !is AdbStatus.Connected) {
                BridgeState.adb.value = AdbStatus.Connected(manager.port)
            }
            return
        }
        BridgeState.adb.value = AdbStatus.Connecting
        // Same default as 1.0: without a known port, try the classic tcpip port.
        val ports = PhoneVirtualPcHost.openLinks(settings).ifEmpty { listOf(settings.adbPort.takeIf { it > 0 } ?: 5555) }
        var reason = ""
        for (port in ports) {
            try {
                if (!manager.connect(AdbConnectionManager.LOOPBACK, port)) throw IllegalStateException("refused")
                BridgeState.adb.value = AdbStatus.Connected(port)
                return
            } catch (e: Throwable) {
                reason = e.message ?: e.javaClass.simpleName
                BridgeState.log("Bridge", "Port $port did not connect: $reason")
            }
        }
        BridgeState.adb.value = AdbStatus.Failed(reason)
        throw IllegalStateException("The connection is closed. Tap Connection to connect again.")
    }

    /** @return true when the daemon greeted us (2.x), false on silence, exit or error. */
    private fun launchDaemon(raw: Boolean): Boolean {
        ready = CountDownLatch(1)
        greeted = false
        exitedEarly = false
        synchronized(strayOutput) { strayOutput.setLength(0) }
        val p = try {
            shell.spawn("${DaemonInstaller.PATH} -", raw)
        } catch (e: Exception) {
            BridgeState.log("Bridge", "Could not open a ${if (raw) "raw" else "terminal"} channel: ${e.message}")
            exitedEarly = true
            return false
        }
        process = p
        stdin = p.stdin
        thread(name = "NeuroPad-HID-Reader", priority = Thread.MAX_PRIORITY) { readLoop(p) }
        ready.await(1500, TimeUnit.MILLISECONDS)
        return greeted && daemonError == null
    }

    private fun explainSilentExit(): String {
        val stray = synchronized(strayOutput) { strayOutput.toString() }.trim()
        val lower = stray.lowercase()
        return when {
            "not found" in lower || "no such file" in lower ->
                "The driver is not installed on this device. Run the PC installer once."
            "denied" in lower || "inaccessible" in lower || "not executable" in lower ->
                "Android refused to run the driver (${stray.take(80)})."
            stray.isNotEmpty() -> "The driver stopped right away (${stray.take(80)})."
            else -> "The driver stopped right away."
        }
    }

    private fun readLoop(p: ShellProcess) {
        val splitter = HidProtocol.ObjectSplitter(::onDaemonEvent)
        val buf = CharArray(2048)
        try {
            val reader = InputStreamReader(p.stdout, Charsets.UTF_8)
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                if (!registered) synchronized(strayOutput) {
                    if (strayOutput.length < 600) strayOutput.append(buf, 0, n)
                }
                splitter.feed(buf, n)
            }
        } catch (_: Exception) {
        }
        if (p !== process) return // replaced or closed on purpose
        if (registered) {
            reportLost("The connection to the driver was lost.")
        } else {
            exitedEarly = true
            ready.countDown()
            registeredLatch.countDown()
        }
    }

    private fun onDaemonEvent(json: String) {
        val obj = try {
            JSONObject(json)
        } catch (_: Exception) {
            return
        }
        when (obj.optString("event")) {
            "ready" -> {
                BridgeState.daemonVersion.value = obj.optString("version", "?")
                greeted = true
                ready.countDown()
            }
            "registered" -> registeredLatch.countDown()
            "evdev_device" -> synchronized(candidates) {
                candidates += Candidate(
                    obj.optString("path"), obj.optString("name"),
                    obj.optInt("vid"), obj.optInt("pid"), obj.optInt("bus"),
                )
            }
            "evdev_scan_done" -> scanLatch.countDown()
            "evdev_opened" -> onInputOpened(obj)
            "evdev" -> onInputEvents(obj)
            "evdev_lost" -> onInputLost()
            "evdev_hidden" -> if (obj.optInt("count") > 0) {
                BridgeState.log("Bridge", "Hid ${obj.optInt("count")} duplicate input device(s) of the gamepad from Android")
            }
            "evdev_error" -> {
                val message = obj.optString("message")
                BridgeState.log("Driver", message)
                if (openLatch.count > 0 && mapper == null) {
                    inputOpenError = message
                    openLatch.countDown()
                }
                scanLatch.countDown()
            }
            "evdev_rumble_failed" -> {
                // The driver reports this only once, so it is remembered for later tests.
                inputRumbleFailed = true
                BridgeState.padRumble.value = false
                BridgeState.rumbleTest.value = "The gamepad refused to rumble. Send the report from Settings > Something not working?"
                BridgeState.log("Rumble", "The controller refused rumble: ${obj.optString("message")}")
            }
            "error" -> {
                daemonError = friendlyDaemonError(obj.optString("message"))
                BridgeState.log("Driver", obj.optString("message"))
                ready.countDown()
                registeredLatch.countDown()
            }
            "output" -> (obj.optJSONArray("reportData") ?: obj.optJSONArray("data"))?.let(::onOutputReport)
            "get_report" -> {
                val requestId = obj.optInt("id", -1)
                val reportId = obj.optInt("reportId", -1)
                if (requestId >= 0 && reportId >= 0) {
                    write(HidProtocol.getReportReply(requestId, profile.featureReports[reportId]))
                }
            }
            "set_report" -> {
                // 1.0 never answered these, leaving the kernel driver waiting 5 s for a timeout.
                val requestId = obj.optInt("id", -1)
                if (requestId >= 0) write(HidProtocol.setReportReply(requestId))
                if (obj.optInt("reportType", -1) == UHID_OUTPUT_REPORT) {
                    obj.optJSONArray("reportData")?.let(::onOutputReport)
                }
            }
            else -> if (obj.optInt("eventId", -1) == 6) {
                (obj.optJSONArray("reportData") ?: obj.optJSONArray("data"))?.let(::onOutputReport)
            }
        }
    }

    private fun friendlyDaemonError(message: String): String = when {
        "/dev/uhid" in message ->
            "This device does not let the shell user create virtual controllers ($message)."
        else -> "Driver error: $message"
    }

    private fun onOutputReport(array: JSONArray) {
        if (array.length() == 0) return
        val data = IntArray(array.length()) { array.optInt(it, 0) }
        // Only what games send: the test buttons must drive the motor they name.
        val rumble = RumbleParser.parse(profile, data)?.let { if (swapMotors) it.swapped() else it } ?: return
        rumbleReports++
        lastOutput = "id ${data[0]}: " + data.take(12).joinToString(" ") { "%02X".format(it and 0xFF) }
        mirror?.onNativeRumble()
        val left = RumbleParser.boost(rumble.left, rumble.leftTrigger, gain)
        val right = RumbleParser.boost(rumble.right, rumble.rightTrigger, gain)
        Log.d(TAG, "rumble ${data.take(8)} -> $left/$right")
        onControllerRumble(left, right)
    }

    /**
     * Rumble that arrived through the virtual controller. Two adjustments are made here:
     *
     *  - Android (with "vibrate input devices" on, as on Nothing phones) forwards *every*
     *    phone vibration to a connected controller, including launcher taps and keyboard
     *    clicks. Requests that the vibration log attributes to the system are dropped.
     *  - Very short pulses are stretched to [minPulseMs] so that the motors can spin up.
     */
    private fun onControllerRumble(left: Int, right: Int) {
        synchronized(rumbleLock) {
            val now = System.nanoTime()
            if (left > 0 || right > 0) {
                if (muteSystem && now - systemCallerAtNanos < SYSTEM_CALLER_WINDOW_NANOS) {
                    // The caller line may still correct this within a few milliseconds.
                    held = intArrayOf(left, right)
                    heldAtNanos = now
                    return
                }
                startPulse(left, right, now)
            } else {
                held = null
                if (!nativeActive) return
                // Games build long rumbles out of ~100 ms pulses with a stop and a new start
                // only a few milliseconds apart (measured on a Nothing Phone 2). Passing those
                // gaps on makes the motors stutter, so every stop waits briefly for a restart.
                val min = minPulseMs
                val remainingMs = if (min <= 0) 0 else maxOf(min - (now - pulseStartNanos) / 1_000_000, GAP_BRIDGE_MS)
                if (remainingMs > 2) {
                    synchronized(scheduler) {
                        if (!scheduler.isShutdown) {
                            delayedStop?.cancel(false)
                            delayedStop = scheduler.schedule({ endPulse() }, remainingMs, TimeUnit.MILLISECONDS)
                        }
                    }
                } else {
                    endPulseLocked()
                }
            }
        }
    }

    private fun startPulse(left: Int, right: Int, now: Long) {
        delayedStop?.cancel(false)
        delayedStop = null
        if (!nativeActive) pulseStartNanos = now
        nativeActive = true
        applyRumble(left, right, RumbleSource.CONTROLLER_RUMBLE)
    }

    private fun endPulse() = synchronized(rumbleLock) { endPulseLocked() }

    private fun endPulseLocked() {
        delayedStop?.cancel(false)
        delayedStop = null
        if (nativeActive) {
            nativeActive = false
            applyRumble(0, 0, RumbleSource.CONTROLLER_RUMBLE)
        }
    }

    /** Called from the vibration log reader for every vibration request Android receives. */
    private fun onVibrationCaller(system: Boolean) {
        if (!muteSystem) return
        synchronized(rumbleLock) {
            val now = System.nanoTime()
            if (system) {
                systemCallerAtNanos = now
                held = null
                endPulseLocked() // the report can overtake its log line: cut what slipped through
            } else {
                systemCallerAtNanos = 0
                val h = held
                held = null
                if (h != null && now - heldAtNanos < HELD_RUMBLE_MAX_AGE_NANOS) startPulse(h[0], h[1], now)
            }
        }
    }

    @Volatile private var lastRumbleWriteOk = true

    /** Drives the physical motors through whichever path the pad is connected by. */
    private fun writePadRumble(left: Int, right: Int): Boolean {
        if (source != Source.INPUT) return usb.writeRumble(left, right)
        if (!inputHasRumble) {
            if ((left > 0 || right > 0) && !reportedNoInputRumble) {
                reportedNoInputRumble = true
                BridgeState.log("Rumble", "This controller offers no rumble to Android over this connection")
            }
            return false
        }
        return write(HidProtocol.evdevRumble(left, right))
    }

    private fun applyRumble(left: Int, right: Int, source: RumbleSource) {
        lastRumbleWriteOk = writePadRumble(left, right)
        // Vibration that came from the phone in the first place is not played back on it.
        if (phoneRumbleOn && source != RumbleSource.PHONE_VIBRATION) {
            if ((left > 0 || right > 0) && inputVibrationCheckDue() && PhoneRumble.inputDevicesTakeVibration(context)) {
                // Turned on after the bridge started: Android would bounce this back to the pad.
                phoneRumbleOn = false
                phoneRumble.off()
                BridgeState.log("Haptics", "Rumble on the phone is paused: turn off \"Vibrate input devices\" in Developer options")
            } else {
                phoneRumble.set(left, right)
            }
        }
        BridgeState.rumble.value = RumbleState(left, right, if (left > 0 || right > 0) source else RumbleSource.NONE)
        synchronized(scheduler) {
            watchdog?.cancel(false)
            watchdog = null
            val timeout = rumbleTimeoutMs
            if ((left > 0 || right > 0) && timeout > 0 && !scheduler.isShutdown) {
                watchdog = scheduler.schedule({
                    writePadRumble(0, 0)
                    phoneRumble.off()
                    BridgeState.rumble.value = RumbleState()
                }, timeout.toLong(), TimeUnit.MILLISECONDS)
            }
        }
    }

    private var lastInputVibrationCheck = 0L

    /** At most every two seconds: the setting is read from Settings.Global. */
    private fun inputVibrationCheckDue(): Boolean {
        val now = System.nanoTime()
        if (now - lastInputVibrationCheck < 2_000_000_000L) return false
        lastInputVibrationCheck = now
        return true
    }

    /** Short pulse on the physical motors, independent of any game. */
    fun testRumble(left: Int, right: Int, durationMs: Long) {
        applyRumble(left, right, RumbleSource.TEST)
        BridgeState.log("Rumble", if (lastRumbleWriteOk) "Test sent to the gamepad" else "Test failed: the gamepad did not accept the rumble command")
        BridgeState.rumbleTest.value = when {
            source == Source.INPUT && inputRumbleFailed ->
                "The gamepad refused to rumble. Send the report from Settings > Something not working?"
            lastRumbleWriteOk -> "Test sent. If the gamepad did not vibrate, it may have no motors."
            BridgeState.padRumble.value == false -> "Not sent: this gamepad has no rumble over this connection."
            else -> "The gamepad refused to rumble. Send the report from Settings > Something not working?"
        }
        synchronized(scheduler) {
            if (!scheduler.isShutdown) {
                watchdog?.cancel(false)
                watchdog = scheduler.schedule({
                    writePadRumble(0, 0)
                    phoneRumble.off()
                    BridgeState.rumble.value = RumbleState()
                }, durationMs, TimeUnit.MILLISECONDS)
            }
        }
    }

    /** Picks up changes to layout, mapping and haptic settings without a restart. */
    fun reloadSettings() {
        builder = newBuilder()
        applyHapticSettings()
    }

    private fun applyHapticSettings() {
        gain = settings.rumbleGain
        rumbleTimeoutMs = settings.rumbleTimeoutMs
        minPulseMs = settings.minPulseMs
        muteSystem = settings.muteSystemHaptics
        swapMotors = settings.swapMotors
        splitter.gain = gain
        splitter.lowThreshold = settings.hapticLowThreshold
        splitter.highThreshold = settings.hapticHighThreshold
        splitter.smoothing = settings.hapticSmoothing
        val wantPhone = settings.phoneRumble
        val blocked = wantPhone && PhoneRumble.inputDevicesTakeVibration(context)
        val on = wantPhone && !blocked && phoneRumble.available
        if (on != phoneRumbleOn) {
            phoneRumbleOn = on
            if (!on) phoneRumble.off()
            if (on) BridgeState.log("Haptics", "Rumble also plays on the phone")
        }
        if (blocked) {
            BridgeState.log("Haptics", "Rumble on the phone is paused: turn off \"Vibrate input devices\" in Developer options")
        } else if (wantPhone && !phoneRumble.available) {
            BridgeState.log("Haptics", "Rumble on the phone: this device has no vibration motor")
        }
    }

    // ---- USB side ------------------------------------------------------------------------

    override fun onConnected(device: UsbDevice, name: String) {
        source = Source.USB
        androidFallback = null
        BridgeState.usbDeviceName.value = name
        BridgeState.padRumble.value = usb.hasRumbleEndpoint
        if (!usb.hasRumbleEndpoint) BridgeState.padNote.value = NO_RUMBLE_ON_CABLE
        // Some pads also show up as a HID gamepad that Android reads by itself (a second
        // interface the app does not claim). Every press would then arrive twice.
        write(HidProtocol.evdevHide(device.vendorId, device.productId))
    }

    override fun onDisconnected() {
        BridgeState.usbDeviceName.value = null
        BridgeState.padRumble.value = null
        BridgeState.rumble.value = RumbleState()
        // Release every button on the virtual pad so nothing stays held down.
        if (registered && !stopping) {
            val idle = PadState()
            write(HidProtocol.report(builder.build(idle)))
            BridgeState.physical.value = idle
            BridgeState.mappedButtons.value = 0
            // Without a gamepad the virtual controller is only a ghost that games would
            // still list, so the whole bridge shuts down.
            onGamepadGone()
        }
    }

    override fun onMessage(message: String) = BridgeState.log("USB", message)

    override fun onUnavailable(reason: String, denied: Boolean) {
        val pad = androidFallback ?: return
        androidFallback = null
        // Asking the driver takes a moment, and this can be the main thread.
        synchronized(scheduler) {
            if (!scheduler.isShutdown) scheduler.execute { readThroughAndroid(pad, reason, denied) }
        }
    }

    override fun onPacket(state: PadState?, data: ByteArray, length: Int) {
        val t0 = System.nanoTime()
        usbPackets++
        onState(state, t0) {
            buildString(48) {
                for (i in 0 until minOf(length, 16)) append("%02X ".format(data[i].toInt() and 0xFF))
            }.trim()
        }
    }

    /** Sends one physical state to the virtual controller; [raw] describes the input for diagnostics. */
    private fun onState(state: PadState?, t0: Long, raw: () -> String) {
        if (state != null && registered) {
            val b = builder
            val mapped = b.mapButtons(state.buttons)
            if (write(HidProtocol.report(b.build(state, mapped)))) reportsSent++
            BridgeState.physical.value = state
            BridgeState.mappedButtons.value = mapped
            val ms = (System.nanoTime() - t0) / 1_000_000f
            latencyMs = if (latencyMs == 0f) ms else latencyMs * 0.9f + ms * 0.1f
        }
        if (t0 - lastPublishNanos > 100_000_000L) {
            lastPublishNanos = t0
            lastRaw = raw()
            publishCounters()
        }
    }

    private fun publishCounters() {
        BridgeState.counters.value = BridgeCounters(usbPackets, reportsSent, rumbleReports, lastRaw, lastOutput, latencyMs)
    }

    // ---- Driver pipe ---------------------------------------------------------------------

    private fun write(line: String): Boolean {
        val out = stdin ?: return false
        return try {
            synchronized(writeLock) {
                out.write(line.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            true
        } catch (e: Exception) {
            reportLost("The connection to the driver was lost (${e.message}).")
            false
        }
    }

    private fun reportLost(reason: String) {
        if (stopping || lostReported) return
        lostReported = true
        onLost(reason)
    }

    private fun closeProcess() {
        val p = process
        process = null
        stdin = null
        Shell.closeQuietly(p)
    }

    private fun release() {
        mirror?.stop()
        mirror = null
        writePadRumble(0, 0)
        phoneRumble.off()
        usb.disconnect()
        usb.unregister()
        closeProcess()
    }

    fun stop() {
        synchronized(stopLock) {
            if (stopping) return
            stopping = true
        }
        // Whatever start() is waiting for will not come any more.
        scanLatch.countDown()
        openLatch.countDown()
        ready.countDown()
        registeredLatch.countDown()
        synchronized(scheduler) {
            watchdog?.cancel(false)
            scheduler.shutdownNow()
        }
        release()
        // Closing the pipe makes the daemon exit (stdin EOF) and the kernel destroy the
        // virtual controller. Leftovers from a crash are swept at the next start instead of
        // here, where a delayed `killall` could hit the daemon of a quick restart.
        publishCounters()
        BridgeState.usbDeviceName.value = null
        BridgeState.rumble.value = RumbleState()
        BridgeState.log("Bridge", "Stopped")
    }

    private companion object {
        /** Sent for wire compatibility; the daemon deliberately does not hand it to the kernel. */
        const val VIRTUAL_UNIQ = "aa:bb:cc:dd:ee:ff"
        const val UHID_OUTPUT_REPORT = 1
        const val BUS_USB = 0x03
        private const val ANDROID_INPUT = "Android input (Bluetooth / HID)"
        private const val NO_RUMBLE_ON_CABLE = "This gamepad offers no rumble on Android. If it has an Xbox (XInput) mode, " +
            "switch it to that and reconnect it."
        const val BUS_BLUETOOTH = 0x05
        const val TAG = "NeuroPad/Rumble"

        /** How long after a system vibration request controller rumble is treated as its echo. */
        const val SYSTEM_CALLER_WINDOW_NANOS = 400_000_000L
        const val HELD_RUMBLE_MAX_AGE_NANOS = 150_000_000L
        const val GAP_BRIDGE_MS = 15L

        const val GIVEN_BACK_ATTEMPTS = 6
        const val GIVEN_BACK_WAIT_MS = 300L
    }
}

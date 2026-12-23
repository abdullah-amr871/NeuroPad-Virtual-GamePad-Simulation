package io.github.abdullahamr871.neuropad.bridge

import android.content.Context
import android.hardware.usb.UsbDevice
import android.util.Log
import android.view.InputDevice
import io.github.abdullahamr871.neuropad.adb.AdbConnectionManager
import io.github.abdullahamr871.neuropad.core.ButtonLayout
import io.github.abdullahamr871.neuropad.core.EmulationProfile
import io.github.abdullahamr871.neuropad.core.EvdevMapper
import io.github.abdullahamr871.neuropad.core.HapticSplitter
import io.github.abdullahamr871.neuropad.core.HidProtocol
import io.github.abdullahamr871.neuropad.core.PadAdvice
import io.github.abdullahamr871.neuropad.core.PadState
import io.github.abdullahamr871.neuropad.core.ReportBuilder
import io.github.abdullahamr871.neuropad.core.RumbleParser
import io.github.abdullahamr871.neuropad.core.XInputParser
import io.github.abdullahamr871.neuropad.haptics.AndroidPadRumble
import io.github.abdullahamr871.neuropad.haptics.PhoneRumble
import io.github.abdullahamr871.neuropad.haptics.PhoneVibrationMirror
import io.github.abdullahamr871.neuropad.input.InputGamepads
import io.github.abdullahamr871.neuropad.usb.GameSirVendorRumble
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
) : UsbGamepadManager.Listener {

    val profile: EmulationProfile = settings.profile
    private val usb = UsbGamepadManager(context, this)
    private val shell = Shell(context, settings.accessMode == AccessMode.ROOT)
    private val splitter = HapticSplitter()
    @Volatile private var builder = newBuilder()
    @Volatile private var gain = settings.rumbleGain
    @Volatile private var rumbleTimeoutMs = settings.rumbleTimeoutMs
    @Volatile private var minPulseMs = settings.minPulseMs
    @Volatile private var muteSystem = settings.muteSystemHaptics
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

    private var process: ShellProcess? = null
    private var stdin: OutputStream? = null
    private val writeLock = Any()
    private var mirror: PhoneVibrationMirror? = null
    private val scheduler = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "NeuroPad-Watchdog") }
    private var watchdog: ScheduledFuture<*>? = null

    @Volatile private var stopping = false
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
    private class Candidate(val path: String, val name: String, val vendorId: Int, val productId: Int, val bus: Int)
    private val candidates = mutableListOf<Candidate>()
    @Volatile private var scanLatch = CountDownLatch(1)
    @Volatile private var openLatch = CountDownLatch(1)
    @Volatile private var mapper: EvdevMapper? = null
    /** Gamepads Android listed before the virtual controller existed. */
    @Volatile private var physicalPads = emptyList<InputGamepads.Pad>()
    /** The driver can rumble the pad itself; in practice only with root, see [AndroidPadRumble]. */
    @Volatile private var driverRumble = false
    /** Rumble through Android's own vibrator for the pad, the path that works without root. */
    @Volatile private var androidRumble: AndroidPadRumble? = null
    private val inputHasRumble get() = driverRumble || androidRumble != null
    @Volatile private var inputOpenError: String? = null
    private var reportedNoInputRumble = false
    /** Rumble path for GameSir pads in Android mode on USB; input still comes from Android. */
    @Volatile private var vendorRumble: GameSirVendorRumble? = null
    private var padRefresh: ScheduledFuture<*>? = null
    /** Set when the kernel refused a force-feedback effect; the pipe write alone says nothing. */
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
        BridgeState.resetSession()
        applyHapticSettings()

        if (!shell.root) {
            step("Connecting to ADB")
            connectAdb()
        } else {
            step("Requesting root")
            if (!Shell.hasRoot()) throw IllegalStateException("Root access was denied.")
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

        // Taken now, while NeuroPad's own controller cannot be mistaken for a real pad.
        physicalPads = InputGamepads.list(context, excludeVirtual = false)
        step("Creating ${profile.shortLabel} controller")
        write(HidProtocol.register(profile, VIRTUAL_UNIQ))
        val confirmed = registeredLatch.await(if (greeted) 3000 else 1200, TimeUnit.MILLISECONDS)
        daemonError?.let { throw IllegalStateException(it) }
        if (stopping) return
        if (exitedEarly) throw IllegalStateException(explainSilentExit())
        if (greeted && !confirmed) throw IllegalStateException("The driver did not confirm the virtual controller.")
        registered = true

        // Always runs: besides the optional fallback it tells us who asked for a vibration.
        mirror = PhoneVibrationMirror(
            shell, raw, context.packageName, splitter,
            replayEffects = settings.phoneVibrationFallback,
            onCaller = ::onVibrationCaller,
        ) { l, r -> applyRumble(l, r, RumbleSource.PHONE_VIBRATION) }.also { it.start() }

        // The raw USB path only understands XInput. A USB pad in HID mode that merely has a
        // gamepad-like name goes through /dev/input like a Bluetooth pad, when Android sees it.
        val usbPad = UsbGamepadManager.findCompatible(context)
        val androidPad = physicalPads.firstOrNull() ?: InputGamepads.first(context)
        when {
            usbPad != null && UsbGamepadManager.hasXInputInterface(usbPad) -> {
                source = Source.USB
                BridgeState.inputPath.value = "USB (XInput)"
                usb.register()
                usb.scanAndConnect()
            }
            androidPad != null -> {
                step("Opening the gamepad")
                // GameSir pads in Android mode take rumble on a second, vendor HID interface. It
                // is opened first and once: claiming it can make the pad reconnect to Android
                // (RamazanKara/nightjar#326), which would end a session that already reads it.
                vendorRumble = usbPad?.let { dev -> GameSirVendorRumble.open(context, dev) { BridgeState.log("Rumble", it) } }
                if (vendorRumble != null) awaitPadAgain()
                openInputController()
                BridgeState.inputPath.value = "Android input (Bluetooth / HID)"
                if (vendorRumble != null) BridgeState.padRumble.value = true
                if (usbPad != null && UsbGamepadManager.hasXInputMode(usbPad) && !inputHasRumble && vendorRumble == null) {
                    // A pad on a cable that is not in XInput mode, such as a GameSir G8+ MFi
                    // left in Android / HID mode: input works, rumble needs XInput mode.
                    BridgeState.padNote.value = "Your controller is connected in Android / HID mode, which has no rumble. " +
                        "Switch it to XInput (Xbox) mode with its mode button or key combination, then reconnect it."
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
                BridgeState.inputPath.value = "Android input (Bluetooth / HID)"
            }
        }
        BridgeState.status.value = BridgeStatus.Running(profile.deviceName)
        BridgeState.log("Bridge", "Virtual ${profile.label} is live")
    }

    /** Gives a pad that reconnects after its vendor interface was claimed time to come back. */
    private fun awaitPadAgain() {
        val before = physicalPads
        Thread.sleep(PAD_RECONNECT_MS)
        repeat(PAD_RECONNECT_TRIES) {
            if (stopping) return
            val now = InputGamepads.list(context)
            if (now.any { n -> before.any { it.vendorId == n.vendorId && it.productId == n.productId } }) {
                physicalPads = now
                return
            }
            Thread.sleep(100)
        }
    }

    /**
     * Asks the driver for the controllers Android sees and reads one of them exclusively.
     * Exclusive access (EVIOCGRAB) also takes the pad away from Android, so games only see
     * the virtual controller and no press arrives twice.
     */
    private fun openInputController() {
        synchronized(candidates) { candidates.clear() }
        scanLatch = CountDownLatch(1)
        write(HidProtocol.EVDEV_SCAN)
        scanLatch.await(3000, TimeUnit.MILLISECONDS)
        val found = synchronized(candidates) { candidates.toList() }
        if (found.isEmpty()) {
            throw IllegalStateException(
                if (greeted) "No gamepad found. Connect it with a USB cable or over Bluetooth, then start again."
                else "The driver on this phone is too old for Bluetooth controllers. Reinstall the app, then start again.",
            )
        }
        // Prefer the controller Android lists first (the one shown on the Home screen).
        val wanted = physicalPads.firstOrNull() ?: InputGamepads.first(context)
        // The names can differ: Android 12+ merges a DualShock 4 into one device that it calls
        // "Wireless Controller Touchpad", while the driver sees the gamepad part by itself.
        val same = found.filter { wanted != null && it.vendorId == wanted.vendorId && it.productId == wanted.productId }
        val pick = same.firstOrNull { it.name == wanted?.name } ?: same.firstOrNull() ?: found.first()
        BridgeState.log("Bridge", "Found ${found.size} controller(s), using ${pick.name} (${busName(pick.bus)})")

        inputOpenError = null
        openLatch = CountDownLatch(1)
        write(HidProtocol.evdevOpen(pick.path))
        openLatch.await(3000, TimeUnit.MILLISECONDS)
        inputOpenError?.let { throw IllegalStateException("Could not read ${pick.name}: $it") }
        if (mapper == null) throw IllegalStateException("The driver did not open ${pick.name}.")
        source = Source.INPUT
        BridgeState.usbDeviceName.value = pick.name
    }

    private fun unreadableUsbPad(dev: UsbDevice): String {
        val name = UsbGamepadManager.displayName(dev)
        val ids = "%04X:%04X".format(dev.vendorId, dev.productId)
        return if (dev.vendorId == UsbGamepadManager.VENDOR_NINTENDO && dev.productId == UsbGamepadManager.PID_SWITCH_PRO) {
            "The Switch Pro Controller needs a Switch controller driver that this phone's system does not have. " +
                "Try it over Bluetooth; wired support without that driver is planned for NeuroPad 2.2."
        } else {
            "$name ($ids) is connected in a mode NeuroPad can't read yet. If it has a mode switch, set it to " +
                "XInput / Xbox (X) mode and reconnect it. Otherwise please send the report from Settings > Diagnostics, " +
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
        val name = obj.optString("name")
        val hasMotors = obj.optInt("ff") == 1
        // Drivers before 2.1.4 do not say whether they may write; without root they may not.
        driverRumble = hasMotors && obj.optInt("rw", if (shell.root) 1 else 0) == 1
        val vid = obj.optInt("vid")
        val pid = obj.optInt("pid")
        // Must never be NeuroPad's own controller, which would then rumble itself in a loop: the
        // first list predates it (a leftover of the last session is gone by now), the second,
        // for a pad that connected in between, leaves it out.
        val present = physicalPads.filter { InputDevice.getDevice(it.deviceId) != null }
        val pad = InputGamepads.match(present, name, vid, pid) ?: InputGamepads.match(InputGamepads.list(context), name, vid, pid)
        androidRumble = pad?.let { InputDevice.getDevice(it.deviceId) }?.let(AndroidPadRumble::of)
        BridgeState.padRumble.value = inputHasRumble
        if (!inputHasRumble) {
            BridgeState.padNote.value = PadAdvice.noRumble(name, vid, obj.optInt("bus"))
                ?.also { BridgeState.log("Rumble", it) }
        }
        if (obj.optInt("grabbed") != 1) {
            BridgeState.log("Bridge", "Android did not give up $name, so games may see it next to the virtual controller")
        }
        BridgeState.log(
            "Bridge",
            "Reading $name, rumble: " + when {
                driverRumble -> "through the driver"
                androidRumble != null -> "through Android"
                hasMotors -> "Android lists no vibrator for it"
                else -> "it offers none to Android"
            },
        )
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
        BridgeState.status.value = BridgeStatus.Starting(text)
        BridgeState.log("Bridge", text)
    }

    private fun connectAdb() {
        val manager = AdbConnectionManager.get(context)
        if (manager.isConnected) {
            if (BridgeState.adb.value !is AdbStatus.Connected) {
                BridgeState.adb.value = AdbStatus.Connected(settings.adbPort)
            }
            return
        }
        // Same default as 1.0: without a discovered port, try the classic tcpip port.
        val port = settings.adbPort.takeIf { it > 0 } ?: 5555
        BridgeState.adb.value = AdbStatus.Connecting
        try {
            if (!manager.connect(AdbConnectionManager.LOOPBACK, port)) throw IllegalStateException("refused")
            BridgeState.adb.value = AdbStatus.Connected(port)
        } catch (e: Throwable) {
            val reason = e.message ?: e.javaClass.simpleName
            BridgeState.adb.value = AdbStatus.Failed(reason)
            throw IllegalStateException(
                if (settings.accessMode == AccessMode.PORT_5555) {
                    "ADB port 5555 is closed ($reason). Run the port activator from your computer again."
                } else {
                    "Could not reach Wireless debugging on port $port ($reason). Check that it is on and paired."
                },
            )
        }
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
                "The driver is not installed on this phone. Run the PC installer once."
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
                driverRumble = false
                BridgeState.log("Rumble", "The controller refused rumble from the driver: ${obj.optString("message")}")
                if (androidRumble != null) {
                    BridgeState.log("Rumble", "Using Android's vibrator for it instead")
                } else {
                    inputRumbleFailed = true
                    BridgeState.padRumble.value = false
                    BridgeState.rumbleTest.value = "The controller refused the rumble command. Send the report from Settings > Diagnostics."
                }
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
            "This phone does not let the shell user create virtual controllers ($message)."
        else -> "Driver error: $message"
    }

    private fun onOutputReport(array: JSONArray) {
        if (array.length() == 0) return
        val data = IntArray(array.length()) { array.optInt(it, 0) }
        val rumble = RumbleParser.parse(profile, data) ?: return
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
        vendorRumble?.let { v ->
            // The pad stops the motors after its own timeout (~2 s), so a held rumble is re-sent.
            keepRumbling(left, right, GameSirVendorRumble.refreshIntervalMs, v::refresh)
            return v.set(left, right)
        }
        if (!driverRumble) androidRumble?.let { a ->
            keepRumbling(left, right, AndroidPadRumble.REFRESH_MS, a::refresh)
            return a.set(left, right)
        }
        if (!inputHasRumble) {
            if ((left > 0 || right > 0) && !reportedNoInputRumble) {
                reportedNoInputRumble = true
                BridgeState.log("Rumble", "This controller offers no rumble to Android over this connection")
            }
            return false
        }
        return write(HidProtocol.evdevRumble(left, right))
    }

    /** Repeats [refresh] while a rumble is held, for paths whose rumble ends by itself. */
    private fun keepRumbling(left: Int, right: Int, everyMs: Long, refresh: () -> Unit) {
        synchronized(scheduler) {
            padRefresh?.cancel(false)
            padRefresh = null
            if ((left > 0 || right > 0) && !scheduler.isShutdown) {
                padRefresh = scheduler.scheduleWithFixedDelay({ refresh() }, everyMs, everyMs, TimeUnit.MILLISECONDS)
            }
        }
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
                "The controller refused the rumble command. Send the report from Settings > Diagnostics."
            lastRumbleWriteOk -> "Test sent to the controller. If it did not vibrate, it may have no rumble motors."
            BridgeState.padRumble.value == false -> "Not sent: this controller offers no rumble over this connection."
            else -> "The controller refused the rumble command. Send the report from Settings > Diagnostics."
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
            BridgeState.log("Haptics", "Rumble on the phone: this phone reports no vibration motor")
        }
    }

    // ---- USB side ------------------------------------------------------------------------

    override fun onConnected(device: UsbDevice, name: String) {
        source = Source.USB
        BridgeState.usbDeviceName.value = name
        BridgeState.padRumble.value = usb.hasRumbleEndpoint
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

    override fun onPacket(data: ByteArray, length: Int) {
        val t0 = System.nanoTime()
        usbPackets++
        onState(XInputParser.parse(data, length), t0) {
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

    fun stop() {
        if (stopping) return
        stopping = true
        ready.countDown()
        registeredLatch.countDown()
        synchronized(scheduler) {
            watchdog?.cancel(false)
            scheduler.shutdownNow()
        }
        mirror?.stop()
        mirror = null
        writePadRumble(0, 0)
        vendorRumble?.close()
        vendorRumble = null
        phoneRumble.off()
        usb.disconnect()
        usb.unregister()
        closeProcess()
        // Closing the pipe makes the daemon exit (stdin EOF) and the kernel destroy the
        // virtual controller. Leftovers from a crash are swept at the next start instead of
        // here, where a delayed `killall` could hit the daemon of a quick restart.
        publishCounters()
        BridgeState.usbDeviceName.value = null
        BridgeState.rumble.value = RumbleState()
        BridgeState.log("Bridge", "Stopped")
    }

    private companion object {
        const val PAD_RECONNECT_MS = 700L
        const val PAD_RECONNECT_TRIES = 25

        /** Sent for wire compatibility; the daemon deliberately does not hand it to the kernel. */
        const val VIRTUAL_UNIQ = "aa:bb:cc:dd:ee:ff"
        const val UHID_OUTPUT_REPORT = 1
        const val BUS_USB = 0x03
        const val BUS_BLUETOOTH = 0x05
        const val TAG = "NeuroPad/Rumble"

        /** How long after a system vibration request controller rumble is treated as its echo. */
        const val SYSTEM_CALLER_WINDOW_NANOS = 400_000_000L
        const val HELD_RUMBLE_MAX_AGE_NANOS = 150_000_000L
        const val GAP_BRIDGE_MS = 15L
    }
}

package io.github.abdullahamr871.neuropad.haptics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.hardware.input.InputManager
import android.hardware.usb.UsbManager
import android.os.Build
import android.view.InputDevice
import androidx.annotation.RequiresApi
import io.github.abdullahamr871.neuropad.BuildConfig
import io.github.abdullahamr871.neuropad.adb.AdbConnectionManager
import io.github.abdullahamr871.neuropad.bridge.AccessMode
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.DaemonInstaller
import io.github.abdullahamr871.neuropad.bridge.GamepadBridgeService
import io.github.abdullahamr871.neuropad.bridge.Settings
import io.github.abdullahamr871.neuropad.bridge.Shell
import io.github.abdullahamr871.neuropad.input.InputGamepads
import io.github.abdullahamr871.neuropad.usb.UsbGamepadManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One line of the rumble-chain checklist. */
data class Check(val title: String, val ok: Boolean?, val detail: String)

/**
 * Collects everything needed to understand why rumble does or does not arrive:
 * the path is game -> Android input -> kernel HID driver -> /dev/uhid -> NeuroPad -> USB.
 */
object Diagnostics {

    /** Fast checks based on what the app already knows. Safe on the main thread. */
    fun quickChecks(context: Context): List<Check> {
        val settings = Settings(context)
        val counters = BridgeState.counters.value
        val running = GamepadBridgeService.isRunning
        val pad = gamepad(context)
        val virtual = virtualDevice(context, settings)
        return listOf(
            Check(
                "Connection to Android",
                when (settings.accessMode) {
                    AccessMode.ROOT -> null
                    else -> AdbConnectionManager.get(context).isConnected
                },
                (BridgeState.adb.value as? AdbStatus.Connected)?.let { "port ${it.port}" } ?: settings.accessMode.label,
            ),
            Check("NeuroPad is on", running, BridgeState.status.value.describe()),
            Check(
                "Gamepad",
                pad != null,
                pad ?: "not detected",
            ),
            Check("Buttons reach NeuroPad", if (running) counters.usbPackets > 0 else null, "${counters.usbPackets} packets"),
            Check(
                "Virtual controller visible to Android",
                if (running) virtual != null else null,
                virtual?.name ?: "not listed by InputManager",
            ),
            Check(
                "Android exposes a vibrator on it",
                if (virtual != null) hasVibrator(virtual) else null,
                if (virtual == null) "turn NeuroPad on first" else "games can only rumble a pad that has one",
            ),
            Check(
                "Rumble commands received",
                if (running) counters.rumbleReports > 0 else null,
                "${counters.rumbleReports} output reports" +
                    if (counters.lastOutputReport.isNotEmpty()) " (last: ${counters.lastOutputReport})" else "",
            ),
        )
    }

    private fun io.github.abdullahamr871.neuropad.bridge.BridgeStatus.describe(): String = when (this) {
        is io.github.abdullahamr871.neuropad.bridge.BridgeStatus.Stopped -> "stopped"
        is io.github.abdullahamr871.neuropad.bridge.BridgeStatus.Starting -> "starting: $step"
        is io.github.abdullahamr871.neuropad.bridge.BridgeStatus.Running -> "running as $deviceName"
        is io.github.abdullahamr871.neuropad.bridge.BridgeStatus.Failed -> "failed: $message"
    }

    private fun virtualDevice(context: Context, settings: Settings): InputDevice? {
        val profile = settings.profile
        val im = context.getSystemService(Context.INPUT_SERVICE) as InputManager
        return im.inputDeviceIds.asSequence().mapNotNull(im::getInputDevice).firstOrNull {
            it.vendorId == profile.vendorId && it.productId == profile.productId &&
                it.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD
        }
    }

    @Suppress("DEPRECATION")
    private fun hasVibrator(device: InputDevice): Boolean =
        if (Build.VERSION.SDK_INT >= 31) device.vibratorManager.vibratorIds.isNotEmpty() else device.vibrator.hasVibrator()

    /** The few facts that say most, for the text and the subject of a message. */
    fun summary(context: Context): String = buildString {
        val settings = Settings(context)
        appendLine("NeuroPad ${BuildConfig.VERSION_NAME} on ${device()}, Android ${Build.VERSION.RELEASE}")
        appendLine("Gamepad: ${gamepad(context) ?: "none"}")
        appendLine("Games see: ${if (settings.profileChosen) settings.profile.shortLabel else "not chosen"}")
        appendLine("NeuroPad is ${BridgeState.status.value.describe()}")
        BridgeState.inputPath.value?.let { appendLine("Read through: $it") }
        BridgeState.padNote.value?.let { appendLine("Note: $it") }
        BridgeState.rumbleTest.value?.let { appendLine("Rumble test: $it") }
    }

    fun title(context: Context): String =
        "NeuroPad ${BuildConfig.VERSION_NAME} issue: ${gamepad(context) ?: "no gamepad"}, ${device()}"

    private fun device() =
        if (Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true)) Build.MODEL else "${Build.MANUFACTURER} ${Build.MODEL}"

    private fun gamepad(context: Context): String? = BridgeState.usbDeviceName.value
        ?: UsbGamepadManager.findCompatible(context)?.let(UsbGamepadManager::displayName)
        ?: InputGamepads.first(context)?.name

    private val ipAddress = Regex("""\b(?!127\.)\d{1,3}(\.\d{1,3}){3}\b""")
    private val hardwareAddress = Regex("""\b[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}\b""")

    /** Reports get posted and mailed: where a TV or a gamepad can be reached is nobody's business. */
    internal fun withoutAddresses(text: String): String =
        text.replace(ipAddress, "(address)").replace(hardwareAddress, "(address)")

    /** Full text report. Runs shell commands, so call it from a background thread. */
    fun buildReport(context: Context): String = withoutAddresses(collect(context))

    private fun collect(context: Context): String = buildString {
        val settings = Settings(context)
        val profile = settings.profile
        appendLine("NeuroPad ${BuildConfig.VERSION_NAME} diagnostics")
        appendLine("=".repeat(40))
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Kernel: ${System.getProperty("os.version")}")
        appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine()
        appendLine("Profile: ${profile.label} (mode ${profile.id}, %04X:%04X, ${profile.bus})".format(profile.vendorId, profile.productId))
        appendLine("Layout: ${settings.layoutMode.label}")
        appendLine("Access: ${settings.accessMode.label}, port ${settings.adbPort}")
        appendLine("Driver version: ${BridgeState.daemonVersion.value ?: "unknown / not running"}")
        appendLine("Input path: ${BridgeState.inputPath.value ?: "not running"}, pad rumble: ${BridgeState.padRumble.value ?: "unknown"}")
        BridgeState.rumbleTest.value?.let { appendLine("Last rumble test: $it") }
        appendLine("Rumble gain: ${settings.rumbleGain}, guard: ${settings.rumbleTimeoutMs} ms, fallback: ${settings.phoneVibrationFallback}, phone rumble: ${settings.phoneRumble}, swap motors: ${settings.swapMotors}")
        appendLine()

        appendLine("--- Rumble chain ---")
        for (c in quickChecks(context)) {
            val mark = when (c.ok) {
                true -> "[ok]"
                false -> "[!!]"
                null -> "[--]"
            }
            appendLine("$mark ${c.title}: ${c.detail}")
        }
        appendLine()

        appendLine("--- HID descriptor ---")
        val d = profile.descriptor
        fun has(a: Int, b: Int) = (0 until d.size - 1).any { d[it] == a && d[it + 1] == b }
        appendLine("Generic Desktop page: ${has(0x05, 0x01)}, Gamepad usage: ${has(0x09, 0x05)}, output report: ${d.contains(0x91)}")
        appendLine()

        appendLine("--- Kernel (through the shell) ---")
        try {
            val shell = Shell(context, settings.accessMode == AccessMode.ROOT)
            val probe = shell.run(
                "echo uhid_writable=\$([ -w /dev/uhid ] && echo yes || echo no); " +
                    "echo hid_playstation=\$([ -d /sys/module/hid_playstation ] && echo yes || echo no); " +
                    "echo hid_sony=\$([ -d /sys/module/hid_sony ] && echo yes || echo no); " +
                    "echo hid_microsoft=\$([ -d /sys/module/hid_microsoft ] && echo yes || echo no); " +
                    "ls -l ${DaemonInstaller.PATH} 2>&1; " +
                    "for d in /sys/bus/hid/devices/*; do echo \"\$d -> \$(basename \$(readlink \$d/driver 2>/dev/null) 2>/dev/null)\"; done; " +
                    "tail -n 15 /data/local/tmp/uhid_err.log 2>/dev/null; " +
                    // For pads with no rumble over Bluetooth / HID: can the shell reach the raw HID
                    // node, and what does the pad's report descriptor offer (output reports)?
                    "echo '--- hidraw'; ls -l /dev/hidraw* 2>&1 | head -n 8; " +
                    "for d in /sys/bus/hid/devices/*; do " +
                    "n=\$(grep -h HID_NAME \$d/uevent 2>/dev/null); i=\$(grep -h HID_ID \$d/uevent 2>/dev/null); " +
                    "echo \"\$(basename \$d) \$i \$n\"; " +
                    "od -An -tx1 -v \$d/report_descriptor 2>/dev/null | tr -s ' \\n' ' '; echo; done",
                5000,
            )
            appendLine(probe.ifBlank { "(no output)" })
        } catch (e: Throwable) {
            appendLine("Shell not available: ${e.message}")
        }
        appendLine()

        appendLine("--- Input devices ---")
        val im = context.getSystemService(Context.INPUT_SERVICE) as InputManager
        for (id in im.inputDeviceIds) {
            val dev = im.getInputDevice(id) ?: continue
            if (dev.isVirtual) continue
            val pad = dev.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                dev.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
            if (!pad) continue
            appendLine("#$id ${dev.name}  %04X:%04X  vibrator=${hasVibrator(dev)}".format(dev.vendorId, dev.productId))
        }
        appendLine()

        appendLine("--- USB devices ---")
        append(usbDevices(context))
        appendLine()

        val c = BridgeState.counters.value
        appendLine("--- Counters ---")
        appendLine("USB packets: ${c.usbPackets}, HID reports: ${c.reportsSent}, rumble reports: ${c.rumbleReports}")
        appendLine("Bridge latency (USB read -> driver pipe): %.2f ms".format(c.bridgeLatencyMs))
        appendLine("Last USB packet: ${c.lastRawPacket}")
        appendLine("Last output report: ${c.lastOutputReport}")
        appendLine()
        appendLine("--- Log ---")
        BridgeState.log.value.takeLast(120).forEach(::appendLine)
        appendLine()
        append(troubles(context))
    }

    /** Crashes and other ways Android ended the app, which the log above cannot tell. */
    internal fun troubles(context: Context): String = buildString {
        appendLine("--- Last crash ---")
        appendLine(CrashLog.last(context)?.trimEnd() ?: "none")
        if (Build.VERSION.SDK_INT < 30) return@buildString
        appendLine()
        appendLine("--- How the app ended before ---")
        val ends = try {
            context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 5)
        } catch (_: Exception) {
            emptyList()
        }
        if (ends.isEmpty()) appendLine("nothing recorded")
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        for (end in ends) appendLine("${time.format(Date(end.timestamp))}  ${reason(end.reason)}  ${end.description ?: ""}".trimEnd())
    }

    @RequiresApi(30)
    private fun reason(code: Int): String = when (code) {
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_ANR -> "not responding"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "ended by the user"
        ApplicationExitInfo.REASON_SIGNALED -> "killed"
        ApplicationExitInfo.REASON_EXIT_SELF -> "ended itself"
        else -> "reason $code"
    }

    /** Every USB device with its interfaces: what a gamepad speaks is decided by them. */
    internal fun usbDevices(context: Context): String = buildString {
        val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
        for (dev in usb.deviceList.values) {
            val speaks = UsbGamepadManager.protocol(dev)?.label ?: "nothing NeuroPad knows"
            appendLine(
                "${UsbGamepadManager.displayName(dev)}  %04X:%04X  interfaces=${dev.interfaceCount}  compatible=${UsbGamepadManager.isCompatible(dev)}  speaks=$speaks"
                    .format(dev.vendorId, dev.productId),
            )
            for (i in 0 until dev.interfaceCount) {
                val intf = dev.getInterface(i)
                appendLine("   if$i class=%02X sub=%02X proto=%02X endpoints=${intf.endpointCount}".format(intf.interfaceClass, intf.interfaceSubclass, intf.interfaceProtocol))
            }
        }
    }

    /** Writes the report where a file manager and the share sheet can reach it. */
    fun export(context: Context): File {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        return File(dir, "neuropad_diagnostics.txt").apply { writeText(buildReport(context)) }
    }
}

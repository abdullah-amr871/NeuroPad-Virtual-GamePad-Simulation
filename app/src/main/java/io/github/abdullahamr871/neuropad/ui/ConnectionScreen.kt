package io.github.abdullahamr871.neuropad.ui

import android.Manifest
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.core.app.NotificationManagerCompat
import io.github.abdullahamr871.neuropad.adb.AdbPairingService
import io.github.abdullahamr871.neuropad.adb.PhoneVirtualPcHost
import io.github.abdullahamr871.neuropad.adb.VirtualPc
import io.github.abdullahamr871.neuropad.bridge.AccessMode
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState

@Composable
fun ConnectionScreen(vm: AppViewModel) {
    val adb by BridgeState.adb.collectAsStateWithLifecycle()
    val pairing by AdbPairingService.state.collectAsStateWithLifecycle()
    val pairingMessage by AdbPairingService.message.collectAsStateWithLifecycle()
    var showPairDialog by remember { mutableStateOf(false) }
    var showPortDialog by remember { mutableStateOf(false) }

    val virtualPc by VirtualPc.state.collectAsStateWithLifecycle()
    var otherDevice by rememberSaveable { mutableStateOf(false) }
    val withNotifications = rememberNotificationGate(vm)

    fun step(number: Int, title: String) = if (vm.isTv) title else "$number. $title"
    // Hidden once port 5555 is connected, so the link moves up one step then.
    val portConnected = vm.accessMode == AccessMode.PORT_5555 && vm.hasVirtualPc && adb is AdbStatus.Connected && !virtualPc.running
    val linkPanel: @Composable () -> Unit = {
        Panel(
            title = step(if (portConnected) 3 else 4, "Connect"),
            trailing = {
                when (val s = adb) {
                    is AdbStatus.Connected -> Pill("connected, port ${s.port}", Tone.GOOD)
                    AdbStatus.Connecting -> Pill("connecting", Tone.WARN)
                    is AdbStatus.Failed -> Pill("failed", Tone.BAD)
                    AdbStatus.Disconnected -> Pill("not connected", Tone.IDLE)
                }
            },
        ) {
            (adb as? AdbStatus.Failed)?.let { Text(it.message, color = Np.Red, fontSize = 13.sp) }
            if (portConnected) {
                if (!vm.usbDebugging) {
                    Text(USB_DEBUGGING_OFF, color = Np.Amber, fontSize = 13.sp)
                    Button(onClick = vm::openDeveloperOptions, modifier = Modifier.fillMaxWidth()) { Text("Turn on USB debugging") }
                }
                Hint(PORT_OPEN_TEXT)
                OutlinedButton(onClick = vm::closePort5555, modifier = Modifier.fillMaxWidth()) { Text("Close port 5555") }
            } else {
                if (vm.accessMode == AccessMode.PORT_5555 && vm.hasVirtualPc) {
                    Hint("The Virtual PC does this by itself. After opening the port with a computer, tap Connect.")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.connectAdb() }, enabled = !virtualPc.running, modifier = Modifier.weight(1f)) { Text("Connect") }
                    if (vm.accessMode == AccessMode.WIRELESS_DEBUGGING) {
                        OutlinedButton(onClick = { showPortDialog = true }, modifier = Modifier.weight(1f)) {
                            Text("Enter port")
                        }
                    }
                }
            }
        }
    }

    TwoPane(first = {
        if (!vm.isTv) {
            Panel(title = "1. Which device do you play on?") {
                ModeOption("Android phone", "The gamepad is connected to this phone.", !otherDevice) { otherDevice = false }
                ModeOption("A TV or TV box", "This phone prepares the TV over Wi-Fi.", otherDevice) { otherDevice = true }
            }
        }
        if (!otherDevice) Panel(title = if (vm.isTv) "How do you want to connect?" else "2. How do you want to connect?") {
            Hint(
                "A virtual controller needs shell rights. Pick one way to get them; only Root needs a rooted device.",
            )
            ModeOption(
                "Wireless debugging", "Android 11 or newer. Pair once, no computer needed.",
                vm.accessMode == AccessMode.WIRELESS_DEBUGGING,
            ) { vm.selectAccessMode(AccessMode.WIRELESS_DEBUGGING) }
            ModeOption(
                "Port 5555",
                if (vm.hasVirtualPc) "Works without Wi-Fi. Open the port once after every reboot, on this phone or with a computer."
                else "Any Android version. A computer opens the port after every reboot.",
                vm.accessMode == AccessMode.PORT_5555,
            ) { vm.selectAccessMode(AccessMode.PORT_5555) }
            ModeOption(
                "Root", "Rooted phones. No Wi-Fi, pairing or computer required.",
                vm.accessMode == AccessMode.ROOT,
            ) { vm.selectAccessMode(AccessMode.ROOT) }
        }
    }, second = {
        if (otherDevice) TvSetupPanel(vm) else when (vm.accessMode) {
            AccessMode.WIRELESS_DEBUGGING -> {
                Panel(
                    title = step(3, "Pair with Wireless debugging"),
                    trailing = { if (vm.paired) Pill("paired", Tone.GOOD) },
                ) {
                    if (Build.VERSION.SDK_INT < 30) {
                        Text("Wireless debugging needs Android 11. Use Port 5555 or Root on this phone.", color = Np.Amber, fontSize = 13.sp)
                    }
                    if (!vm.onWifi && !vm.hotspotOffline) {
                        Text(
                            "This device is not on Wi-Fi. Android turns Wireless debugging straight back off without " +
                                "Wi-Fi, also on Ethernet. Turn Wi-Fi on and join a network (Ethernet can stay plugged in).",
                            color = Np.Amber, fontSize = 13.sp,
                        )
                    }
                    if (vm.isTv) {
                        Text(
                            "On a TV the pairing code disappears as soon as you leave the dialog, and TVs show no " +
                                "notification to type it into. Set the TV up from a phone instead: open NeuroPad on the " +
                                "phone, Connection > \"A TV or TV box\", then choose Port 5555 here.",
                            color = Np.Amber, fontSize = 13.sp,
                        )
                    }
                    Step(1, "Connect to Wi-Fi, open Developer options and turn on Wireless debugging.")
                    Step(2, "Tap the Wireless debugging text itself, then \"Pair device with pairing code\".")
                    Step(3, "A NeuroPad notification appears. Type the six digit code into it.")
                    Step(4, "Come back here. The connection is made automatically.")
                    when (pairing) {
                        AdbPairingService.State.SEARCHING -> Pill("waiting for the pairing dialog", Tone.WARN)
                        AdbPairingService.State.FOUND -> Pill("enter the code in the notification", Tone.INFO)
                        AdbPairingService.State.PAIRING -> Pill("pairing", Tone.WARN)
                        AdbPairingService.State.FAILED -> Text(pairingMessage, color = Np.Red, fontSize = 13.sp)
                        else -> Unit
                    }
                    Button(onClick = { withNotifications(vm::startNotificationPairing) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Start pairing")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showPairDialog = true }, modifier = Modifier.weight(1f)) {
                            Text("Pair manually")
                        }
                        OutlinedButton(onClick = vm::openDeveloperOptions, modifier = Modifier.weight(1f)) {
                            Text("Developer options")
                        }
                    }
                    Hint("If pairing hangs on MIUI / HyperOS, disable battery optimisation for NeuroPad in Settings.")
                }
                linkPanel()
                Panel(title = "No Wi-Fi around?") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Offline mode (mobile hotspot)", fontWeight = FontWeight.Medium)
                            Hint("Wireless debugging also works on the network of your own hotspot.")
                        }
                        Switch(checked = vm.hotspotOffline, onCheckedChange = vm::updateHotspotOffline)
                    }
                    if (vm.hotspotOffline) {
                        Hint("Turn the hotspot on first, then enable Wireless debugging and connect.")
                        OutlinedButton(onClick = vm::openHotspotSettings, modifier = Modifier.fillMaxWidth()) {
                            Text("Open hotspot settings")
                        }
                    }
                }
            }
            AccessMode.PORT_5555 -> {
                if (!vm.hasVirtualPc) {
                    ComputerPanel(vm, step(3, "Set up with a computer"))
                } else if (!portConnected) {
                    var withComputer by rememberSaveable { mutableStateOf(false) }
                    Panel(title = step(3, "Open the port")) {
                        ModeOption("On this phone", "The Virtual PC does it. No computer, cable or root.", !withComputer) { withComputer = false }
                        ModeOption("With a computer", "Over a USB cable, with the port activator.", withComputer) { withComputer = true }
                    }
                    if (withComputer) ComputerPanel(vm) else VirtualPcPanel(vm, withNotifications, onTypeCode = { showPairDialog = true })
                }
                linkPanel()
            }
            AccessMode.ROOT -> Panel(title = "Root mode") {
                StatusRow("Superuser access granted", "The driver runs through su. No ADB link is needed.", Tone.GOOD)
                Hint("Keep NeuroPad allowed in your root manager (Magisk, KernelSU, APatch).")
            }
        }
    })

    if (showPairDialog) {
        var port by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPairDialog = false },
            containerColor = Np.SurfaceHigh,
            title = { Text("Pair manually") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Hint("Both values are shown under \"Pair device with pairing code\". Use split screen so the dialog stays open.")
                    NumberField(port, "Pairing port (after the colon)") { port = it }
                    NumberField(code, "Six digit pairing code") { code = it }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = (port.toIntOrNull() ?: 0) in 1024..65535 && code.length >= 6,
                    onClick = {
                        showPairDialog = false
                        vm.pairManually(port.toInt(), code)
                    },
                ) { Text("Pair") }
            },
            dismissButton = { TextButton(onClick = { showPairDialog = false }) { Text("Cancel") } },
        )
    }

    if (showPortDialog) {
        var port by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPortDialog = false },
            containerColor = Np.SurfaceHigh,
            title = { Text("Connection port") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Hint("Shown on the Wireless debugging screen as \"IP address & Port\", for example 192.168.1.20:39423. Enter the number after the colon.")
                    NumberField(port, "Port, e.g. 39423") { port = it }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = (port.toIntOrNull() ?: 0) in 1024..65535,
                    onClick = {
                        showPortDialog = false
                        vm.connectAdb(port.toInt())
                    },
                ) { Text("Connect") }
            },
            dismissButton = { TextButton(onClick = { showPortDialog = false }) { Text("Cancel") } },
        )
    }
}

/**
 * Runs an action that needs the pairing notification, asking for the permission first. On
 * Android 13+ a fresh install may not show notifications, so the code box stayed invisible.
 */
@Composable
private fun rememberNotificationGate(vm: AppViewModel): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = waiting
        waiting = null
        if (granted) action?.invoke() else vm.openNotificationSettings()
    }
    return { action ->
        when {
            NotificationManagerCompat.from(context).areNotificationsEnabled() -> action()
            Build.VERSION.SDK_INT >= 33 -> {
                waiting = action
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> vm.openNotificationSettings()
        }
    }
}

private const val PORT_OPEN_TEXT = "Works without Wi-Fi, also after closing NeuroPad, until the phone restarts. Leave USB debugging on. " +
    "Other devices on your network can see the port, but cannot use it unless you allow them."

private const val USB_DEBUGGING_OFF =
    "USB debugging is off. Turn it on in Developer options (no cable needed). Without it, Android closes port 5555 when Wi-Fi goes off."

@Composable
private fun ComputerPanel(vm: AppViewModel, title: String = "Set up with a computer") {
    Panel(title = title) {
        if (vm.isTv) {
            Hint("No computer? Open NeuroPad on your phone: Connection > \"A TV or TV box\" opens port 5555 on this TV over Wi-Fi.")
        }
        Step(1, "Enable USB debugging and connect the phone to a computer.")
        Step(2, "Run the one-click installer, or the activator script, on the computer.")
        Step(3, "Unplug the cable and tap Connect below.")
        Hint("Android closes port 5555 on every reboot. Run the activator again afterwards; the app itself stays installed.")
        OutlinedButton(onClick = vm::shareActivatorScript, modifier = Modifier.fillMaxWidth()) {
            Text("Share PC activator script")
        }
        TextButton(onClick = { vm.openUrl(AppViewModel.REPO_URL + "/releases/latest") }) {
            Text("Get the one-click installer")
        }
    }
}

/** Opens port 5555 on this phone, in the place of a computer; see [VirtualPc]. */
@Composable
private fun VirtualPcPanel(vm: AppViewModel, withNotifications: (() -> Unit) -> Unit, onTypeCode: () -> Unit) {
    val pc by VirtualPc.state.collectAsStateWithLifecycle()
    Panel(
        title = "Virtual PC",
        trailing = {
            when {
                pc.running -> Pill("running", Tone.WARN)
                pc.phase == VirtualPc.Phase.FAILED -> Pill("failed", Tone.BAD)
                else -> Pill("off", Tone.IDLE)
            }
        },
    ) {
        Hint("Opens port 5555 on this phone without a computer or a cable, then switches itself off.")
        val need = if (pc.running) VirtualPc.Need.NOTHING else vm.virtualPcNeed
        if (need != VirtualPc.Need.NOTHING) {
            when (need) {
                VirtualPc.Need.USB_DEBUGGING -> Text(USB_DEBUGGING_OFF, color = Np.Amber, fontSize = 13.sp)
                VirtualPc.Need.WIFI ->
                    Text("Connect to Wi-Fi first. It is only needed while the port is being opened.", color = Np.Amber, fontSize = 13.sp)
                VirtualPc.Need.WIRELESS_DEBUGGING -> {
                    Text("Wireless debugging is off. Turn it on in Developer options.", color = Np.Amber, fontSize = 13.sp)
                    if (!vm.paired) Hint("Then open \"Pair device with pairing code\" there and type the code into NeuroPad's notification. The rest runs by itself.")
                }
                else -> Unit
            }
        } else when (pc.phase) {
            VirtualPc.Phase.OFF, VirtualPc.Phase.DONE -> {
                Hint(if (vm.paired) "Everything is ready. No code is needed this time." else "Everything is ready. Android asks for a pairing code this first time.")
            }
            VirtualPc.Phase.PAIRING -> {
                Step(1, "In Developer options, turn on Wireless debugging and tap its text, then \"Pair device with pairing code\".")
                Step(2, "Leave the code on screen, pull down your notifications, tap Enter pairing code on NeuroPad's and type the six digits. The port is found for you.")
            }
            VirtualPc.Phase.STARTING -> Hint("Starting")
            VirtualPc.Phase.SEARCHING -> Hint("Looking for Wireless debugging on this phone. This can take a minute.")
            VirtualPc.Phase.OPENING -> Hint("Opening port 5555")
            VirtualPc.Phase.CONNECTING -> Hint("Connecting. If Android asks to allow debugging, tap Allow.")
            VirtualPc.Phase.FAILED -> Text(pc.message, color = Np.Red, fontSize = 13.sp)
        }
        when {
            pc.running -> {
                if (pc.phase == VirtualPc.Phase.PAIRING) {
                    Button(onClick = vm::openDeveloperOptions, modifier = Modifier.fillMaxWidth()) { Text("Open Developer options") }
                }
                OutlinedButton(onClick = vm::stopVirtualPc, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
                if (pc.phase == VirtualPc.Phase.PAIRING) {
                    TextButton(onClick = onTypeCode) { Text("No notification? Type the code here (split screen)") }
                }
            }
            need == VirtualPc.Need.WIFI ->
                Button(onClick = vm::openWifiSettings, modifier = Modifier.fillMaxWidth()) { Text("Connect to Wi-Fi") }
            need == VirtualPc.Need.WIRELESS_DEBUGGING ->
                Button(
                    // Without a pairing, start right away: that puts up the notification for the code.
                    onClick = { if (vm.paired) vm.openDeveloperOptions() else withNotifications { vm.startVirtualPc() } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Turn on Wireless debugging") }
            need == VirtualPc.Need.USB_DEBUGGING ->
                Button(onClick = vm::openDeveloperOptions, modifier = Modifier.fillMaxWidth()) { Text("Turn on USB debugging") }
            else -> {
                Button(
                    // Only pairing needs the notification; later runs do not.
                    onClick = { if (vm.paired) vm.startVirtualPc() else withNotifications { vm.startVirtualPc() } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Start Virtual PC") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::openDeveloperOptions, modifier = Modifier.weight(1f)) { Text("Developer options") }
                    if (vm.paired && pc.phase == VirtualPc.Phase.FAILED) {
                        OutlinedButton(onClick = { withNotifications { vm.startVirtualPc(pairAgain = true) } }, modifier = Modifier.weight(1f)) { Text("Pair again") }
                    }
                }
                if (vm.paired && pc.phase == VirtualPc.Phase.FAILED) {
                    var port by rememberSaveable { mutableStateOf("") }
                    Hint("Or type the number after the colon under \"IP address & Port\" on the Wireless debugging screen:")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { NumberField(port, "Port", maxLength = 5) { port = it } }
                        OutlinedButton(
                            onClick = { port.toIntOrNull()?.let { vm.startVirtualPc(port = it) } },
                            enabled = (port.toIntOrNull() ?: 0) in 1024..65535,
                        ) { Text("Use port") }
                    }
                }
            }
        }
        CommandLog()
    }
}

/** What the Virtual PC is doing, line by line, since its last start. */
@Composable
private fun CommandLog() {
    val log by BridgeState.log.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val lines = remember(log) { virtualPcLines(log) }
    if (lines.isEmpty()) return
    val scroll = rememberScrollState()
    LaunchedEffect(lines.size) { scroll.animateScrollTo(scroll.maxValue) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Command log", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        TextButton(onClick = { clipboard.setText(AnnotatedString(lines.joinToString("\n"))) }) { Text("Copy") }
    }
    Text(
        lines.joinToString("\n"),
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        color = Np.TextDim,
        modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(10.dp))
            .background(Np.Background).verticalScroll(scroll).padding(10.dp),
    )
}

internal fun virtualPcLines(log: List<String>): List<String> {
    val tag = "[${PhoneVirtualPcHost.LOG_TAG}]"
    val start = log.indexOfLast { it.endsWith("$tag Starting") }
    if (start < 0) return emptyList()
    val shown = listOf(tag, "[Search]", "[ADB]", "[Port 5555]")
    return log.drop(start).filter { line -> shown.any { it in line } }.map { it.replace("$tag ", "") }
}

/**
 * Opens port 5555 on a TV (or any other Android device on the same Wi-Fi) from this phone,
 * as `adb pair` + `adb connect` + `adb tcpip 5555` would from a computer.
 */
@Composable
private fun TvSetupPanel(vm: AppViewModel) {
    var host by remember { mutableStateOf("") }
    var pairPort by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }
    Panel(title = "2. Open port 5555 on the TV") {
        Hint("For Android TV and TV boxes, which cannot show the pairing code and NeuroPad at the same time. Phone and TV must be on the same Wi-Fi.")
        Step(1, "On the TV: Developer options > Wireless debugging > on (the TV needs Wi-Fi for this).")
        Step(2, "Open \"Pair device with pairing code\" on the TV and leave that dialog open.")
        Step(3, "Type the TV's IP address, both ports and the code here, then tap the button.")
        Step(4, "On the TV, open NeuroPad, choose Port 5555 and tap Connect.")
        OutlinedTextField(
            value = host,
            onValueChange = { text -> host = text.filter { it.isDigit() || it == '.' }.take(15) },
            label = { Text("TV IP address, e.g. 192.168.1.40") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) { NumberField(pairPort, "Pairing port", maxLength = 5) { pairPort = it } }
            Column(Modifier.weight(1f)) { NumberField(code, "Pairing code") { code = it } }
        }
        NumberField(connectPort, "Port under \"IP address & Port\"", maxLength = 5) { connectPort = it }
        Hint("Already paired before? Leave the pairing port and code empty.")
        vm.tvSetupMessage?.let { Text(it, fontSize = 13.sp, color = Np.TextDim) }
        Button(
            enabled = host.count { it == '.' } == 3 && (connectPort.toIntOrNull() ?: 0) in 1..65535 &&
                (code.isEmpty() || ((pairPort.toIntOrNull() ?: 0) in 1..65535 && code.length == 6)),
            onClick = { vm.setUpOtherDevice(host, pairPort.toIntOrNull() ?: 0, code, connectPort.toInt()) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Pair and open port 5555") }
        Hint("Like any \"adb tcpip 5555\", the port closes when the TV restarts. Do this again afterwards.")
    }
}

@Composable
private fun NumberField(value: String, label: String, maxLength: Int = 6, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onChange(text.filter(Char::isDigit).take(maxLength)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ModeOption(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (selected) Np.Violet.copy(alpha = 0.14f) else Np.SurfaceHigh)
            .border(1.dp, if (selected) Np.Violet else Np.Outline, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Np.TextDim, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row {
        Text(
            "$number",
            color = Np.Text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.size(22.dp).clip(CircleShape).background(Np.Violet.copy(alpha = 0.35f)).padding(top = 3.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 14.sp, lineHeight = 19.sp)
    }
}

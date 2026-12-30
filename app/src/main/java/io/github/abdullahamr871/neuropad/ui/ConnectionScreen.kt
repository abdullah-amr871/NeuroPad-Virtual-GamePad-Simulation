package io.github.abdullahamr871.neuropad.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdullahamr871.neuropad.adb.AdbPairingService
import io.github.abdullahamr871.neuropad.adb.PhoneVirtualPcHost
import io.github.abdullahamr871.neuropad.adb.VirtualPc
import io.github.abdullahamr871.neuropad.bridge.AccessMode
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState

/**
 * Guides through the connection to Android, one step at a time. The page always opens with the
 * ways to connect, none of them preselected; then only the step that has to be done now is open.
 * Whatever is chosen here, a connection that works stays.
 */
@Composable
fun ConnectionScreen(vm: AppViewModel, onDone: () -> Unit = {}) {
    val adb by BridgeState.adb.collectAsStateWithLifecycle()
    val virtualPc by VirtualPc.state.collectAsStateWithLifecycle()
    var typeCode by remember { mutableStateOf(false) }
    var typePort by remember { mutableStateOf(false) }
    var forTv by rememberSaveable { mutableStateOf(false) }
    var withComputer by rememberSaveable { mutableStateOf(!vm.hasVirtualPc) }
    // Until a way is picked on this visit. A Virtual PC that is already at work shows its progress.
    var choosing by rememberSaveable { mutableStateOf(!virtualPc.running) }
    // With a connection there is nothing to choose, unless it is asked for.
    var changing by rememberSaveable { mutableStateOf(false) }

    val link = (adb as? AdbStatus.Connected)?.takeIf { !virtualPc.running }
    val onPort5555 = link?.port == PhoneVirtualPcHost.PORT
    val portOpen = vm.port5555Open && !virtualPc.running
    val pick = { mode: AccessMode ->
        vm.selectAccessMode(mode)
        changing = false
        // Root asks for permission first; the page moves on once it is granted.
        if (mode != AccessMode.ROOT) choosing = false
    }

    OnePane {
        val root = vm.accessMode == AccessMode.ROOT
        val connected = !forTv && (link != null || root)
        val asking = choosing && (!connected || changing)
        if (connected) {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepMark(1, StepState.DONE)
                    Text("Connected", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp))
                }
                Hint(
                    when {
                        root -> "Through root. Keep NeuroPad allowed in your root manager."
                        onPort5555 -> "Through port 5555, also without Wi-Fi. It lasts until Android restarts."
                        else -> "Through Wireless debugging. Keep Wi-Fi on while you play."
                    },
                )
                if (onPort5555 && !root && !vm.usbDebugging && !vm.isTv) {
                    Warning(USB_DEBUGGING_OFF)
                    SideButton("Turn on USB debugging", onClick = vm::openDeveloperOptions)
                }
                MainButton("Continue", onClick = onDone)
                if (!root && onPort5555 && vm.hasVirtualPc) {
                    SideButton("Close port 5555", onClick = vm::closePort5555)
                } else if (!root && !onPort5555 && !asking && (choosing || vm.accessMode != AccessMode.PORT_5555)) {
                    SideButton("Play without Wi-Fi") { pick(AccessMode.PORT_5555) }
                }
            }
        }
        when {
            asking -> ChooseWay(vm, forTv, onForTv = { forTv = it }, onPick = pick)
            choosing -> Unit // connected already
            forTv -> TvSetupPanel(vm)
            root || onPort5555 -> Unit
            vm.accessMode == AccessMode.WIRELESS_DEBUGGING ->
                if (link == null) WirelessSteps(vm, (adb as? AdbStatus.Failed)?.message, { typeCode = true }, { typePort = true })
            portOpen -> OpenPort(vm, (adb as? AdbStatus.Failed)?.message ?: virtualPc.message.takeIf { virtualPc.phase == VirtualPc.Phase.FAILED })
            withComputer -> ComputerSteps(vm, (adb as? AdbStatus.Failed)?.message)
            else -> PhoneSteps(vm) { typeCode = true }
        }
        if (!asking && !virtualPc.running) {
            if (!choosing && vm.accessMode == AccessMode.PORT_5555 && vm.hasVirtualPc && !onPort5555 && !portOpen && !forTv) {
                TextButton(onClick = { withComputer = !withComputer }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(if (withComputer) "Do it without a computer" else "Use a computer instead")
                }
            }
            TextButton(onClick = { choosing = true; changing = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Choose another way to connect")
            }
        } else if (asking && forTv) {
            MainButton("Set up the TV") { choosing = false }
        }
    }

    if (typeCode) {
        var port by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { typeCode = false },
            containerColor = Np.SurfaceHigh,
            title = { Text("Type the code") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Hint("Both numbers are shown under \"Pair device with pairing code\". Use split screen so that dialog stays open.")
                    NumberField(code, "Pairing code, six digits") { code = it }
                    NumberField(port, "Port, after the colon", maxLength = 5) { port = it }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = (port.toIntOrNull() ?: 0) in 1024..65535 && code.length >= 6,
                    onClick = {
                        typeCode = false
                        vm.pairManually(port.toInt(), code)
                    },
                ) { Text("Pair") }
            },
            dismissButton = { TextButton(onClick = { typeCode = false }) { Text("Cancel") } },
        )
    }

    if (typePort) {
        var port by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { typePort = false },
            containerColor = Np.SurfaceHigh,
            title = { Text("Type the port") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Hint("The Wireless debugging screen shows it under \"IP address & Port\", after the colon. In 192.168.1.20:39423 it is 39423.")
                    NumberField(port, "Port", maxLength = 5) { port = it }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = (port.toIntOrNull() ?: 0) in 1024..65535,
                    onClick = {
                        typePort = false
                        vm.connectAdb(port.toInt())
                    },
                ) { Text("Connect") }
            },
            dismissButton = { TextButton(onClick = { typePort = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ChooseWay(vm: AppViewModel, forTv: Boolean, onForTv: (Boolean) -> Unit, onPick: (AccessMode) -> Unit) {
    if (!vm.isTv) {
        Panel(title = "Where do you play?") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Choice("Android phone", !forTv, Modifier.weight(1f)) { onForTv(false) }
                Choice("A TV or TV box", forTv, Modifier.weight(1f)) { onForTv(true) }
            }
        }
    }
    if (!forTv) {
        Panel(title = "How do you want to connect?") {
            Hint("You only need one, for USB and Bluetooth gamepads alike.")
            val canPair = Build.VERSION.SDK_INT >= 30
            if (canPair) Way("Wireless debugging", "Set up once. Needs Wi-Fi while you play.") { onPick(AccessMode.WIRELESS_DEBUGGING) }
            Way(
                "Port 5555",
                if (vm.hasVirtualPc) "Play without Wi-Fi. Set up again after a restart."
                else "Play without Wi-Fi. A computer sets it up after every restart.",
            ) { onPick(AccessMode.PORT_5555) }
            Way("Root", "Only for rooted devices.") { onPick(AccessMode.ROOT) }
        }
    }
}

@Composable
private fun Way(title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Np.SurfaceHigh)
            .clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Hint(detail)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Np.TextDim)
    }
}

/** One of a few options next to each other. */
@Composable
fun Choice(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier.clip(shape).background(if (selected) Np.Action else Np.SurfaceHigh)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, color = if (selected) Color.White else Np.Text)
    }
}

private fun stateOf(step: Int, now: Int) = if (step < now) StepState.DONE else if (step == now) StepState.NOW else StepState.LATER

/** Connects through Wireless debugging, which Android keeps on only while there is Wi-Fi. */
@Composable
private fun WirelessSteps(vm: AppViewModel, error: String?, onTypeCode: () -> Unit, onTypePort: () -> Unit) {
    val pairing by AdbPairingService.state.collectAsStateWithLifecycle()
    val pairingMessage by AdbPairingService.message.collectAsStateWithLifecycle()
    val withNotifications = rememberNotificationGate(vm)
    var pairAgain by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pairing) { if (pairing == AdbPairingService.State.PAIRED) pairAgain = false }
    val paired = vm.paired && !pairAgain
    val now = when {
        !vm.onWifi && !vm.hotspotOffline -> 1
        !paired || !vm.wirelessDebugging -> 2
        else -> 3
    }
    Panel(title = "Wireless debugging") {
        if (vm.isTv) Warning(TV_PAIRING)
        SetupStep(1, stateOf(1, now), if (vm.hotspotOffline) "Use your own hotspot" else "Connect to Wi-Fi") {
            Hint("Android turns Wireless debugging off without it.")
            MainButton("Open Wi-Fi settings", onClick = vm::openWifiSettings)
            TextButton(onClick = {
                vm.updateHotspotOffline(true)
                vm.openHotspotSettings()
            }) { Text("No Wi-Fi? Use a hotspot") }
        }
        SetupStep(2, stateOf(2, now), if (paired) "Turn on Wireless debugging" else "Pair NeuroPad with Android") {
            if (paired) {
                Hint("It is in Developer options. NeuroPad then connects by itself.")
                MainButton("Open Developer options", onClick = vm::openDeveloperOptions)
            } else {
                PairingHelp()
                when (pairing) {
                    AdbPairingService.State.SEARCHING -> Pill("Waiting for the pairing code screen", Tone.WARN)
                    AdbPairingService.State.FOUND -> Pill("Type the code into the notification", Tone.INFO)
                    AdbPairingService.State.PAIRING -> Pill("Pairing", Tone.WARN)
                    AdbPairingService.State.FAILED -> Warning(pairingMessage, Tone.BAD)
                    else -> Unit
                }
                MainButton("Start pairing") { withNotifications(vm::startNotificationPairing) }
                TextButton(onClick = onTypeCode) { Text("No notification? Type the code here") }
                if (!vm.batteryExempt) {
                    TextButton(onClick = vm::requestBatteryExemption) { Text("Pairing gets stuck? Let NeuroPad keep running") }
                }
            }
        }
        SetupStep(3, stateOf(3, now), "Connect", last = true) {
            if (error != null) Warning(error, Tone.BAD)
            MainButton("Connect") { vm.connectAdb() }
            TextButton(onClick = onTypePort) { Text("Type the port instead") }
            if (error != null) TextButton(onClick = { pairAgain = true }) { Text("Pair again") }
        }
    }
}

@Composable
private fun PairingHelp() {
    Hint("1. In Developer options, turn on Wireless debugging and tap its name.")
    Hint("2. Tap \"Pair device with pairing code\" and leave the code on the screen.")
    Hint("3. Pull down your notifications and type the code into NeuroPad's.")
}

/** The port is open already, so only Android's question whether NeuroPad may use it is left. */
@Composable
private fun OpenPort(vm: AppViewModel, error: String?) {
    Panel(title = "Port 5555 is open") {
        if (error != null) Warning(error, Tone.BAD)
        else Hint("If Android asks to allow debugging, tick \"Always allow\" and tap Allow.")
        MainButton("Connect") { vm.connectAdb() }
    }
}

/** Opens port 5555 on this phone, in the place of a computer; see [VirtualPc]. */
@Composable
private fun PhoneSteps(vm: AppViewModel, onTypeCode: () -> Unit) {
    val pc by VirtualPc.state.collectAsStateWithLifecycle()
    val withNotifications = rememberNotificationGate(vm)
    val need = if (pc.running) VirtualPc.Need.NOTHING else vm.virtualPcNeed
    val now = when {
        pc.phase == VirtualPc.Phase.PAIRING -> 3
        pc.running -> 4
        need == VirtualPc.Need.USB_DEBUGGING -> 1
        need == VirtualPc.Need.WIFI -> 2
        need == VirtualPc.Need.WIRELESS_DEBUGGING -> 3
        !vm.paired -> 3
        else -> 4
    }
    Panel(title = "Port 5555") {
        SetupStep(1, stateOf(1, now), "Turn on USB debugging") {
            Hint("It is in Developer options. No cable is needed, and it has to stay on.")
            MainButton("Turn on USB debugging", onClick = vm::openDeveloperOptions)
        }
        SetupStep(2, stateOf(2, now), "Connect to Wi-Fi") {
            Hint("Only until the port is open. After that you can play without it.")
            MainButton("Open Wi-Fi settings", onClick = vm::openWifiSettings)
        }
        SetupStep(3, stateOf(3, now), if (vm.paired && !pc.running) "Turn on Wireless debugging" else "Pair NeuroPad with Android") {
            when {
                pc.phase == VirtualPc.Phase.PAIRING -> {
                    PairingHelp()
                    MainButton("Open Developer options", onClick = vm::openDeveloperOptions)
                    TextButton(onClick = onTypeCode) { Text("No notification? Type the code here") }
                    TextButton(onClick = vm::stopVirtualPc) { Text("Cancel") }
                }
                vm.paired -> {
                    Hint("It is in Developer options. You can turn it off again once the port is open.")
                    MainButton("Turn on Wireless debugging", onClick = vm::openDeveloperOptions)
                }
                else -> {
                    PairingHelp()
                    // Starting puts up the notification for the code. The rest then runs by itself.
                    MainButton("Start pairing") { withNotifications { vm.startVirtualPc() } }
                }
            }
        }
        SetupStep(4, stateOf(4, now), "Open the port", last = true) {
            if (pc.running) {
                LinearProgressIndicator(
                    progress = {
                        when (pc.phase) {
                            VirtualPc.Phase.SEARCHING -> 0.35f
                            VirtualPc.Phase.OPENING -> 0.7f
                            VirtualPc.Phase.CONNECTING -> 0.9f
                            else -> 0.1f
                        }
                    },
                    modifier = Modifier.fillMaxWidth(), color = Np.Cyan, trackColor = Np.SurfaceHigh,
                )
                Hint(
                    when (pc.phase) {
                        VirtualPc.Phase.SEARCHING -> "Looking for Wireless debugging. This can take a minute."
                        VirtualPc.Phase.OPENING -> "Opening port 5555."
                        VirtualPc.Phase.CONNECTING -> "Connecting. If Android asks to allow debugging, tap Allow."
                        else -> "Starting the Virtual PC."
                    },
                )
                SideButton("Cancel", onClick = vm::stopVirtualPc)
            } else {
                if (pc.phase == VirtualPc.Phase.FAILED) Warning(pc.message, Tone.BAD)
                else Hint("The Virtual PC does what a computer would do, then switches itself off.")
                MainButton("Start Virtual PC") { if (vm.paired) vm.startVirtualPc() else withNotifications { vm.startVirtualPc() } }
                if (vm.paired && pc.phase == VirtualPc.Phase.FAILED) {
                    TextButton(onClick = { withNotifications { vm.startVirtualPc(pairAgain = true) } }) { Text("Pair again") }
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
    }
    if (pc.running || pc.phase == VirtualPc.Phase.FAILED) CommandLog()
}

/** Port 5555 opened over a cable, with the installer or the script. */
@Composable
private fun ComputerSteps(vm: AppViewModel, error: String?) {
    val now = if (!vm.usbDebugging && !vm.isTv) 1 else 2
    Panel(title = "Port 5555 with a computer") {
        if (vm.isTv) Hint("No computer? Open NeuroPad on your phone, then Connection > \"A TV or TV box\".")
        SetupStep(1, stateOf(1, now), "Turn on USB debugging") {
            Hint("It is in Developer options, and it has to stay on.")
            MainButton("Turn on USB debugging", onClick = vm::openDeveloperOptions)
        }
        SetupStep(2, stateOf(2, now), "Run the installer on a computer") {
            Hint("Connect this device to the computer with a USB cable, then run it. Do this again after every restart.")
            MainButton("Get the installer") { vm.openUrl(AppViewModel.REPO_URL + "/releases/latest") }
            SideButton("Share a small script instead", onClick = vm::shareActivatorScript)
        }
        SetupStep(3, if (now == 1) StepState.LATER else StepState.NOW, "Unplug the cable and connect", last = true) {
            if (error != null) Warning(error, Tone.BAD)
            SideButton("Connect") { vm.connectAdb() }
        }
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

private const val USB_DEBUGGING_OFF =
    "USB debugging is off. Without it, Android closes port 5555 when Wi-Fi goes off."

private const val TV_PAIRING = "On a TV the pairing code disappears as soon as you leave its screen. Set the TV up from a phone " +
    "instead: open NeuroPad on the phone, then Connection > \"A TV or TV box\". After that, choose Port 5555 here."

/** What the Virtual PC is doing, line by line, since its last start. */
@Composable
private fun CommandLog() {
    val log by BridgeState.log.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val lines = remember(log) { virtualPcLines(log) }
    if (lines.isEmpty()) return
    val scroll = rememberScrollState()
    LaunchedEffect(lines.size) { scroll.animateScrollTo(scroll.maxValue) }
    Panel {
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
    var host by rememberSaveable { mutableStateOf("") }
    var pairPort by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var connectPort by rememberSaveable { mutableStateOf("") }
    Panel(title = "Set up a TV from your phone") {
        Hint("The TV and the phone must be on the same Wi-Fi.")
        SetupStep(1, StepState.NOW, "On the TV") {
            Hint("In Developer options, turn on Wireless debugging. Open \"Pair device with pairing code\" and leave it open.")
        }
        SetupStep(2, StepState.NOW, "Type what the TV shows") {
            OutlinedTextField(
                value = host,
                onValueChange = { text -> host = text.filter { it.isDigit() || it == '.' }.take(15) },
                label = { Text("IP address, e.g. 192.168.1.40") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            NumberField(connectPort, "Port under \"IP address & Port\"", maxLength = 5) { connectPort = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) { NumberField(pairPort, "Pairing port", maxLength = 5) { pairPort = it } }
                Column(Modifier.weight(1f)) { NumberField(code, "Pairing code") { code = it } }
            }
            Hint("Paired before? Leave the pairing port and code empty.")
            MainButton(
                "Open port 5555 on the TV",
                enabled = host.count { it == '.' } == 3 && (connectPort.toIntOrNull() ?: 0) in 1..65535 &&
                    (code.isEmpty() || ((pairPort.toIntOrNull() ?: 0) in 1..65535 && code.length == 6)),
            ) { vm.setUpOtherDevice(host, pairPort.toIntOrNull() ?: 0, code, connectPort.toInt()) }
            vm.tvSetupMessage?.let { Hint(it) }
        }
        SetupStep(3, StepState.NOW, "On the TV, open NeuroPad", last = true) {
            Hint("Choose Port 5555 and tap Connect. Do all of this again after the TV restarts.")
        }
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

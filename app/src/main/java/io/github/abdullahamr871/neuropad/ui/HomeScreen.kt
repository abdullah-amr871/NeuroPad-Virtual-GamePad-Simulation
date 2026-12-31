package io.github.abdullahamr871.neuropad.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.BridgeStatus

/** What the user can do now: one title, one sentence, one button. */
private class Now(val title: String, val text: String, val button: String?, val icon: ImageVector, val action: () -> Unit)

@Composable
fun HomeScreen(vm: AppViewModel, onStart: () -> Unit, onNavigate: (Int) -> Unit) {
    val status by BridgeState.status.collectAsStateWithLifecycle()
    val adb by BridgeState.adb.collectAsStateWithLifecycle()
    val connectedPad by BridgeState.usbDeviceName.collectAsStateWithLifecycle()
    val rumble by BridgeState.rumble.collectAsStateWithLifecycle()
    val padRumble by BridgeState.padRumble.collectAsStateWithLifecycle()
    val padNote by BridgeState.padNote.collectAsStateWithLifecycle()
    val rumbleTest by BridgeState.rumbleTest.collectAsStateWithLifecycle()

    val pad = connectedPad ?: vm.detectedPad
    val linked = adb is AdbStatus.Connected || vm.linkReady
    val on = status is BridgeStatus.Running
    val openConnection = { onNavigate(AppViewModel.TAB_CONNECTION) }
    val openTypes = { onNavigate(AppViewModel.TAB_CONTROLLER) }

    val now = when (val s = status) {
        is BridgeStatus.Running -> Now("NeuroPad is on", "Open your game and play.", null, Icons.Rounded.PowerSettingsNew, onStart)
        is BridgeStatus.Starting -> Now("Starting", s.step, null, Icons.Rounded.PowerSettingsNew, onStart)
        is BridgeStatus.Failed -> Now("Could not start", s.message, "Try again", Icons.Rounded.PowerSettingsNew, onStart)
        BridgeStatus.Stopped -> when {
            !linked && adb is AdbStatus.Connecting -> Now("Connecting", "This takes a few seconds.", null, Icons.Rounded.Link, openConnection)
            !linked -> Now("Set up the connection", "NeuroPad shows you each step.", "Start setup", Icons.Rounded.Link, openConnection)
            pad == null -> Now(
                "Connect your gamepad", "Plug it in, or pair it over Bluetooth.", "Open Bluetooth settings",
                Icons.Rounded.SportsEsports, vm::openBluetoothSettings,
            )
            !vm.profileChosen -> Now(
                "Choose the controller type", "Games see this controller and show its buttons.", "Choose",
                Icons.Rounded.SportsEsports, openTypes,
            )
            else -> Now("Ready to play", "Turn NeuroPad on, then open your game.", "Turn on", Icons.Rounded.PowerSettingsNew, onStart)
        }
    }

    TwoPane(first = {
        if (!LocalTwoPane.current) {
            Header { onNavigate(AppViewModel.TAB_SUPPORT) }
            if (!on) UpdateNotice(vm)
        }
        // Sideways the screen is short: the text and the button under the drawing need about 200 dp.
        val artWidth = ((LocalPaneHeight.current - 200.dp) * PAD_ART_RATIO).coerceIn(150.dp, 420.dp)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PadArt(
                gripped = pad != null, lit = on, heavy = rumble.left, light = rumble.right,
                label = if (on) "Turn off" else now.button ?: now.title,
                modifier = if (LocalTwoPane.current) Modifier.widthIn(max = artWidth) else Modifier.padding(vertical = 12.dp),
                onClick = now.action,
            ) {
                when {
                    on -> Unit
                    status is BridgeStatus.Starting || now.title == "Connecting" -> CircularProgressIndicator(color = Np.Cyan, strokeWidth = 4.dp)
                    else -> Icon(
                        now.icon, contentDescription = null, modifier = Modifier.size(44.dp),
                        tint = if (linked && pad != null) Color.White else Np.TextDim,
                    )
                }
            }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                now.title, fontSize = if (LocalTwoPane.current) 22.sp else 26.sp, lineHeight = if (LocalTwoPane.current) 28.sp else 32.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                color = if (status is BridgeStatus.Failed) Np.Red else Np.Text,
            )
            Spacer(Modifier.height(4.dp))
            Text(now.text, color = Np.TextDim, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
        }
        now.button?.let { MainButton(it, onClick = now.action) }
        if (status is BridgeStatus.Failed) SideButton("Report an issue") { vm.reporting = true }
        if (on) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SideButton("Test rumble", Modifier.weight(1f)) { vm.testRumble(255, 255) }
                SideButton("Turn off", Modifier.weight(1f), onClick = onStart)
            }
            rumbleTest?.let { Hint(it) }
        }
    }, second = {
        if (LocalTwoPane.current) {
            Header { onNavigate(AppViewModel.TAB_SUPPORT) }
            if (!on) UpdateNotice(vm)
        }
        // The three steps, in the order they are done.
        Panel {
            StepRow(
                1, "Connection",
                when {
                    linked -> "Ready"
                    adb is AdbStatus.Connecting -> "Connecting"
                    adb is AdbStatus.Failed -> "Needs attention"
                    else -> "Not set up"
                },
                if (linked) StepState.DONE else StepState.NOW, openConnection,
            )
            StepRow(2, "Gamepad", pad ?: "Not connected", if (pad != null) StepState.DONE else if (linked) StepState.NOW else StepState.LATER)
            // A step like the others: nothing is chosen in advance, and it is done after the two before it.
            StepRow(
                3, "Acts as", if (vm.profileChosen) vm.profile.console else "Not chosen",
                if (!linked || pad == null) StepState.LATER else if (vm.profileChosen) StepState.DONE else StepState.NOW, openTypes,
            )
        }
        if (on && (padRumble == false || padNote != null)) {
            Panel {
                // Without a note, this is a Bluetooth pad whose Android driver has no rumble.
                Warning(padNote ?: "This gamepad has no rumble over Bluetooth on Android. Try it with a USB cable.")
                if (vm.canVibrate) SwitchRow("Vibrate the phone too", "For gamepads that cannot rumble.", vm.phoneRumble, vm::updatePhoneRumble)
            }
        }
    })
}

@Composable
private fun Header(onSupport: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("NeuroPad", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        IconButton(onClick = onSupport) {
            Icon(Icons.Rounded.Favorite, contentDescription = "Support NeuroPad", tint = SupportRed)
        }
    }
}

/** Says that a newer version is out, until it is installed or the notice is closed. */
@Composable
private fun UpdateNotice(vm: AppViewModel) {
    val version = vm.updateNotice ?: return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Np.SurfaceHigh).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("NeuroPad $version is out", fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        TextButton(onClick = vm::openUpdate) { Text("Update", color = Np.Cyan, fontWeight = FontWeight.SemiBold) }
        IconButton(onClick = vm::closeUpdateNotice) {
            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Np.TextDim, modifier = Modifier.size(20.dp))
        }
    }
}

/** One line per step: what it is, and how it stands. */
@Composable
private fun StepRow(number: Int, title: String, value: String, state: StepState, onOpen: (() -> Unit)? = null) {
    val size = if (LocalTwoPane.current) 14.sp else 15.sp
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepMark(number, state)
        Text(title, fontWeight = FontWeight.Medium, fontSize = size, modifier = Modifier.padding(start = 12.dp, end = 8.dp))
        Text(
            value, color = Np.TextDim, fontSize = size, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onOpen != null) Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Np.TextDim) else Spacer(Modifier.width(8.dp))
    }
}

@Composable
fun Meter(label: String, value: Int, color: Color, modifier: Modifier = Modifier) {
    val fraction by animateFloatAsState((value / 255f).coerceIn(0f, 1f), tween(90), label = "meter")
    Column(modifier) {
        Text(label, color = Np.TextDim, fontSize = 14.sp)
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50)).background(Np.SurfaceHigh)) {
            Box(Modifier.fillMaxWidth(fraction).height(10.dp).clip(RoundedCornerShape(50)).background(color))
        }
    }
}

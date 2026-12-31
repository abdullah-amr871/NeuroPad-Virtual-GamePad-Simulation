package io.github.abdullahamr871.neuropad.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdullahamr871.neuropad.BuildConfig
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import kotlin.math.roundToInt

/** The Settings tab: what most people change on top, the rest folded away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel, onQuit: () -> Unit, onNavigate: (Int) -> Unit = {}) {
    val log by BridgeState.log.collectAsStateWithLifecycle()
    val status by BridgeState.status.collectAsStateWithLifecycle()
    val counters by BridgeState.counters.collectAsStateWithLifecycle()
    LaunchedEffect(status, counters.rumbleReports > 0) { vm.refreshChecks() }

    TwoPane(first = {
        Panel(title = "Rumble") {
            SliderRow(
                "Strength", "%.1fx".format(vm.rumbleGain),
                vm.rumbleGain, 0.5f..8f, steps = 14,
            ) { vm.updateGain((it * 2).roundToInt() / 2f) }
            if (vm.canVibrate) SwitchRow("Vibrate the phone too", "For gamepads that cannot rumble.", vm.phoneRumble, vm::updatePhoneRumble)
        }

        Panel(title = "While you play") {
            SwitchRow(
                "Turn on by itself",
                "When a gamepad connects. NeuroPad always turns off when it disconnects.",
                vm.autoStart, vm::updateAutoStart,
            )
            if (!vm.batteryExempt) {
                Warning("Android may stop NeuroPad during long sessions.")
                SideButton("Let NeuroPad keep running", onClick = vm::requestBatteryExemption)
            }
        }

        Panel {
            OpenRow("Connection", "How NeuroPad reaches Android", Icons.Rounded.Link) { onNavigate(AppViewModel.TAB_CONNECTION) }
            OpenRow("Report an issue", "Email the developer", Icons.Rounded.BugReport) { vm.reporting = true }
            OpenRow("Support NeuroPad", "Donate, or help for free", Icons.Rounded.Favorite, SupportRed) { onNavigate(AppViewModel.TAB_SUPPORT) }
        }
    }, second = {
        FoldingPanel("More rumble options") {
            SwitchRow(
                "Only rumble from games",
                "Keeps typing, taps and notifications off the gamepad.",
                vm.muteSystemHaptics, vm::updateMuteSystem,
            )
            SwitchRow(
                "Swap heavy and light",
                "For games that mix up the two motors.",
                vm.swapMotors, vm::updateSwapMotors,
            )

            Text("Shortest rumble", fontWeight = FontWeight.Medium, fontSize = 15.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Off", 40 to "40 ms", 80 to "80 ms", 120 to "120 ms", 200 to "200 ms").forEach { (ms, label) ->
                    FilterChip(selected = vm.minPulseMs == ms, onClick = { vm.updateMinPulse(ms) }, label = { Text(label) })
                }
            }
            Hint("Makes very short rumble long enough to feel.")

            Text("Stop stuck rumble after", fontWeight = FontWeight.Medium, fontSize = 15.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Off", 500 to "0.5 s", 2000 to "2 s", 5000 to "5 s", 10000 to "10 s").forEach { (ms, label) ->
                    FilterChip(selected = vm.rumbleTimeoutMs == ms, onClick = { vm.updateTimeout(ms) }, label = { Text(label) })
                }
            }
            Hint("Stops the motors if a game forgets to.")

            SwitchRow(
                "Send phone vibration to the gamepad",
                "For games that only vibrate the phone.",
                vm.phoneFallback, vm::updateFallback,
            )
            if (vm.phoneFallback) {
                SliderRow("Light motor only below", vm.lowThreshold.toString(), vm.lowThreshold.toFloat(), 10f..150f) {
                    vm.updateLow(it.roundToInt().coerceAtMost(vm.highThreshold - 10))
                }
                SliderRow("Both motors at full above", vm.highThreshold.toString(), vm.highThreshold.toFloat(), 60f..250f) {
                    vm.updateHigh(it.roundToInt().coerceAtLeast(vm.lowThreshold + 10))
                }
                SwitchRow("Smooth transitions", "Softens abrupt jumps between vibration steps.", vm.smoothing, vm::updateSmoothing)
            }
        }

        val newer = vm.newVersion
        FoldingPanel(
            "Updates",
            summary = when {
                newer != null -> "$newer is out"
                vm.updateCheck == UpdateCheck.DONE -> "Up to date"
                else -> null
            },
        ) {
            when {
                vm.updateCheck == UpdateCheck.CHECKING -> Hint("Asking GitHub")
                newer != null -> Hint("NeuroPad $newer is out. You have ${BuildConfig.VERSION_NAME}.")
                vm.updateCheck == UpdateCheck.FAILED -> Warning("Could not ask GitHub. Check your internet connection, then try again.")
                vm.updateCheck == UpdateCheck.DONE -> Hint("You have the newest version, ${BuildConfig.VERSION_NAME}.")
                else -> Hint("You have version ${BuildConfig.VERSION_NAME}.")
            }
            if (newer != null) MainButton("Get NeuroPad $newer", onClick = vm::openUpdate)
            SideButton("Check now", enabled = vm.updateCheck != UpdateCheck.CHECKING, onClick = vm::checkForUpdate)
            SwitchRow(
                "Tell me about updates",
                "Asks GitHub once a day, when you open NeuroPad. It sends nothing about you.",
                vm.updatesOn, vm::switchUpdates,
            )
        }

        FoldingPanel("Something not working?") {
            vm.checks.forEach { check ->
                StatusRow(
                    check.title, check.detail,
                    when (check.ok) {
                        true -> Tone.GOOD
                        false -> Tone.BAD
                        null -> Tone.IDLE
                    },
                )
            }
            SideButton("Open an issue on GitHub") { vm.openUrl(AppViewModel.REPO_URL + "/issues") }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SideButton("Full report", Modifier.weight(1f), onClick = vm::buildReport)
                SideButton("Share report", Modifier.weight(1f), onClick = vm::shareReport)
            }
            Text("Activity", fontWeight = FontWeight.Medium, fontSize = 15.sp)
            StatLine("Button updates received", counters.usbPackets.toString())
            StatLine("Sent to games", counters.reportsSent.toString())
            StatLine("Rumble commands from games", counters.rumbleReports.toString())
            StatLine("Added delay", "%.2f ms".format(counters.bridgeLatencyMs))
            SelectionContainer {
                Text(
                    if (log.isEmpty()) "Nothing yet." else log.takeLast(40).joinToString("\n"),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = Np.TextDim,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(12.dp))
                        .background(Np.Background).verticalScroll(rememberScrollState()).padding(12.dp),
                )
            }
        }

        FoldingPanel("About", summary = BuildConfig.VERSION_NAME) {
            Hint("Brings rumble to gamepads on Android. Designed and programmed by Abdullah Amr Maged. Open source under the MIT licence.")
            Hint("Xbox and PlayStation names and logos belong to Microsoft and Sony, who are not involved in NeuroPad.")
            SideButton("NeuroPad on GitHub") { vm.openUrl(AppViewModel.REPO_URL) }
        }

        TextButton(onClick = onQuit, modifier = Modifier.fillMaxWidth()) { Text("Turn off and quit", color = Np.Red) }
    })

    vm.report?.let { text ->
        AlertDialog(
            onDismissRequest = { vm.report = null },
            containerColor = Np.SurfaceHigh,
            title = { Text("Diagnostics report") },
            text = {
                SelectionContainer {
                    Text(
                        text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    )
                }
            },
            confirmButton = { TextButton(onClick = vm::shareReport) { Text("Share") } },
            dismissButton = { TextButton(onClick = { vm.report = null }) { Text("Close") } },
        )
    }
}

/** Says what the message will hold before anything is opened. */
@Composable
fun ReportDialog(vm: AppViewModel) {
    AlertDialog(
        onDismissRequest = { vm.reporting = false },
        containerColor = Np.SurfaceHigh,
        title = { Text("Report an issue") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("This opens your email app with a message to the developer. Write in it what goes wrong.")
                Hint(
                    "A report is attached: your device and Android version, connected gamepads, and NeuroPad's " +
                        "settings, log and crashes. Nothing is sent until you send the email.",
                )
            }
        },
        confirmButton = { Button(onClick = vm::writeReportEmail) { Text("Write email") } },
        dismissButton = { TextButton(onClick = { vm.reporting = false }) { Text("Cancel") } },
    )
}

@Composable
private fun StatLine(label: String, value: String) {
    Row {
        Text(label, color = Np.TextDim, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Column {
        Row {
            Text(title, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(valueText, color = Np.Cyan, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value.coerceIn(range), onValueChange = onChange, valueRange = range, steps = steps,
            colors = SliderDefaults.colors(inactiveTrackColor = Np.SurfaceHigh, inactiveTickColor = Np.Outline, activeTickColor = Color.White.copy(alpha = 0.5f)),
        )
    }
}

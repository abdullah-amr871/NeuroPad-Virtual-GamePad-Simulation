package io.github.abdullahamr871.neuropad.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdullahamr871.neuropad.R
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.BridgeStatus
import io.github.abdullahamr871.neuropad.core.Buttons
import io.github.abdullahamr871.neuropad.core.EmulationProfile
import io.github.abdullahamr871.neuropad.core.LayoutMode

/** The Gamepad tab: what games see, how the buttons are laid out, and a live test. */
@Composable
fun ControllerScreen(vm: AppViewModel, onDone: () -> Unit = {}) {
    // Chosen for the first time on this visit: then the way back to the next step is offered.
    val asked = rememberSaveable { !vm.profileChosen }
    val state by BridgeState.physical.collectAsStateWithLifecycle()
    val mapped by BridgeState.mappedButtons.collectAsStateWithLifecycle()
    val status by BridgeState.status.collectAsStateWithLifecycle()
    val rumble by BridgeState.rumble.collectAsStateWithLifecycle()
    val rumbleTest by BridgeState.rumbleTest.collectAsStateWithLifecycle()
    val on = status is BridgeStatus.Running
    val names = vm.profile.buttonNames

    // Mapping capture while the bridge runs: the first physical button that goes down wins.
    val target = vm.captureTarget
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        var previous = BridgeState.physical.value.buttons
        BridgeState.physical.collect { now ->
            val pressed = now.buttons and previous.inv()
            previous = now.buttons
            if (pressed != 0) vm.mapButton(Integer.numberOfTrailingZeros(pressed), target)
        }
    }

    TwoPane(first = {
        Panel(title = "Games see your gamepad as") {
            // One row for each make.
            EmulationProfile.entries.groupBy { it.family }.values.forEach { family ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    family.forEach { ProfileTile(it, vm.profileChosen && it == vm.profile, Modifier.weight(1f)) { vm.selectProfile(it) } }
                }
            }
            Hint(
                if (!vm.profileChosen) "Choose one. Xbox 360 works with the most games."
                else when (vm.profile) {
                    EmulationProfile.XBOX_360 -> "Works with the most games. If a game does not rumble, try Xbox One."
                    EmulationProfile.XBOX_WIRELESS, EmulationProfile.XBOX_SERIES -> "Games show Xbox buttons."
                    EmulationProfile.DUALSHOCK4 -> "Games show PlayStation buttons. Rumble does not work on every phone."
                    EmulationProfile.DUALSENSE -> "Games show PlayStation buttons. Not every phone supports it."
                },
            )
            if (asked && vm.profileChosen) MainButton("Continue", onClick = onDone)
        }

        FoldingPanel("Button layout", summary = vm.layoutMode.label.substringBefore(" (")) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LayoutMode.entries.forEach { mode ->
                    Choice(mode.label.substringBefore(" ("), vm.layoutMode == mode, Modifier.weight(1f)) { vm.selectLayout(mode) }
                }
            }
            Hint(
                when (vm.layoutMode) {
                    LayoutMode.DEFAULT -> "Every button does what it says on your gamepad."
                    LayoutMode.NINTENDO -> "Swaps A with B and X with Y, for gamepads with Nintendo buttons."
                    LayoutMode.CUSTOM -> "Tap a button here, then press the one on your gamepad that should do it."
                },
            )
            if (vm.layoutMode == LayoutMode.CUSTOM) CustomMapping(vm, names)
            SwitchRow(
                "Select + Start = Home",
                "For gamepads without a Home button: press both together.",
                vm.homeCombo, vm::updateHomeCombo,
            )
        }
    }, second = {
        Panel(title = "Test your gamepad", trailing = { if (on) Pill("live", Tone.GOOD) }) {
            GamepadView(state)
            if (on) {
                val pressed = names.filterIndexed { i, _ -> mapped and (1 shl i) != 0 }
                // The drawing has the pressed buttons; games get others after a layout change or as a PlayStation pad.
                val same = vm.layoutMode == LayoutMode.DEFAULT && vm.profile.family == EmulationProfile.Family.XBOX
                Text(
                    when {
                        pressed.isEmpty() -> "Press any button. Yours may look different."
                        same -> "You pressed: " + pressed.joinToString(" + ")
                        else -> "In the game: " + pressed.joinToString(" + ")
                    },
                    fontSize = 15.sp, fontWeight = FontWeight.Medium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Meter("Heavy motor", rumble.left, Np.Violet, Modifier.weight(1f))
                    Meter("Light motor", rumble.right, Np.Cyan, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SideButton("Heavy", Modifier.weight(1f)) { vm.testRumble(255, 0) }
                    SideButton("Light", Modifier.weight(1f)) { vm.testRumble(0, 255) }
                    SideButton("Both", Modifier.weight(1f)) { vm.testRumble(255, 255) }
                }
                rumbleTest?.let { Hint(it) }
            } else {
                Hint("Turn NeuroPad on in the Play tab. Then every button you press lights up here, and you can test the rumble.")
            }
        }
    })

    if (target != null) {
        AlertDialog(
            onDismissRequest = { vm.captureTarget = null },
            containerColor = Np.SurfaceHigh,
            title = { Text("Map ${names[target]}") },
            text = { Text("Press the button on your gamepad that should act as ${names[target]}.") },
            confirmButton = { TextButton(onClick = { vm.captureTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CustomMapping(vm: AppViewModel, names: List<String>) {
    for (virtual in 0 until Buttons.COUNT) {
        val sources = (0 until Buttons.COUNT).filter { vm.customMapping[it] == virtual }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Np.SurfaceHigh)
                .clickable(role = Role.Button) { vm.captureTarget = virtual }
                .heightIn(min = 48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(names[virtual], fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(
                if (sources.isEmpty()) "not used" else sources.joinToString { Buttons.XBOX_NAMES[it] },
                color = if (sources.isEmpty()) Np.Amber else Np.Cyan,
                fontSize = 14.sp,
            )
        }
    }
    TextButton(onClick = vm::resetMapping) { Text("Reset the buttons") }
}

private val XboxGreen = Color(0xFF2FB52F)
private val PlayStationBlue = Color(0xFF2F7DF6)

@Composable
private fun ProfileTile(profile: EmulationProfile, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val xbox = profile.family == EmulationProfile.Family.XBOX
    val brand = if (xbox) XboxGreen else PlayStationBlue
    Column(
        modifier.clip(shape)
            .background(
                if (selected) Brush.verticalGradient(listOf(brand.copy(alpha = 0.45f), brand.copy(alpha = 0.10f)))
                else Brush.linearGradient(listOf(Np.SurfaceHigh, Np.SurfaceHigh))
            )
            .border(if (selected) 2.dp else 1.dp, if (selected) brand else Np.Outline, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painterResource(if (xbox) R.drawable.ic_xbox else R.drawable.ic_playstation),
            contentDescription = null,
            tint = if (selected) Color.White else brand,
            modifier = Modifier.size(36.dp),
        )
        Text(profile.console, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
    }
}

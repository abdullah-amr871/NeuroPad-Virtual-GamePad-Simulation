package io.github.abdullahamr871.neuropad.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val SupportRed = Color(0xFFFF5E5B)
private val PayPalBlue = Color(0xFF0070E0)

/** Donation links, what they pay for, and free ways to help. */
@Composable
fun SupportScreen(vm: AppViewModel) {
    TwoPane(first = {
        Text("NeuroPad is free and made by one developer", fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
        Hint("If it brought rumble back to your gamepad, a small donation keeps it growing.")
        DonateButton(
            icon = Icons.Rounded.LocalCafe,
            title = "Buy me a coffee on Ko-fi",
            subtitle = "One-time or monthly, any amount",
            brand = SupportRed,
        ) { vm.openUrl(AppViewModel.KOFI_URL) }
        DonateButton(
            icon = Icons.Rounded.Payments,
            title = "Donate with PayPal",
            subtitle = "paypal.me/abdullahamr871",
            brand = PayPalBlue,
        ) { vm.openUrl(AppViewModel.PAYPAL_URL) }
    }, second = {
        Panel(title = "Where your support goes") {
            GoalRow(Icons.Rounded.SportsEsports, "More gamepads", "Test and confirm rumble on more of them")
            GoalRow(Icons.Rounded.Memory, "RTX 5060 Ti", "Faster builds and AI research")
            GoalRow(Icons.Rounded.DeveloperBoard, "Raspberry Pi", "Hardware and gamepad experiments")
            GoalRow(Icons.Rounded.School, "PhD in the USA", "The long-term goal behind all of this")
        }
        Panel(title = "Free ways to help") {
            OpenRow("Star NeuroPad on GitHub", "Helps other players find it", Icons.Rounded.Star, Np.Amber) {
                vm.openUrl(AppViewModel.REPO_URL)
            }
            OpenRow("Tell us your gamepad", "Add it to the tested list", Icons.Rounded.Forum, Np.Cyan) {
                vm.openUrl(AppViewModel.REPO_URL + "/discussions")
            }
        }
    })
}

@Composable
private fun DonateButton(icon: ImageVector, title: String, subtitle: String, brand: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(brand)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = brand, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Color.White)
    }
}

@Composable
private fun GoalRow(icon: ImageVector, title: String, detail: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = Np.Violet, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Text(detail, color = Np.TextDim, fontSize = 14.sp)
        }
    }
}

/** Shown every time the app is opened. */
@Composable
fun SupportReminder(vm: AppViewModel, onClose: () -> Unit) {
    fun open(url: String) {
        onClose()
        vm.openUrl(url)
    }
    // A gamepad or a remote starts at "Not now": a press meant for a game must not open a link.
    val notNow = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Np.SurfaceHigh,
        icon = { Icon(Icons.Rounded.Favorite, contentDescription = null, tint = SupportRed, modifier = Modifier.size(32.dp)) },
        title = { Text("Support NeuroPad") },
        text = {
            Column(
                // Nor may it open one when Android puts the focus elsewhere, as it does when the screen turns.
                Modifier.verticalScroll(rememberScrollState()).onPreviewKeyEvent { isPadPress(it.nativeKeyEvent) },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("NeuroPad is free and made by one developer. If it brought rumble back to your gamepad, please consider a small donation.", fontSize = 15.sp, lineHeight = 21.sp)
                DonateButton(Icons.Rounded.LocalCafe, "Ko-fi", "One-time or monthly", SupportRed) { open(AppViewModel.KOFI_URL) }
                DonateButton(Icons.Rounded.Payments, "PayPal", "Any amount", PayPalBlue) { open(AppViewModel.PAYPAL_URL) }
            }
        },
        confirmButton = {
            val input = LocalInputModeManager.current.inputMode
            LaunchedEffect(input) { if (input == InputMode.Keyboard) notNow.requestFocus() }
            TextButton(onClick = onClose, modifier = Modifier.focusRequester(notNow)) { Text("Not now") }
        },
    )
}

/** The A button of a gamepad, or the "OK" that Android makes of it. */
private fun isPadPress(event: KeyEvent) = isPadKey(event) &&
    (event.keyCode == KeyEvent.KEYCODE_BUTTON_A || event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER)

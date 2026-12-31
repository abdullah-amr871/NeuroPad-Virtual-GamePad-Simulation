package io.github.abdullahamr871.neuropad.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.input.InputManager
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdullahamr871.neuropad.bridge.AccessMode
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.GamepadBridgeService
import io.github.abdullahamr871.neuropad.core.Buttons
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Uses the whole screen, also next to the camera; the content keeps clear of it below.
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            NeuroPadTheme {
                var tab by rememberSaveable { mutableIntStateOf(AppViewModel.TAB_HOME) }
                var from by rememberSaveable { mutableIntStateOf(AppViewModel.TAB_HOME) }
                val onPage = tab >= AppViewModel.TAB_CONNECTION
                fun go(target: Int) {
                    if (target >= AppViewModel.TAB_CONNECTION && !onPage) from = tab
                    tab = target
                }
                LaunchedEffect(Unit) { vm.navigate.collect { go(it) } }
                // Toasts are cut off after two lines on Android 12 and newer.
                val snackbar = remember { SnackbarHostState() }
                LaunchedEffect(Unit) {
                    vm.messages.collectLatest { snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long) }
                }
                val back = { tab = if (onPage) from else AppViewModel.TAB_HOME }
                BackHandler(enabled = tab != AppViewModel.TAB_HOME, onBack = back)
                // A phone sitting in a gamepad grip is held sideways, so the app turns with it
                // for as long as a gamepad is plugged in, whatever the auto-rotate setting says.
                val bridgedPad by BridgeState.usbDeviceName.collectAsStateWithLifecycle()
                val padPresent = bridgedPad != null || vm.detectedPad != null
                LaunchedEffect(padPresent) {
                    requestedOrientation = if (padPresent) {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                }

                val items = listOf(
                    "Play" to Icons.Rounded.PlayArrow,
                    "Gamepad" to Icons.Rounded.SportsEsports,
                    "Settings" to Icons.Rounded.Tune,
                )
                val screen: @Composable () -> Unit = {
                    when (tab) {
                        AppViewModel.TAB_HOME -> HomeScreen(vm, onStart = ::startBridge, onNavigate = ::go)
                        AppViewModel.TAB_CONTROLLER -> ControllerScreen(vm, onDone = { tab = AppViewModel.TAB_HOME })
                        AppViewModel.TAB_CONNECTION ->
                            Page("Connection", back) { ConnectionScreen(vm, onDone = { tab = AppViewModel.TAB_HOME }) }
                        AppViewModel.TAB_SUPPORT -> Page("Support NeuroPad", back) { SupportScreen(vm) }
                        else -> SettingsScreen(vm, onQuit = ::quit, onNavigate = ::go)
                    }
                }
                val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                // Full screen like the games when held sideways. The pages keep the bars: setting up
                // the connection needs the notifications.
                LaunchedEffect(landscape, onPage) { fullScreen(landscape && !onPage) }
                if (landscape) {
                    // Sideways there is little height: navigation moves to a rail on the side.
                    Row(Modifier.fillMaxSize().background(Np.Background)) {
                        if (!onPage) NavigationRail(
                            containerColor = Np.Surface,
                            windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
                        ) {
                            Spacer(Modifier.weight(1f))
                            items.forEachIndexed { index, (label, icon) ->
                                NavigationRailItem(
                                    selected = tab == index,
                                    onClick = { tab = index },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label, fontSize = 13.sp, maxLines = 1, softWrap = false) },
                                    colors = NavigationRailItemDefaults.colors(
                                        indicatorColor = Np.Action,
                                        selectedIconColor = Color.White,
                                        selectedTextColor = Np.Text,
                                        unselectedIconColor = Np.TextDim,
                                        unselectedTextColor = Np.TextDim,
                                    ),
                                )
                            }
                            Spacer(Modifier.weight(1f))
                        }
                        val sides = if (onPage) WindowInsetsSides.Horizontal else WindowInsetsSides.End
                        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(sides + WindowInsetsSides.Vertical))) {
                            screen()
                            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                } else {
                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbar) },
                        containerColor = Np.Background,
                        contentWindowInsets = WindowInsets.safeDrawing,
                        bottomBar = {
                            if (!onPage) NavigationBar(containerColor = Np.Surface) {
                                items.forEachIndexed { index, (label, icon) ->
                                    NavigationBarItem(
                                        selected = tab == index,
                                        onClick = { tab = index },
                                        icon = { Icon(icon, contentDescription = label) },
                                        label = { Text(label, fontSize = 13.sp, maxLines = 1, softWrap = false) },
                                        colors = NavigationBarItemDefaults.colors(
                                            indicatorColor = Np.Action,
                                            selectedIconColor = Color.White,
                                            selectedTextColor = Np.Text,
                                            unselectedIconColor = Np.TextDim,
                                            unselectedTextColor = Np.TextDim,
                                        ),
                                    )
                                }
                            }
                        },
                    ) { padding ->
                        Box(Modifier.fillMaxSize().background(Np.Background).padding(padding)) { screen() }
                    }
                }
                if (vm.remind) SupportReminder(vm, onClose = vm::closeReminder)
                if (vm.reporting) ReportDialog(vm)
                vm.busy?.let { text ->
                    AlertDialog(
                        onDismissRequest = {},
                        confirmButton = {},
                        containerColor = Np.SurfaceHigh,
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(strokeWidth = 3.dp)
                                Spacer(Modifier.width(16.dp))
                                Text(text)
                            }
                        },
                    )
                }
            }
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) vm.onGamepadAttached()
        // The PC installer opens port 5555 and then launches the app with this hint, so the
        // matching access mode is already selected when the user first sees the app.
        if (intent?.getStringExtra(EXTRA_MODE) == "port5555") {
            intent.removeExtra(EXTRA_MODE)
            vm.selectAccessMode(AccessMode.PORT_5555)
        }
    }

    /** Keeps "is a gamepad plugged in" current while the app is on screen. */
    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // The device list is updated slightly after the broadcast on some phones.
            val attached = intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED
            window.decorView.postDelayed({ if (attached) vm.onGamepadAttached() else vm.refreshUsb() }, 300)
        }
    }

    /** Bluetooth controllers do not send USB broadcasts; Android's input list tells us instead. */
    private val inputListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = vm.onGamepadAttached()
        override fun onInputDeviceRemoved(deviceId: Int) = vm.refreshUsb()
        override fun onInputDeviceChanged(deviceId: Int) = vm.refreshUsb()
    }

    override fun onStart() {
        super.onStart()
        vm.onForeground()
        vm.lookForUpdate()
    }

    override fun onStop() {
        if (!isChangingConfigurations) vm.onBackground((getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
        (getSystemService(Context.INPUT_SERVICE) as? InputManager)?.registerInputDeviceListener(inputListener, null)
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onPause() {
        try {
            unregisterReceiver(usbReceiver)
        } catch (_: Exception) {
        }
        (getSystemService(Context.INPUT_SERVICE) as? InputManager)?.unregisterInputDeviceListener(inputListener)
        vm.onPause()
        super.onPause()
    }

    /** Hides the status and navigation bars; a swipe from the edge shows them for a moment. */
    private fun fullScreen(on: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
    }

    /** Starting needs a visible notification on Android 13+, so ask for it the first time. */
    private fun startBridge() {
        if (Build.VERSION.SDK_INT >= 33 && !BridgeState.status.value.isActive &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.toggleBridge()
    }

    private companion object {
        const val EXTRA_MODE = "neuropad_mode"
    }

    private fun quit() {
        GamepadBridgeService.stop(this)
        finishAndRemoveTask()
    }

    /**
     * While the mapping editor waits for a button and the bridge is not running, the pad is
     * still an ordinary Android controller, so its key events are used for the capture.
     */
    @SuppressLint("RestrictedApi") // lint false positive for ComponentActivity.dispatchKeyEvent
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val target = vm.captureTarget
        if (target != null && GamepadBridgeService.isRunning && KeyEvent.isGamepadButton(event.keyCode)) {
            return true // the capture reads the raw pad; keep the virtual pad from clicking the UI
        }
        if (target != null) {
            val physical = when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> Buttons.A
                KeyEvent.KEYCODE_BUTTON_B -> Buttons.B
                KeyEvent.KEYCODE_BUTTON_X -> Buttons.X
                KeyEvent.KEYCODE_BUTTON_Y -> Buttons.Y
                KeyEvent.KEYCODE_BUTTON_L1 -> Buttons.LB
                KeyEvent.KEYCODE_BUTTON_R1 -> Buttons.RB
                KeyEvent.KEYCODE_BUTTON_L2 -> Buttons.LT
                KeyEvent.KEYCODE_BUTTON_R2 -> Buttons.RT
                KeyEvent.KEYCODE_BUTTON_SELECT -> Buttons.SELECT
                KeyEvent.KEYCODE_BUTTON_START -> Buttons.START
                KeyEvent.KEYCODE_BUTTON_THUMBL -> Buttons.L3
                KeyEvent.KEYCODE_BUTTON_THUMBR -> Buttons.R3
                KeyEvent.KEYCODE_BUTTON_MODE -> Buttons.GUIDE
                else -> -1
            }
            if (physical >= 0) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) vm.mapButton(physical, target)
                return true
            }
        }
        return padIsForGames() && isPadKey(event) || super.dispatchKeyEvent(event)
    }

    /** Sticks and the D-pad move the focus on their own when nobody takes them. */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        padIsForGames() && event.isFromSource(InputDevice.SOURCE_JOYSTICK) || super.dispatchGenericMotionEvent(event)

    /**
     * While NeuroPad is on or starting, its presses reach this app like any game. Trying the buttons must not
     * press things here or leave the app (B is "back"). A TV has no touchscreen, so there they do.
     */
    private fun padIsForGames() = !vm.isTv && BridgeState.status.value.isActive
}

/** A button, D-pad or back press of a gamepad; not of a keyboard, a remote or the volume keys. */
internal fun isPadKey(event: KeyEvent): Boolean =
    event.isFromSource(InputDevice.SOURCE_GAMEPAD) &&
        (KeyEvent.isGamepadButton(event.keyCode) || event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_BACK)

/** A page that is opened from a tab: a way back and a title above its [content]. */
@Composable
private fun Page(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        content()
    }
}

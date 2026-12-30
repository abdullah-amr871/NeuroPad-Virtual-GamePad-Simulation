package io.github.abdullahamr871.neuropad.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.abdullahamr871.neuropad.adb.VirtualPc
import io.github.abdullahamr871.neuropad.bridge.AccessMode
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeCounters
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.BridgeStatus
import io.github.abdullahamr871.neuropad.bridge.RumbleSource
import io.github.abdullahamr871.neuropad.bridge.RumbleState
import io.github.abdullahamr871.neuropad.core.Buttons
import io.github.abdullahamr871.neuropad.core.EmulationProfile
import io.github.abdullahamr871.neuropad.core.LayoutMode
import io.github.abdullahamr871.neuropad.core.PadState
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every screen on the JVM (no device needed). It doubles as a smoke test that the
 * screens compose without crashing and as the source of the screenshots in docs/.
 *
 *     ./gradlew :app:testDebugUnitTest -Pscreenshots
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF) // the app ships its own Conscrypt for Android only
@Config(sdk = [34], qualifiers = "w412dp-h800dp-xhdpi")
class ScreenshotTest {
    private lateinit var vm: AppViewModel

    @Before
    fun setUp() {
        assumeTrue("pass -Pscreenshots to render", System.getProperty("neuropad.screenshots") == "true")
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        android.provider.Settings.Global.putInt(resolver, android.provider.Settings.Global.ADB_ENABLED, 1)
        vm = AppViewModel(ApplicationProvider.getApplicationContext<Application>())
        vm.selectProfile(EmulationProfile.XBOX_WIRELESS)
        BridgeState.status.value = BridgeStatus.Running(EmulationProfile.XBOX_WIRELESS.deviceName)
        BridgeState.adb.value = AdbStatus.Connected(5555)
        BridgeState.usbDeviceName.value = "My Gamepad"
        BridgeState.rumble.value = RumbleState(212, 148, RumbleSource.CONTROLLER_RUMBLE)
        val buttons = (1 shl Buttons.A) or (1 shl Buttons.RB)
        BridgeState.physical.value = PadState(lx = 60, ly = 96, rx = 190, ry = 150, lt = 40, rt = 215, hat = 2, buttons = buttons)
        BridgeState.mappedButtons.value = buttons
        BridgeState.counters.value = BridgeCounters(48213, 48190, 372, "00 14 00 12 28 D7 20 BC 9A E0 1C 3E 10 16 00 00", "id 3: 03 0F 00 00 53 3A FF 00", 0.21f)
        BridgeState.log("Bridge", "Connecting to ADB")
        BridgeState.log("Bridge", "driver up to date")
        BridgeState.log("USB", "Connected to My Gamepad")
        BridgeState.log("Bridge", "Virtual Xbox Wireless Controller is live")
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        captureRoboImage("../docs/screenshots/$name.png") {
            NeuroPadTheme { Box(Modifier.fillMaxSize().background(Np.Background)) { content() } }
        }
    }

    /** A first start: nothing connected yet. */
    @Test
    @Config(qualifiers = "w412dp-h800dp-xhdpi")
    fun homeFirstStart() {
        BridgeState.status.value = BridgeStatus.Stopped
        BridgeState.adb.value = AdbStatus.Disconnected
        BridgeState.usbDeviceName.value = null
        BridgeState.rumble.value = RumbleState()
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("virtualizer_settings", 0).edit().clear().commit()
        val fresh = AppViewModel(app)
        fresh.onResume()
        shot("home_setup") { HomeScreen(fresh, onStart = {}, onNavigate = {}) }
    }

    /** Connected, and nothing chosen yet. Not used in the README. */
    @Test
    @Config(qualifiers = "w412dp-h800dp-xhdpi")
    fun choosingTheType() {
        BridgeState.status.value = BridgeStatus.Stopped
        BridgeState.rumble.value = RumbleState()
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("virtualizer_settings", 0).edit().clear().commit()
        val fresh = AppViewModel(app)
        shot("../../app/build/choose_home") { HomeScreen(fresh, onStart = {}, onNavigate = {}) }
        shot("../../app/build/choose_type") { ControllerScreen(fresh) }
    }

    /** A newer version is out. Not used in the README. */
    @Test
    @Config(qualifiers = "w412dp-h800dp-xhdpi")
    fun updateNotice() {
        BridgeState.status.value = BridgeStatus.Stopped
        BridgeState.rumble.value = RumbleState()
        vm.settings.saveUpdateCheck("9.1.0", System.currentTimeMillis())
        val later = AppViewModel(ApplicationProvider.getApplicationContext<Application>())
        shot("../../app/build/update_home") { HomeScreen(later, onStart = {}, onNavigate = {}) }
        shot("../../app/build/update_settings") { SettingsScreen(later, onQuit = {}) }
    }

    /** A small phone, held sideways in a gamepad. Not used in the README. */
    @Test
    @Config(qualifiers = "w540dp-h312dp-land-xhdpi")
    fun homeSmallLandscape() {
        BridgeState.status.value = BridgeStatus.Stopped
        shot("../../app/build/home_small") { HomeScreen(vm, onStart = {}, onNavigate = {}) }
    }

    @Test
    @Config(qualifiers = "w412dp-h800dp-xhdpi")
    fun connectionChoice() {
        BridgeState.adb.value = AdbStatus.Disconnected
        shot("connection_choice") { ConnectionScreen(AppViewModel(ApplicationProvider.getApplicationContext<Application>())) }
    }

    @Test
    fun home() = shot("home") { HomeScreen(vm, onStart = {}, onNavigate = {}) }

    @Test
    @Config(qualifiers = "w412dp-h960dp-xhdpi")
    fun controller() {
        vm.selectLayout(LayoutMode.DEFAULT)
        shot("controller") { ControllerScreen(vm) }
    }

    @Test
    @Config(qualifiers = "w820dp-h370dp-land-xhdpi")
    fun homeLandscape() = shot("home_landscape") { HomeScreen(vm, onStart = {}, onNavigate = {}) }

    @Test
    @Config(qualifiers = "w820dp-h370dp-land-xhdpi")
    fun controllerLandscape() = shot("controller_landscape") { ControllerScreen(vm) }

    @Test
    @Config(qualifiers = "w820dp-h370dp-land-xhdpi")
    fun settingsLandscape() = shot("settings_landscape") { SettingsScreen(vm, onQuit = {}) }

    @Test
    @Config(qualifiers = "w412dp-h860dp-xhdpi")
    fun virtualPc() {
        vm.selectAccessMode(AccessMode.PORT_5555)
        try {
            BridgeState.adb.value = AdbStatus.Disconnected
            VirtualPc.state.value = VirtualPc.State(VirtualPc.Phase.OPENING)
            for (line in listOf("Starting", "Looking for the Wireless debugging port", "Android announced port 39191", "$ adb connect localhost:39191", "$ adb tcpip 5555")) {
                BridgeState.log("Virtual PC", line)
            }
            shot("virtual_pc") { ConnectionScreen(vm) }
        } finally {
            VirtualPc.state.value = VirtualPc.State()
        }
    }

    @Test
    @Config(qualifiers = "w412dp-h1000dp-xhdpi")
    fun support() = shot("support") { SupportScreen(vm) }

    @Test
    @Config(qualifiers = "w820dp-h370dp-land-xhdpi")
    fun supportLandscape() = shot("support_landscape") { SupportScreen(vm) }

    @Test
    @Config(qualifiers = "w412dp-h930dp-xhdpi")
    fun settings()= shot("settings") { SettingsScreen(vm, onQuit = {}) }
}

/** A page as it is after a tap. Apart from the others: with a compose rule in the class those stay empty. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "w412dp-h800dp-xhdpi")
class StepsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun onlyWhenAsked() = assumeTrue("pass -Pscreenshots to render", System.getProperty("neuropad.screenshots") == "true")

    @Test
    fun connection() {
        val vm = AppViewModel(ApplicationProvider.getApplicationContext<Application>())
        BridgeState.adb.value = AdbStatus.Disconnected
        compose.setContent { NeuroPadTheme { Box(Modifier.fillMaxSize().background(Np.Background)) { ConnectionScreen(vm) } } }
        compose.onNodeWithText("Wireless debugging").performClick()
        compose.onRoot().captureRoboImage("../docs/screenshots/connection.png")
    }
}

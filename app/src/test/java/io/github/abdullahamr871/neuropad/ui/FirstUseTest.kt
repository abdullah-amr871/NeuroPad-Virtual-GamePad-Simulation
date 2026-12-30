package io.github.abdullahamr871.neuropad.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import io.github.abdullahamr871.neuropad.bridge.AccessMode
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.BridgeStatus
import io.github.abdullahamr871.neuropad.bridge.RumbleState
import io.github.abdullahamr871.neuropad.core.Buttons
import io.github.abdullahamr871.neuropad.core.EmulationProfile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** What someone sees who opens NeuroPad for the first time, on a small phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class FirstUseTest {
    @get:Rule
    val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    @After
    fun reset() {
        BridgeState.status.value = BridgeStatus.Stopped
        BridgeState.adb.value = AdbStatus.Disconnected
        BridgeState.usbDeviceName.value = null
        BridgeState.rumble.value = RumbleState()
        BridgeState.mappedButtons.value = 0
    }

    /** Each moment has one title and at most one main button, in the order things are done. */
    @Test
    fun homeLeadsFromSetupToPlaying() {
        val vm = AppViewModel(app)
        var opened = -1
        var toggled = 0
        compose.setContent { NeuroPadTheme { HomeScreen(vm, onStart = { toggled++ }, onNavigate = { opened = it }) } }

        vm.onResume()
        compose.waitUntil(5_000) { !vm.linkReady }
        compose.onNodeWithText("Set up the connection").assertIsDisplayed()
        compose.onNodeWithText("Start setup").assertIsDisplayed().performClick()
        assertEquals(AppViewModel.TAB_CONNECTION, opened)

        BridgeState.adb.value = AdbStatus.Connected(5555)
        compose.onNodeWithText("Connect your gamepad").assertIsDisplayed()
        compose.onNodeWithText("Start setup").assertDoesNotExist()

        compose.onNodeWithText("Not chosen").assertExists()
        BridgeState.usbDeviceName.value = "My Gamepad"
        compose.onNodeWithText("Choose the controller type").assertIsDisplayed()
        compose.onNodeWithText("Turn on").assertDoesNotExist()
        compose.onNode(hasText("Choose") and hasClickAction()).assertIsDisplayed().performClick()
        assertEquals(AppViewModel.TAB_CONTROLLER, opened)

        vm.selectProfile(EmulationProfile.XBOX_360)
        compose.onNodeWithText("Ready to play").assertIsDisplayed()
        compose.onNodeWithText("Turn on").assertIsDisplayed().performClick()
        assertEquals(1, toggled)

        BridgeState.status.value = BridgeStatus.Running("pad")
        compose.onNodeWithText("NeuroPad is on").assertIsDisplayed()
        compose.onNodeWithText("Turn off").assertIsDisplayed()
        compose.onNodeWithText("Turn on").assertDoesNotExist()

        BridgeState.status.value = BridgeStatus.Failed("No gamepad found.")
        compose.onNodeWithText("No gamepad found.").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertIsDisplayed()
    }

    /** No controller type is preselected, and it is a step that comes after the connection and the gamepad. */
    @Test
    fun theControllerTypeIsChosenByTheUser() {
        val vm = AppViewModel(app)
        var done = false
        var page by mutableIntStateOf(0)
        compose.setContent {
            NeuroPadTheme { if (page == 0) ControllerScreen(vm, onDone = { done = true }) else HomeScreen(vm, onStart = {}, onNavigate = {}) }
        }
        compose.onAllNodes(isSelected()).assertCountEquals(0)
        compose.onNodeWithText("Continue").assertDoesNotExist()
        compose.onNodeWithText("Xbox 360").performScrollTo().performClick()
        compose.onAllNodes(isSelected()).assertCountEquals(1)
        compose.onNodeWithText("Continue").performScrollTo().performClick()
        assertEquals(true, done)
        assertEquals("stays chosen", true, AppViewModel(app).profileChosen)

        page = 1 // chosen, but the first two steps are open: no tick yet
        vm.onResume()
        compose.waitUntil(5_000) { !vm.linkReady }
        compose.onNodeWithText("Xbox 360").assertExists()
        compose.onAllNodesWithContentDescription("Done").assertCountEquals(0)
        BridgeState.adb.value = AdbStatus.Connected(5555)
        BridgeState.usbDeviceName.value = "My Gamepad"
        compose.onAllNodesWithContentDescription("Done").assertCountEquals(3)
    }

    /** The live test names the pressed buttons as the drawing does, or says that the game gets others. */
    @Test
    fun theTestSaysWhatWasPressed() {
        val vm = AppViewModel(app)
        BridgeState.status.value = BridgeStatus.Running("pad")
        BridgeState.mappedButtons.value = (1 shl Buttons.A) or (1 shl Buttons.RB)
        compose.setContent { NeuroPadTheme { ControllerScreen(vm) } }
        vm.selectProfile(EmulationProfile.XBOX_WIRELESS)
        compose.onNodeWithText("You pressed: A + RB").assertExists()
        vm.selectProfile(EmulationProfile.DUALSENSE)
        compose.onNodeWithText("In the game: Cross + R1").assertExists()
        BridgeState.mappedButtons.value = 0
        compose.onNodeWithText("Press any button. Yours may look different.").assertExists()
    }

    /** Held sideways in a gamepad, a small phone must still show the whole button without scrolling. */
    @Test
    @Config(qualifiers = "w540dp-h312dp-land-xhdpi")
    fun theButtonIsInViewSideways() {
        val vm = AppViewModel(app)
        compose.setContent { NeuroPadTheme { HomeScreen(vm, onStart = {}, onNavigate = {}) } }
        fun wholeButton(text: String) {
            compose.waitForIdle()
            val node = compose.onNode(hasText(text) and hasClickAction()).fetchSemanticsNode()
            val bottom = node.positionInRoot.y + node.size.height
            val screen = compose.onRoot().fetchSemanticsNode().size.height
            assertTrue("$text ends at $bottom of $screen", bottom <= screen)
        }
        BridgeState.adb.value = AdbStatus.Connected(5555)
        wholeButton("Open Bluetooth settings")
        BridgeState.usbDeviceName.value = "My Gamepad"
        wholeButton("Choose")
        vm.selectProfile(EmulationProfile.XBOX_360)
        wholeButton("Turn on")
        BridgeState.status.value = BridgeStatus.Running("pad")
        wholeButton("Turn off")
    }

    /** The first visit asks how to connect; after that the page opens at the step to do. */
    @Test
    fun theConnectionPageAlwaysAsksFirst() {
        // Set up before, which must not make Wireless debugging the default.
        io.github.abdullahamr871.neuropad.bridge.Settings(app).apply { accessMode = AccessMode.WIRELESS_DEBUGGING; paired = true }
        val vm = AppViewModel(app)
        var visit by mutableIntStateOf(1)
        compose.setContent {
            key(visit) { NeuroPadTheme { ConnectionScreen(vm) } }
        }
        compose.onNodeWithText("How do you want to connect?").assertExists()
        compose.onNodeWithText("Choose another way to connect").assertDoesNotExist()
        compose.onNodeWithText("Open Developer options").assertDoesNotExist()
        compose.onNodeWithText("Port 5555").performScrollTo().performClick()
        compose.onNodeWithText("How do you want to connect?").assertDoesNotExist()
        assertEquals(AccessMode.PORT_5555, vm.accessMode)
        compose.onNodeWithText("Open the port").assertExists()

        visit++ // the page was left and opened again
        compose.waitForIdle()
        compose.onNodeWithText("How do you want to connect?").assertExists()
        compose.onNodeWithText("Open the port").assertDoesNotExist()

        // Connected: nothing to choose, until it is asked for.
        BridgeState.adb.value = AdbStatus.Connected(37000)
        compose.onNodeWithText("Connected").assertExists()
        compose.onNodeWithText("How do you want to connect?").assertDoesNotExist()
        compose.onNodeWithText("Choose another way to connect").performScrollTo().performClick()
        compose.onNodeWithText("How do you want to connect?").assertExists()
    }

    /** Opened earlier, or from a computer: no pairing and no Virtual PC, only the connection is left. */
    @Test
    fun anOpenPortOnlyNeedsConnect() {
        java.net.ServerSocket(5555, 5, java.net.InetAddress.getByName("127.0.0.1")).use {
            io.github.abdullahamr871.neuropad.bridge.Settings(app).accessMode = AccessMode.PORT_5555
            val vm = AppViewModel(app)
            vm.onResume()
            compose.setContent { NeuroPadTheme { ConnectionScreen(vm) } }
            compose.waitUntil(5_000) { vm.port5555Open }
            compose.onNodeWithText("Port 5555").performScrollTo().performClick()
            compose.onNodeWithText("Port 5555 is open").assertIsDisplayed()
            compose.onNode(hasText("Connect") and hasClickAction()).assertIsDisplayed()
            compose.onNodeWithText("Start Virtual PC").assertDoesNotExist()
            compose.onNodeWithText("Use a computer instead").assertDoesNotExist()
        }
    }

    /** The same app runs on TV boxes, some of which look like a phone to it: nothing may call them "this phone". */
    @Test
    fun neverCallsTheDeviceThisPhone() {
        val vm = AppViewModel(app)
        compose.setContent { NeuroPadTheme { ConnectionScreen(vm) } }
        compose.onNodeWithText("Android phone").assertExists()
        compose.onNodeWithText("A TV or TV box").assertExists()
        compose.onAllNodesWithText("this phone", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    /** A press meant for a game never opens a donation link; a remote's or keyboard's does. */
    @Test
    fun theReminderIgnoresTheGamepadOnItsLinks() {
        val vm = AppViewModel(app)
        var closed = 0
        // After the first key press Android is no longer in touch mode, and buttons can have the focus.
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent { NeuroPadTheme { SupportReminder(vm) { closed++ } } }
        compose.waitForIdle()
        compose.onNodeWithText("Not now").assertIsFocused()
        fun press(code: Int, source: Int) {
            for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
                val key = android.view.KeyEvent(0, 0, action, code, 0, 0, 0, 0, 0, source)
                compose.onNodeWithText("Ko-fi").performKeyPress(androidx.compose.ui.input.key.KeyEvent(key))
            }
            compose.waitForIdle()
        }
        compose.onNodeWithText("Ko-fi").requestFocus().assertIsFocused()
        press(android.view.KeyEvent.KEYCODE_BUTTON_A, android.view.InputDevice.SOURCE_GAMEPAD)
        press(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.InputDevice.SOURCE_GAMEPAD)
        assertEquals("opened by the gamepad", 0, closed)
        press(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.InputDevice.SOURCE_DPAD)
        assertEquals("opened with the remote", 1, closed)
    }

    /** While NeuroPad is on, only a gamepad's own presses are kept from pressing things in the app. */
    @Test
    fun padPressesAreToldFromOtherKeys() {
        fun key(code: Int, source: Int) = android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN, code, 0, 0, 0, 0, 0, source)
        val pad = android.view.InputDevice.SOURCE_GAMEPAD or android.view.InputDevice.SOURCE_KEYBOARD
        val remote = android.view.InputDevice.SOURCE_KEYBOARD or android.view.InputDevice.SOURCE_DPAD
        assertEquals(true, isPadKey(key(android.view.KeyEvent.KEYCODE_BUTTON_A, pad)))
        assertEquals(true, isPadKey(key(android.view.KeyEvent.KEYCODE_BUTTON_B, pad)))
        assertEquals(true, isPadKey(key(android.view.KeyEvent.KEYCODE_DPAD_LEFT, pad)))
        assertEquals(false, isPadKey(key(android.view.KeyEvent.KEYCODE_VOLUME_UP, pad)))
        assertEquals(false, isPadKey(key(android.view.KeyEvent.KEYCODE_BACK, android.view.InputDevice.SOURCE_KEYBOARD)))
        assertEquals(false, isPadKey(key(android.view.KeyEvent.KEYCODE_DPAD_CENTER, remote)))
    }

    /** Connected through any way, the page says so and leads on. */
    @Test
    fun onceConnectedThePageLeadsBack() {
        val vm = AppViewModel(app)
        BridgeState.adb.value = AdbStatus.Connected(37000)
        var done = false
        compose.setContent { NeuroPadTheme { ConnectionScreen(vm, onDone = { done = true }) } }
        compose.onNodeWithText("Connected").assertIsDisplayed()
        compose.onNode(hasText("Continue") and hasClickAction()).performClick()
        assertEquals(true, done)
    }
}

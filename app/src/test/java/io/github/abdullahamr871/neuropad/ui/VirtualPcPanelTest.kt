package io.github.abdullahamr871.neuropad.ui

import android.app.Application
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import io.github.abdullahamr871.neuropad.adb.RemoteAdbSetup
import io.github.abdullahamr871.neuropad.adb.VirtualPc
import io.github.abdullahamr871.neuropad.bridge.AccessMode
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.BridgeStatus
import io.github.abdullahamr871.neuropad.bridge.Settings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeoutException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "w412dp-h1400dp-xhdpi")
class VirtualPcPanelTest {
    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        VirtualPc.state.value = VirtualPc.State()
    }

    @Test
    fun afterAFailureThePortCanBeTyped() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        usbDebugging(true)
        wirelessDebugging(true)
        val settings = Settings(app).apply { paired = true; accessMode = AccessMode.PORT_5555 }
        val vm = AppViewModel(app)
        BridgeState.adb.value = AdbStatus.Disconnected
        VirtualPc.state.value = VirtualPc.State(VirtualPc.Phase.FAILED, "not found")
        compose.setContent { NeuroPadTheme { ConnectionScreen(vm) } }
        pick("Port 5555")

        compose.onNodeWithText("Use port").performScrollTo().assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("39191")
        compose.onNodeWithText("Use port").performClick()
        compose.waitForIdle()
        assertEquals(39191, settings.wirelessPort)
        vm.stopVirtualPc()
    }

    /** The page opens with the ways to connect. */
    private fun pick(way: String) = compose.onNodeWithText(way).performScrollTo().performClick()

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun usbDebugging(on: Boolean) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        android.provider.Settings.Global.putInt(app.contentResolver, android.provider.Settings.Global.ADB_ENABLED, if (on) 1 else 0)
    }

    private fun wirelessDebugging(on: Boolean) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        android.provider.Settings.Global.putInt(app.contentResolver, "adb_wifi_enabled", if (on) 1 else 0)
    }

    @Test
    fun startAppearsOnceWirelessDebuggingIsOn() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Settings(app).apply { accessMode = AccessMode.PORT_5555; paired = true }
        BridgeState.adb.value = AdbStatus.Disconnected
        usbDebugging(true)
        wirelessDebugging(false)
        val vm = AppViewModel(app)
        compose.setContent { NeuroPadTheme { ConnectionScreen(vm) } }
        pick("Port 5555")
        button("Turn on Wireless debugging").assertExists()
        compose.onNodeWithText("Start Virtual PC").assertDoesNotExist()
        fun top(text: String) = compose.onAllNodesWithText(text).onFirst().fetchSemanticsNode().positionInRoot.y
        val steps = listOf("Turn on USB debugging", "Connect to Wi-Fi", "Turn on Wireless debugging", "Open the port").map(::top)
        assertEquals("in the order they are done", steps.sorted(), steps)

        wirelessDebugging(true) // no onResume: the switch is watched
        compose.waitForIdle()
        compose.onNodeWithText("Start Virtual PC").assertExists()
        button("Turn on Wireless debugging").assertDoesNotExist()
    }

    @Test
    fun changingTheOptionKeepsTheConnection() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Settings(app).accessMode = AccessMode.PORT_5555
        usbDebugging(true)
        val vm = AppViewModel(app)
        VirtualPc.state.value = VirtualPc.State()
        BridgeState.adb.value = AdbStatus.Connected(5555)
        BridgeState.status.value = BridgeStatus.Running("pad")
        compose.setContent { NeuroPadTheme { ConnectionScreen(vm) } }
        // Tapped twice: there and back. Neither may touch the link or the running bridge.
        for (option in listOf("Wireless debugging", "Port 5555")) {
            compose.onNodeWithText("Choose another way to connect").performScrollTo().performClick()
            compose.onNodeWithText("Connected").assertExists()
            compose.onNodeWithText(option).performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals(option, vm.accessMode.label)
            assertEquals(BridgeStatus.Running("pad"), BridgeState.status.value)
            compose.onNodeWithText("Connected").assertExists()
        }
        BridgeState.status.value = BridgeStatus.Stopped
    }

    @Test
    fun theReminderOffersBothWaysToDonateAndCloses() {
        val vm = AppViewModel(ApplicationProvider.getApplicationContext())
        var closed = false
        compose.setContent { NeuroPadTheme { SupportReminder(vm) { closed = true } } }
        compose.onNodeWithText("Ko-fi").assertExists()
        compose.onNodeWithText("PayPal").assertExists()
        compose.onNodeWithText("Not now").performClick()
        assertTrue(closed)
    }

    @Test
    fun everyOpeningRemindsButNotTheWayBackFromTheSettings() {
        val vm = AppViewModel(ApplicationProvider.getApplicationContext())
        assertTrue(vm.remind)
        vm.closeReminder()
        vm.openDeveloperOptions()
        vm.onBackground(screenOn = true)
        assertEquals(false, vm.remind)
        vm.onForeground()
        vm.onBackground(screenOn = false) // the phone was only locked
        assertEquals(false, vm.remind)
        vm.onForeground()
        vm.onBackground(screenOn = true)
        assertEquals(true, vm.remind)
    }

    @Test
    fun onceThePortIsOpenTheVirtualPcIsGone() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Settings(app).accessMode = AccessMode.PORT_5555
        usbDebugging(true)
        val vm = AppViewModel(app)
        VirtualPc.state.value = VirtualPc.State(VirtualPc.Phase.DONE)
        BridgeState.adb.value = AdbStatus.Connected(5555)
        compose.setContent { NeuroPadTheme { ConnectionScreen(vm) } }
        compose.onNodeWithText("Connected").assertExists()
        compose.onNodeWithText("Close port 5555").assertExists()
        compose.onNodeWithText("Virtual PC", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun usbDebuggingIsRequiredBeforeStarting() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Settings(app).apply { accessMode = AccessMode.PORT_5555; paired = true }
        BridgeState.adb.value = AdbStatus.Disconnected
        usbDebugging(false)
        val vm = AppViewModel(app)
        compose.setContent { NeuroPadTheme { ConnectionScreen(vm) } }
        pick("Port 5555")
        button("Turn on USB debugging").assertExists()
        compose.onNodeWithText("Start Virtual PC").assertDoesNotExist()
        vm.startVirtualPc()
        assertEquals(VirtualPc.Phase.OFF, VirtualPc.state.value.phase)

        // Back from Developer options with both switches on.
        usbDebugging(true)
        wirelessDebugging(true)
        compose.runOnUiThread { vm.onResume() }
        compose.waitForIdle()
        compose.onNodeWithText("Start Virtual PC").assertExists()
        button("Turn on USB debugging").assertDoesNotExist()
    }

    @Test
    fun theLogShowsOnlyTheLastRun() {
        val log = listOf(
            "1  [Virtual PC] Starting", "2  [Virtual PC] FAILED: x", "3  [USB] pad",
            "4  [Virtual PC] Starting", "5  [Bridge] y", "6  [Port 5555] Port 5555 is open",
        )
        assertEquals(listOf("4  Starting", "6  [Port 5555] Port 5555 is open"), virtualPcLines(log))
        assertEquals(emptyList<String>(), virtualPcLines(listOf("1  [ADB] Paired")))
    }

    /** adbd can restart without answering; the wait must end anyway. */
    @Test
    fun aMissingAnswerDoesNotBlockForever() {
        assertThrows(TimeoutException::class.java) { RemoteAdbSetup.withTimeout(1) { CountDownLatch(1).await() } }
    }
}

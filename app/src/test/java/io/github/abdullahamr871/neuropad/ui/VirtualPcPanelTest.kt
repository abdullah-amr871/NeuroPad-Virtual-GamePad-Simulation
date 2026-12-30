package io.github.abdullahamr871.neuropad.ui

import android.app.Application
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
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
import io.github.abdullahamr871.neuropad.bridge.Settings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeoutException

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
        val settings = Settings(app).apply { paired = true; accessMode = AccessMode.VIRTUAL_PC }
        val vm = AppViewModel(app)
        BridgeState.adb.value = AdbStatus.Disconnected
        VirtualPc.state.value = VirtualPc.State(VirtualPc.Phase.FAILED, "not found")
        compose.setContent { NeuroPadTheme { ConnectionScreen(vm) } }

        compose.onNodeWithText("Use port").performScrollTo().assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("39191")
        compose.onNodeWithText("Use port").performClick()
        compose.waitForIdle()
        assertEquals(39191, settings.wirelessPort)
        vm.stopVirtualPc()
    }

    private fun usbDebugging(on: Boolean) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        android.provider.Settings.Global.putInt(app.contentResolver, android.provider.Settings.Global.ADB_ENABLED, if (on) 1 else 0)
    }

    @Test
    fun usbDebuggingIsRequiredBeforeStarting() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Settings(app).apply { accessMode = AccessMode.VIRTUAL_PC; paired = true }
        BridgeState.adb.value = AdbStatus.Disconnected
        usbDebugging(false)
        val vm = AppViewModel(app)
        compose.setContent { NeuroPadTheme { ConnectionScreen(vm) } }
        compose.onNodeWithText("Turn on USB debugging").assertExists()
        compose.onNodeWithText("Start Virtual PC").assertDoesNotExist()
        vm.startVirtualPc()
        assertEquals(VirtualPc.Phase.OFF, VirtualPc.state.value.phase)

        // Back from Developer options with the switch on.
        usbDebugging(true)
        compose.runOnUiThread { vm.onResume() }
        compose.waitForIdle()
        compose.onNodeWithText("Start Virtual PC").assertExists()
        compose.onNodeWithText("Turn on USB debugging").assertDoesNotExist()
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

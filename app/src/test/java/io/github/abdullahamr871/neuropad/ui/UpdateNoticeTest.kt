package io.github.abdullahamr871.neuropad.ui

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.abdullahamr871.neuropad.BuildConfig
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.BridgeStatus
import io.github.abdullahamr871.neuropad.update.Updates
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class UpdateNoticeTest {
    @get:Rule
    val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val real = Updates.fetch
    @Volatile private var asked = 0
    @Volatile private var tag = "v9.1.0"
    @Volatile private var online = true

    @Before
    fun setUp() {
        BridgeState.status.value = BridgeStatus.Stopped
        BridgeState.adb.value = AdbStatus.Connected(5555)
        BridgeState.usbDeviceName.value = "My Gamepad"
        Updates.fetch = {
            asked++
            if (!online) throw IOException("offline")
            """{"tag_name":"$tag","assets":[{"name":"NeuroPad.apk"}]}"""
        }
    }

    @After
    fun tearDown() {
        Updates.fetch = real
        BridgeState.status.value = BridgeStatus.Stopped
        BridgeState.adb.value = AdbStatus.Disconnected
        BridgeState.usbDeviceName.value = null
    }

    private fun wait(vm: AppViewModel) = compose.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle() // the answer arrives there
        vm.updateCheck == UpdateCheck.DONE || vm.updateCheck == UpdateCheck.FAILED
    }

    @Test
    fun saysThatAVersionIsOutAndOpensItsPage() {
        val vm = AppViewModel(app)
        compose.setContent { NeuroPadTheme { HomeScreen(vm, onStart = {}, onNavigate = {}) } }
        vm.lookForUpdate()
        wait(vm)
        compose.onNodeWithText("NeuroPad 9.1.0 is out").assertIsDisplayed()
        // The step to do now stays in view on a small phone, above the tabs. This one has the longest text.
        val button = compose.onNode(hasText("Choose") and hasClickAction()).assertIsDisplayed().fetchSemanticsNode()
        val end = (button.positionInRoot.y + button.size.height) / app.resources.displayMetrics.density
        assertTrue("ends at $end dp", end <= 640 - 24 - 80)
        compose.onNode(hasText("Update") and hasClickAction()).performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals(Updates.page("9.1.0"), opened.dataString)
    }

    @Test
    fun aClosedNoticeComesBackOnlyForALaterVersion() {
        val vm = AppViewModel(app)
        compose.setContent { NeuroPadTheme { HomeScreen(vm, onStart = {}, onNavigate = {}) } }
        vm.checkForUpdate()
        wait(vm)
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("NeuroPad 9.1.0 is out").assertDoesNotExist()
        assertNull("also after the next start", AppViewModel(app).updateNotice)
        assertEquals("Settings still has it", "9.1.0", AppViewModel(app).newVersion)

        tag = "v9.2.0"
        vm.checkForUpdate()
        wait(vm)
        compose.onNodeWithText("NeuroPad 9.2.0 is out").assertExists()
        BridgeState.status.value = BridgeStatus.Running("pad") // not while playing
        compose.onNodeWithText("NeuroPad 9.2.0 is out").assertDoesNotExist()
    }

    @Test
    fun asksOnceADayAndNeverWhenTurnedOff() {
        val vm = AppViewModel(app)
        vm.switchUpdates(false)
        vm.lookForUpdate()
        assertEquals(0, asked)
        vm.switchUpdates(true)
        vm.lookForUpdate()
        wait(vm)
        vm.lookForUpdate()
        AppViewModel(app).lookForUpdate() // opened again the same day
        compose.waitForIdle()
        assertEquals(1, asked)
        vm.settings.saveUpdateCheck("9.1.0", System.currentTimeMillis() - 25 * 60 * 60 * 1000L)
        AppViewModel(app).also { it.lookForUpdate(); wait(it) }
        assertEquals(2, asked)
    }

    @Test
    fun settingsSayWhetherThereIsOne() {
        tag = "v" + BuildConfig.VERSION_NAME.substringBefore('-')
        val vm = AppViewModel(app)
        compose.setContent { NeuroPadTheme { SettingsScreen(vm, onQuit = {}) } }
        compose.onNodeWithText("Updates").performScrollTo().performClick()
        compose.onNodeWithText("Check now").performScrollTo().performClick()
        wait(vm)
        compose.onNodeWithText("Up to date").assertExists()
        compose.onNodeWithText("You have the newest version, ${BuildConfig.VERSION_NAME}.").assertExists()

        online = false
        compose.onNodeWithText("Check now").performScrollTo().performClick()
        wait(vm)
        compose.onNodeWithText("Could not ask GitHub", substring = true).assertExists()

        online = true
        tag = "v9.1.0"
        compose.onNodeWithText("Check now").performScrollTo().performClick()
        wait(vm)
        compose.onNodeWithText("9.1.0 is out").assertExists()
        compose.onNodeWithText("Get NeuroPad 9.1.0").assertExists()
    }
}

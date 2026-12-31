package io.github.abdullahamr871.neuropad.ui

import android.app.Application
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.abdullahamr871.neuropad.bridge.Settings
import org.junit.Assert.assertFalse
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
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class SwapMotorsTest {
    @get:Rule
    val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `off until it is turned on and remembered`() {
        assertFalse("nothing changes for anybody who does not ask for it", Settings(app).swapMotors)
        val vm = AppViewModel(app)
        compose.setContent { NeuroPadTheme { SettingsScreen(vm, onQuit = {}) } }
        compose.onNodeWithText("More rumble options").performScrollTo().performClick()
        val row = compose.onNode(hasText("Swap heavy and light") and isToggleable()).performScrollTo()
        row.assertIsOff().performClick().assertIsOn()
        assertTrue(Settings(app).swapMotors)
        row.performClick().assertIsOff()
        assertFalse(Settings(app).swapMotors)
    }
}

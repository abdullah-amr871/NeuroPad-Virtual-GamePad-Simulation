package io.github.abdullahamr871.neuropad.adb

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.abdullahamr871.neuropad.bridge.AccessMode
import io.github.abdullahamr871.neuropad.bridge.Settings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class VirtualPcModeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun everyModeIsRemembered() {
        for (mode in AccessMode.entries) {
            Settings(context).accessMode = mode
            assertEquals(mode, Settings(context).accessMode)
        }
    }

    @Test
    fun theVirtualPcUsesPort5555() {
        val settings = Settings(context).apply { wirelessPort = 37000; accessMode = AccessMode.VIRTUAL_PC }
        assertEquals(5555, settings.adbPort)
    }

    @Test
    fun anExistingPort5555SetupStaysAsItIs() {
        context.getSharedPreferences("virtualizer_settings", Context.MODE_PRIVATE).edit().putBoolean("use_port_5555", true).commit()
        assertEquals(AccessMode.PORT_5555, Settings(context).accessMode)
    }
}

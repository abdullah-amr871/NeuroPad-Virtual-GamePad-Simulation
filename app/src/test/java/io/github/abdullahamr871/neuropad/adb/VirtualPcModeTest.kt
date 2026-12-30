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
    fun port5555IgnoresTheWirelessPort() {
        val settings = Settings(context).apply { wirelessPort = 37000; accessMode = AccessMode.PORT_5555 }
        assertEquals(5555, settings.adbPort)
    }

    @Test
    fun anExistingPort5555SetupStaysAsItIs() {
        context.getSharedPreferences("virtualizer_settings", Context.MODE_PRIVATE).edit().putBoolean("use_port_5555", true)
            .putBoolean("use_virtual_pc", true) // written by test builds that had a separate Virtual PC mode
            .commit()
        assertEquals(AccessMode.PORT_5555, Settings(context).accessMode)
    }

    @Test
    fun anUnusedPortIsNotConnectedToByItself() {
        val settings = Settings(context).apply { accessMode = AccessMode.PORT_5555 }
        assertEquals(false, settings.port5555Accepted)
        settings.paired = true
        assertEquals(true, settings.port5555Accepted)
        settings.paired = false
        assertEquals(false, settings.port5555Accepted)
        settings.port5555Accepted = true
        assertEquals(true, settings.port5555Accepted)
    }

    @Test
    fun anyConnectionIsUsedWhateverIsSelected() {
        val settings = Settings(context).apply { paired = true; wirelessPort = 37000 }
        for (mode in listOf(AccessMode.PORT_5555, AccessMode.WIRELESS_DEBUGGING)) {
            settings.accessMode = mode
            assertEquals(listOf(5555, 37000), settings.linkPorts(true))
            assertEquals(listOf(37000), settings.linkPorts(false))
        }
        settings.paired = false // a stranger's port is left alone
        assertEquals(emptyList<Int>(), settings.linkPorts(true))
    }
}

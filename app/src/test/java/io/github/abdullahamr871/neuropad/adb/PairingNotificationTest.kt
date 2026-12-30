package io.github.abdullahamr871.neuropad.adb

import android.app.Application
import android.app.Notification
import android.content.Intent
import android.os.Bundle
import androidx.core.app.RemoteInput
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class PairingNotificationTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val service = Robolectric.buildService(
        AdbPairingService::class.java, Intent(app, AdbPairingService::class.java).setAction(AdbPairingService.ACTION_START),
    ).create().startCommand(0, 1).get()

    @After
    fun reset() {
        AdbPairingService.state.value = AdbPairingService.State.IDLE
    }

    private fun codeAction(n: Notification) = n.actions.firstOrNull { it.remoteInputs?.isNotEmpty() == true }

    @Test
    fun theFirstNotificationAlreadyTakesTheCode() {
        assertNotNull(codeAction(shadowOf(service).lastForegroundNotification))
    }

    @Test
    fun typingACodeStartsPairingEvenBeforeThePortIsKnown() {
        val action = codeAction(shadowOf(service).lastForegroundNotification)!!
        val reply = Intent(shadowOf(action.actionIntent).savedIntent)
        val key = action.remoteInputs[0].resultKey
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(key).build()), reply, Bundle().apply { putCharSequence(key, "530358") },
        )
        service.onStartCommand(reply, 0, 2)
        assertEquals(AdbPairingService.State.PAIRING, AdbPairingService.state.value)
    }
}

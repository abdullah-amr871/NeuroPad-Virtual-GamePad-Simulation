package io.github.abdullahamr871.neuropad.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import io.github.abdullahamr871.neuropad.BuildConfig
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.BridgeStatus
import io.github.abdullahamr871.neuropad.haptics.CrashLog
import io.github.abdullahamr871.neuropad.haptics.Diagnostics
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class ReportIssueTest {
    @get:Rule
    val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val crash = File(app.filesDir, "last_crash.txt")

    @Before
    fun setUp() = clean()

    @After
    fun tearDown() = clean()

    private fun clean() {
        BridgeState.resetSession()
        BridgeState.status.value = BridgeStatus.Stopped
        BridgeState.usbDeviceName.value = null
        crash.delete()
        // Every test has folders of its own, but the provider remembers those of the first.
        ReflectionHelpers.getStaticField<MutableMap<*, *>>(FileProvider::class.java, "sCache").clear()
    }

    private fun opened(vm: AppViewModel): Intent? {
        val end = System.nanoTime() + 10_000_000_000L
        while (vm.busy != null && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertNull("the progress message is gone", vm.busy)
        return shadowOf(app).nextStartedActivity
    }

    /** As on a device without an email app: only Android's own list of apps can be opened. */
    private fun noEmailApp() {
        shadowOf(app).checkActivities(true)
        val chooser = ComponentName("android", "android.Chooser")
        shadowOf(app.packageManager).addActivityIfNotPresent(chooser)
        shadowOf(app.packageManager).addIntentFilterForActivity(
            chooser, IntentFilter(Intent.ACTION_CHOOSER).apply { addCategory(Intent.CATEGORY_DEFAULT) },
        )
    }

    @Test
    fun `asks first and then opens the email app`() {
        BridgeState.usbDeviceName.value = "8BitDo Ultimate C Wired Controller for Xbox"
        BridgeState.rumbleTest.value = "Not sent: this gamepad has no rumble over this connection."
        val vm = AppViewModel(app)
        compose.setContent {
            NeuroPadTheme {
                SettingsScreen(vm, onQuit = {})
                if (vm.reporting) ReportDialog(vm)
            }
        }
        compose.onNodeWithText("Report an issue").performScrollTo().performClick()
        compose.onNodeWithText("Nothing is sent until you send the email.", substring = true).assertIsDisplayed()
        assertNull("nothing opens without a yes", shadowOf(app).nextStartedActivity)
        compose.onNodeWithText("Write email").performClick()

        val email = opened(vm)!!
        assertFalse(vm.reporting)
        assertEquals(Intent.ACTION_SEND, email.action)
        assertEquals("only email apps", Uri.parse("mailto:"), email.selector!!.data)
        assertNull("with a type, Android finds no email app", email.type)
        assertEquals(listOf(ReportEmail.ADDRESS), email.getStringArrayExtra(Intent.EXTRA_EMAIL)!!.toList())
        val subject = email.getStringExtra(Intent.EXTRA_SUBJECT)!!
        assertTrue(subject, subject.startsWith("NeuroPad ${BuildConfig.VERSION_NAME} issue: 8BitDo Ultimate C Wired Controller for Xbox, "))
        val body = email.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(body, body.startsWith("What goes wrong?\n\n\nIn which game or app?"))
        assertTrue(body, "Rumble test: Not sent: this gamepad has no rumble" in body)

        val report = email.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals("content", report.scheme)
        assertEquals("the email app may read it", report, email.clipData!!.getItemAt(0).uri)
        assertTrue(email.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(app.contentResolver.openInputStream(report)!!.use { it.readBytes() }.isNotEmpty())
    }

    @Test
    fun `cancel opens nothing`() {
        val vm = AppViewModel(app).apply { reporting = true }
        compose.setContent { NeuroPadTheme { if (vm.reporting) ReportDialog(vm) } }
        compose.onNodeWithText("Cancel").performClick()
        assertFalse(vm.reporting)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `without an email app the report can go another way`() {
        noEmailApp()
        val vm = AppViewModel(app)
        vm.writeReportEmail()
        val chooser = opened(vm)!!
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertNull("every app that can send a file", send.selector)
        assertEquals("text/plain", send.type)
        assertNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
    }

    @Test
    fun `offered where neuropad could not start`() {
        BridgeState.status.value = BridgeStatus.Failed("The driver stopped right away.")
        val vm = AppViewModel(app)
        compose.setContent { NeuroPadTheme { HomeScreen(vm, onStart = {}, onNavigate = {}) } }
        compose.onNodeWithText("Report an issue").performScrollTo().performClick()
        assertTrue(vm.reporting)
    }

    @Test
    fun `report has no addresses`() {
        assertEquals(
            "Pairing with (address):37123, port 127.0.0.1:5555, kernel 6.1.157-android14, pad (address)",
            Diagnostics.withoutAddresses("Pairing with 192.168.1.23:37123, port 127.0.0.1:5555, kernel 6.1.157-android14, pad a4:53:85:0F:12:9c"),
        )
    }

    @Test
    fun `a crash is remembered with the log before it`() {
        assertTrue("--- Last crash ---\nnone" in Diagnostics.troubles(app))
        val before = Thread.getDefaultUncaughtExceptionHandler()
        var passedOn: Throwable? = null
        try {
            Thread.setDefaultUncaughtExceptionHandler { _, error -> passedOn = error }
            CrashLog.install(app)
            BridgeState.log("Bridge", "Creating the controller")
            val error = IllegalStateException("boom")
            Thread { throw error }.apply { name = "NeuroPad-USB"; start(); join() }
            assertEquals("Android still ends the app", error, passedOn)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
        val troubles = Diagnostics.troubles(app)
        assertTrue(troubles, "thread NeuroPad-USB" in troubles)
        assertTrue(troubles, "IllegalStateException: boom" in troubles)
        assertTrue(troubles, "Creating the controller" in troubles)
        assertTrue(troubles, "--- How the app ended before ---" in troubles)
    }
}

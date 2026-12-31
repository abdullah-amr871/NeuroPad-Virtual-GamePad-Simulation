package io.github.abdullahamr871.neuropad.bridge

import android.app.Application
import android.content.Context
import android.hardware.input.InputManager
import android.hardware.usb.UsbDevice
import android.os.Looper
import android.view.InputDevice
import androidx.test.core.app.ApplicationProvider
import io.github.abdullahamr871.neuropad.core.EmulationProfile
import io.github.abdullahamr871.neuropad.haptics.Diagnostics
import io.github.abdullahamr871.neuropad.usb.FakeUsb
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowInputDevice
import org.robolectric.shadows.ShadowInputManager
import org.robolectric.util.ReflectionHelpers

/**
 * A whole session with a simulated gamepad and driver. It starts from what a user reported about
 * 3.0.1 (discussion 27): an 8BitDo Ultimate C "for Xbox" on the cable, which Android's own driver
 * calls "Generic X-Box pad" and offers without rumble, next to a DualShock 4 over Bluetooth.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    shadows = [
        FakeUsb.Manager::class, FakeUsb.Connection::class,
        CableGamepadSessionTest.Inputs::class, CableGamepadSessionTest.Input::class,
    ],
)
@ConscryptMode(ConscryptMode.Mode.OFF)
class CableGamepadSessionTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val settings = Settings(app).apply {
        profile = EmulationProfile.XBOX_SERIES
        rumbleGain = 1f
        minPulseMs = 0
        muteSystemHaptics = false
        phoneVibrationFallback = false
    }
    private val driver = Driver()
    private var gone = 0
    private var lost: String? = null
    private val session = BridgeSession(app, settings, { lost = it }, { gone++ }, driver)

    @Before
    fun setUp() {
        FakeUsb.reset()
        androidPads.clear()
        BridgeState.status.value = BridgeStatus.Stopped
        BridgeState.usbDeviceName.value = null
    }

    @After
    fun tearDown() {
        session.stop()
        BridgeState.resetSession()
        BridgeState.status.value = BridgeStatus.Stopped
        BridgeState.usbDeviceName.value = null
    }

    private fun start() = Thread { session.start() }.run { start(); join(20_000) }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 8_000_000_000L
        while (!condition()) {
            assertTrue("$what\n" + BridgeState.log.value.joinToString("\n"), System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun lastSent() = FakeUsb.sent.lastOrNull()?.joinToString(" ") { "%02X".format(it) }

    private fun asReported(allowed: Boolean = true, dualShockFirst: Boolean = false): UsbDevice {
        androidPads += pad(354, "Generic X-Box pad", 0x2DC8, 0x2027)
        androidPads += pad(349, "Wireless Controller Touchpad", 0x054C, 0x09CC)
        driver.pads += """"path":"/dev/input/event17","name":"Generic X-Box pad","vid":11720,"pid":8231,"bus":3"""
        driver.pads.add(
            if (dualShockFirst) 0 else 1,
            """"path":"/dev/input/event16","name":"Wireless Controller","vid":1356,"pid":2508,"bus":5""",
        )
        if (dualShockFirst) androidPads.reverse()
        return FakeUsb.ultimateC().also { FakeUsb.plug(app, it, allowed) }
    }

    @Test
    fun `reported gamepad keeps its name and rumbles`() {
        asReported()
        start()
        assertEquals(BridgeStatus.Running(EmulationProfile.XBOX_SERIES.deviceName), BridgeState.status.value)
        assertEquals(NAME, BridgeState.usbDeviceName.value)
        assertEquals("USB (Xbox One / Series)", BridgeState.inputPath.value)
        assertEquals(true, BridgeState.padRumble.value)
        assertNull("no advice about a mode it does not have", BridgeState.padNote.value)
        assertTrue("not read through Android", driver.commands.none { "evdev_open" in it })
        assertTrue("Android's own copy is kept from games", driver.commands.any { "evdev_hide" in it && "11720" in it })

        // A press goes to the virtual controller.
        val before = driver.commands.count { "\"report\"" in it }
        FakeUsb.incoming += byteArrayOf(0x20, 0, 1, 14, 0x10) + ByteArray(13)
        waitFor("a report for the press") { driver.commands.count { "\"report\"" in it } > before }

        // A game rumbles the virtual controller: strong 100 %, weak 20 %.
        driver.say("""{"event":"output","reportData":[3,15,0,0,100,20,255,0,235]}""")
        waitFor("rumble on the real gamepad") { lastSent()?.startsWith("09 00") == true && lastSent()!!.endsWith("0F 00 00 64 14 FF 00 FF") }

        session.testRumble(255, 0, 5_000)
        assertTrue(lastSent()!!.endsWith("0F 00 00 64 00 FF 00 FF"))
        assertTrue(BridgeState.rumbleTest.value!!.startsWith("Test sent"))
        assertEquals(
            "$NAME  2DC8:2027  interfaces=3  compatible=true  speaks=USB (Xbox One / Series)",
            Diagnostics.usbDevices(app).lines().first(),
        )
    }

    @Test
    fun `without usb access the buttons still work`() {
        val pad = asReported(allowed = false, dualShockFirst = true)
        start()
        assertTrue(BridgeState.status.value is BridgeStatus.Running)
        FakeUsb.answer(app, pad, allowed = false)
        waitFor("Android input") { BridgeState.inputPath.value == "Android input (Bluetooth / HID)" }
        waitFor("the note") { BridgeState.padNote.value != null }
        assertEquals("the one on the cable, not the first one", listOf("/dev/input/event17"), driver.opened())
        assertEquals("not Android's name for it", NAME, BridgeState.usbDeviceName.value)
        assertEquals(
            "Without USB access this gamepad has no rumble. Turn NeuroPad off and on again, and allow the USB access.",
            BridgeState.padNote.value,
        )
        val before = driver.commands.count { "\"report\"" in it }
        driver.say("""{"event":"evdev","e":[1,304,1]}""")
        waitFor("a report for the press") { driver.commands.count { "\"report\"" in it } > before }
        assertNull(lost)
        assertEquals(0, gone)
    }

    @Test
    fun `a gamepad that does not answer over usb goes back to android`() {
        asReported()
        FakeUsb.refuseWrites = true
        // Android's driver needs a moment to take it back.
        driver.hiddenScans = 2
        start()
        waitFor("the note") { BridgeState.padNote.value != null }
        assertEquals(listOf("/dev/input/event17"), driver.opened())
        assertTrue(BridgeState.padNote.value!!.startsWith("This gamepad did not answer over USB, so it has no rumble."))
        assertTrue(FakeUsb.claimed.isEmpty())
    }

    @Test
    fun `refused gamepad that android does not know is explained`() {
        val pad = FakeUsb.ultimateC().also { FakeUsb.plug(app, it, allowed = false) }
        start()
        FakeUsb.answer(app, pad, allowed = false)
        waitFor("the note") { BridgeState.padNote.value != null }
        assertTrue(BridgeState.padNote.value!!.startsWith("NeuroPad cannot read this gamepad without USB access."))
        assertNull("starting over would only ask again", lost)
    }

    @Test
    fun `xinput gamepad takes the same way as before`() {
        androidPads += pad(9, "GameSir-G8 Plus", 0x3537, 0x1015)
        val pad = FakeUsb.xinputPad().also { FakeUsb.plug(app, it, allowed = false) }
        start()
        assertEquals("USB (XInput)", BridgeState.inputPath.value)
        FakeUsb.answer(app, pad, allowed = false)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        assertTrue("never read through Android", driver.commands.none { "evdev" in it })
        FakeUsb.answer(app, pad, allowed = true)
        waitFor("the gamepad") { BridgeState.usbDeviceName.value == "GameSir-G8 Plus" }
        session.testRumble(255, 51, 5_000)
        assertEquals("00 08 00 FF 33 00 00 00", lastSent())
    }

    @Test
    fun `gamepad in android mode still gets the advice to switch`() {
        androidPads += pad(9, "GameSir-G8 Plus", 0x3537, 0x1015)
        driver.pads += """"path":"/dev/input/event5","name":"GameSir-G8 Plus","vid":13623,"pid":4117,"bus":3"""
        FakeUsb.plug(app, FakeUsb.device(0x3537, 0x1015, "GameSir", "GameSir-G8 Plus", FakeUsb.intf(0, 3, 0, 0, FakeUsb.endpoint(0x81, 3))))
        start()
        assertEquals(listOf("/dev/input/event5"), driver.opened())
        assertTrue(BridgeState.padNote.value!!.startsWith("Your gamepad is in Android mode, which has no rumble. Switch it to Xbox (XInput) mode"))
    }

    /** Stands in for the native driver at the other end of the shell. */
    private inner class Driver : Shell(app, root = true) {
        val commands = CopyOnWriteArrayList<String>()
        val pads = CopyOnWriteArrayList<String>()
        @Volatile var hiddenScans = 0
        private lateinit var out: PipedOutputStream

        fun opened() = commands.filter { "evdev_open" in it }.map { JSONObject(it).getString("path") }

        fun say(line: String) = synchronized(this) {
            out.write((line + "\n").toByteArray())
            out.flush()
        }

        override fun isRootGranted() = true

        override fun run(command: String, timeoutMs: Long): String =
            if ("wc -c" in command) app.assets.open(DaemonInstaller.assetName()).use { it.readBytes().size.toString() } else ""

        override fun spawn(command: String, raw: Boolean): ShellProcess {
            val stdoutEnd = PipedOutputStream()
            val stdoutStart = PipedInputStream(stdoutEnd, 1 shl 16)
            val isDriver = "uinput_proto" in command
            if (isDriver) {
                out = stdoutEnd
                say("""{"event":"ready","version":"test"}""")
            }
            return object : ShellProcess {
                override val stdout: InputStream = stdoutStart
                override val stdin = object : OutputStream() {
                    private val line = StringBuilder()
                    override fun write(b: Int) {
                        if (b != '\n'.code) line.append(b.toChar()) else line.toString().let { line.setLength(0); onCommand(it) }
                    }
                }
                override fun close() = stdoutEnd.close()
            }
        }

        private fun onCommand(json: String) {
            commands += json
            when (JSONObject(json).getString("command")) {
                "register" -> say("""{"event":"registered"}""")
                "evdev_scan" -> {
                    if (hiddenScans > 0) hiddenScans-- else pads.forEach { say("""{"event":"evdev_device",$it,"ff":0}""") }
                    say("""{"event":"evdev_scan_done"}""")
                }
                "evdev_open" -> {
                    val pad = pads.first { JSONObject(json).getString("path") in it }
                    say("""{"event":"evdev_opened",$pad,"grabbed":1,"ff":0,"abs":[]}""")
                }
            }
        }
    }

    @Implements(InputManager::class)
    class Inputs : ShadowInputManager() {
        @Implementation
        public override fun getInputDeviceIds(): IntArray = androidPads.map { it.id }.toIntArray()
    }

    @Implements(InputDevice::class)
    class Input : ShadowInputDevice() {
        companion object {
            @JvmStatic
            @Implementation
            fun getDevice(id: Int): InputDevice? = androidPads.firstOrNull { it.id == id }
        }
    }

    private companion object {
        const val NAME = "8BitDo Ultimate C Wired Controller for Xbox"
        val androidPads = CopyOnWriteArrayList<InputDevice>()

        /** A controller that Android itself drives. */
        fun pad(id: Int, name: String, vendor: Int, product: Int): InputDevice {
            val device = ShadowInputDevice.makeInputDeviceNamed(name)
            shadowOf(device).setVendorId(vendor)
            shadowOf(device).setProductId(product)
            ReflectionHelpers.setField(device, "mId", id)
            ReflectionHelpers.setField(device, "mSources", InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK)
            ReflectionHelpers.setField(device, "mIsExternal", true)
            return device
        }
    }
}

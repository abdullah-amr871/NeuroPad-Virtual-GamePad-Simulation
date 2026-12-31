package io.github.abdullahamr871.neuropad.usb

import android.app.Application
import android.hardware.usb.UsbDevice
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import io.github.abdullahamr871.neuropad.core.Buttons
import io.github.abdullahamr871.neuropad.core.PadState
import io.github.abdullahamr871.neuropad.core.UsbProtocol
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakeUsb.Manager::class, FakeUsb.Connection::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
class UsbGamepadManagerTest : UsbGamepadManager.Listener {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = UsbGamepadManager(app, this)
    private val states = LinkedBlockingQueue<PadState>()
    private val messages = mutableListOf<String>()
    private var connected: String? = null
    private var unavailable: Pair<String, Boolean>? = null
    private var disconnects = 0

    override fun onConnected(device: UsbDevice, name: String) { connected = name }
    override fun onDisconnected() { disconnects++ }
    override fun onUnavailable(reason: String, denied: Boolean) { unavailable = reason to denied }
    override fun onPacket(state: PadState?, data: ByteArray, length: Int) { state?.let(states::add) }
    override fun onMessage(message: String) { synchronized(messages) { messages += message } }

    @Before
    fun setUp() = FakeUsb.reset()

    @After
    fun tearDown() {
        manager.disconnect()
        manager.unregister()
    }

    private fun hex(packet: ByteArray) = packet.joinToString(" ") { "%02X".format(it) }
    private fun nextState() = states.poll(5, TimeUnit.SECONDS)

    @Test
    fun `gamepad licensed for xbox is recognised by its interface`() {
        val pad = FakeUsb.ultimateC()
        assertTrue(UsbGamepadManager.isCompatible(pad))
        assertEquals(UsbProtocol.GIP, UsbGamepadManager.protocol(pad))
        val unknownBrand = FakeUsb.device(
            0x1234, 0x5678, "Somebody", "Pad",
            FakeUsb.intf(0, 0xFF, 0x47, 0xD0, FakeUsb.endpoint(0x02, 3), FakeUsb.endpoint(0x81, 3)),
        )
        assertTrue(UsbGamepadManager.isCompatible(unknownBrand))
    }

    @Test
    fun `other devices keep their protocol`() {
        assertEquals(UsbProtocol.XINPUT, UsbGamepadManager.protocol(FakeUsb.xinputPad()))
        val androidMode = FakeUsb.device(0x3537, 0x1015, "GameSir", "GameSir-G8 Plus", FakeUsb.intf(0, 3, 0, 0, FakeUsb.endpoint(0x81, 3)))
        assertNull("HID: read through Android", UsbGamepadManager.protocol(androidMode))
        assertTrue(UsbGamepadManager.isCompatible(androidMode))
        val headsetOnly = FakeUsb.device(0x1234, 1, "Somebody", "Thing", FakeUsb.intf(1, 0xFF, 0x47, 0xD0))
        assertNull("nothing to read or rumble", UsbGamepadManager.protocol(headsetOnly))
        val both = FakeUsb.device(
            0x2DC8, 1, "8BitDo", "Both",
            FakeUsb.intf(0, 0xFF, 0x47, 0xD0, FakeUsb.endpoint(0x02, 3), FakeUsb.endpoint(0x81, 3)),
            FakeUsb.intf(1, 0xFF, 0x5D, 1, FakeUsb.endpoint(0x03, 3), FakeUsb.endpoint(0x82, 3)),
        )
        assertEquals("XInput stays first", UsbProtocol.XINPUT, UsbGamepadManager.protocol(both))
    }

    @Test
    fun `the name on the plug wins over the one of androids driver`() {
        val pad = FakeUsb.ultimateC()
        val real = "8BitDo Ultimate C Wired Controller for Xbox"
        assertEquals(real, UsbGamepadManager.displayName(pad))
        assertEquals(real, UsbGamepadManager.nameFor(pad, "Generic X-Box pad", 0x2DC8, 0x2027))
        assertEquals("another controller", "Wireless Controller", UsbGamepadManager.nameFor(pad, "Wireless Controller", 0x054C, 0x09CC))
        assertEquals("nothing on a cable", "Wireless Controller", UsbGamepadManager.nameFor(null, "Wireless Controller", 0x054C, 0x09CC))
    }

    @Test
    fun `xbox one gamepad is started read and rumbled`() {
        FakeUsb.plug(app, FakeUsb.ultimateC())
        manager.scanAndConnect()
        assertEquals("8BitDo Ultimate C Wired Controller for Xbox", connected)
        assertEquals("only the interface of the gamepad itself", listOf(0), FakeUsb.claimed.toList())
        assertEquals(listOf("05 20 01 01 00", "0A 20 02 03 00 01 14", "06 20 03 02 01 00"), FakeUsb.sent.map(::hex))

        FakeUsb.incoming += byteArrayOf(0x20, 0, 1, 14, 0x10) + ByteArray(13)
        assertTrue(nextState().isPressed(Buttons.A))

        FakeUsb.sent.clear()
        assertTrue(manager.hasRumbleEndpoint)
        assertTrue(manager.writeRumble(255, 51))
        assertEquals("09 00 04 09 00 0F 00 00 64 14 FF 00 FF", hex(FakeUsb.sent.single()))

        FakeUsb.sent.clear()
        FakeUsb.incoming += byteArrayOf(0x07, 0x30, 9, 2, 1, 0x5B)
        assertTrue(nextState().isPressed(Buttons.GUIDE))
        assertEquals("01 20 09 09 00 07 20 02 00 00 00 00 00", hex(FakeUsb.sent.single()))
    }

    /** The first message of a gamepad carries its own id, and people post the log. */
    @Test
    fun `log names other messages without their contents`() {
        FakeUsb.plug(app, FakeUsb.ultimateC())
        manager.scanAndConnect()
        repeat(3) { FakeUsb.incoming += byteArrayOf(0x02, 0x20, 1, 28) + ByteArray(28) { 0x7A } }
        FakeUsb.incoming += byteArrayOf(0x20, 0, 1, 14) + ByteArray(14)
        nextState()
        val logged = synchronized(messages) { messages.filter { "message" in it } }
        assertEquals(listOf("Gamepad sent message type 0x02 (32 bytes)"), logged)
    }

    @Test
    fun `xinput gamepad works as before`() {
        FakeUsb.plug(app, FakeUsb.xinputPad())
        manager.scanAndConnect()
        assertEquals("GameSir-G8 Plus", connected)
        assertEquals(listOf("01 03 06"), FakeUsb.sent.map(::hex))
        FakeUsb.incoming += ByteArray(20).also { it[1] = 0x14; it[3] = 0x10 }
        assertTrue(nextState().isPressed(Buttons.A))
        FakeUsb.sent.clear()
        manager.writeRumble(255, 51)
        assertEquals("00 08 00 FF 33 00 00 00", hex(FakeUsb.sent.single()))
    }

    @Test
    fun `denied access is reported as such`() {
        val pad = FakeUsb.ultimateC()
        FakeUsb.plug(app, pad, allowed = false)
        manager.register()
        manager.scanAndConnect()
        assertNull("still being asked", unavailable)
        FakeUsb.answer(app, pad, allowed = false)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("USB permission denied" to true, unavailable)
        assertNull(connected)
    }

    @Test
    fun `allowed access connects`() {
        val pad = FakeUsb.ultimateC()
        FakeUsb.plug(app, pad, allowed = false)
        manager.register()
        manager.scanAndConnect()
        FakeUsb.answer(app, pad, allowed = true)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("8BitDo Ultimate C Wired Controller for Xbox", connected)
        assertNull(unavailable)
    }

    @Test
    fun `a gamepad that cannot be used is given back`() {
        FakeUsb.plug(app, FakeUsb.ultimateC())
        FakeUsb.refuseWrites = true
        manager.scanAndConnect()
        assertEquals("The gamepad did not accept the start-up commands" to false, unavailable)
        assertNull(connected)
        assertFalse(manager.isConnected)
        assertTrue("released, so that Android drives it again", FakeUsb.claimed.isEmpty())
        assertEquals("not a gamepad that was unplugged", 0, disconnects)

        FakeUsb.refuseClaim = true
        manager.scanAndConnect()
        assertEquals("Could not claim the gamepad's USB interface" to false, unavailable)
    }
}

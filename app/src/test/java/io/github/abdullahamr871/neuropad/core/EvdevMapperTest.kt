package io.github.abdullahamr871.neuropad.core

import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.ABS_BRAKE
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.ABS_GAS
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.ABS_HAT0X
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.ABS_HAT0Y
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.ABS_RX
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.ABS_RY
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.ABS_RZ
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.ABS_X
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.ABS_Y
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.ABS_Z
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.BTN_DPAD_LEFT
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.BTN_DPAD_UP
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.BTN_NORTH
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.BTN_SOUTH
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.BTN_TL2
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.BTN_WEST
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.EV_ABS
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.EV_KEY
import io.github.abdullahamr871.neuropad.core.EvdevMapper.Companion.KEY_BACK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Linux input events of Bluetooth / HID controllers -> pad state. */
class EvdevMapperTest {

    /** hid-generic "Android mode" pad: right stick on Z/RZ, triggers on GAS/BRAKE, 0..255. */
    private fun androidPad() = EvdevMapper(
        intArrayOf(
            ABS_X, 0, 255, ABS_Y, 0, 255, ABS_Z, 0, 255, ABS_RZ, 0, 255,
            ABS_GAS, 0, 255, ABS_BRAKE, 0, 255, ABS_HAT0X, -1, 1, ABS_HAT0Y, -1, 1,
        ),
        vendorId = 0x3537,
    )

    /** xpad / Sony style: right stick on RX/RY (signed 16 bit), triggers on Z/RZ. */
    private fun xboxPad(vendor: Int = 0x045E) = EvdevMapper(
        intArrayOf(
            ABS_X, -32768, 32767, ABS_Y, -32768, 32767, ABS_RX, -32768, 32767, ABS_RY, -32768, 32767,
            ABS_Z, 0, 1023, ABS_RZ, 0, 1023,
        ),
        vendorId = vendor,
    )

    private fun ev(vararg v: Int) = v

    @Test
    fun `idle controller is centred with nothing pressed`() {
        assertEquals(PadState(), androidPad().state())
        assertEquals(PadState(), xboxPad().state())
    }

    @Test
    fun `android mode pads use Z and RZ for the right stick`() {
        val m = androidPad()
        val s = m.apply(ev(EV_ABS, ABS_Z, 255, EV_ABS, ABS_RZ, 0))
        assertEquals(255, s.rx)
        assertEquals(0, s.ry)
        assertEquals(0, s.lt)
        assertEquals(0, s.rt)
    }

    @Test
    fun `xpad style pads use RX and RY for the right stick and Z RZ for triggers`() {
        val m = xboxPad()
        val s = m.apply(ev(EV_ABS, ABS_RX, 32767, EV_ABS, ABS_RY, -32768, EV_ABS, ABS_Z, 1023))
        assertEquals(255, s.rx)
        assertEquals(0, s.ry)
        assertEquals(255, s.lt)
        assertTrue(s.isPressed(Buttons.LT))
        assertEquals(128, m.apply(ev(EV_ABS, ABS_X, 0)).lx)
    }

    @Test
    fun `analog trigger releases the digital button again`() {
        val m = androidPad()
        assertTrue(m.apply(ev(EV_ABS, ABS_GAS, 255)).isPressed(Buttons.RT))
        assertFalse(m.apply(ev(EV_ABS, ABS_GAS, 10)).isPressed(Buttons.RT))
    }

    @Test
    fun `digital only triggers become full analog values`() {
        val m = EvdevMapper(intArrayOf(ABS_X, 0, 255, ABS_Y, 0, 255), vendorId = 0)
        val s = m.apply(ev(EV_KEY, BTN_TL2, 1))
        assertTrue(s.isPressed(Buttons.LT))
        assertEquals(255, s.lt)
    }

    @Test
    fun `hat and dpad buttons both give hat directions`() {
        val m = androidPad()
        assertEquals(1, m.apply(ev(EV_ABS, ABS_HAT0X, 1, EV_ABS, ABS_HAT0Y, -1)).hat)
        assertEquals(PadState.HAT_CENTERED, m.apply(ev(EV_ABS, ABS_HAT0X, 0, EV_ABS, ABS_HAT0Y, 0)).hat)
        assertEquals(7, m.apply(ev(EV_KEY, BTN_DPAD_UP, 1, EV_KEY, BTN_DPAD_LEFT, 1)).hat)
    }

    @Test
    fun `face buttons follow the vendor convention`() {
        val generic = androidPad()
        assertTrue(generic.apply(ev(EV_KEY, BTN_NORTH, 1)).isPressed(Buttons.X))
        assertTrue(generic.apply(ev(EV_KEY, BTN_WEST, 1)).isPressed(Buttons.Y))

        val sony = xboxPad(EvdevMapper.VENDOR_SONY)
        assertTrue(sony.apply(ev(EV_KEY, BTN_NORTH, 1)).isPressed(Buttons.Y))
        assertTrue(sony.apply(ev(EV_KEY, BTN_WEST, 1)).isPressed(Buttons.X))
    }

    @Test
    fun `buttons are released and Android keys are understood`() {
        val m = androidPad()
        assertTrue(m.apply(ev(EV_KEY, BTN_SOUTH, 1)).isPressed(Buttons.A))
        assertFalse(m.apply(ev(EV_KEY, BTN_SOUTH, 0)).isPressed(Buttons.A))
        assertTrue(m.apply(ev(EV_KEY, KEY_BACK, 1)).isPressed(Buttons.SELECT))
        assertEquals(1 shl Buttons.SELECT, m.state().buttons)
    }

    @Test
    fun `rumble levels become FF magnitudes`() {
        assertEquals(0, EvdevMapper.magnitude(0))
        assertEquals(65535, EvdevMapper.magnitude(255))
        assertEquals("{\"command\":\"evdev_rumble\",\"strong\":65535,\"weak\":0}\n", HidProtocol.evdevRumble(255, 0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `only input event paths are sent to the driver`() {
        HidProtocol.evdevOpen("/dev/input/event3\",\"x\":\"")
    }
}

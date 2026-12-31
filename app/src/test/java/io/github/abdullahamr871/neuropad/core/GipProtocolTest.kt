package io.github.abdullahamr871.neuropad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Xbox One / Series protocol, against the tables of Microsoft's [MS-GIPUSB]. */
class GipProtocolTest {
    private val sent = mutableListOf<ByteArray>()
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    private fun GipProtocol.on(packet: ByteArray) = receive(packet) { sent += it }

    private fun input(
        b0: Int = 0, b1: Int = 0, lt: Int = 0, rt: Int = 0,
        lx: Int = 0, ly: Int = 0, rx: Int = 0, ry: Int = 0, extra: ByteArray = ByteArray(0),
    ): ByteArray {
        fun lo(v: Int) = v and 0xFF
        fun hi(v: Int) = v shr 8 and 0xFF
        return bytes(
            0x20, 0x00, 0x05, 14 + extra.size, b0, b1, lo(lt), hi(lt), lo(rt), hi(rt),
            lo(lx), hi(lx), lo(ly), hi(ly), lo(rx), hi(rx), lo(ry), hi(ry),
        ) + extra
    }

    @Test
    fun `wakes the gamepad with numbered commands`() {
        val packets = GipProtocol().startPackets()
        assertArrayEquals(bytes(0x05, 0x20, 1, 1, 0x00), packets[0])
        assertArrayEquals(bytes(0x0A, 0x20, 2, 3, 0x00, 0x01, 0x14), packets[1])
        assertArrayEquals(bytes(0x06, 0x20, 3, 2, 0x01, 0x00), packets[2])
    }

    @Test
    fun `sequence numbers go around without zero`() {
        val gip = GipProtocol()
        val numbers = List(300) { gip.rumblePacket(0, 0)[2].toInt() and 0xFF }
        assertFalse(0 in numbers)
        assertEquals(listOf(254, 255, 1, 2), numbers.subList(253, 257))
    }

    @Test
    fun `rumble is strong left then weak right in percent`() {
        val gip = GipProtocol()
        assertArrayEquals(bytes(0x09, 0, 1, 9, 0, 0x0F, 0, 0, 100, 0, 0xFF, 0, 0xFF), gip.rumblePacket(255, 0))
        assertArrayEquals(bytes(0x09, 0, 2, 9, 0, 0x0F, 0, 0, 0, 100, 0xFF, 0, 0xFF), gip.rumblePacket(0, 255))
        assertEquals("the faintest rumble is still one", 1, gip.rumblePacket(1, 0)[8].toInt())
        assertArrayEquals("off is off", bytes(0, 0, 0, 0), gip.rumblePacket(0, 0).copyOfRange(6, 10))
        assertEquals("never above 100", 100, gip.rumblePacket(999, 0)[8].toInt())
    }

    @Test
    fun `idle gamepad is centred with nothing pressed`() {
        assertEquals(PadState(), GipProtocol().on(input()))
        assertTrue("input needs no answer", sent.isEmpty())
    }

    @Test
    fun `every button has its own bit`() {
        fun pressed(b0: Int = 0, b1: Int = 0): List<Int> {
            val state = GipProtocol().on(input(b0, b1))!!
            return (0..20).filter(state::isPressed)
        }
        assertEquals(listOf(Buttons.START), pressed(b0 = 0x04))
        assertEquals(listOf(Buttons.SELECT), pressed(b0 = 0x08))
        assertEquals(listOf(Buttons.A), pressed(b0 = 0x10))
        assertEquals(listOf(Buttons.B), pressed(b0 = 0x20))
        assertEquals(listOf(Buttons.X), pressed(b0 = 0x40))
        assertEquals(listOf(Buttons.Y), pressed(b0 = 0x80))
        assertEquals(listOf(Buttons.LB), pressed(b1 = 0x10))
        assertEquals(listOf(Buttons.RB), pressed(b1 = 0x20))
        assertEquals(listOf(Buttons.L3), pressed(b1 = 0x40))
        assertEquals(listOf(Buttons.R3), pressed(b1 = 0x80))
        assertEquals("the keep-alive bit is no button", emptyList<Int>(), pressed(b0 = 0x02))
    }

    @Test
    fun `d-pad sticks and triggers`() {
        fun hat(bits: Int) = GipProtocol().on(input(b1 = bits))!!.hat
        assertEquals(listOf(0, 4, 6, 2, 1, 5), listOf(0x01, 0x02, 0x04, 0x08, 0x09, 0x06).map(::hat))
        val s = GipProtocol().on(input(lt = 1023, rt = 400, lx = -32768, ly = 32767, rx = 32767, ry = -32768))!!
        assertEquals(255, s.lt)
        assertEquals(100, s.rt)
        assertTrue(s.isPressed(Buttons.LT))
        assertFalse(s.isPressed(Buttons.RT))
        assertEquals("up is small, as with XInput", listOf(0, 0, 255, 255), listOf(s.lx, s.ly, s.rx, s.ry))
    }

    @Test
    fun `xbox button is acknowledged and kept over the next input`() {
        val gip = GipProtocol()
        val down = gip.on(bytes(0x07, 0x30, 0x2A, 2, 0x01, 0x5B))!!
        assertTrue(down.isPressed(Buttons.GUIDE))
        assertArrayEquals(bytes(0x01, 0x20, 0x2A, 9, 0, 0x07, 0x20, 2, 0, 0, 0, 0, 0), sent.single())
        assertTrue(gip.on(input(b0 = 0x10))!!.run { isPressed(Buttons.GUIDE) && isPressed(Buttons.A) })
        val up = gip.on(bytes(0x07, 0x20, 0x2B, 2, 0x00, 0x5B))!!
        assertFalse(up.isPressed(Buttons.GUIDE))
        assertTrue("A is still held", up.isPressed(Buttons.A))
        assertEquals("nobody asked for a second answer", 1, sent.size)
    }

    @Test
    fun `share button only where it is known to be`() {
        fun share(size: Int, at: Int, vendor: Int = 0x2DC8, product: Int = 0x2027): Boolean {
            val extra = ByteArray(size - 14).also { if (at >= 14) it[at - 14] = 1 }
            return GipProtocol(vendor, product).on(input(extra = extra))!!.isPressed(Buttons.SHARE)
        }
        assertTrue("the layout of the specification", share(32, 14))
        assertFalse(share(32, 0))
        assertFalse("paddles of an Elite gamepad", share(47, 14, 0x045E, 0x0B00))
        assertTrue("Microsoft's Series gamepad", share(44, 18, 0x045E, 0x0B12))
    }

    @Test
    fun `a gamepad that says hello is started again`() {
        assertNull(GipProtocol().on(bytes(0x02, 0x20, 1, 28) + ByteArray(28)))
        assertEquals(listOf(0x05, 0x0A, 0x06), sent.map { it[0].toInt() })
    }

    @Test
    fun `other messages headsets and damaged data are not input`() {
        val gip = GipProtocol()
        assertNull("battery", gip.on(bytes(0x03, 0x20, 1, 4, 0x80, 0, 0, 0)))
        assertNull("headset in the gamepad's socket", gip.on(input(b0 = 0x10).also { it[1] = 0x01 }))
        assertNull("part of a long message", gip.on(bytes(0x04, 0xF0, 1, 0xBA, 0x00, 0xD0, 0x01, 0, 0)))
        assertNull("cut short", gip.on(input().copyOf(12)))
        assertNull(gip.on(bytes(0x20, 0, 1)))
        assertNull(gip.on(bytes(0x20, 0, 1, 0xFF, 0xFF, 0xFF, 0xFF)))
        assertNull(gip.on(ByteArray(64)))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `two messages in one transfer`() {
        val state = GipProtocol().on(bytes(0x07, 0x20, 1, 2, 1, 0x5B) + input(b0 = 0x20))!!
        assertTrue(state.isPressed(Buttons.GUIDE) && state.isPressed(Buttons.B))
    }

    @Test
    fun `the interface tells the protocol`() {
        assertEquals(UsbProtocol.XINPUT, UsbProtocol.of(0xFF, 0x5D, 1))
        assertEquals(UsbProtocol.XINPUT, UsbProtocol.of(0xFF, 0x5D, 129))
        assertEquals(UsbProtocol.GIP, UsbProtocol.of(0xFF, 0x47, 0xD0))
        assertNull("HID", UsbProtocol.of(3, 0, 0))
        assertNull("another vendor interface", UsbProtocol.of(0xFF, 0xFF, 0xFF))
        assertNull(UsbProtocol.of(0xFF, 0x47, 1))
    }
}

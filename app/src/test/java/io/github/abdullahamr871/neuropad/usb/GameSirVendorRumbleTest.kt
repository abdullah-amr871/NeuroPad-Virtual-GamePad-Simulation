package io.github.abdullahamr871.neuropad.usb

import org.junit.Assert.assertEquals
import org.junit.Test

class GameSirVendorRumbleTest {
    @Test
    fun `rumble packet matches the documented GameSir command`() {
        val p = GameSirVendorRumble.packet(0x40, 0xFF)
        assertEquals(64, p.size)
        assertEquals(listOf(0x04, 0x40, 8, 0xFF, 8), p.take(5).map { it.toInt() and 0xFF })
        assertEquals(0, p.drop(5).count { it.toInt() != 0 })
    }

    @Test
    fun `stop and out of range values`() {
        assertEquals(listOf(0x04, 0, 1, 0, 1), GameSirVendorRumble.packet(0, 0).take(5).map { it.toInt() and 0xFF })
        assertEquals(listOf(0x04, 255, 8, 0, 1), GameSirVendorRumble.packet(999, -5).take(5).map { it.toInt() and 0xFF })
    }
}

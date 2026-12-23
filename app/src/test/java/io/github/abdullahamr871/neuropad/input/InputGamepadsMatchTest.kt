package io.github.abdullahamr871.neuropad.input

import io.github.abdullahamr871.neuropad.input.InputGamepads.Pad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InputGamepadsMatchTest {
    private val ds4 = Pad("Wireless Controller", 0x054C, 0x05C4, 5)
    private val ds4Other = Pad("DUALSHOCK 4 Wireless Controller", 0x054C, 0x05C4, 6)
    private val switchPro = Pad("Nintendo Switch Pro Controller", 0x057E, 0x2009, 7)

    @Test fun `the ids pick the pad and the name decides between equal ids`() {
        val pads = listOf(switchPro, ds4, ds4Other)
        assertEquals(switchPro, InputGamepads.match(pads, "Nintendo Switch Pro Controller", 0x057E, 0x2009))
        assertEquals(ds4Other, InputGamepads.match(pads, "DUALSHOCK 4 Wireless Controller", 0x054C, 0x05C4))
    }

    @Test fun `a DualShock 4 that Android names after its touchpad still matches`() {
        val merged = Pad("Wireless Controller Touchpad", 0x054C, 0x05C4, 15)
        assertEquals(merged, InputGamepads.match(listOf(switchPro, merged), "Wireless Controller", 0x054C, 0x05C4))
    }

    @Test fun `a renamed pad still matches by its ids`() {
        assertEquals(ds4, InputGamepads.match(listOf(switchPro, ds4), "My pad", 0x054C, 0x05C4))
    }

    @Test fun `never rumbles a different pad`() {
        assertNull(InputGamepads.match(listOf(switchPro), "Wireless Controller", 0x054C, 0x05C4))
    }
}

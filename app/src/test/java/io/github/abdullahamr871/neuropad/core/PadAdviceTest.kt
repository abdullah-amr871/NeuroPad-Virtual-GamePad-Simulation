package io.github.abdullahamr871.neuropad.core

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PadAdviceTest {
    @Test fun `GameSir pads over Bluetooth are pointed to another mode`() {
        assertTrue("Switch mode" in PadAdvice.noRumble("GameSir-G8+", 0x3537, 5)!!)
        // The vendor id a pad reports over Bluetooth is not known for every model.
        assertTrue("Switch mode" in PadAdvice.noRumble("GameSir-X5s", 0x05AC, 5)!!)
    }

    @Test fun `a pad already in Switch mode is told that the system lacks rumble`() {
        assertTrue("system" in PadAdvice.noRumble("Nintendo Switch Pro Controller", 0x057E, 5)!!)
    }

    @Test fun `others and USB keep the generic note`() {
        assertNull(PadAdvice.noRumble("Some Pad", 0x1234, 5))
        assertNull(PadAdvice.noRumble("GameSir-G8+", 0x3537, 3))
    }
}

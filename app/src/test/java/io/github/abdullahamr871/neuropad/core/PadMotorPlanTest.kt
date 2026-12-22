package io.github.abdullahamr871.neuropad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PadMotorPlanTest {
    private val two = intArrayOf(0, 1)

    @Test fun `left is the strong motor and right the weak one`() {
        assertEquals(mapOf(0 to 200, 1 to 100), PadMotorPlan.amplitudes(two, 200, 100))
    }

    @Test fun `a motor that stays off is left out, as Android rejects amplitude 0`() {
        assertEquals(mapOf(0 to 255), PadMotorPlan.amplitudes(two, 255, 0))
        assertEquals(mapOf(1 to 1), PadMotorPlan.amplitudes(two, 0, 1))
    }

    @Test fun `nothing to play means stop`() {
        assertTrue(PadMotorPlan.amplitudes(two, 0, 0).isEmpty())
        assertTrue(PadMotorPlan.amplitudes(intArrayOf(), 255, 255).isEmpty())
    }

    @Test fun `a single vibrator gets the stronger of the two`() {
        assertEquals(mapOf(7 to 90), PadMotorPlan.amplitudes(intArrayOf(7), 30, 90))
    }

    @Test fun `values outside a byte are limited`() {
        assertEquals(mapOf(0 to 255), PadMotorPlan.amplitudes(two, 900, -5))
    }

    @Test fun `on off pads ignore faint rumble`() {
        assertFalse(PadMotorPlan.onOff(0, 0))
        assertFalse(PadMotorPlan.onOff(PadMotorPlan.ON_OFF_THRESHOLD - 1, 0))
        assertTrue(PadMotorPlan.onOff(0, PadMotorPlan.ON_OFF_THRESHOLD))
    }
}

package io.github.abdullahamr871.neuropad.core

/**
 * Splits controller rumble (0..255 per motor) over the vibrators Android offers for a gamepad.
 *
 * Android 12 and later number them after the kernel's two force-feedback channels: 0 is the
 * strong (left) motor, 1 the weak (right) one. Android 11 and older only have one on/off
 * vibrator for the whole gamepad, which runs both motors at a fixed strength.
 */
object PadMotorPlan {
    const val STRONG = 0
    const val WEAK = 1

    /** Below this, an on/off-only gamepad stays still instead of running at full fixed strength. */
    const val ON_OFF_THRESHOLD = 40

    /** Vibrator id to amplitude 1..255. Motors that stay off are left out; empty means stop. */
    fun amplitudes(vibratorIds: IntArray, left: Int, right: Int): Map<Int, Int> {
        val l = left.coerceIn(0, 255)
        val r = right.coerceIn(0, 255)
        val plan = LinkedHashMap<Int, Int>()
        if (STRONG in vibratorIds && WEAK in vibratorIds) {
            if (l > 0) plan[STRONG] = l
            if (r > 0) plan[WEAK] = r
        } else {
            val level = maxOf(l, r)
            if (level > 0) vibratorIds.firstOrNull()?.let { plan[it] = level }
        }
        return plan
    }

    /** For Android 11 and older. */
    fun onOff(left: Int, right: Int): Boolean = maxOf(left, right) >= ON_OFF_THRESHOLD
}

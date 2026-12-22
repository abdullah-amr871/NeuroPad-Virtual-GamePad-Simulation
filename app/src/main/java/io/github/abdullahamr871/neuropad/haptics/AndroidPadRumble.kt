package io.github.abdullahamr871.neuropad.haptics

import android.os.Build
import android.os.CombinedVibration
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice
import io.github.abdullahamr871.neuropad.core.PadMotorPlan

/**
 * Rumbles the **physical** gamepad through the vibrator Android itself offers for it
 * ([InputDevice.getVibratorManager]), for pads that Android drives: Bluetooth and USB HID.
 *
 * This is the only way without root. A rumble effect is started by writing to the pad's
 * /dev/input node, and since Android 10 the shell user, which NeuroPad's driver runs as, may
 * only read those nodes. Android's input service holds the node open for writing and plays
 * vibration for any app. It keeps working while the driver has the pad grabbed: a grab only
 * redirects the pad's own events, not what is sent to it.
 */
class AndroidPadRumble private constructor(
    private val manager: VibratorManager?,
    private val legacy: Vibrator?,
) {
    private val lock = Any()
    private var left = 0
    private var right = 0

    /** 0..255 per motor; 0/0 stops. Returns false when Android refused the request. */
    fun set(left: Int, right: Int): Boolean = synchronized(lock) {
        this.left = left
        this.right = right
        play()
    }

    /** Restarts a rumble that is still held, before the one-shot in [MAX_MS] runs out. */
    fun refresh() {
        synchronized(lock) { if (left > 0 || right > 0) play() }
    }

    private fun play(): Boolean = try {
        if (Build.VERSION.SDK_INT >= 31 && manager != null) {
            val plan = PadMotorPlan.amplitudes(manager.vibratorIds, left, right)
            if (plan.isEmpty()) {
                manager.cancel()
            } else {
                val combined = CombinedVibration.startParallel()
                for ((id, amplitude) in plan) combined.addVibrator(id, VibrationEffect.createOneShot(MAX_MS, amplitude))
                manager.vibrate(combined.combine())
            }
        } else if (legacy != null) {
            @Suppress("DEPRECATION")
            when {
                !PadMotorPlan.onOff(left, right) -> legacy.cancel()
                Build.VERSION.SDK_INT >= 26 ->
                    legacy.vibrate(VibrationEffect.createOneShot(MAX_MS, VibrationEffect.DEFAULT_AMPLITUDE))
                else -> legacy.vibrate(MAX_MS)
            }
        }
        true
    } catch (_: Exception) {
        false // the pad just disconnected, or a vendor input service that refuses the request
    }

    companion object {
        const val MAX_MS = 5_000L
        const val REFRESH_MS = 4_000L

        /** Null when Android offers no vibrator for this pad: its kernel driver has no rumble. */
        fun of(device: InputDevice): AndroidPadRumble? = try {
            if (Build.VERSION.SDK_INT >= 31) {
                device.vibratorManager.takeIf { it.vibratorIds.isNotEmpty() }?.let { AndroidPadRumble(it, null) }
            } else {
                @Suppress("DEPRECATION")
                device.vibrator.takeIf { it.hasVibrator() }?.let { AndroidPadRumble(null, it) }
            }
        } catch (_: Exception) {
            null
        }
    }
}

package io.github.abdullahamr871.neuropad.input

import android.content.Context
import android.hardware.input.InputManager
import android.os.Build
import android.view.InputDevice
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.core.EmulationProfile

/**
 * Gamepads that Android itself already drives: Bluetooth controllers, and USB pads in
 * HID (DirectInput, Android, Switch) mode. The app cannot claim these over USB, so the
 * driver reads them from `/dev/input` instead. Any app may list them; reading their
 * events needs the shell user.
 */
object InputGamepads {

    data class Pad(val name: String, val vendorId: Int, val productId: Int)

    fun list(context: Context): List<Pad> {
        val bridgeRunning = BridgeState.status.value.isActive
        val manager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager ?: return emptyList()
        return manager.inputDeviceIds.toList().mapNotNull { id ->
            val device = InputDevice.getDevice(id) ?: return@mapNotNull null
            if (device.isVirtual || !isGamepad(device)) return@mapNotNull null
            if (Build.VERSION.SDK_INT >= 29 && !device.isExternal) return@mapNotNull null
            if (bridgeRunning && isOurVirtualController(device)) return@mapNotNull null
            Pad(device.name ?: "Gamepad", device.vendorId, device.productId)
        }
    }

    fun first(context: Context): Pad? = list(context).firstOrNull()

    private fun isGamepad(device: InputDevice): Boolean {
        val sources = device.sources
        return sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
    }

    /**
     * NeuroPad's own controller. Only checked while the bridge runs, so that a real Xbox or
     * Sony pad with the same name and ids is still found before it starts.
     */
    private fun isOurVirtualController(device: InputDevice): Boolean =
        EmulationProfile.entries.any {
            it.deviceName == device.name && it.vendorId == device.vendorId && it.productId == device.productId
        }
}

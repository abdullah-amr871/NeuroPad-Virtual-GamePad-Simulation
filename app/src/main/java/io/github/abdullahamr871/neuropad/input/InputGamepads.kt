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

    /** @param deviceId Android's id for it, valid until the pad disconnects. */
    data class Pad(val name: String, val vendorId: Int, val productId: Int, val deviceId: Int = -1)

    /**
     * @param excludeVirtual leaves out NeuroPad's own controller. Pass false only before it is
     * registered: a real pad with the same name and ids would be left out with it.
     */
    fun list(context: Context, excludeVirtual: Boolean = BridgeState.status.value.isActive): List<Pad> {
        val manager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager ?: return emptyList()
        return manager.inputDeviceIds.toList().mapNotNull { id ->
            val device = InputDevice.getDevice(id) ?: return@mapNotNull null
            if (device.isVirtual || !isGamepad(device)) return@mapNotNull null
            if (Build.VERSION.SDK_INT >= 29 && !device.isExternal) return@mapNotNull null
            if (excludeVirtual && isOurVirtualController(device)) return@mapNotNull null
            Pad(device.name ?: "Gamepad", device.vendorId, device.productId, id)
        }
    }

    fun first(context: Context): Pad? = list(context).firstOrNull()

    /**
     * The pad the driver opened, looked up among the [pads] seen before the virtual controller
     * existed. The ids come from the kernel in both places; the name decides between two pads
     * of the same model line.
     */
    fun match(pads: List<Pad>, name: String, vendorId: Int, productId: Int): Pad? {
        val same = pads.filter { it.vendorId == vendorId && it.productId == productId }
        return same.firstOrNull { it.name == name } ?: same.firstOrNull()
    }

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

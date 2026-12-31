package io.github.abdullahamr871.neuropad.core

/**
 * What NeuroPad can speak with a gamepad on a cable. The gamepad says which one it is by the kind
 * of interface it offers, so this never depends on its name, brand or product number.
 */
enum class UsbProtocol(val label: String) {
    /** Xbox 360 protocol: what gamepads with an "X" or "XInput" mode use. See [XInputParser]. */
    XINPUT("USB (XInput)"),

    /** Xbox One and Xbox Series protocol: what gamepads licensed "for Xbox" use. See [GipProtocol]. */
    GIP("USB (Xbox One / Series)");

    companion object {
        private const val VENDOR_SPECIFIC = 0xFF

        fun of(interfaceClass: Int, subclass: Int, protocol: Int): UsbProtocol? = when {
            interfaceClass != VENDOR_SPECIFIC -> null
            subclass == 0x5D && (protocol == 1 || protocol == 129) -> XINPUT
            subclass == 0x47 && protocol == 0xD0 -> GIP
            else -> null
        }
    }
}

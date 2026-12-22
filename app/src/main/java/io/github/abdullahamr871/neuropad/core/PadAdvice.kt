package io.github.abdullahamr871.neuropad.core

/** What to tell the player when Android offers no rumble for a Bluetooth controller. */
object PadAdvice {
    private const val BUS_BLUETOOTH = 5
    private const val VENDOR_GAMESIR = 0x3537
    private const val VENDOR_NINTENDO = 0x057E

    /** Null when the generic note on the Home tab says all there is to say. */
    fun noRumble(name: String, vendorId: Int, bus: Int): String? = when {
        bus != BUS_BLUETOOTH -> null
        // A GameSir pad in Switch mode, or a real Switch Pro Controller. Android's driver for it
        // has rumble only in kernels built since about June 2026 (CONFIG_NINTENDO_FF).
        vendorId == VENDOR_NINTENDO ->
            "This phone's system drives Switch controllers without rumble; newer system updates add it. " +
                "Use a USB cable for rumble, or let the phone vibrate instead."
        vendorId == VENDOR_GAMESIR || name.startsWith("GameSir", ignoreCase = true) ->
            "In Android mode (yellow light) GameSir controllers offer no rumble over Bluetooth. Use a USB cable " +
                "in XInput mode, or try Switch mode (red light): it can rumble on phones with a recent system."
        else -> null
    }
}

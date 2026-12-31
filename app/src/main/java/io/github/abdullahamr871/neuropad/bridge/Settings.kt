package io.github.abdullahamr871.neuropad.bridge

import android.content.Context
import android.content.SharedPreferences
import io.github.abdullahamr871.neuropad.core.Buttons
import io.github.abdullahamr871.neuropad.core.EmulationProfile
import io.github.abdullahamr871.neuropad.core.LayoutMode

/** How the app obtains the shell privileges needed to open `/dev/uhid`. */
enum class AccessMode(val label: String) {
    /** Android 11+: pair once with Wireless debugging, the port is found automatically. */
    WIRELESS_DEBUGGING("Wireless debugging"),

    /** `adb tcpip 5555` was run from a computer (the one-click installer does this). */
    PORT_5555("Port 5555"),

    /** Rooted phone: run the daemon through `su`. */
    ROOT("Root");

}

/**
 * Typed access to the app's preferences. Key names are the ones NeuroPad 1.0 used.
 */
class Settings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("virtualizer_settings", Context.MODE_PRIVATE)
    private val mappingPrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("button_mapping_prefs", Context.MODE_PRIVATE)

    /** Nothing is preselected: until the user has chosen, NeuroPad asks instead of turning on. */
    val profileChosen: Boolean get() = prefs.contains("emulation_mode")

    var profile: EmulationProfile
        get() = EmulationProfile.fromId(prefs.getInt("emulation_mode", 0))
        set(value) = prefs.edit().putInt("emulation_mode", value.id).apply()

    var layoutMode: LayoutMode
        get() = LayoutMode.fromId(prefs.getInt("layout_mode", 0))
        set(value) = prefs.edit().putInt("layout_mode", value.id).apply()

    var accessMode: AccessMode
        get() = when {
            prefs.getBoolean("use_root", false) -> AccessMode.ROOT
            prefs.getBoolean("use_port_5555", false) -> AccessMode.PORT_5555
            else -> AccessMode.WIRELESS_DEBUGGING
        }
        set(value) = prefs.edit()
            .putBoolean("use_root", value == AccessMode.ROOT)
            .putBoolean("use_port_5555", value == AccessMode.PORT_5555)
            .apply()

    /** Wireless debugging over the phone's own hotspot, for use without any Wi-Fi network. */
    var hotspotOffline: Boolean
        get() = prefs.getBoolean("use_hotspot_offline", false)
        set(value) = prefs.edit().putBoolean("use_hotspot_offline", value).apply()

    /** Last known Wireless debugging connection port (changes on every toggle of the feature). */
    var wirelessPort: Int
        get() = prefs.getInt("adb_port", 0)
        set(value) = prefs.edit().putInt("adb_port", value).apply()

    /**
     * Ports worth trying, best first, whichever option is selected: any connection that works will
     * do. Port 5555 comes first because it needs no Wi-Fi and stays open until the phone restarts.
     */
    fun linkPorts(port5555Open: Boolean): List<Int> {
        val ports = mutableListOf<Int>()
        if (port5555Open && (accessMode == AccessMode.PORT_5555 || port5555Accepted)) ports += 5555
        if (paired && wirelessPort > 0) ports += wirelessPort
        return ports
    }

    /** Port of the selected option, 0 when it still has to be found. */
    val adbPort: Int get() = if (accessMode == AccessMode.PORT_5555) 5555 else wirelessPort

    /** Port 5555 has accepted NeuroPad before, so connecting again needs no prompt; pairing counts too. */
    var port5555Accepted: Boolean
        get() = prefs.getBoolean("port_5555_accepted", false) || paired
        set(value) = prefs.edit().putBoolean("port_5555_accepted", value).apply()

    var paired: Boolean
        get() = prefs.getBoolean("adb_paired", false)
        set(value) = prefs.edit().putBoolean("adb_paired", value).apply()

    /** True while the user wants the bridge running; lets the service restore itself. */
    var bridgeEnabled: Boolean
        get() = prefs.getBoolean("is_virtualization_enabled", false)
        set(value) = prefs.edit().putBoolean("is_virtualization_enabled", value).apply()

    // ---- Haptics -------------------------------------------------------------------------

    /** Multiplier applied to rumble strength. 4.0 is what NeuroPad 1.0 hard-coded. */
    var rumbleGain: Float
        get() = prefs.getFloat("rumble_gain", DEFAULT_GAIN).coerceIn(0.5f, 8f)
        set(value) = prefs.edit().putFloat("rumble_gain", value).apply()

    /**
     * Safety net against stuck motors: rumble is switched off when the game has not
     * refreshed it for this long. 0 disables the guard. 1.0 used a fixed 500 ms, which cut
     * every long rumble short because the kernel only reports when an effect starts or stops.
     */
    var rumbleTimeoutMs: Int
        get() = prefs.getInt("rumble_timeout_ms", 5000)
        set(value) = prefs.edit().putInt("rumble_timeout_ms", value).apply()

    /**
     * Shortest rumble that is passed on. Phones play 10-20 ms haptic ticks, but the spinning
     * motors of a gamepad need several times that to become noticeable, so shorter requests
     * are stretched to this length. 0 passes everything through unchanged.
     */
    var minPulseMs: Int
        get() = prefs.getInt("min_pulse_ms", 80)
        set(value) = prefs.edit().putInt("min_pulse_ms", value).apply()

    /** Exchange the two main motors, for games that mix them up. See [io.github.abdullahamr871.neuropad.core.Rumble.swapped]. */
    var swapMotors: Boolean
        get() = prefs.getBoolean("swap_motors", false)
        set(value) = prefs.edit().putBoolean("swap_motors", value).apply()

    /** Drop rumble that Android forwards from the system UI, launcher or keyboard. */
    var muteSystemHaptics: Boolean
        get() = prefs.getBoolean("mute_system_haptics", true)
        set(value) = prefs.edit().putBoolean("mute_system_haptics", value).apply()

    var hapticLowThreshold: Int
        get() = prefs.getInt("haptic_low_threshold", 80)
        set(value) = prefs.edit().putInt("haptic_low_threshold", value).apply()

    var hapticHighThreshold: Int
        get() = prefs.getInt("haptic_high_threshold", 160)
        set(value) = prefs.edit().putInt("haptic_high_threshold", value).apply()

    var hapticSmoothing: Boolean
        get() = prefs.getBoolean("enable_smoothing", true)
        set(value) = prefs.edit().putBoolean("enable_smoothing", value).apply()

    /** Mirror the phone's own vibration to the gamepad for games without controller rumble. */
    var phoneVibrationFallback: Boolean
        get() = prefs.getBoolean("phone_vibration_fallback", true)
        set(value) = prefs.edit().putBoolean("phone_vibration_fallback", value).apply()

    /**
     * Also play controller rumble on the phone's own vibration motor: for gamepads without
     * rumble motors, or to feel it in the phone as well.
     */
    var phoneRumble: Boolean
        get() = prefs.getBoolean("phone_rumble", false)
        set(value) = prefs.edit().putBoolean("phone_rumble", value).apply()

    /** Start the bridge by itself when a gamepad is plugged in. */
    var autoStart: Boolean
        get() = prefs.getBoolean("auto_start", false)
        set(value) = prefs.edit().putBoolean("auto_start", value).apply()

    var homeCombo: Boolean
        get() = prefs.getBoolean("home_combo", true)
        set(value) = prefs.edit().putBoolean("home_combo", value).apply()

    /** Ask GitHub once a day whether there is a newer version. */
    var updateNotice: Boolean
        get() = prefs.getBoolean("update_notice", true)
        set(value) = prefs.edit().putBoolean("update_notice", value).apply()

    /** The newest version GitHub had at the last check, and when that was. */
    val latestVersion: String? get() = prefs.getString("latest_version", null)
    val updateCheckedAt: Long get() = prefs.getLong("update_checked_at", 0)

    fun saveUpdateCheck(version: String?, at: Long) =
        prefs.edit().putString("latest_version", version).putLong("update_checked_at", at).apply()

    /** The version whose notice was closed; a later one is shown again. */
    var updateClosed: String?
        get() = prefs.getString("update_closed", null)
        set(value) = prefs.edit().putString("update_closed", value).apply()

    // ---- Custom button mapping -----------------------------------------------------------

    fun customMapping(): IntArray =
        IntArray(Buttons.COUNT) { mappingPrefs.getInt("custom_map_$it", it) }

    fun setCustomMapping(physical: Int, virtual: Int) =
        mappingPrefs.edit().putInt("custom_map_$physical", virtual).apply()

    fun resetCustomMapping() = mappingPrefs.edit().clear().apply()

    companion object {
        const val DEFAULT_GAIN = 4f
    }
}

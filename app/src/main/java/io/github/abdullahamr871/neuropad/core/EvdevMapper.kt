package io.github.abdullahamr871.neuropad.core

/**
 * Turns Linux input events of a controller that Android drives itself (Bluetooth, or a
 * USB HID pad) into a [PadState]. The driver reads the events from `/dev/input` and sends
 * them in batches, one batch per `SYN_REPORT`.
 *
 * Kernel drivers do not agree on where the right stick and the triggers go:
 *
 *  - xpad, hid-microsoft, hid-sony, hid-playstation, hid-nintendo: right stick on
 *    ABS_RX / ABS_RY, analog triggers on ABS_Z / ABS_RZ.
 *  - hid-generic with an "Android mode" descriptor (most GameSir, 8BitDo and other
 *    Bluetooth pads): right stick on ABS_Z / ABS_RZ, triggers on ABS_GAS / ABS_BRAKE.
 *
 * So the right stick is ABS_RX / ABS_RY when the controller has them, ABS_Z / ABS_RZ
 * otherwise, and the triggers are whatever pair is left.
 */
class EvdevMapper(
    /** Triples of (axis code, minimum, maximum) as the driver reports them. */
    absInfo: IntArray,
    vendorId: Int,
) {
    private class Range(val min: Int, val max: Int)

    private val ranges = HashMap<Int, Range>()
    private val axisRx: Int
    private val axisRy: Int
    private val axisLt: Int
    private val axisRt: Int
    private val keyMap: Map<Int, Int>

    private val values = HashMap<Int, Int>()
    private var buttons = 0
    private var dpad = 0 // bit 0 up, 1 down, 2 left, 3 right (from buttons)

    init {
        var i = 0
        while (i + 2 < absInfo.size) {
            ranges[absInfo[i]] = Range(absInfo[i + 1], absInfo[i + 2])
            i += 3
        }
        if (ABS_RX in ranges && ABS_RY in ranges) {
            axisRx = ABS_RX
            axisRy = ABS_RY
            axisLt = if (ABS_Z in ranges) ABS_Z else ABS_BRAKE
            axisRt = if (ABS_RZ in ranges) ABS_RZ else ABS_GAS
        } else {
            axisRx = ABS_Z
            axisRy = ABS_RZ
            axisLt = ABS_BRAKE
            axisRt = ABS_GAS
        }
        // Linux's gamepad spec puts BTN_NORTH (307) on the top face button and BTN_WEST
        // (308) on the left one; Sony's and Nintendo's kernel drivers follow it. Generic HID
        // pads and xpad send 307 for the X button (left) and 308 for Y (top) instead, which
        // is also how Android's Generic.kl reads them.
        val positional = vendorId == VENDOR_SONY || vendorId == VENDOR_NINTENDO
        val map = HashMap(COMMON_KEYS)
        if (positional) {
            map[BTN_NORTH] = Buttons.Y
            map[BTN_WEST] = Buttons.X
        } else {
            map[BTN_NORTH] = Buttons.X
            map[BTN_WEST] = Buttons.Y
        }
        keyMap = map
    }

    /** True when this controller exposes analog triggers. */
    val hasAnalogTriggers: Boolean get() = axisLt in ranges || axisRt in ranges

    /** Applies one batch of (type, code, value) triples and returns the new state. */
    fun apply(events: IntArray): PadState {
        var i = 0
        while (i + 2 < events.size) {
            val type = events[i]
            val code = events[i + 1]
            val value = events[i + 2]
            when (type) {
                EV_KEY -> onKey(code, value != 0)
                EV_ABS -> values[code] = value
            }
            i += 3
        }
        return state()
    }

    private fun onKey(code: Int, down: Boolean) {
        val dpadBit = when (code) {
            BTN_DPAD_UP, BTN_TRIGGER_HAPPY3 -> 0
            BTN_DPAD_DOWN, BTN_TRIGGER_HAPPY4 -> 1
            BTN_DPAD_LEFT, BTN_TRIGGER_HAPPY1 -> 2
            BTN_DPAD_RIGHT, BTN_TRIGGER_HAPPY2 -> 3
            else -> -1
        }
        if (dpadBit >= 0) {
            dpad = if (down) dpad or (1 shl dpadBit) else dpad and (1 shl dpadBit).inv()
            return
        }
        val button = keyMap[code] ?: return
        buttons = if (down) buttons or (1 shl button) else buttons and (1 shl button).inv()
    }

    fun state(): PadState {
        val lt = trigger(axisLt)
        val rt = trigger(axisRt)
        var b = buttons
        // Pads with only digital triggers send BTN_TL2 / BTN_TR2. With an analog axis as
        // well, the axis decides, and it also counts as the digital LT / RT button, as with USB pads.
        if (lt != null) b = if (lt > TRIGGER_DIGITAL_THRESHOLD) b or (1 shl Buttons.LT) else b and (1 shl Buttons.LT).inv()
        if (rt != null) b = if (rt > TRIGGER_DIGITAL_THRESHOLD) b or (1 shl Buttons.RT) else b and (1 shl Buttons.RT).inv()
        return PadState(
            lx = stick(ABS_X),
            ly = stick(ABS_Y),
            rx = stick(axisRx),
            ry = stick(axisRy),
            lt = lt ?: if (b and (1 shl Buttons.LT) != 0) 255 else 0,
            rt = rt ?: if (b and (1 shl Buttons.RT) != 0) 255 else 0,
            hat = hat(),
            buttons = b,
        )
    }

    private fun stick(axis: Int): Int {
        val range = ranges[axis] ?: return 128
        val v = values[axis] ?: return 128
        return scale(v, range)
    }

    private fun trigger(axis: Int): Int? {
        val range = ranges[axis] ?: return null
        return scale(values[axis] ?: range.min, range)
    }

    private fun scale(value: Int, range: Range): Int {
        val span = range.max.toLong() - range.min
        if (span <= 0) return 128
        return (((value.toLong() - range.min) * 255 + span / 2) / span).toInt().coerceIn(0, 255)
    }

    private fun hat(): Int {
        var up = dpad and 1 != 0
        var down = dpad and 2 != 0
        var left = dpad and 4 != 0
        var right = dpad and 8 != 0
        values[ABS_HAT0X]?.let { if (it < 0) left = true else if (it > 0) right = true }
        values[ABS_HAT0Y]?.let { if (it < 0) up = true else if (it > 0) down = true }
        return when {
            up && right -> 1
            down && right -> 3
            down && left -> 5
            up && left -> 7
            up -> 0
            right -> 2
            down -> 4
            left -> 6
            else -> PadState.HAT_CENTERED
        }
    }

    companion object {
        const val EV_KEY = 1
        const val EV_ABS = 3

        const val ABS_X = 0x00
        const val ABS_Y = 0x01
        const val ABS_Z = 0x02
        const val ABS_RX = 0x03
        const val ABS_RY = 0x04
        const val ABS_RZ = 0x05
        const val ABS_GAS = 0x09
        const val ABS_BRAKE = 0x0A
        const val ABS_HAT0X = 0x10
        const val ABS_HAT0Y = 0x11

        const val BTN_SOUTH = 0x130
        const val BTN_EAST = 0x131
        const val BTN_C = 0x132
        const val BTN_NORTH = 0x133
        const val BTN_WEST = 0x134
        const val BTN_Z = 0x135
        const val BTN_TL = 0x136
        const val BTN_TR = 0x137
        const val BTN_TL2 = 0x138
        const val BTN_TR2 = 0x139
        const val BTN_SELECT = 0x13A
        const val BTN_START = 0x13B
        const val BTN_MODE = 0x13C
        const val BTN_THUMBL = 0x13D
        const val BTN_THUMBR = 0x13E
        const val BTN_DPAD_UP = 0x220
        const val BTN_DPAD_DOWN = 0x221
        const val BTN_DPAD_LEFT = 0x222
        const val BTN_DPAD_RIGHT = 0x223
        const val BTN_TRIGGER_HAPPY1 = 0x2C0
        const val BTN_TRIGGER_HAPPY2 = 0x2C1
        const val BTN_TRIGGER_HAPPY3 = 0x2C2
        const val BTN_TRIGGER_HAPPY4 = 0x2C3
        const val KEY_BACK = 158
        const val KEY_HOMEPAGE = 172
        const val KEY_RECORD = 167
        const val KEY_MENU = 139

        const val VENDOR_SONY = 0x054C
        const val VENDOR_NINTENDO = 0x057E

        private const val TRIGGER_DIGITAL_THRESHOLD = 200

        private val COMMON_KEYS: Map<Int, Int> = mapOf(
            BTN_SOUTH to Buttons.A,
            BTN_EAST to Buttons.B,
            BTN_TL to Buttons.LB,
            BTN_TR to Buttons.RB,
            BTN_TL2 to Buttons.LT,
            BTN_TR2 to Buttons.RT,
            BTN_SELECT to Buttons.SELECT,
            BTN_START to Buttons.START,
            BTN_MODE to Buttons.GUIDE,
            BTN_THUMBL to Buttons.L3,
            BTN_THUMBR to Buttons.R3,
            BTN_C to Buttons.M1,
            BTN_Z to Buttons.M2,
            KEY_BACK to Buttons.SELECT,
            KEY_MENU to Buttons.START,
            KEY_HOMEPAGE to Buttons.GUIDE,
            KEY_RECORD to Buttons.SHARE,
        )

        /** 0..255 motor levels to the 0..65535 magnitudes of a Linux FF_RUMBLE effect. */
        fun magnitude(level: Int): Int = level.coerceIn(0, 255) * 257
    }
}

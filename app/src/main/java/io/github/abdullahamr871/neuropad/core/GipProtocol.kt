package io.github.abdullahamr871.neuropad.core

import java.util.concurrent.atomic.AtomicInteger

/**
 * The USB protocol of Xbox One and Xbox Series gamepads, the "Gaming Input Protocol" that Microsoft
 * publishes as [MS-GIPUSB]. Wired gamepads licensed "for Xbox" speak it too. They have no XInput
 * mode to switch to, although a PC makes them look like one.
 *
 * Every message is: type, flags, sequence number, length, payload. Unlike with XInput the gamepad
 * stays silent until it is told to start, repeats the Xbox button until that is acknowledged, and
 * takes motor strengths in percent.
 *
 * One object belongs to one connected gamepad. [receive] is for the reading thread only, the
 * packets may be made on any thread.
 */
class GipProtocol(vendorId: Int = 0, productId: Int = 0) {
    private val sequence = AtomicInteger()
    private val extraBytesAfterShare = vendorId == VENDOR_MICROSOFT && productId == PID_XBOX_SERIES
    private var pad = PadState()
    private var guide = false

    /** Wakes the gamepad: start sending, light the Xbox button, and no sign-in is going to follow. */
    fun startPackets(): List<ByteArray> = listOf(
        message(SET_DEVICE_STATE, SYSTEM, 0x00),
        message(GUIDE_LIGHT, SYSTEM, 0x00, 0x01, 0x14),
        message(SECURITY, SYSTEM, 0x01, 0x00),
    )

    /** Drives the two main motors (0..255 each) until the next command; the trigger motors stay off. */
    fun rumblePacket(left: Int, right: Int): ByteArray =
        message(DIRECT_MOTOR, 0, 0x00, ALL_MOTORS, 0, 0, percent(left), percent(right), 0xFF, 0x00, 0xFF)

    /**
     * Decodes what arrived in one USB transfer.
     *
     * @param send answers the gamepad, which some messages ask for.
     * @return the new state of the gamepad, or null when nothing was said about it.
     */
    fun receive(packet: ByteArray, length: Int = packet.size, send: (ByteArray) -> Unit): PadState? {
        val end = minOf(length, packet.size)
        fun at(i: Int) = packet[i].toInt() and 0xFF
        var changed = false
        var pos = 0
        while (pos + SHORTEST_HEADER <= end) {
            val type = at(pos)
            val flags = at(pos + 1)
            // Long messages in parts are only sent on request, and NeuroPad requests none.
            if (type == 0 || flags and FRAGMENT != 0) break
            val number = at(pos + 2)
            pos += 3
            var size = 0
            var shift = 0
            do {
                if (pos >= end || shift > 14) return pad.takeIf { changed }
                val b = at(pos++)
                size = size or ((b and 0x7F) shl shift)
                shift += 7
            } while (b and 0x80 != 0)
            val start = pos
            pos += size
            size = minOf(size, end - start)

            if (flags and ACKNOWLEDGE != 0) send(acknowledgement(type, flags, number, size))
            if (flags and ATTACHMENT != 0) continue // a headset or keyboard plugged into the gamepad
            when {
                // Said every half second until the gamepad is started, also after it reset itself.
                type == HELLO -> startPackets().forEach(send)
                type == GUIDE_BUTTON && size >= 1 -> {
                    guide = at(start) and 0x03 != 0
                    pad = pad.withGuide()
                    changed = true
                }
                type == INPUT && size >= INPUT_SIZE -> {
                    pad = decode(packet, start, size).withGuide()
                    changed = true
                }
            }
        }
        return pad.takeIf { changed }
    }

    private fun decode(data: ByteArray, start: Int, size: Int): PadState {
        fun at(i: Int) = data[start + i].toInt() and 0xFF
        val b0 = at(0)
        val b1 = at(1)
        val lt = (at(2) or (at(3) shl 8)).coerceAtMost(1023) shr 2
        val rt = (at(4) or (at(5) shl 8)).coerceAtMost(1023) shr 2

        var buttons = 0
        fun set(index: Int, pressed: Boolean) {
            if (pressed) buttons = buttons or (1 shl index)
        }
        set(Buttons.START, b0 and 0x04 != 0)
        set(Buttons.SELECT, b0 and 0x08 != 0)
        set(Buttons.A, b0 and 0x10 != 0)
        set(Buttons.B, b0 and 0x20 != 0)
        set(Buttons.X, b0 and 0x40 != 0)
        set(Buttons.Y, b0 and 0x80 != 0)
        set(Buttons.LB, b1 and 0x10 != 0)
        set(Buttons.RB, b1 and 0x20 != 0)
        set(Buttons.L3, b1 and 0x40 != 0)
        set(Buttons.R3, b1 and 0x80 != 0)
        set(Buttons.LT, lt > XInputParser.TRIGGER_DIGITAL_THRESHOLD)
        set(Buttons.RT, rt > XInputParser.TRIGGER_DIGITAL_THRESHOLD)
        val share = shareOffset(size)
        set(Buttons.SHARE, share > 0 && at(share) and 0x01 != 0)

        return PadState(
            lx = XInputParser.scaleStick(XInputParser.readShortLe(data, start + 6)),
            ly = XInputParser.scaleStick(-XInputParser.readShortLe(data, start + 8)),
            rx = XInputParser.scaleStick(XInputParser.readShortLe(data, start + 10)),
            ry = XInputParser.scaleStick(-XInputParser.readShortLe(data, start + 12)),
            lt = lt,
            rt = rt,
            hat = XInputParser.hat(b1),
            buttons = buttons,
        )
    }

    /**
     * Where the Share button is, 0 when unknown. The specification puts it right behind the
     * standard report of a 32-byte message; Microsoft's own Series gamepad adds more bytes after
     * it. Anything else could be the paddles of another gamepad, so nothing is guessed.
     */
    private fun shareOffset(size: Int): Int = when {
        extraBytesAfterShare && size >= 40 -> size - 26
        size == INPUT_SIZE_WITH_SHARE -> INPUT_SIZE
        else -> 0
    }

    private fun PadState.withGuide(): PadState {
        val bit = 1 shl Buttons.GUIDE
        return copy(buttons = if (guide) buttons or bit else buttons and bit.inv())
    }

    private fun acknowledgement(type: Int, flags: Int, number: Int, size: Int): ByteArray = byteArrayOf(
        ACKNOWLEDGEMENT.toByte(), (SYSTEM or (flags and ATTACHMENT)).toByte(), number.toByte(), 9,
        0, type.toByte(), (flags and SYSTEM).toByte(), size.toByte(), (size shr 8).toByte(), 0, 0, 0, 0,
    )

    private fun message(type: Int, flags: Int, vararg payload: Int): ByteArray {
        val packet = ByteArray(SHORTEST_HEADER + payload.size)
        packet[0] = type.toByte()
        packet[1] = flags.toByte()
        packet[2] = nextNumber().toByte()
        packet[3] = payload.size.toByte()
        for (i in payload.indices) packet[SHORTEST_HEADER + i] = payload[i].toByte()
        return packet
    }

    /** 1..255 and around again: 0 is reserved. */
    private fun nextNumber(): Int = sequence.updateAndGet { if (it >= 255) 1 else it + 1 }

    /** Rounded up, so that the faintest rumble is not lost. */
    private fun percent(level: Int): Int = (level.coerceIn(0, 255) * 100 + 254) / 255

    private companion object {
        const val VENDOR_MICROSOFT = 0x045E
        const val PID_XBOX_SERIES = 0x0B12

        const val ACKNOWLEDGEMENT = 0x01
        const val HELLO = 0x02
        const val SET_DEVICE_STATE = 0x05
        const val SECURITY = 0x06
        const val GUIDE_BUTTON = 0x07
        const val DIRECT_MOTOR = 0x09
        const val GUIDE_LIGHT = 0x0A
        const val INPUT = 0x20

        // Flags
        const val ATTACHMENT = 0x07
        const val ACKNOWLEDGE = 0x10
        const val SYSTEM = 0x20
        const val FRAGMENT = 0x80

        const val SHORTEST_HEADER = 4
        const val INPUT_SIZE = 14
        const val INPUT_SIZE_WITH_SHARE = 32
        const val ALL_MOTORS = 0x0F
    }
}

package io.github.abdullahamr871.neuropad.adb

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Does on the phone what a computer does for "Port 5555": connects to the phone's own ADB
 * service, asks it to open port 5555, checks the port, and goes away again.
 *
 * No USB cable is involved: the way in is Wireless debugging (Android 11+), which the user
 * approves once with a pairing code. Port 5555 then stays open without Wi-Fi until a restart.
 */
class VirtualPc(private val host: Host) {

    enum class Phase { OFF, STARTING, PAIRING, SEARCHING, OPENING, CONNECTING, DONE, FAILED }

    /** What the user has to do on the phone before the Virtual PC can start. */
    enum class Need { USB_DEBUGGING, WIFI, WIRELESS_DEBUGGING, NOTHING }

    data class State(val phase: Phase = Phase.OFF, val message: String = "") {
        val running: Boolean get() = phase != Phase.OFF && phase != Phase.DONE && phase != Phase.FAILED
    }

    /** What the sequence needs from the phone. Functions that return a String give null for success. */
    interface Host {
        val paired: Boolean
        fun isPortOpen(): Boolean
        fun startPairing()
        /** Null while the user is still busy, otherwise whether pairing worked. */
        fun pairingResult(): Boolean?
        fun pairingError(): String
        /** The phone no longer accepts the pairing it once approved. */
        fun forgetPairing()
        fun startSearch()
        /** The Wireless debugging port announced since [startSearch], or 0. */
        fun foundPort(): Int
        fun stopSearch()
        /** Looks for the port on the phone itself, when it was not announced. @return 0 if there is none. */
        suspend fun scanForPort(): Int
        fun log(text: String)
        fun openPort(wirelessPort: Int): String?
        fun connect(): String?
        suspend fun sleep(ms: Long)
    }

    suspend fun run(report: (State) -> Unit) {
        report(State(Phase.STARTING))
        host.log("Starting")
        if (host.isPortOpen()) {
            host.log("Port 5555 is already open")
        } else {
            val error = open(report)
            if (error != null) {
                host.log("FAILED: $error")
                report(State(Phase.FAILED, error))
                return
            }
        }
        report(State(Phase.CONNECTING))
        host.log("$ adb connect localhost:5555")
        val error = host.connect()
        host.log(if (error == null) "Connected. Virtual PC off." else "FAILED: $error")
        report(
            if (error == null) State(Phase.DONE)
            else State(Phase.FAILED, "Port 5555 is open, but connecting to it failed ($error). If Android asks to allow debugging, tap Allow and start again."),
        )
    }

    private suspend fun open(report: (State) -> Unit, mayPairAgain: Boolean = host.paired): String? {
        if (!host.paired) {
            report(State(Phase.PAIRING))
            host.log("Waiting for the pairing code")
            host.startPairing()
            val result = poll(PAIRING_LIMIT_MS) { host.pairingResult() }
                ?: return "No pairing code was entered. Start the Virtual PC to try again."
            if (!result) return host.pairingError()
            host.log("Paired")
        }
        report(State(Phase.SEARCHING))
        host.log("Looking for the Wireless debugging port")
        val port = try {
            host.startSearch()
            // Some phones never deliver the announcement to apps, so do not depend on it.
            poll(ANNOUNCE_LIMIT_MS) { host.foundPort().takeIf { it > 0 } }
                ?: host.scanForPort().takeIf { it > 0 }
                ?: host.foundPort()
        } finally {
            host.stopSearch()
        }
        if (port <= 0) return "Wireless debugging was not found. Connect to Wi-Fi, turn on Wireless debugging and start again."
        report(State(Phase.OPENING))
        host.log("$ adb connect localhost:$port")
        host.log("$ adb tcpip 5555")
        val error = host.openPort(port)
        if (error != NEEDS_PAIRING || !mayPairAgain) return error
        host.log("The phone no longer knows NeuroPad, so it needs a new code")
        host.forgetPairing()
        return open(report, mayPairAgain = false)
    }

    private suspend fun <T : Any> poll(limitMs: Long, check: () -> T?): T? {
        var waited = 0L
        while (true) {
            check()?.let { return it }
            if (waited >= limitMs) return null
            host.sleep(POLL_MS)
            waited += POLL_MS
        }
    }

    companion object {
        const val NEEDS_PAIRING = "The phone no longer knows NeuroPad. Tap Pair again."

        /** With the port already open, Wi-Fi and Wireless debugging are not needed any more. */
        fun need(usbDebugging: Boolean, wifi: Boolean, wirelessDebugging: Boolean, portOpen: Boolean): Need = when {
            // Without it the port would be gone again as soon as Wi-Fi is off.
            !usbDebugging -> Need.USB_DEBUGGING
            portOpen || wirelessDebugging -> Need.NOTHING
            !wifi -> Need.WIFI
            else -> Need.WIRELESS_DEBUGGING
        }

        const val PAIRING_LIMIT_MS = 5 * 60_000L
        const val ANNOUNCE_LIMIT_MS = 4_000L
        const val POLL_MS = 500L

        val state = MutableStateFlow(State())
    }
}

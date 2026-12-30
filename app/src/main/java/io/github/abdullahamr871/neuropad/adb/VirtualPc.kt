package io.github.abdullahamr871.neuropad.adb

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Does on the phone what a computer does for "PC port 5555": connects to the phone's own ADB
 * service, asks it to open port 5555, checks the port, and goes away again.
 *
 * No USB cable is involved: the way in is Wireless debugging (Android 11+), which the user
 * approves once with a pairing code. Port 5555 then stays open without Wi-Fi until a restart.
 */
class VirtualPc(private val host: Host) {

    enum class Phase { OFF, STARTING, PAIRING, SEARCHING, OPENING, CONNECTING, DONE, FAILED }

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
        fun startSearch()
        /** The Wireless debugging port announced since [startSearch], or 0. */
        fun foundPort(): Int
        fun stopSearch()
        /** The port of an earlier session, or 0. */
        val lastPort: Int
        fun openPort(wirelessPort: Int): String?
        fun connect(): String?
        suspend fun sleep(ms: Long)
    }

    suspend fun run(report: (State) -> Unit) {
        report(State(Phase.STARTING))
        if (!host.isPortOpen()) {
            val error = open(report)
            if (error != null) {
                report(State(Phase.FAILED, error))
                return
            }
        }
        report(State(Phase.CONNECTING))
        val error = host.connect()
        report(
            if (error == null) State(Phase.DONE)
            else State(Phase.FAILED, "Port 5555 is open, but connecting to it failed ($error). If Android asks to allow debugging, tap Allow and start again."),
        )
    }

    private suspend fun open(report: (State) -> Unit): String? {
        if (!host.paired) {
            report(State(Phase.PAIRING))
            host.startPairing()
            val result = poll(PAIRING_LIMIT_MS) { host.pairingResult() }
                ?: return "No pairing code was entered. Start the Virtual PC to try again."
            if (!result) return host.pairingError()
        }
        report(State(Phase.SEARCHING))
        val port = try {
            host.startSearch()
            // The port changes every time Wireless debugging is switched on, so a fresh one wins.
            poll(SEARCH_LIMIT_MS) { host.foundPort().takeIf { it > 0 } } ?: host.lastPort
        } finally {
            host.stopSearch()
        }
        if (port <= 0) return "Wireless debugging was not found. Connect to Wi-Fi, turn on Wireless debugging and start again."
        report(State(Phase.OPENING))
        return host.openPort(port)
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
        const val PAIRING_LIMIT_MS = 5 * 60_000L
        const val SEARCH_LIMIT_MS = 12_000L
        const val POLL_MS = 500L

        val state = MutableStateFlow(State())
    }
}

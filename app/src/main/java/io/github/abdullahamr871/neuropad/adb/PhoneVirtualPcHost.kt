package io.github.abdullahamr871.neuropad.adb

import android.content.Context
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import java.net.InetSocketAddress
import java.net.Socket

/** Connects [VirtualPc] to the real phone. */
class PhoneVirtualPcHost(private val context: Context, private val showPairing: () -> Unit) : VirtualPc.Host {
    private val settings = Settings(context)
    private var discovery: AdbDiscovery? = null
    @Volatile private var found = 0
    private var pairingSeen = false

    override val paired: Boolean get() = settings.paired

    override fun isPortOpen(): Boolean = portAnswers()

    override fun startPairing() {
        pairingSeen = false
        AdbPairingService.state.value = AdbPairingService.State.IDLE
        showPairing()
    }

    override fun pairingResult(): Boolean? = when (AdbPairingService.state.value) {
        AdbPairingService.State.PAIRED -> true
        AdbPairingService.State.FAILED -> false
        // Idle again after it had started: cancelled from the notification.
        AdbPairingService.State.IDLE -> if (pairingSeen) false else null
        else -> null.also { pairingSeen = true }
    }

    override fun pairingError(): String = AdbPairingService.message.value.ifEmpty { "Pairing was cancelled." }

    override fun forgetPairing() {
        settings.paired = false
    }

    override fun startSearch() {
        found = 0
        discovery = AdbDiscovery(context, object : AdbDiscovery.Listener {
            override fun onConnectPort(port: Int) {
                if (found != port) log("Android announced port $port")
                settings.wirelessPort = port
                found = port
            }
        }).also { it.start() }
    }

    override fun foundPort(): Int = found

    override suspend fun scanForPort(): Int {
        log("Not announced by Android. Checking the open ports")
        val started = System.nanoTime()
        val port = runInterruptible(Dispatchers.IO) { AdbPortFinder.find(first = settings.wirelessPort) { log("$it% checked") } }
        val seconds = (System.nanoTime() - started) / 1_000_000_000
        log(if (port > 0) "Found ADB on port $port ($seconds s)" else "No ADB port found ($seconds s)")
        if (port > 0) settings.wirelessPort = port
        return port
    }

    override fun log(text: String) = BridgeState.log(LOG_TAG, text)

    override fun stopSearch() {
        discovery?.stop()
        discovery = null
    }

    override fun openPort(wirelessPort: Int): String? =
        RemoteAdbSetup.openPort5555(context, AdbConnectionManager.LOOPBACK, 0, "", wirelessPort, "phone")

    override fun connect(): String? {
        BridgeState.adb.value = AdbStatus.Connecting
        val error = try {
            val manager = AdbConnectionManager.get(context)
            try {
                manager.disconnect()
            } catch (_: Throwable) {
            }
            if (manager.connect(AdbConnectionManager.LOOPBACK, PORT)) null else "refused"
        } catch (e: Throwable) {
            e.message ?: e.javaClass.simpleName
        }
        if (error == null) settings.port5555Accepted = true
        BridgeState.adb.value = if (error == null) AdbStatus.Connected(PORT) else AdbStatus.Failed(error)
        return error
    }

    override suspend fun sleep(ms: Long) = delay(ms)

    companion object {
        const val PORT = 5555
        const val LOG_TAG = "Virtual PC"

        fun portAnswers(): Boolean = try {
            Socket().use { it.connect(InetSocketAddress(AdbConnectionManager.LOOPBACK, PORT), 1000) }
            true
        } catch (_: Exception) {
            false
        }

        /** The connections that can be used right now, best first. [ask]: also one where Android has to ask the user. */
        fun openLinks(settings: Settings, ask: Boolean = true): List<Int> =
            settings.linkPorts((ask || settings.port5555Accepted) && portAnswers())
                .filter { it == PORT || AdbPortFinder.isWirelessAdb(it) }

        /** Asks adbd to stop listening on the network again. @return null on success. */
        fun closePort(context: Context): String? {
            val manager = AdbConnectionManager.get(context)
            try {
                if (!manager.isConnected && !manager.connect(AdbConnectionManager.LOOPBACK, PORT)) return "refused"
                // adbd answers, then restarts; a cut connection or no answer is expected too.
                try {
                    RemoteAdbSetup.withTimeout(RemoteAdbSetup.REPLY_TIMEOUT_S) {
                        manager.openStream("usb:").use { it.openInputStream().read(ByteArray(256)) }
                    }
                } catch (_: Exception) {
                }
            } catch (e: Throwable) {
                return e.message ?: e.javaClass.simpleName
            }
            try {
                manager.disconnect()
            } catch (_: Throwable) {
            }
            BridgeState.adb.value = AdbStatus.Disconnected
            // adbd restarts, so the port is briefly closed either way; it has to stay closed.
            var closedInARow = 0
            repeat(12) {
                Thread.sleep(1000)
                closedInARow = if (portAnswers()) 0 else closedInARow + 1
                if (closedInARow == 5) return null
            }
            return "the port is still open; a restart closes it"
        }
    }
}

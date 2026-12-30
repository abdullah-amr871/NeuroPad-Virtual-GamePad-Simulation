package io.github.abdullahamr871.neuropad.adb

import android.content.Context
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.Settings
import kotlinx.coroutines.delay
import java.net.InetSocketAddress
import java.net.Socket

/** Connects [VirtualPc] to the real phone. */
class PhoneVirtualPcHost(private val context: Context, private val showPairing: () -> Unit) : VirtualPc.Host {
    private val settings = Settings(context)
    private var discovery: AdbDiscovery? = null
    @Volatile private var found = 0
    private var pairingSeen = false

    override val paired: Boolean get() = settings.paired
    override val lastPort: Int get() = settings.wirelessPort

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

    override fun startSearch() {
        found = 0
        discovery = AdbDiscovery(context, object : AdbDiscovery.Listener {
            override fun onConnectPort(port: Int) {
                settings.wirelessPort = port
                found = port
            }
        }).also { it.start() }
    }

    override fun foundPort(): Int = found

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
        BridgeState.adb.value = if (error == null) AdbStatus.Connected(PORT) else AdbStatus.Failed(error)
        return error
    }

    override suspend fun sleep(ms: Long) = delay(ms)

    companion object {
        const val PORT = 5555

        private fun portAnswers(): Boolean = try {
            Socket().use { it.connect(InetSocketAddress(AdbConnectionManager.LOOPBACK, PORT), 1000) }
            true
        } catch (_: Exception) {
            false
        }

        /** Asks adbd to stop listening on the network again. @return null on success. */
        fun closePort(context: Context): String? {
            val manager = AdbConnectionManager.get(context)
            try {
                if (!manager.isConnected && !manager.connect(AdbConnectionManager.LOOPBACK, PORT)) return "refused"
                manager.openStream("usb:").use { stream ->
                    // adbd answers, then restarts; the cut connection is the expected end.
                    try {
                        stream.openInputStream().read(ByteArray(256))
                    } catch (_: Exception) {
                    }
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
            return "the port is still open; restarting the phone closes it"
        }
    }
}

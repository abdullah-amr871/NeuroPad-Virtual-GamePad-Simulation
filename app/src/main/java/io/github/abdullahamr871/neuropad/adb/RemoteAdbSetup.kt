package io.github.abdullahamr871.neuropad.adb

import android.content.Context
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.muntashirakon.adb.AdbPairingRequiredException
import java.io.ByteArrayOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Prepares another device (an Android TV, a TV box, a second phone) from this phone, so
 * that NeuroPad on that device can use "Port 5555" without a computer.
 *
 * On a TV, Wireless debugging's pairing code disappears as soon as the dialog loses focus,
 * and a TV shows no notification to type it into. Here the code is typed on the phone
 * while the dialog stays open on the TV. This is what `adb pair`, `adb connect` and
 * `adb tcpip 5555` from a computer (or Termux) would do.
 */
object RemoteAdbSetup {

    /** @return null on success, otherwise a reason the user can act on. */
    fun openPort5555(context: Context, host: String, pairingPort: Int, code: String, connectPort: Int, device: String = "TV"): String? {
        val address = host.trim()
        if (!HOST.matches(address)) return "Enter the TV's IP address, for example 192.168.1.40."
        val manager = AdbConnectionManager.createSeparate(context)
        // Without a limit a wrong IP or a closed dialog hangs for the system's TCP timeout.
        manager.setTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
        try {
            if (pairingPort > 0 && code.isNotBlank()) {
                step("Pairing with $address:$pairingPort")
                val paired = try {
                    withTimeout(PAIR_TIMEOUT_S) { manager.pair(address, pairingPort, code.trim()) }
                } catch (_: TimeoutException) {
                    return "The TV did not answer at $address:$pairingPort. Check the IP address and pairing port, and that the TV is on the same Wi-Fi."
                } catch (e: Exception) {
                    return "Pairing failed (${e.message ?: e.javaClass.simpleName}). Check the code and that the pairing dialog is still open on the TV."
                }
                if (!paired) return "The TV rejected the pairing code."
            }
            step("Connecting to $address:$connectPort")
            val connected = try {
                withTimeout(CONNECT_TIMEOUT_S) { manager.connect(address, connectPort) }
            } catch (_: TimeoutException) {
                return "The $device did not answer at $address:$connectPort. Check the IP address and the port under \"IP address & Port\"."
            } catch (e: AdbPairingRequiredException) {
                return if (device == "phone") VirtualPc.NEEDS_PAIRING else "The $device does not know this phone yet. Pair first."
            } catch (e: Exception) {
                return "Could not connect to $address:$connectPort (${e.message ?: e.javaClass.simpleName}). " +
                    "Use the port shown under \"IP address & Port\" on the $device's Wireless debugging screen."
            }
            if (!connected) return "The $device refused the connection. Pair first."
            step("Opening port 5555")
            val reply = try {
                // The restart can also swallow the answer, and the stream would then wait forever.
                withTimeout(REPLY_TIMEOUT_S) {
                    manager.openStream("tcpip:5555").use { stream ->
                        val out = ByteArrayOutputStream()
                        val input = stream.openInputStream()
                        val buf = ByteArray(256)
                        while (out.size() < 1024) {
                            val n = try {
                                input.read(buf)
                            } catch (_: Exception) {
                                -1
                            }
                            if (n < 0) break
                            out.write(buf, 0, n)
                        }
                        out.toString(Charsets.UTF_8.name()).trim()
                    }
                }
            } catch (e: Exception) {
                // adbd restarts itself to listen on 5555, which can cut the stream short.
                ""
            }
            BridgeState.log("Port 5555", reply.ifEmpty { "no reply, checking the port" })
            // Only a working connection on 5555 counts: 2.1.x reported success even when the
            // tcpip request had failed.
            return verifyPort5555(context, address, device)
        } finally {
            try {
                manager.close()
            } catch (_: Exception) {
            }
        }
    }

    /** adbd needs a moment to restart in TCP mode, so this tries for a few seconds. */
    private fun verifyPort5555(context: Context, address: String, device: String): String? {
        var lastError = "no answer"
        repeat(VERIFY_ATTEMPTS) { attempt ->
            Thread.sleep(VERIFY_DELAY_MS)
            val probe = AdbConnectionManager.createSeparate(context)
            probe.setTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            try {
                if (withTimeout(CONNECT_TIMEOUT_S) { probe.connect(address, 5555) }) {
                    step("Port 5555 is open")
                    return null
                }
                lastError = "refused"
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
            } finally {
                try {
                    probe.close()
                } catch (_: Exception) {
                }
            }
            step("Port 5555 check ${attempt + 1} failed: $lastError")
        }
        return "The $device accepted the request, but port 5555 did not open ($lastError). " +
            if (device == "TV") "Some TVs block it; try again, or use \"Network debugging\" in the TV's Developer options if it has one."
            else "Some phones block it; try again, or keep using Wireless debugging."
    }

    internal fun <T> withTimeout(seconds: Long, block: () -> T): T {
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "NeuroPad-TV-setup").apply { isDaemon = true } }
        try {
            return executor.submit(Callable { block() }).get(seconds, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw (e.cause as? Exception) ?: e
        } finally {
            executor.shutdownNow()
        }
    }

    private const val CONNECT_TIMEOUT_S = 10L
    internal const val REPLY_TIMEOUT_S = 5L
    private const val PAIR_TIMEOUT_S = 20L
    private const val VERIFY_ATTEMPTS = 4
    private const val VERIFY_DELAY_MS = 1500L

    private fun step(text: String) = BridgeState.log("Port 5555", text)

    private val HOST = Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}|[A-Za-z0-9.-]+\\.local")
}

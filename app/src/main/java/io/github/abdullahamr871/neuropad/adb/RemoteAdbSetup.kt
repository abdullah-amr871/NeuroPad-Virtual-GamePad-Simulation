package io.github.abdullahamr871.neuropad.adb

import android.content.Context
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import java.io.ByteArrayOutputStream

/**
 * Prepares another device (an Android TV, a TV box, a second phone) from this phone, so
 * that NeuroPad on that device can use "PC port 5555" without a computer.
 *
 * On a TV, Wireless debugging's pairing code disappears as soon as the dialog loses focus,
 * and a TV shows no notification to type it into. Here the code is typed on the phone
 * while the dialog stays open on the TV. This is what `adb pair`, `adb connect` and
 * `adb tcpip 5555` from a computer (or Termux) would do.
 */
object RemoteAdbSetup {

    /** @return null on success, otherwise a reason the user can act on. */
    fun openPort5555(context: Context, host: String, pairingPort: Int, code: String, connectPort: Int): String? {
        val address = host.trim()
        if (!HOST.matches(address)) return "Enter the TV's IP address, for example 192.168.1.40."
        val manager = AdbConnectionManager.createSeparate(context)
        try {
            if (pairingPort > 0 && code.isNotBlank()) {
                step("Pairing with $address:$pairingPort")
                val paired = try {
                    manager.pair(address, pairingPort, code.trim())
                } catch (e: Exception) {
                    return "Pairing failed (${e.message ?: e.javaClass.simpleName}). Check the code and that the pairing dialog is still open on the TV."
                }
                if (!paired) return "The TV rejected the pairing code."
            }
            step("Connecting to $address:$connectPort")
            val connected = try {
                manager.connect(address, connectPort)
            } catch (e: Exception) {
                return "Could not connect to $address:$connectPort (${e.message ?: e.javaClass.simpleName}). " +
                    "Use the port shown under \"IP address & Port\" on the TV's Wireless debugging screen."
            }
            if (!connected) return "The TV refused the connection. Pair first."
            step("Opening port 5555")
            val reply = try {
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
            } catch (e: Exception) {
                // adbd restarts itself to listen on 5555, which can cut the stream short.
                ""
            }
            BridgeState.log("TV setup", reply.ifEmpty { "adbd restarted in TCP mode" })
            return null
        } finally {
            try {
                manager.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun step(text: String) = BridgeState.log("TV setup", text)

    private val HOST = Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}|[A-Za-z0-9.-]+\\.local")
}

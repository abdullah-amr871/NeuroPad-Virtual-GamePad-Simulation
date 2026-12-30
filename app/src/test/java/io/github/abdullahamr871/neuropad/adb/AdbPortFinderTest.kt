package io.github.abdullahamr871.neuropad.adb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class AdbPortFinderTest {
    /** Answers every client's first packet with [reply]. */
    private fun server(reply: String) = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).also { s ->
        thread(isDaemon = true) {
            try {
                while (true) s.accept().use {
                    it.getInputStream().read(ByteArray(64))
                    it.getOutputStream().write(reply.toByteArray())
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun around(port: Int) = ((port - 200).coerceAtLeast(1024)..(port + 200).coerceAtMost(65535)).toList()

    @Test
    fun findsThePortThatAsksForTls() = server("STLS").use {
        assertTrue(AdbPortFinder.isWirelessAdb(it.localPort))
        assertEquals(it.localPort, AdbPortFinder.find(ports = around(it.localPort)))
    }

    @Test
    fun aStalePortDoesNotStopTheSearch() = server("STLS").use {
        val closed = ServerSocket(0).use { s -> s.localPort }
        assertEquals(it.localPort, AdbPortFinder.find(first = closed, ports = around(it.localPort)))
    }

    @Test
    fun otherServicesAreIgnored() {
        // Plain ADB (port 5555) asks for a key, not TLS.
        for (reply in listOf("AUTH", "HTTP/1.1 400", "")) server(reply).use {
            assertFalse(AdbPortFinder.isWirelessAdb(it.localPort))
        }
    }
}

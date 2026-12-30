package io.github.abdullahamr871.neuropad.adb

import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Finds this phone's Wireless debugging port without mDNS, for phones where the announcement
 * never reaches the app. Looks only at 127.0.0.1, and counts a port only when ADB itself
 * answers there. Connecting still needs the pairing the user approved.
 */
object AdbPortFinder {
    private const val HOST = "127.0.0.1"
    private const val CONNECT_MS = 300
    private const val ANSWER_MS = 1000
    private const val LIMIT_NS = 180_000_000_000L
    private const val PROGRESS_NS = 5_000_000_000L
    private const val CNXN = 0x4e584e43
    private const val STLS = 0x534c5453

    /** The range the system hands out by default first, then a margin for phones that differ. */
    val PORTS: List<Int> = (32768..60999) + (30000..32767) + (61000..65535)

    /**
     * Blocking; stops early when the thread is interrupted. [first] is tried before the rest,
     * [progress] gets the percentage every few seconds. One thread on purpose: more of them only
     * wait for each other in the kernel. @return 0 if none.
     */
    fun find(first: Int = 0, ports: List<Int> = PORTS, progress: (Int) -> Unit = {}): Int {
        if (first > 0 && isWirelessAdb(first)) return first
        val start = System.nanoTime()
        var reported = start
        for ((index, port) in ports.withIndex()) {
            if (inUse(port) && isWirelessAdb(port)) return port
            if (index % 64 != 0) continue
            val now = System.nanoTime()
            if (Thread.currentThread().isInterrupted || now - start > LIMIT_NS) return 0
            if (now - reported > PROGRESS_NS) {
                reported = now
                progress(index * 100 / ports.size)
            }
        }
        return 0
    }

    /** Reserving a port for an instant fails when something listens on it, and is far quicker than connecting. */
    private fun inUse(port: Int): Boolean = try {
        Socket().use { it.bind(InetSocketAddress(HOST, port)) }
        false
    } catch (_: Exception) {
        true
    }

    /** Says hello as an ADB client; only a Wireless debugging port answers by asking for TLS. */
    fun isWirelessAdb(port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(HOST, port), CONNECT_MS)
            // A socket can end up connected to itself when the system picks the same port for it.
            if (socket.localPort == port) return false
            socket.soTimeout = ANSWER_MS
            socket.getOutputStream().apply { write(hello()); flush() }
            val answer = ByteArray(4)
            var read = 0
            while (read < 4) {
                val n = socket.getInputStream().read(answer, read, 4 - read)
                if (n < 0) return false
                read += n
            }
            ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN).int == STLS
        }
    } catch (_: Exception) {
        false
    }

    private fun hello(): ByteArray {
        val identity = "host::\u0000".toByteArray()
        return ByteBuffer.allocate(24 + identity.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(CNXN).putInt(0x01000001).putInt(1024 * 1024)
            .putInt(identity.size).putInt(identity.sumOf { it.toInt() and 0xff }).putInt(CNXN.inv())
            .put(identity).array()
    }
}

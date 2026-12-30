package io.github.abdullahamr871.neuropad.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Finds the random ports of this phone's Wireless debugging service through mDNS.
 *
 * Fixes over 1.0:
 *  - services announced by *other* devices on the same Wi-Fi are ignored (1.0 took the
 *    port of any phone with Wireless debugging enabled and then failed to connect);
 *  - resolves are queued, because NsdManager can only run one at a time on Android < 14;
 *  - a failed resolve is tried again: it often fails just after the service appears.
 */
class AdbDiscovery(context: Context, private val listener: Listener) {

    interface Listener {
        fun onConnectPort(port: Int)
        fun onPairingPort(port: Int) {}
    }

    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var connectListener: NsdManager.DiscoveryListener? = null
    private var pairingListener: NsdManager.DiscoveryListener? = null
    private class Found(val info: NsdServiceInfo, val onPort: (Int) -> Unit, val attempt: Int = 1)

    private val handler = Handler(Looper.getMainLooper())
    private val pending = ConcurrentLinkedQueue<Found>()
    private val resolving = AtomicBoolean(false)

    @Synchronized
    fun start() {
        stop()
        connectListener = discover(TYPE_CONNECT) { listener.onConnectPort(it) }
        pairingListener = discover(TYPE_PAIRING) { listener.onPairingPort(it) }
    }

    @Synchronized
    fun stop() {
        for (l in listOfNotNull(connectListener, pairingListener)) {
            try {
                nsd.stopServiceDiscovery(l)
            } catch (e: Exception) {
                Log.d(TAG, "stopServiceDiscovery: ${e.message}")
            }
        }
        connectListener = null
        pairingListener = null
        handler.removeCallbacksAndMessages(null)
        pending.clear()
    }

    private fun discover(type: String, onPort: (Int) -> Unit): NsdManager.DiscoveryListener? {
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                BridgeState.log(LOG_TAG, "Search for $serviceType could not start (error $errorCode)")
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                pending.add(Found(serviceInfo, onPort))
                resolveNext()
            }
        }
        return try {
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l)
            l
        } catch (e: Exception) {
            Log.w(TAG, "Could not start discovery for $type", e)
            null
        }
    }

    private fun resolveNext() {
        if (!resolving.compareAndSet(false, true)) return
        val item = pending.poll() ?: run {
            resolving.set(false)
            return
        }
        try {
            @Suppress("DEPRECATION")
            nsd.resolveService(item.info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    BridgeState.log(LOG_TAG, "Port lookup failed (error $errorCode), attempt ${item.attempt} of $ATTEMPTS")
                    if (item.attempt < ATTEMPTS) {
                        handler.postDelayed({
                            pending.add(Found(item.info, item.onPort, item.attempt + 1))
                            resolveNext()
                        }, RETRY_MS)
                    }
                    done()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    val host = serviceInfo.host
                    when {
                        serviceInfo.port <= 0 -> Unit
                        isThisDevice(host) -> item.onPort(serviceInfo.port)
                        else -> BridgeState.log(LOG_TAG, "Ignored Wireless debugging of another device")
                    }
                    done()
                }

                private fun done() {
                    resolving.set(false)
                    resolveNext()
                }
            })
        } catch (e: Exception) {
            Log.d(TAG, "resolveService threw", e)
            resolving.set(false)
            resolveNext()
        }
    }

    private companion object {
        const val TAG = "NeuroPad/Mdns"
        const val LOG_TAG = "Search"
        const val ATTEMPTS = 4
        const val RETRY_MS = 700L
        const val TYPE_CONNECT = "_adb-tls-connect._tcp"
        const val TYPE_PAIRING = "_adb-tls-pairing._tcp"

        fun isThisDevice(host: InetAddress?): Boolean {
            if (host == null) return true // cannot tell; behave like 1.0
            if (host.isLoopbackAddress) return true
            return try {
                NetworkInterface.getNetworkInterfaces().asSequence()
                    .flatMap { it.inetAddresses.asSequence() }
                    .any { it.address.contentEquals(host.address) }
            } catch (e: Exception) {
                true
            }
        }
    }
}

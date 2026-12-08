package dev.anox.remote.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.util.Log
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DiscoveredHost(
    val serviceName: String,
    val displayName: String,
    val host: String,
    val port: Int,
    val pin: String?,
    val latencyMs: Float?,
)

/**
 * Discovers `_anox._udp.` hosts on the local network via `NsdManager`, reads the advertised
 * public-key pin from TXT records, and probes TCP connect latency for the device list.
 */
class HostDiscovery(context: Context) {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val found = ConcurrentHashMap<String, DiscoveredHost>()
    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val resolving = AtomicBoolean(false)
    private val _hosts = MutableStateFlow<List<DiscoveredHost>>(emptyList())
    val hosts: StateFlow<List<DiscoveredHost>> = _hosts.asStateFlow()

    private var listener: NsdManager.DiscoveryListener? = null
    private var stopping = false
    private var pendingRestart = false
    private val activeCallbacks = ConcurrentHashMap.newKeySet<Any>()
    private val lifecycleLock = Any()

    fun start() {
        val manager = nsd ?: return
        synchronized(lifecycleLock) {
            if (stopping) {
                pendingRestart = true
                return
            }
            if (listener != null) return
            pendingRestart = false

            val dl = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {
                    Log.d(TAG, "mDNS discovery started: $regType")
                }

                override fun onServiceFound(service: NsdServiceInfo) {
                    if (!service.serviceType.contains("_anox")) return
                    if (listener == null) return
                    resolve(manager, service)
                }

                override fun onServiceLost(service: NsdServiceInfo) {
                    if (found.remove(service.serviceName) != null) {
                        publish()
                    }
                }

                override fun onDiscoveryStopped(serviceType: String) {
                    Log.d(TAG, "mDNS discovery stopped")
                    val shouldRestart: Boolean
                    synchronized(lifecycleLock) {
                        stopping = false
                        shouldRestart = pendingRestart
                        pendingRestart = false
                    }
                    if (shouldRestart) start()
                }

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Log.w(TAG, "mDNS start failed: $errorCode")
                    synchronized(lifecycleLock) {
                        if (listener === this) listener = null
                    }
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Log.w(TAG, "mDNS stop failed: $errorCode")
                    synchronized(lifecycleLock) {
                        stopping = false
                        pendingRestart = false
                    }
                }
            }
            listener = dl
            runCatching {
                manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, dl)
            }.onFailure {
                Log.w(TAG, "discoverServices failed", it)
                listener = null
            }
        }
    }

    fun stop() {
        val manager = nsd ?: return
        val active: NsdManager.DiscoveryListener?
        synchronized(lifecycleLock) {
            pendingRestart = false
            active = listener
            listener = null
            resolveQueue.clear()
            found.clear()
            _hosts.value = emptyList()
            if (active != null) stopping = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val copy = activeCallbacks.toList()
                activeCallbacks.clear()
                copy.forEach { cb ->
                    runCatching { manager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback) }
                }
            }
        }
        if (active != null) {
            runCatching { manager.stopServiceDiscovery(active) }.onFailure {
                synchronized(lifecycleLock) { stopping = false }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolve(manager: NsdManager, service: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val cb = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    activeCallbacks.remove(this)
                }

                override fun onServiceUpdated(info: NsdServiceInfo) {
                    if (listener != null) {
                        recordResolved(info)
                    }
                    activeCallbacks.remove(this)
                    runCatching { manager.unregisterServiceInfoCallback(this) }
                }

                override fun onServiceLost() = Unit
                override fun onServiceInfoCallbackUnregistered() {
                    activeCallbacks.remove(this)
                }
            }
            activeCallbacks.add(cb)
            runCatching {
                manager.registerServiceInfoCallback(service, { it.run() }, cb)
            }.onFailure {
                activeCallbacks.remove(cb)
            }
        } else {
            resolveQueue.add(service)
            drainResolveQueue(manager)
        }
    }

    @Suppress("DEPRECATION")
    private fun drainResolveQueue(manager: NsdManager) {
        if (!resolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            resolving.set(false)
            return
        }
        runCatching {
            manager.resolveService(
                next,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        Log.d(TAG, "resolve failed for ${serviceInfo.serviceName}: $errorCode")
                        resolving.set(false)
                        if (listener != null) drainResolveQueue(manager)
                    }

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        recordResolved(info)
                        resolving.set(false)
                        if (listener != null) drainResolveQueue(manager)
                    }
                },
            )
        }.onFailure {
            resolving.set(false)
            if (listener != null) drainResolveQueue(manager)
        }
    }

    @Suppress("DEPRECATION")
    private fun recordResolved(info: NsdServiceInfo) {
        val attrs = info.attributes
        val txtIp = attrs["ip"]?.let { String(it, Charsets.UTF_8) }?.trim()?.takeIf { it.isNotEmpty() }
        val rawAddrs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses.filter { !it.isLoopbackAddress }.mapNotNull { it.hostAddress }
        } else {
            listOfNotNull(info.host?.takeIf { !it.isLoopbackAddress }?.hostAddress)
        }
        val candidates = (listOfNotNull(txtIp) + rawAddrs)
            .map { addr ->
                if (addr.startsWith("fe80:", ignoreCase = true)) addr else addr.substringBefore('%')
            }
            .distinct()
            .sortedBy { if (':' in it) 1 else 0 }
        val initialAddr = candidates.firstOrNull() ?: return

        val displayName = attrs["name"]?.let { String(it, Charsets.UTF_8) }
            ?.takeIf { it.isNotBlank() } ?: info.serviceName
        val pin = attrs["pin"]?.let { String(it, Charsets.UTF_8) }?.takeIf { it.isNotBlank() }
        val port = info.port.takeIf { it > 0 } ?: AnoxClient.DEFAULT_PORT

        val entry = DiscoveredHost(
            serviceName = info.serviceName,
            displayName = displayName,
            host = initialAddr,
            port = port,
            pin = pin,
            latencyMs = found[info.serviceName]?.latencyMs,
        )
        found[info.serviceName] = entry
        publish()

        thread(name = "anox-probe") {
            var bestHost: String? = null
            var bestRtt = Float.MAX_VALUE
            for (candidate in candidates) {
                val rtt = probeTcpRttMs(candidate, port)
                if (rtt != null && rtt < bestRtt) {
                    bestRtt = rtt
                    bestHost = candidate
                }
            }
            if (bestHost != null) {
                found.computeIfPresent(info.serviceName) { _, cur ->
                    cur.copy(host = bestHost, latencyMs = bestRtt)
                }
                publish()
            }
        }
    }

    private fun publish() {
        _hosts.value = found.values.sortedBy { it.displayName.lowercase() }
    }

    companion object {
        private const val TAG = "AnoxDiscovery"
        private const val SERVICE_TYPE = "_anox._udp."

        fun probeTcpRttMs(host: String, port: Int, timeoutMs: Int = 900): Float? = runCatching {
            val start = SystemClock.elapsedRealtimeNanos()
            Socket().use { sock ->
                sock.connect(InetSocketAddress(host, port), timeoutMs)
            }
            (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000f
        }.getOrNull()
    }
}

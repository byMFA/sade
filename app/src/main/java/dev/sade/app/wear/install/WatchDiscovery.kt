package dev.sade.app.wear.install

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

enum class AdbServiceKind(val type: String) {
    PAIRING("_adb-tls-pairing._tcp."), CONNECT("_adb-tls-connect._tcp.")
}
data class AdbServiceEndpoint(val name: String, val host: String, val port: Int, val kind: AdbServiceKind)
data class DiscoveredWatch(val name: String, val host: String, val connectionPort: Int?, val pairingPort: Int?) {
    val identity: String get() = "$host:${pairingPort ?: 0}:${connectionPort ?: 0}:$name"
}

/** Discovery is a connection hint, never proof that the device is a Samsung watch. */
object WatchDiscoveryModel {
    fun targets(endpoints: List<AdbServiceEndpoint>): List<DiscoveredWatch> {
        val safe = endpoints.mapNotNull { endpoint ->
            val host = runCatching { WatchInstaller.validatedAddress(endpoint.host) }.getOrNull()
            if (host == null || endpoint.port !in 1..65535) null else endpoint.copy(host = host)
        }.distinct()
        return safe.groupBy { it.host }.toSortedMap().flatMap { (host, services) ->
            val connections = services.filter { it.kind == AdbServiceKind.CONNECT }.distinctBy { it.port }
            val pairing = services.filter { it.kind == AdbServiceKind.PAIRING }.distinctBy { it.port }
            if (pairing.isEmpty()) connections.map { DiscoveredWatch(it.name, host, it.port, null) }
            else pairing.map { DiscoveredWatch(it.name, host, connections.singleOrNull()?.port, it.port) }
        }
    }
}

/** Bounded mDNS scan; no sockets are opened and no APK is sent during discovery. */
class WatchDiscovery(context: Context) {
    private val manager = context.applicationContext.getSystemService(NsdManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val disposed = AtomicBoolean(false)
    private val active = AtomicReference<Scan?>(null)

    suspend fun scan(): List<DiscoveredWatch> = suspendCancellableCoroutine { continuation ->
        val scan = Scan(continuation)
        if (disposed.get() || !active.compareAndSet(null, scan)) {
            continuation.cancel(); return@suspendCancellableCoroutine
        }
        continuation.invokeOnCancellation { handler.post { scan.finish(cancel = true) } }
        handler.post { if (disposed.get()) scan.finish(cancel = true) else scan.start() }
    }

    fun close() {
        disposed.set(true)
        active.get()?.let { scan -> handler.post { scan.finish(cancel = true) } }
    }

    @Suppress("DEPRECATION")
    private inner class Scan(private val continuation: CancellableContinuation<List<DiscoveredWatch>>) {
        private val closed = AtomicBoolean(false)
        private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        private val endpoints = mutableListOf<AdbServiceEndpoint>()
        private val present = hashSetOf<String>()
        private val queue = ArrayDeque<Pair<AdbServiceKind, NsdServiceInfo>>()
        private var resolving = false
        private val timeout = Runnable { finish() }
        private fun key(kind: AdbServiceKind, name: String) = "${kind.name}:$name"

        fun start() {
            if (closed.get() || manager == null) { finish(); return }
            handler.postDelayed(timeout, 8_000L)
            AdbServiceKind.entries.forEach { kind ->
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(serviceType: String) = Unit
                    override fun onDiscoveryStopped(serviceType: String) = Unit
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                    override fun onServiceFound(serviceInfo: NsdServiceInfo) { handler.post {
                        if (!closed.get() && present.add(key(kind, serviceInfo.serviceName))) {
                            queue.add(kind to serviceInfo); resolveNext()
                        }
                    } }
                    override fun onServiceLost(serviceInfo: NsdServiceInfo) { handler.post {
                        if (closed.get()) return@post
                        present.remove(key(kind, serviceInfo.serviceName))
                        endpoints.removeAll { it.kind == kind && it.name == serviceInfo.serviceName }
                    } }
                }
                listeners.add(listener)
                runCatching { manager.discoverServices(kind.type, NsdManager.PROTOCOL_DNS_SD, listener) }
            }
        }

        private fun resolveNext() {
            if (closed.get() || resolving || manager == null) return
            var next = queue.poll() ?: return
            while (key(next.first, next.second.serviceName) !in present) next = queue.poll() ?: return
            val (kind, service) = next
            resolving = true
            fun resolved(endpoint: AdbServiceEndpoint?) { handler.post {
                resolving = false
                if (closed.get()) return@post
                if (endpoint != null && key(kind, service.serviceName) in present) endpoints.add(endpoint)
                resolveNext()
            } }
            runCatching {
                manager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { resolved(null) }
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        resolved(serviceInfo.host?.hostAddress?.let { AdbServiceEndpoint(service.serviceName, it, serviceInfo.port, kind) })
                    }
                })
            }.onFailure { resolved(null) }
        }

        fun finish(cancel: Boolean = false) {
            if (!closed.compareAndSet(false, true)) return
            handler.removeCallbacks(timeout)
            listeners.forEach { listener -> runCatching { manager?.stopServiceDiscovery(listener) } }
            listeners.clear(); queue.clear(); present.clear()
            active.compareAndSet(this, null)
            if (continuation.isActive) {
                if (cancel) continuation.cancel() else continuation.resume(WatchDiscoveryModel.targets(endpoints))
            }
        }
    }
}

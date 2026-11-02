package home.quiet.mobile.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.io.Closeable
import java.util.ArrayDeque

enum class AdbServiceKind(val service: String) { Legacy("_adb._tcp."), TlsConnect("_adb-tls-connect._tcp."), Pairing("_adb-tls-pairing._tcp.") }
data class DiscoveredDevice(val name: String, val host: String, val port: Int, val kind: AdbServiceKind = AdbServiceKind.Legacy)

/** Only advertised ADB services. Resolutions are serial on Android versions with one resolver. */
class DeviceDiscovery(context: Context) : Closeable {
    private val manager = context.getSystemService(NsdManager::class.java)
    private val listeners = mutableMapOf<AdbServiceKind, NsdManager.DiscoveryListener>()
    private val queue = ArrayDeque<Pair<NsdServiceInfo, AdbServiceKind>>()
    @Volatile private var generation = 0
    private var resolving = false
    @Synchronized fun start(found: (DiscoveredDevice) -> Unit, failed: () -> Unit) {
        close()
        val attempt = generation
        AdbServiceKind.entries.forEach { kind ->
            val callback = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(type: String) = Unit
                override fun onDiscoveryStopped(type: String) = Unit
                override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
                override fun onServiceLost(info: NsdServiceInfo) = Unit
                override fun onStartDiscoveryFailed(type: String, error: Int) {
                    synchronized(this@DeviceDiscovery) {
                        if (generation != attempt) return
                        listeners.remove(kind)
                        if (listeners.isEmpty()) { failed(); close() }
                    }
                }
                override fun onServiceFound(info: NsdServiceInfo) {
                    synchronized(this@DeviceDiscovery) {
                        if (generation != attempt || queue.size >= 100) return
                        queue.addLast(info to kind); resolveNext(attempt, found)
                    }
                }
            }
            listeners[kind] = callback
            try { manager.discoverServices(kind.service, NsdManager.PROTOCOL_DNS_SD, callback) }
            catch (_: Exception) { listeners.remove(kind) }
        }
        if (listeners.isEmpty()) { failed(); close() }
    }
    @Suppress("DEPRECATION") @Synchronized private fun resolveNext(attempt: Int, found: (DiscoveredDevice) -> Unit) {
        if (resolving || queue.isEmpty() || generation != attempt) return
        val (info, kind) = queue.removeFirst(); resolving = true
        fun next() { synchronized(this) { if (generation == attempt) { resolving = false; resolveNext(attempt, found) } } }
        try { manager.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(service: NsdServiceInfo, error: Int) = next()
            override fun onServiceResolved(service: NsdServiceInfo) {
                if (generation == attempt) {
                    val host = service.host?.hostAddress
                    if (host != null && runCatching { Endpoint.parse(host, service.port.toString()) }.isSuccess) {
                        found(DiscoveredDevice(service.serviceName.replace(Regex("[\\p{Cntrl}]"), " ").take(120), host, service.port, kind))
                    }
                }
                next()
            }
        }) } catch (_: Exception) { next() }
    }
    @Synchronized override fun close() {
        generation++; val previous = listeners.values.toList(); listeners.clear(); queue.clear(); resolving = false
        previous.forEach { runCatching { manager.stopServiceDiscovery(it) } }
    }
}

package home.quiet.mobile.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.io.Closeable

data class DiscoveredDevice(val name: String, val host: String, val port: Int)

/** Discovery is limited to advertised traditional ADB services; it never probes a subnet. */
class DeviceDiscovery(context: Context) : Closeable {
    private val manager = context.getSystemService(NsdManager::class.java)
    private var listener: NsdManager.DiscoveryListener? = null
    @Synchronized fun start(found: (DiscoveredDevice) -> Unit, failed: () -> Unit) {
        close()
        val callback = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) { failed(); close() }
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            @Suppress("DEPRECATION") override fun onServiceFound(info: NsdServiceInfo) {
                if (listener !== this) return
                val owner = this
                runCatching { manager.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(service: NsdServiceInfo, error: Int) = Unit
                    override fun onServiceResolved(service: NsdServiceInfo) {
                        if (listener !== owner) return
                        val host = service.host?.hostAddress ?: return
                        found(DiscoveredDevice(service.serviceName, host, service.port))
                    }
                }) }
            }
        }
        listener = callback
        try { manager.discoverServices("_adb._tcp.", NsdManager.PROTOCOL_DNS_SD, callback) }
        catch (failure: Exception) { failed(); close() }
    }
    @Synchronized override fun close() {
        val previous = listener; listener = null
        if (previous != null) runCatching { manager.stopServiceDiscovery(previous) }
    }
}

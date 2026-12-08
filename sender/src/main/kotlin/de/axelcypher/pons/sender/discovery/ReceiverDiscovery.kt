package de.axelcypher.pons.sender.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import de.axelcypher.pons.protocol.Protocol
import de.axelcypher.pons.sender.cast.FoundReceiver
import de.axelcypher.pons.sender.cast.ReceiverLocator
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Findet Fernseher per NSD/mDNS (`_ponscast._tcp`). Ab Android 14 hält ein ServiceInfoCallback die
 * Adresse aktuell, darunter löst `resolveService` nacheinander auf (das alte API kann nur eine
 * Auflösung gleichzeitig). [start]/[stop] ruft die Activity in onStart/onStop.
 */
class ReceiverDiscovery(context: Context) : ReceiverLocator {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private val executor = Executors.newSingleThreadExecutor()
    private val found = MutableStateFlow<Map<String, FoundReceiver>>(emptyMap())
    private val lock = Any()
    private var listener: NsdManager.DiscoveryListener? = null
    private val callbacks = HashMap<String, Any>()
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    /** Gefundene Fernseher, nach Dienstname. */
    val receivers: StateFlow<Map<String, FoundReceiver>> = found

    fun start() {
        synchronized(lock) {
            if (listener != null || nsd == null) return
            val created = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) = Unit

                override fun onDiscoveryStopped(serviceType: String) = Unit

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    synchronized(lock) { if (listener === this) listener = null }
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

                override fun onServiceFound(info: NsdServiceInfo) = resolve(info)

                override fun onServiceLost(info: NsdServiceInfo) = lost(info.serviceName)
            }
            listener = created
            runCatching { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, created) }
                .onFailure { listener = null }
        }
    }

    fun stop() {
        synchronized(lock) {
            listener?.let { runCatching { nsd?.stopServiceDiscovery(it) } }
            listener = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                callbacks.values.forEach { unregister(it) }
            }
            callbacks.clear()
            queue.clear()
        }
    }

    /** Wartet kurz, bis der Fernseher mit [receiverId] auftaucht; startet die Suche bei Bedarf. */
    override suspend fun locate(receiverId: String): FoundReceiver? {
        start()
        return withTimeoutOrNull(LOCATE_TIMEOUT_MS) {
            found.first { map -> map.values.any { it.id == receiverId } }.values.first { it.id == receiverId }
        }
    }

    private fun resolve(info: NsdServiceInfo) {
        val manager = nsd ?: return
        synchronized(lock) {
            if (listener == null) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                if (info.serviceName in callbacks) return
                callbacks[info.serviceName] = register(manager, info)
            } else {
                queue.addLast(info)
                drainLegacy(manager)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun register(manager: NsdManager, info: NsdServiceInfo): Any {
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                synchronized(lock) { callbacks.remove(info.serviceName) }
            }

            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                val address = serviceInfo.hostAddresses.firstOrNull { it is Inet4Address } ?: serviceInfo.hostAddresses.firstOrNull()
                put(serviceInfo, address)
            }

            override fun onServiceLost() = lost(info.serviceName)

            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        runCatching { manager.registerServiceInfoCallback(info, executor, callback) }
        return callback
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun unregister(callback: Any) {
        runCatching { nsd?.unregisterServiceInfoCallback(callback as NsdManager.ServiceInfoCallback) }
    }

    /** Altes API: immer nur eine Auflösung gleichzeitig. Aufruf unter [lock]. */
    @Suppress("DEPRECATION")
    private fun drainLegacy(manager: NsdManager) {
        if (resolving) return
        val next = queue.removeFirstOrNull() ?: return
        resolving = true
        val done = {
            synchronized(lock) {
                resolving = false
                drainLegacy(manager)
            }
        }
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                done()
            }

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                put(serviceInfo, serviceInfo.host)
                done()
            }
        }
        runCatching { manager.resolveService(next, listener) }.onFailure {
            resolving = false
        }
    }

    private fun put(info: NsdServiceInfo, address: InetAddress?) {
        val receiver = DiscoveryRecords.toReceiver(info.serviceName, info.attributes, address, info.port) ?: return
        found.update { it + (info.serviceName to receiver) }
    }

    private fun lost(serviceName: String) {
        found.update { it - serviceName }
        synchronized(lock) {
            val callback = callbacks.remove(serviceName)
            if (callback != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) unregister(callback)
        }
    }

    companion object {
        /** Ohne Schlusspunkt; ältere NsdManager mögen ihn nicht. */
        val SERVICE_TYPE: String = Protocol.SERVICE_TYPE.removeSuffix(".")
        const val LOCATE_TIMEOUT_MS: Long = 6_000
    }
}

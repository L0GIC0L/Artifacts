package io.github.l0gic0l.artifacts.watch

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Finds devices with Wireless debugging on in the same Wi-Fi, which announce themselves there. This phone does so too if
 * it is on here, and is left out unless [own] is set, as it is for tests on a single device.
 */
class WatchFinder(context: Context, private val own: Boolean = false) {
    private val nsd = context.getSystemService(NsdManager::class.java)

    /** Devices that show a pairing code right now. */
    fun pairing(): Flow<Address> = find("_adb-tls-pairing._tcp")

    /** Devices that wait for a paired phone. */
    fun ready(): Flow<Address> = find("_adb-tls-connect._tcp")

    private fun find(type: String): Flow<Address> = callbackFlow {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(service: NsdServiceInfo) { trySend(service) }
            override fun onStartDiscoveryFailed(type: String, error: Int) { close() }
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onServiceLost(service: NsdServiceInfo) = Unit
        }
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
    }.buffer(16).mapNotNull { resolve(it) } // One after another, because Android 13 and older resolve only one at a time.

    @Suppress("DEPRECATION") // What replaces it needs Android 14.
    private suspend fun resolve(service: NsdServiceInfo): Address? = suspendCancellableCoroutine { waiting ->
        nsd.resolveService(service, object : NsdManager.ResolveListener {
            override fun onResolveFailed(service: NsdServiceInfo, error: Int) { if (waiting.isActive) waiting.resume(null) }
            override fun onServiceResolved(service: NsdServiceInfo) {
                val hosts = if (Build.VERSION.SDK_INT >= 34) service.hostAddresses else listOfNotNull(service.host)
                val host = hosts.firstOrNull { it is Inet4Address } ?: hosts.firstOrNull()
                val here = host != null && runCatching { NetworkInterface.getByInetAddress(host) != null }.getOrDefault(false)
                if (waiting.isActive) waiting.resume(host?.hostAddress?.takeUnless { here && !own }?.let { Address(it, service.port) })
            }
        })
    }
}

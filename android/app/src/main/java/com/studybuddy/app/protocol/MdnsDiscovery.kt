package com.studybuddy.app.protocol

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.nio.charset.StandardCharsets

data class DiscoveredPcEndpoint(
    val host: String,
    val port: Int,
    val deviceId: String?,
    val deviceName: String?
)

/**
 * Discovers StudyBuddy PC instances on the local LAN via mDNS/DNS-SD (_focusbridge._tcp.).
 */
class MdnsDiscovery(context: Context) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    companion object {
        const val SERVICE_TYPE = "_focusbridge._tcp."
    }

    @Suppress("DEPRECATION")
    suspend fun discoverOnce(
        targetPcDeviceId: String?,
        timeoutMs: Long = 3_500L
    ): DiscoveredPcEndpoint? {
        val result = CompletableDeferred<DiscoveredPcEndpoint?>()
        val multicastLock = runCatching {
            wifiManager.createMulticastLock("studybuddy_mdns").apply {
                setReferenceCounted(true)
                acquire()
            }
        }.getOrNull()

        var discoveryListener: NsdManager.DiscoveryListener? = null
        try {
            discoveryListener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    result.complete(null)
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {}

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (result.isCompleted) return
                    nsdManager.resolveService(
                        serviceInfo,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}

                            override fun onServiceResolved(resolved: NsdServiceInfo) {
                                @Suppress("DEPRECATION")
                                val ipv4 = if (android.os.Build.VERSION.SDK_INT >= 34) {
                                    resolved.hostAddresses.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
                                } else {
                                    (resolved.host as? Inet4Address)?.takeIf { !it.isLoopbackAddress }?.hostAddress
                                } ?: return
                                val attrs = resolved.attributes
                                val txtId = attrs["deviceId"]?.let {
                                    String(it, StandardCharsets.UTF_8)
                                }
                                val txtName = attrs["name"]?.let {
                                    String(it, StandardCharsets.UTF_8)
                                }
                                if (targetPcDeviceId == null || txtId == null || txtId == targetPcDeviceId) {
                                    result.complete(
                                        DiscoveredPcEndpoint(
                                            host = ipv4,
                                            port = resolved.port,
                                            deviceId = txtId,
                                            deviceName = txtName
                                        )
                                    )
                                }
                            }
                        }
                    )
                }
            }

            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
            return withTimeoutOrNull(timeoutMs) { result.await() }
        } catch (_: Throwable) {
            return null
        } finally {
            discoveryListener?.let {
                runCatching { nsdManager.stopServiceDiscovery(it) }
            }
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock.release()
            }
        }
    }
}

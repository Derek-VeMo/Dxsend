package com.example.client

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.example.data.NetworkUtils
import com.example.model.DiscoveredServer
import com.example.model.DiscoverySource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

class LanServerScanner(private val context: Context) {

    suspend fun scan(
        durationMs: Long = 3_000L,
        onPartialUpdate: (List<DiscoveredServer>) -> Unit
    ): List<DiscoveredServer> = withContext(Dispatchers.IO) {
        val found = ConcurrentHashMap<String, DiscoveredServer>()

        fun emitUpdate() {
            val list = found.values.sortedWith(
                compareBy<DiscoveredServer> { it.source != DiscoverySource.MDNS }
                    .thenBy { it.host }
                    .thenBy { it.ftpPort }
            )
            onPartialUpdate(list)
        }

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("NubeLocalScanner")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        val discoveryListener = if (nsdManager != null) {
            object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) = Unit
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (serviceInfo.serviceType.contains("_ftp")) {
                        runCatching {
                            @Suppress("DEPRECATION")
                            nsdManager.resolveService(
                                serviceInfo,
                                object : NsdManager.ResolveListener {
                                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                                    override fun onServiceResolved(info: NsdServiceInfo) {
                                        @Suppress("DEPRECATION")
                                        val host = info.host?.hostAddress ?: return
                                        val port = info.port
                                        val key = "$host:$port"
                                        found[key] = DiscoveredServer(
                                            serviceName = info.serviceName ?: "Servidor FTP",
                                            host = host,
                                            ftpPort = port,
                                            httpPort = if (port == 2121) 8080 else null,
                                            source = DiscoverySource.MDNS
                                        )
                                        emitUpdate()
                                    }
                                }
                            )
                        }
                    }
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }
        } else null

        if (nsdManager != null && discoveryListener != null) {
            runCatching {
                nsdManager.discoverServices("_ftp._tcp.", NsdManager.PROTOCOL_DNS_SD, discoveryListener)
            }
        }

        try {
            coroutineScope {
                val probeJob = async {
                    val candidates = buildProbeCandidates()
                    val ports = listOf(2121, 21)
                    candidates.chunked(24).forEach { batch ->
                        val jobs = batch.flatMap { ip ->
                            ports.map { port ->
                                async {
                                    probeFtpPort(ip, port)?.let { server ->
                                        found["${server.host}:${server.ftpPort}"] = server
                                        emitUpdate()
                                    }
                                }
                            }
                        }
                        jobs.awaitAll()
                    }
                }
                delay(durationMs)
                probeJob.await()
            }
        } finally {
            if (nsdManager != null && discoveryListener != null) {
                runCatching { nsdManager.stopServiceDiscovery(discoveryListener) }
            }
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock.release()
            }
        }

        found.values.sortedWith(
            compareBy<DiscoveredServer> { it.source != DiscoverySource.MDNS }
                .thenBy { it.host }
                .thenBy { it.ftpPort }
        )
    }

    private fun buildProbeCandidates(): List<String> {
        val candidates = linkedSetOf<String>()
        runCatching {
            val mdnsIp = java.net.InetAddress.getByName("nubelocal.local").hostAddress
            if (!mdnsIp.isNullOrBlank()) candidates.add(mdnsIp)
        }
        candidates.addAll(NetworkUtils.getCandidateGatewayIps())

        val localAddresses = NetworkUtils.getLocalIpv4Addresses()
        // Include own device IPs (useful for same-device testing) and local /24 neighbors
        localAddresses.forEach { info ->
            candidates.add(info.ip)
            val parts = info.ip.split(".")
            if (parts.size == 4) {
                val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
                for (hostNum in 1..254) {
                    candidates.add("$prefix.$hostNum")
                }
            }
        }
        return candidates.toList()
    }

    private fun probeFtpPort(ip: String, port: Int): DiscoveredServer? {
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), 260)
                socket.soTimeout = 400
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val banner = reader.readLine().orEmpty()
                if (banner.startsWith("220")) {
                    val cleanBanner = banner.removePrefix("220").trim()
                        .removeSuffix("FTP Server Ready")
                        .trim()
                        .ifBlank { "Servidor FTP ($ip)" }
                    val httpOpen = isPortOpen(ip, 8080)
                    DiscoveredServer(
                        serviceName = cleanBanner,
                        host = ip,
                        ftpPort = port,
                        httpPort = if (httpOpen) 8080 else null,
                        source = DiscoverySource.GATEWAY_PROBE
                    )
                } else null
            }
        }.getOrNull()
    }

    private fun isPortOpen(ip: String, port: Int): Boolean {
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(ip, port), 180)
                true
            }
        }.getOrDefault(false)
    }
}

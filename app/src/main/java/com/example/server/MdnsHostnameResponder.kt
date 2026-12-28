package com.example.server

import android.content.Context
import android.net.wifi.WifiManager
import com.example.data.NetworkUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.util.Locale

/**
 * Lightweight mDNS (UDP 224.0.0.251:5353) A-record responder so browsers and clients
 * on the local network can resolve "<hostname>.local" (default: nubelocal.local)
 * even when DHCP rotates the host's IPv4 address.
 */
class MdnsHostnameResponder(
    private val context: Context,
    private val onLog: (String) -> Unit
) {
    companion object {
        private const val MDNS_GROUP = "224.0.0.251"
        private const val MDNS_PORT = 5353
        private const val TTL_SECONDS = 120
    }

    private var socket: MulticastSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var listenJob: Job? = null

    @Volatile
    private var hostname: String = "nubelocal"

    @Volatile
    private var currentIp: String? = null

    @Volatile
    var isActiveResponder: Boolean = false
        private set

    fun start(scope: CoroutineScope, localHostname: String, initialIp: String?) {
        stop()
        hostname = sanitize(localHostname)
        currentIp = initialIp

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        multicastLock = runCatching {
            wifiManager?.createMulticastLock("NubeLocalMdnsResponder")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        val group = runCatching { InetAddress.getByName(MDNS_GROUP) }.getOrNull() ?: return
        val ms = runCatching {
            MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(MDNS_PORT))
                joinGroup(group)
                soTimeout = 0
            }
        }.getOrNull() ?: run {
            onLog("mDNS directo no disponible en este puerto; NSD seguirá activo")
            releaseLock()
            return
        }

        socket = ms
        isActiveResponder = true
        onLog("Nombre local activo: ${hostname}.local")

        listenJob = scope.launch(Dispatchers.IO) {
            announce(group)
            val buffer = ByteArray(1500)
            while (isActive && !ms.isClosed) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    ms.receive(packet)
                    if (isQueryForMyHostname(packet.data, packet.length)) {
                        val ip = currentIp ?: NetworkUtils.getLocalIpv4Addresses().firstOrNull()?.ip
                        if (ip != null) {
                            currentIp = ip
                            val resp = buildARecordResponse(hostname, ip) ?: continue
                            val outPacket = DatagramPacket(resp, resp.size, group, MDNS_PORT)
                            runCatching { ms.send(outPacket) }
                        }
                    }
                } catch (_: Exception) {
                    if (ms.isClosed) break
                }
            }
        }
    }

    fun updateTarget(localHostname: String, ip: String?) {
        val cleanHost = sanitize(localHostname)
        val changed = cleanHost != hostname || ip != currentIp
        hostname = cleanHost
        currentIp = ip
        if (changed && isActiveResponder && ip != null) {
            val ms = socket ?: return
            val group = runCatching { InetAddress.getByName(MDNS_GROUP) }.getOrNull() ?: return
            val resp = buildARecordResponse(hostname, ip) ?: return
            runCatching { ms.send(DatagramPacket(resp, resp.size, group, MDNS_PORT)) }
        }
    }

    private fun announce(group: InetAddress) {
        val ip = currentIp ?: NetworkUtils.getLocalIpv4Addresses().firstOrNull()?.ip ?: return
        currentIp = ip
        val resp = buildARecordResponse(hostname, ip) ?: return
        val ms = socket ?: return
        runCatching { ms.send(DatagramPacket(resp, resp.size, group, MDNS_PORT)) }
    }

    fun stop() {
        isActiveResponder = false
        listenJob?.cancel()
        listenJob = null
        runCatching {
            val group = InetAddress.getByName(MDNS_GROUP)
            socket?.leaveGroup(group)
        }
        runCatching { socket?.close() }
        socket = null
        releaseLock()
    }

    private fun releaseLock() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
    }

    private fun sanitize(raw: String): String {
        val cleaned = raw.trim()
            .lowercase(Locale.ROOT)
            .removeSuffix(".local")
            .replace(Regex("""[^a-z0-9-]"""), "")
            .trim('-')
        return cleaned.ifBlank { "nubelocal" }.take(32)
    }

    private fun isQueryForMyHostname(data: ByteArray, length: Int): Boolean {
        if (length < 12) return false
        val flags = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        val isResponse = (flags and 0x8000) != 0
        if (isResponse) return false

        val qdCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        if (qdCount <= 0) return false

        val targetFqdn = "${hostname}.local"
        var offset = 12
        for (q in 0 until qdCount.coerceAtMost(8)) {
            val (name, nextOffset) = readDnsName(data, length, offset) ?: return false
            if (nextOffset + 4 > length) return false
            val qType = ((data[nextOffset].toInt() and 0xFF) shl 8) or (data[nextOffset + 1].toInt() and 0xFF)
            offset = nextOffset + 4
            if (name.equals(targetFqdn, ignoreCase = true) && (qType == 1 || qType == 255)) {
                return true
            }
        }
        return false
    }

    private fun readDnsName(data: ByteArray, length: Int, startOffset: Int): Pair<String, Int>? {
        val labels = mutableListOf<String>()
        var idx = startOffset
        var endOffset = -1
        var jumps = 0

        while (idx < length && jumps < 10) {
            val len = data[idx].toInt() and 0xFF
            if (len == 0) {
                if (endOffset == -1) endOffset = idx + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (idx + 1 >= length) return null
                val ptr = ((len and 0x3F) shl 8) or (data[idx + 1].toInt() and 0xFF)
                if (endOffset == -1) endOffset = idx + 2
                idx = ptr
                jumps++
                continue
            }
            idx++
            if (idx + len > length) return null
            labels.add(String(data, idx, len, Charsets.US_ASCII))
            idx += len
        }
        if (endOffset == -1) return null
        return labels.joinToString(".") to endOffset
    }

    private fun buildARecordResponse(host: String, ipv4: String): ByteArray? {
        val addr = runCatching { InetAddress.getByName(ipv4) }.getOrNull()
        if (addr !is Inet4Address) return null
        val ipBytes = addr.address
        if (ipBytes.size != 4) return null

        val out = ByteArrayOutputStream()
        // DNS Header (12 bytes): ID=0, QR=1 + AA=1 (0x8400), QD=0, AN=1, NS=0, AR=0
        out.write(byteArrayOf(0x00, 0x00, 0x84.toByte(), 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00))

        // Answer Name: <host>.local\0
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val localBytes = "local".toByteArray(Charsets.US_ASCII)
        out.write(hostBytes.size)
        out.write(hostBytes)
        out.write(localBytes.size)
        out.write(localBytes)
        out.write(0x00)

        // TYPE A (1), CLASS IN + cache-flush (0x8001)
        out.write(byteArrayOf(0x00, 0x01, 0x80.toByte(), 0x01))
        // TTL (4 bytes)
        out.write((TTL_SECONDS shr 24) and 0xFF)
        out.write((TTL_SECONDS shr 16) and 0xFF)
        out.write((TTL_SECONDS shr 8) and 0xFF)
        out.write(TTL_SECONDS and 0xFF)
        // RDLENGTH (4 bytes) + IPv4
        out.write(byteArrayOf(0x00, 0x04))
        out.write(ipBytes)
        return out.toByteArray()
    }
}

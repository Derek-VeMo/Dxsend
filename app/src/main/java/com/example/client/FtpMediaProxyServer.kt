package com.example.client

import com.example.data.NetworkUtils
import com.example.model.SavedServerProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * Local loopback HTTP-to-FTP bridge so Media3 ExoPlayer and Coil can stream and seek
 * videos/images directly from any FTP server using HTTP Range requests (206 Partial Content)
 * without downloading files first.
 */
object FtpMediaProxyServer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    private var activeProfile: SavedServerProfile? = null

    @Synchronized
    fun ensureStarted(profile: SavedServerProfile): Int {
        activeProfile = profile
        val existing = serverSocket
        if (existing != null && !existing.isClosed) {
            return existing.localPort
        }
        val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        acceptJob = scope.launch {
            while (isActive && !ss.isClosed) {
                try {
                    val client = ss.accept()
                    launch(Dispatchers.IO) {
                        handleProxyRequest(client)
                    }
                } catch (_: Exception) {
                    if (ss.isClosed) break
                }
            }
        }
        return ss.localPort
    }

    fun buildStreamUrl(profile: SavedServerProfile, remotePath: String, knownSize: Long): String {
        val port = ensureStarted(profile)
        val encPath = URLEncoder.encode(remotePath, "UTF-8")
        return "http://127.0.0.1:$port/media?path=$encPath&size=$knownSize"
    }

    private fun handleProxyRequest(client: Socket) {
        try {
            client.soTimeout = 30_000
            val input = BufferedInputStream(client.getInputStream())
            val out = client.getOutputStream()

            val headerBytes = readHeaders(input) ?: return
            val lines = headerBytes.toString(Charsets.ISO_8859_1).split("\r\n")
            if (lines.isEmpty()) return

            val reqParts = lines[0].split(" ")
            if (reqParts.size < 2) return
            val method = reqParts[0].uppercase(Locale.ROOT)
            val target = reqParts[1]

            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val c = lines[i].indexOf(':')
                if (c > 0) {
                    headers[lines[i].substring(0, c).trim().lowercase(Locale.ROOT)] =
                        lines[i].substring(c + 1).trim()
                }
            }

            val qIdx = target.indexOf('?')
            val queryStr = if (qIdx >= 0) target.substring(qIdx + 1) else ""
            val query = parseQuery(queryStr)
            val remotePath = query["path"] ?: return
            val knownSize = query["size"]?.toLongOrNull() ?: -1L
            val profile = activeProfile ?: return

            FtpClientSession(profile).use { ftp ->
                ftp.connect().getOrThrow()
                val totalSize = if (knownSize > 0L) knownSize else ftp.queryFileSize(remotePath)
                val mime = NetworkUtils.guessMimeType(remotePath.substringAfterLast('/'))

                val rangeHeader = headers["range"]
                if (totalSize > 0L && !rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
                    val spec = rangeHeader.substring(6).split(",")[0].trim()
                    val dash = spec.indexOf('-')
                    val start = spec.substring(0, dash).trim().toLongOrNull() ?: 0L
                    val endRaw = spec.substring(dash + 1).trim().toLongOrNull() ?: (totalSize - 1L)
                    val end = endRaw.coerceAtMost(totalSize - 1L)
                    if (start >= totalSize || end < start) {
                        out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$totalSize\r\n\r\n".toByteArray())
                        out.flush()
                        return
                    }
                    val length = (end - start) + 1L
                    val hdr = buildString {
                        append("HTTP/1.1 206 Partial Content\r\n")
                        append("Content-Type: $mime\r\n")
                        append("Accept-Ranges: bytes\r\n")
                        append("Content-Range: bytes $start-$end/$totalSize\r\n")
                        append("Content-Length: $length\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(hdr.toByteArray(Charsets.ISO_8859_1))
                    if (method != "HEAD") {
                        streamBytes(ftp, remotePath, start, length, out)
                    }
                    out.flush()
                } else {
                    val hdr = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: $mime\r\n")
                        append("Accept-Ranges: bytes\r\n")
                        if (totalSize > 0L) append("Content-Length: $totalSize\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(hdr.toByteArray(Charsets.ISO_8859_1))
                    if (method != "HEAD") {
                        streamBytes(ftp, remotePath, 0L, if (totalSize > 0L) totalSize else Long.MAX_VALUE, out)
                    }
                    out.flush()
                }
            }
        } catch (_: Exception) {
            // Normal when ExoPlayer cancels an old range request during seeking
        } finally {
            runCatching { client.close() }
        }
    }

    private fun streamBytes(
        ftp: FtpClientSession,
        remotePath: String,
        startOffset: Long,
        maxBytes: Long,
        out: OutputStream
    ) {
        ftp.openFileStream(remotePath, startOffset).use { ftpStream ->
            val buf = ByteArray(64 * 1024)
            var remaining = maxBytes
            while (remaining > 0L) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val read = ftpStream.inputStream.read(buf, 0, toRead)
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
        }
    }

    private fun readHeaders(input: BufferedInputStream): ByteArray? {
        val baos = ByteArrayOutputStream()
        var p1 = 0
        var p2 = 0
        var p3 = 0
        var count = 0
        while (count < 16 * 1024) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            count++
            if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) {
                return baos.toByteArray()
            }
            p3 = p2
            p2 = p1
            p1 = b
        }
        return null
    }

    private fun parseQuery(queryString: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        queryString.split("&").forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault("")
                val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault("")
                map[k] = v
            }
        }
        return map
    }
}

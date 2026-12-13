package com.example.server

import android.util.Base64
import com.example.data.NetworkUtils
import com.example.model.HostServerConfig
import com.example.model.MediaKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.util.Locale

class EmbeddedHttpServer(
    private val vfs: SafVirtualFileSystem,
    private val onLog: (String) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    private var config: HostServerConfig = HostServerConfig()

    fun start(scope: CoroutineScope, serverConfig: HostServerConfig) {
        stop()
        config = serverConfig
        val ss = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(serverConfig.httpPort))
        }
        serverSocket = ss
        onLog("HTTP Streaming escuchando en puerto ${serverConfig.httpPort}")

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !ss.isClosed) {
                try {
                    val client = ss.accept()
                    launch(Dispatchers.IO) {
                        handleHttpClient(client)
                    }
                } catch (_: Exception) {
                    if (ss.isClosed) break
                }
            }
        }
    }

    fun updateConfig(newConfig: HostServerConfig) {
        config = newConfig
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleHttpClient(socket: Socket) {
        try {
            socket.soTimeout = 60_000
            val input = BufferedInputStream(socket.getInputStream())
            val out = socket.getOutputStream()

            val headerBytes = readHeaders(input) ?: return
            val headerText = headerBytes.toString(Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return

            val requestLineParts = lines[0].split(" ")
            if (requestLineParts.size < 2) return
            val method = requestLineParts[0].uppercase(Locale.ROOT)
            val rawTarget = requestLineParts[1]

            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val colon = lines[i].indexOf(':')
                if (colon > 0) {
                    val k = lines[i].substring(0, colon).trim().lowercase(Locale.ROOT)
                    val v = lines[i].substring(colon + 1).trim()
                    headers[k] = v
                }
            }

            if (!isAuthorized(headers["authorization"])) {
                sendUnauthorized(out)
                return
            }

            val qIdx = rawTarget.indexOf('?')
            val route = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
            val query = if (qIdx >= 0) parseQuery(rawTarget.substring(qIdx + 1)) else emptyMap()
            val requestedPath = vfs.normalizePath(query["path"] ?: "/")

            when (route) {
                "/", "/browse" -> sendHtmlBrowser(out, requestedPath, method == "HEAD")
                "/api/list" -> sendJsonList(out, requestedPath, method == "HEAD")
                "/watch" -> sendHtmlVideoPlayer(out, requestedPath, method == "HEAD")
                "/stream" -> sendFileStream(out, requestedPath, headers["range"], method == "HEAD")
                else -> sendSimpleText(out, 404, "Not Found", "Recurso no encontrado")
            }
        } catch (_: Exception) {
            // Ignore abrupt disconnects from media player seeks
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun isAuthorized(authHeader: String?): Boolean {
        if (config.allowAnonymous) return true
        if (authHeader == null || !authHeader.startsWith("Basic ", ignoreCase = true)) return false
        val encoded = authHeader.substring(6).trim()
        val decoded = runCatching {
            String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull() ?: return false
        val sep = decoded.indexOf(':')
        if (sep < 0) return false
        val u = decoded.substring(0, sep)
        val p = decoded.substring(sep + 1)
        return u == config.username && p == config.password
    }

    private fun sendUnauthorized(out: OutputStream) {
        val body = "Autenticacion requerida".toByteArray(Charsets.UTF_8)
        val resp = buildString {
            append("HTTP/1.1 401 Unauthorized\r\n")
            append("WWW-Authenticate: Basic realm=\"${config.serverName}\"\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(resp.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }

    private fun sendJsonList(out: OutputStream, path: String, headOnly: Boolean) {
        val entries = vfs.listDirectory(path)
        if (entries == null) {
            sendSimpleText(out, 404, "Not Found", "Carpeta no encontrada")
            return
        }
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("name", e.name)
                    put("path", e.virtualPath)
                    put("isDirectory", e.isDirectory)
                    put("size", e.sizeBytes)
                    put("modified", e.lastModifiedMs)
                    put("mediaKind", e.mediaKind.name)
                }
            )
        }
        val payload = JSONObject().apply {
            put("path", path)
            put("entries", arr)
        }.toString().toByteArray(Charsets.UTF_8)

        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${payload.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) out.write(payload)
        out.flush()
    }

    private fun sendHtmlBrowser(out: OutputStream, path: String, headOnly: Boolean) {
        val entries = vfs.listDirectory(path)
        if (entries == null) {
            sendSimpleText(out, 404, "Not Found", "Carpeta no encontrada")
            return
        }
        val parentPath = if (path == "/") null else vfs.normalizePath("..", path)
        val html = buildString {
            append("<!DOCTYPE html><html lang=\"es\"><head><meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            append("<title>${escapeHtml(config.serverName)} — ${escapeHtml(path)}</title>")
            append("<style>")
            append("body{margin:0;background:#000000;color:#FFFFFF;font-family:system-ui,-apple-system,sans-serif;padding:20px;}")
            append(".wrap{max-width:760px;margin:0 auto;} h1{font-size:20px;color:#FFFFFF;margin:0 0 6px;}")
            append(".path{font-family:monospace;color:#A3A3A3;font-size:13px;margin-bottom:18px;}")
            append(".card{background:#0E0E0E;border:1px solid #2E2E2E;border-radius:14px;overflow:hidden;}")
            append("a.row{display:flex;justify-content:space-between;align-items:center;padding:14px 16px;color:#FFFFFF;text-decoration:none;border-bottom:1px solid #222222;}")
            append("a.row:hover{background:#171717;} .meta{color:#A3A3A3;font-size:12px;font-family:monospace;}")
            append(".badge{background:#FFFFFF;color:#000000;padding:3px 8px;border-radius:6px;font-size:11px;font-weight:700;margin-left:8px;}")
            append("</style></head><body><div class=\"wrap\">")
            append("<h1>${escapeHtml(config.serverName)}</h1>")
            append("<div class=\"path\">Ruta: ${escapeHtml(path)}</div><div class=\"card\">")
            if (parentPath != null) {
                val encParent = URLEncoder.encode(parentPath, "UTF-8")
                append("<a class=\"row\" href=\"/browse?path=$encParent\"><span>⬆ .. (Carpeta anterior)</span><span class=\"meta\">DIR</span></a>")
            }
            if (entries.isEmpty()) {
                append("<div style=\"padding:20px;color:#94A3B8;\">Esta carpeta está vacía.</div>")
            } else {
                entries.forEach { e ->
                    val enc = URLEncoder.encode(e.virtualPath, "UTF-8")
                    if (e.isDirectory) {
                        append("<a class=\"row\" href=\"/browse?path=$enc\"><span>📁 ${escapeHtml(e.name)}</span><span class=\"meta\">CARPETA</span></a>")
                    } else if (e.mediaKind == MediaKind.VIDEO) {
                        append("<a class=\"row\" href=\"/watch?path=$enc\"><span>🎬 ${escapeHtml(e.name)}<span class=\"badge\">VER VÍDEO</span></span><span class=\"meta\">${NetworkUtils.formatFileSize(e.sizeBytes)}</span></a>")
                    } else {
                        val icon = when (e.mediaKind) {
                            MediaKind.IMAGE -> "🖼"
                            MediaKind.AUDIO -> "🎵"
                            else -> "📄"
                        }
                        append("<a class=\"row\" href=\"/stream?path=$enc\"><span>$icon ${escapeHtml(e.name)}</span><span class=\"meta\">${NetworkUtils.formatFileSize(e.sizeBytes)}</span></a>")
                    }
                }
            }
            append("</div></div></body></html>")
        }.toByteArray(Charsets.UTF_8)

        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${html.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) out.write(html)
        out.flush()
    }

    private fun sendHtmlVideoPlayer(out: OutputStream, path: String, headOnly: Boolean) {
        val stat = vfs.stat(path)
        if (stat == null || stat.isDirectory) {
            sendSimpleText(out, 404, "Not Found", "Vídeo no encontrado")
            return
        }
        val enc = URLEncoder.encode(path, "UTF-8")
        val parentEnc = URLEncoder.encode(vfs.normalizePath("..", path), "UTF-8")
        val html = """
            <!DOCTYPE html><html lang="es"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>${escapeHtml(stat.name)}</title>
            <style>
            body{margin:0;background:#000000;color:#FFFFFF;font-family:system-ui,sans-serif;display:flex;flex-direction:column;min-height:100vh;}
            header{padding:14px 20px;background:#0E0E0E;border-bottom:1px solid #2E2E2E;display:flex;justify-content:space-between;align-items:center;}
            a{color:#FFFFFF;text-decoration:none;font-weight:600;}
            main{flex:1;display:flex;align-items:center;justify-content:center;padding:16px;}
            video{width:100%;max-width:960px;max-height:80vh;border-radius:12px;background:#000;}
            </style></head><body>
            <header><a href="/browse?path=$parentEnc">← Volver</a><span>${escapeHtml(stat.name)}</span></header>
            <main><video controls autoplay playsinline src="/stream?path=$enc"></video></main>
            </body></html>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${html.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) out.write(html)
        out.flush()
    }

    private fun sendFileStream(
        out: OutputStream,
        path: String,
        rangeHeader: String?,
        headOnly: Boolean
    ) {
        val opened = vfs.openSeekableFile(path)
        if (opened == null) {
            sendSimpleText(out, 404, "Not Found", "Archivo no encontrado")
            return
        }

        opened.use { file ->
            val total = file.sizeBytes
            if (total <= 0L) {
                val hdr = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ${file.mimeType}\r\n")
                    append("Content-Length: 0\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(hdr.toByteArray(Charsets.ISO_8859_1))
                out.flush()
                return
            }

            var start = 0L
            var end = total - 1L
            var isPartial = false

            if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
                val spec = rangeHeader.substring(6).split(",")[0].trim()
                val dash = spec.indexOf('-')
                if (dash >= 0) {
                    val startPart = spec.substring(0, dash).trim()
                    val endPart = spec.substring(dash + 1).trim()
                    if (startPart.isNotEmpty()) {
                        start = startPart.toLongOrNull() ?: 0L
                        end = if (endPart.isNotEmpty()) (endPart.toLongOrNull() ?: (total - 1L)) else (total - 1L)
                    } else if (endPart.isNotEmpty()) {
                        val suffix = endPart.toLongOrNull() ?: 0L
                        start = (total - suffix).coerceAtLeast(0L)
                        end = total - 1L
                    }
                    isPartial = true
                }
            }

            if (start < 0L || start >= total || end < start) {
                val hdr = buildString {
                    append("HTTP/1.1 416 Range Not Satisfiable\r\n")
                    append("Content-Range: bytes */$total\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(hdr.toByteArray(Charsets.ISO_8859_1))
                out.flush()
                return
            }
            end = end.coerceAtMost(total - 1L)
            val contentLength = (end - start) + 1L

            if (start == 0L) {
                onLog("Streaming HTTP: ${file.name}")
            }

            val hdr = buildString {
                if (isPartial) {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Range: bytes $start-$end/$total\r\n")
                } else {
                    append("HTTP/1.1 200 OK\r\n")
                }
                append("Content-Type: ${file.mimeType}\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Content-Length: $contentLength\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(hdr.toByteArray(Charsets.ISO_8859_1))

            if (!headOnly) {
                val channel = file.channel
                channel.position(start)
                var remaining = contentLength
                val buf = ByteBuffer.allocate(64 * 1024)
                val bytes = ByteArray(64 * 1024)
                while (remaining > 0) {
                    buf.clear()
                    if (remaining < buf.capacity()) {
                        buf.limit(remaining.toInt())
                    }
                    val read = channel.read(buf)
                    if (read <= 0) break
                    buf.flip()
                    buf.get(bytes, 0, read)
                    out.write(bytes, 0, read)
                    remaining -= read
                }
            }
            out.flush()
        }
    }

    private fun sendSimpleText(out: OutputStream, code: Int, status: String, message: String) {
        val body = message.toByteArray(Charsets.UTF_8)
        val hdr = buildString {
            append("HTTP/1.1 $code $status\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }

    private fun readHeaders(input: BufferedInputStream): ByteArray? {
        val baos = ByteArrayOutputStream()
        var prev1 = 0
        var prev2 = 0
        var prev3 = 0
        var count = 0
        while (count < 32 * 1024) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            count++
            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                return baos.toByteArray()
            }
            prev3 = prev2
            prev2 = prev1
            prev1 = b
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

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}

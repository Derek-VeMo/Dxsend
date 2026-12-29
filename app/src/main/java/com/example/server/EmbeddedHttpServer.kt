package com.example.server

import android.util.Base64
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
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale

class EmbeddedHttpServer(
    private val vfs: SafVirtualFileSystem,
    private val thumbnailManager: ThumbnailManager,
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
            socket.soTimeout = 120_000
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

            when {
                route == "/" || route == "/browse" -> {
                    val html = WebPortalHtml.browserPage(config.serverName, requestedPath)
                        .toByteArray(Charsets.UTF_8)
                    sendBytes(out, 200, "OK", "text/html; charset=utf-8", html, method == "HEAD")
                }

                route == "/api/list" -> sendJsonList(out, requestedPath, method == "HEAD")

                route == "/api/storage" -> sendStorageInfo(out, method == "HEAD")

                route == "/watch" -> sendHtmlVideoPlayer(out, requestedPath, method == "HEAD")

                route == "/thumb" -> sendThumbnail(out, requestedPath, method == "HEAD")

                route == "/stream" -> sendFileStream(out, requestedPath, headers["range"], method == "HEAD", asAttachment = false)

                route == "/download" -> sendFileStream(out, requestedPath, headers["range"], method == "HEAD", asAttachment = true)

                route == "/api/file" && method == "DELETE" -> handleDeleteFile(out, requestedPath)

                route == "/api/rename" && method == "POST" -> {
                    val newName = query["newName"] ?: headers["x-new-name"] ?: ""
                    handleRenameFile(out, requestedPath, newName)
                }

                route == "/api/upload" && method == "POST" -> {
                    val fileName = query["name"] ?: headers["x-file-name"] ?: "archivo_${System.currentTimeMillis()}"
                    val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
                    handleUploadToVault(input, out, fileName, contentLength)
                }

                else -> sendSimpleText(out, 404, "Not Found", "Recurso no encontrado")
            }
        } catch (_: Exception) {
            // Ignore abrupt disconnects from media player seeks or cancelled uploads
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
        val u = decoded.substring(0, sep).toByteArray(Charsets.UTF_8)
        val p = decoded.substring(sep + 1).toByteArray(Charsets.UTF_8)
        val userMatch = MessageDigest.isEqual(u, config.username.toByteArray(Charsets.UTF_8))
        val passMatch = MessageDigest.isEqual(p, config.password.toByteArray(Charsets.UTF_8))
        return userMatch && passMatch
    }

    private fun sendUnauthorized(out: OutputStream) {
        val body = "Autenticacion requerida".toByteArray(Charsets.UTF_8)
        val safeRealm = config.serverName.replace(Regex("""["\r\n]"""), " ")
        val resp = buildString {
            append("HTTP/1.1 401 Unauthorized\r\n")
            append("WWW-Authenticate: Basic realm=\"$safeRealm\"\r\n")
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
            val encPath = URLEncoder.encode(e.virtualPath, "UTF-8")
            val thumbUrl = if (!e.isDirectory && (e.mediaKind == MediaKind.VIDEO || e.mediaKind == MediaKind.IMAGE)) {
                "/thumb?path=$encPath&v=${e.lastModifiedMs}"
            } else {
                ""
            }
            val durationMs = if (!e.isDirectory && e.mediaKind == MediaKind.VIDEO) {
                thumbnailManager.getCachedDurationMs(e.virtualPath, e.lastModifiedMs, e.sizeBytes) ?: 0L
            } else {
                0L
            }
            arr.put(
                JSONObject().apply {
                    put("name", e.name)
                    put("path", e.virtualPath)
                    put("isDirectory", e.isDirectory)
                    put("size", e.sizeBytes)
                    put("modified", e.lastModifiedMs)
                    put("mediaKind", e.mediaKind.name)
                    put("canDelete", e.canDelete)
                    put("inVault", e.inVault)
                    put("thumbUrl", thumbUrl)
                    put("durationMs", durationMs)
                }
            )
        }
        val payload = JSONObject().apply {
            put("path", path)
            put("entries", arr)
        }.toString().toByteArray(Charsets.UTF_8)
        sendBytes(out, 200, "OK", "application/json; charset=utf-8", payload, headOnly)
    }

    private fun sendStorageInfo(out: OutputStream, headOnly: Boolean) {
        val info = vfs.getVaultStorageInfo()
        val json = JSONObject().apply {
            put("usedBytes", info?.usedBytes ?: 0L)
            put("freeBytes", info?.freeBytes ?: 0L)
            put("totalBytes", info?.totalBytes ?: 0L)
            put("itemCount", info?.itemCount ?: 0)
            put("vaultShared", config.vaultShareEnabled)
        }.toString().toByteArray(Charsets.UTF_8)
        sendBytes(out, 200, "OK", "application/json; charset=utf-8", json, headOnly)
    }

    private fun sendHtmlVideoPlayer(out: OutputStream, path: String, headOnly: Boolean) {
        val stat = vfs.stat(path)
        if (stat == null || stat.isDirectory) {
            sendSimpleText(out, 404, "Not Found", "Vídeo no encontrado")
            return
        }
        val parentPath = vfs.normalizePath("..", path)
        val html = WebPortalHtml.playerPage(config.serverName, stat, parentPath)
            .toByteArray(Charsets.UTF_8)
        sendBytes(out, 200, "OK", "text/html; charset=utf-8", html, headOnly)
    }

    private fun sendThumbnail(out: OutputStream, path: String, headOnly: Boolean) {
        val stat = vfs.stat(path)
        if (stat == null || stat.isDirectory) {
            sendSimpleText(out, 404, "Not Found", "Miniatura no disponible")
            return
        }
        val thumbFile = thumbnailManager.getOrCreateThumbnail(
            virtualPath = stat.virtualPath,
            lastModifiedMs = stat.lastModifiedMs,
            sizeBytes = stat.sizeBytes,
            mediaKind = stat.mediaKind,
            vaultFile = stat.vaultFile,
            documentUri = stat.documentUri
        )
        if (thumbFile == null || !thumbFile.exists()) {
            sendSimpleText(out, 404, "Not Found", "Miniatura no disponible")
            return
        }
        val size = thumbFile.length()
        val hdr = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: image/jpeg\r\n")
            append("Cache-Control: private, max-age=3600\r\n")
            append("Content-Length: $size\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) {
            FileInputStream(thumbFile).use { fis ->
                fis.copyTo(out, bufferSize = 32 * 1024)
            }
        }
        out.flush()
    }

    private fun handleDeleteFile(out: OutputStream, path: String) {
        val statBefore = vfs.stat(path)
        val result = vfs.deleteFile(path)
        val resp = when (result) {
            DeleteResult.Deleted -> {
                if (statBefore != null) {
                    thumbnailManager.invalidate(
                        statBefore.virtualPath,
                        statBefore.lastModifiedMs,
                        statBefore.sizeBytes
                    )
                }
                onLog("Eliminado desde web: $path")
                200 to JSONObject().put("ok", true).toString()
            }

            DeleteResult.NotFound -> {
                404 to JSONObject().put("ok", false).put("error", "Archivo no encontrado").toString()
            }

            is DeleteResult.Denied -> {
                403 to JSONObject().put("ok", false).put("error", result.reason).toString()
            }
        }
        sendBytes(
            out,
            resp.first,
            if (resp.first == 200) "OK" else "Error",
            "application/json; charset=utf-8",
            resp.second.toByteArray(Charsets.UTF_8),
            headOnly = false
        )
    }

    private fun handleRenameFile(out: OutputStream, path: String, newName: String) {
        if (newName.isBlank()) {
            sendBytes(
                out,
                400,
                "Bad Request",
                "application/json; charset=utf-8",
                JSONObject().put("ok", false).put("error", "El nuevo nombre no puede estar vacío").toString().toByteArray(Charsets.UTF_8),
                headOnly = false
            )
            return
        }
        val statBefore = vfs.stat(path)
        val result = vfs.renameFile(path, newName)
        val resp = when (result) {
            is RenameResult.Renamed -> {
                if (statBefore != null) {
                    thumbnailManager.invalidate(
                        statBefore.virtualPath,
                        statBefore.lastModifiedMs,
                        statBefore.sizeBytes
                    )
                }
                onLog("Renombrado desde web: $path -> ${result.newName}")
                200 to JSONObject()
                    .put("ok", true)
                    .put("name", result.newName)
                    .put("path", result.newPath)
                    .toString()
            }

            RenameResult.NotFound -> {
                404 to JSONObject().put("ok", false).put("error", "Archivo no encontrado").toString()
            }

            is RenameResult.Denied -> {
                403 to JSONObject().put("ok", false).put("error", result.reason).toString()
            }
        }
        sendBytes(
            out,
            resp.first,
            if (resp.first == 200) "OK" else "Error",
            "application/json; charset=utf-8",
            resp.second.toByteArray(Charsets.UTF_8),
            headOnly = false
        )
    }

    private fun handleUploadToVault(
        input: BufferedInputStream,
        out: OutputStream,
        rawFileName: String,
        contentLength: Long
    ) {
        if (!config.vaultShareEnabled) {
            sendBytes(
                out,
                403,
                "Forbidden",
                "application/json; charset=utf-8",
                JSONObject().put("ok", false).put("error", "La Bóveda está desactivada en el servidor").toString().toByteArray(Charsets.UTF_8),
                headOnly = false
            )
            return
        }

        val tempFile: File = vfs.createVaultStagingFile() ?: run {
            sendSimpleText(out, 500, "Error", "No se pudo preparar la subida")
            return
        }

        try {
            FileOutputStream(tempFile).use { fos ->
                val buffer = ByteArray(64 * 1024)
                var remaining = contentLength
                while (remaining != 0L) {
                    val toRead = if (contentLength > 0L) {
                        minOf(buffer.size.toLong(), remaining).toInt()
                    } else {
                        buffer.size
                    }
                    val read = input.read(buffer, 0, toRead)
                    if (read <= 0) break
                    fos.write(buffer, 0, read)
                    if (contentLength > 0L) remaining -= read
                }
                fos.flush()
            }

            val committed = vfs.commitVaultUpload(tempFile, rawFileName)
            if (committed.isSuccess) {
                val item = committed.getOrThrow()
                onLog("Subido a la Bóveda: ${item.name}")
                val payload = JSONObject().apply {
                    put("ok", true)
                    put("name", item.name)
                    put("size", item.sizeBytes)
                    put("path", "/Bóveda/${item.name}")
                }.toString().toByteArray(Charsets.UTF_8)
                sendBytes(out, 200, "OK", "application/json; charset=utf-8", payload, headOnly = false)
            } else {
                tempFile.delete()
                val err = JSONObject().put("ok", false)
                    .put("error", committed.exceptionOrNull()?.message ?: "Error al guardar")
                    .toString().toByteArray(Charsets.UTF_8)
                sendBytes(out, 500, "Error", "application/json; charset=utf-8", err, headOnly = false)
            }
        } catch (e: Exception) {
            tempFile.delete()
            val err = JSONObject().put("ok", false)
                .put("error", e.message ?: "Error durante la subida")
                .toString().toByteArray(Charsets.UTF_8)
            sendBytes(out, 500, "Error", "application/json; charset=utf-8", err, headOnly = false)
        }
    }

    private fun sendFileStream(
        out: OutputStream,
        path: String,
        rangeHeader: String?,
        headOnly: Boolean,
        asAttachment: Boolean
    ) {
        val opened = vfs.openSeekableFile(path)
        if (opened == null) {
            sendSimpleText(out, 404, "Not Found", "Archivo no encontrado")
            return
        }

        opened.use { file ->
            val total = file.sizeBytes
            val safeAsciiName = file.name.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            val encodedName = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
            val dispHeader = if (asAttachment) {
                "Content-Disposition: attachment; filename=\"$safeAsciiName\"; filename*=UTF-8''$encodedName\r\n"
            } else {
                ""
            }

            if (total <= 0L) {
                val hdr = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ${file.mimeType}\r\n")
                    append(dispHeader)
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
                onLog(if (asAttachment) "Descarga web: ${file.name}" else "Streaming HTTP: ${file.name}")
            }

            val hdr = buildString {
                if (isPartial) {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Range: bytes $start-$end/$total\r\n")
                } else {
                    append("HTTP/1.1 200 OK\r\n")
                }
                append("Content-Type: ${file.mimeType}\r\n")
                append(dispHeader)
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

    private fun sendBytes(
        out: OutputStream,
        code: Int,
        status: String,
        contentType: String,
        body: ByteArray,
        headOnly: Boolean
    ) {
        val hdr = buildString {
            append("HTTP/1.1 $code $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) out.write(body)
        out.flush()
    }

    private fun sendSimpleText(out: OutputStream, code: Int, status: String, message: String) {
        sendBytes(out, code, status, "text/plain; charset=utf-8", message.toByteArray(Charsets.UTF_8), false)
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
}

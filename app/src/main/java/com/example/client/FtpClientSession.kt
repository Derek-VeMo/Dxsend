package com.example.client

import com.example.data.NetworkUtils
import com.example.model.FtpEncoding
import com.example.model.FtpMode
import com.example.model.RemoteEntry
import com.example.model.SavedServerProfile
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.Charset
import java.util.Locale

class FtpClientSession(private val profile: SavedServerProfile) : AutoCloseable {

    private var controlSocket: Socket? = null
    private var reader: BufferedReader? = null
    private var writer: BufferedWriter? = null
    private val charset: Charset = Charset.forName(profile.encoding.charsetName)
    private var supportsMlsd = false

    fun connect(): Result<Unit> = runCatching {
        close()
        val socket = Socket()
        socket.connect(InetSocketAddress(profile.host.trim(), profile.port), 6_000)
        socket.soTimeout = 20_000
        controlSocket = socket

        val r = BufferedReader(InputStreamReader(socket.getInputStream(), charset))
        val w = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), charset))
        reader = r
        writer = w

        val welcome = readResponse(r)
        if (!welcome.startsWith("220")) {
            throw IllegalStateException("Respuesta inesperada del servidor: $welcome")
        }

        val user = if (profile.anonymous) "anonymous" else profile.username.ifBlank { "anonymous" }
        val pass = if (profile.anonymous) "guest@nubelocal" else profile.password

        sendCommand(w, "USER $user")
        val userResp = readResponse(r)
        if (userResp.startsWith("331")) {
            sendCommand(w, "PASS $pass")
            val passResp = readResponse(r)
            if (!passResp.startsWith("230")) {
                throw IllegalStateException("Credenciales rechazadas ($passResp)")
            }
        } else if (!userResp.startsWith("230")) {
            throw IllegalStateException("Error de usuario ($userResp)")
        }

        if (profile.encoding == FtpEncoding.UTF_8) {
            sendCommand(w, "OPTS UTF8 ON")
            readResponse(r)
        }

        sendCommand(w, "FEAT")
        val featResp = readResponse(r)
        supportsMlsd = featResp.contains("MLSD", ignoreCase = true)

        sendCommand(w, "TYPE I")
        readResponse(r)
    }

    @Synchronized
    fun listDirectory(path: String): Result<List<RemoteEntry>> = runCatching {
        ensureConnected()
        val r = reader!!
        val w = writer!!
        val normPath = normalizePath(path)

        val entries = if (supportsMlsd) {
            try {
                fetchListing(w, r, "MLSD $normPath", normPath, isMlsd = true)
            } catch (e: MlsdUnsupportedException) {
                fetchListing(w, r, "LIST $normPath", normPath, isMlsd = false)
            }
        } else {
            fetchListing(w, r, "LIST $normPath", normPath, isMlsd = false)
        }

        entries.sortedWith(
            compareByDescending<RemoteEntry> { it.isDirectory }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )
    }

    @Synchronized
    fun queryFileSize(remotePath: String): Long {
        return runCatching {
            ensureConnected()
            val w = writer!!
            val r = reader!!
            sendCommand(w, "SIZE ${normalizePath(remotePath)}")
            val resp = readResponse(r)
            if (resp.startsWith("213 ")) {
                resp.substring(4).trim().toLongOrNull() ?: -1L
            } else {
                -1L
            }
        }.getOrDefault(-1L)
    }

    @Synchronized
    fun openFileStream(remotePath: String, startOffset: Long = 0L): FtpFileStream {
        ensureConnected()
        val w = writer!!
        val r = reader!!
        val normPath = normalizePath(remotePath)

        sendCommand(w, "TYPE I")
        readResponse(r)

        if (startOffset > 0L) {
            sendCommand(w, "REST $startOffset")
            val restResp = readResponse(r)
            if (!restResp.startsWith("350")) {
                throw IllegalStateException("El servidor FTP no admite REST ($restResp)")
            }
        }

        val dataConnection = prepareDataConnection(w, r)
        sendCommand(w, "RETR $normPath")
        val retrResp = readResponse(r)
        if (!retrResp.startsWith("150") && !retrResp.startsWith("125")) {
            dataConnection.cleanup()
            throw IllegalStateException("No se pudo abrir archivo ($retrResp)")
        }

        val dataSocket = dataConnection.acceptOrConnect()
        val stream = dataSocket.getInputStream()
        return FtpFileStream(
            inputStream = stream,
            dataSocket = dataSocket,
            onFinish = {
                runCatching { readResponse(r) }
            }
        )
    }

    private fun fetchListing(
        w: BufferedWriter,
        r: BufferedReader,
        command: String,
        parentPath: String,
        isMlsd: Boolean
    ): List<RemoteEntry> {
        val dataConnection = prepareDataConnection(w, r)
        sendCommand(w, command)
        val cmdResp = readResponse(r)
        if (!cmdResp.startsWith("150") && !cmdResp.startsWith("125")) {
            dataConnection.cleanup()
            if (isMlsd && (cmdResp.startsWith("500") || cmdResp.startsWith("501") || cmdResp.startsWith("502") || cmdResp.startsWith("504"))) {
                throw MlsdUnsupportedException(cmdResp)
            }
            throw IllegalStateException("Fallo en listado ($cmdResp)")
        }

        val rawText = dataConnection.acceptOrConnect().use { ds ->
            ds.getInputStream().bufferedReader(charset).readText()
        }
        readResponse(r) // 226 Transfer complete

        val lines = rawText.lines().filter { it.isNotBlank() }
        return if (isMlsd) {
            lines.mapNotNull { parseMlsdLine(it, parentPath) }
        } else {
            lines.mapNotNull { parseUnixOrDosListLine(it, parentPath) }
        }
    }

    private fun prepareDataConnection(w: BufferedWriter, r: BufferedReader): PendingDataSocket {
        return if (profile.mode == FtpMode.PASSIVE) {
            sendCommand(w, "PASV")
            val pasvResp = readResponse(r)
            if (!pasvResp.startsWith("227")) {
                throw IllegalStateException("Error PASV ($pasvResp)")
            }
            val parsed = parsePasvEndpoint(pasvResp)
                ?: throw IllegalStateException("No se pudo interpretar PASV: $pasvResp")
            // If server replies with 0.0.0.0 or unroutable local address behind NAT, fallback to profile.host
            val targetHost = if (parsed.first == "0.0.0.0") profile.host.trim() else parsed.first
            PendingDataSocket.Passive(targetHost, parsed.second)
        } else {
            val localIp = controlSocket?.localAddress ?: throw IllegalStateException("Sin dirección local")
            val ss = ServerSocket(0, 1, localIp)
            val p = ss.localPort
            val b = localIp.address
            val portCmd = "PORT ${b[0].toInt() and 0xFF},${b[1].toInt() and 0xFF},${b[2].toInt() and 0xFF},${b[3].toInt() and 0xFF},${(p shr 8) and 0xFF},${p and 0xFF}"
            sendCommand(w, portCmd)
            val portResp = readResponse(r)
            if (!portResp.startsWith("200")) {
                runCatching { ss.close() }
                throw IllegalStateException("Error en modo Activo PORT ($portResp)")
            }
            PendingDataSocket.Active(ss)
        }
    }

    private sealed class PendingDataSocket {
        abstract fun acceptOrConnect(): Socket
        abstract fun cleanup()

        class Passive(private val host: String, private val port: Int) : PendingDataSocket() {
            override fun acceptOrConnect(): Socket {
                val target = InetSocketAddress(host, port)
                return try {
                    Socket().apply {
                        connect(target, 10_000)
                        soTimeout = 30_000
                    }
                } catch (_: java.net.ConnectException) {
                    Thread.sleep(50)
                    Socket().apply {
                        connect(target, 10_000)
                        soTimeout = 30_000
                    }
                }
            }

            override fun cleanup() = Unit
        }

        class Active(private val serverSocket: ServerSocket) : PendingDataSocket() {
            override fun acceptOrConnect(): Socket {
                serverSocket.soTimeout = 15_000
                return serverSocket.accept().also {
                    it.soTimeout = 30_000
                    runCatching { serverSocket.close() }
                }
            }

            override fun cleanup() {
                runCatching { serverSocket.close() }
            }
        }
    }

    private fun parsePasvEndpoint(response: String): Pair<String, Int>? {
        val start = response.indexOf('(')
        val end = response.indexOf(')', start + 1)
        if (start < 0 || end < 0) return null
        val nums = response.substring(start + 1, end).split(",").mapNotNull { it.trim().toIntOrNull() }
        if (nums.size != 6) return null
        val ip = "${nums[0]}.${nums[1]}.${nums[2]}.${nums[3]}"
        val port = (nums[4] shl 8) or nums[5]
        return ip to port
    }

    private fun parseMlsdLine(line: String, parentPath: String): RemoteEntry? {
        val spaceIdx = line.indexOf(' ')
        if (spaceIdx <= 0) return null
        val factsPart = line.substring(0, spaceIdx)
        val name = line.substring(spaceIdx + 1).trimEnd('\r', '\n')
        if (name == "." || name == ".." || name.isBlank()) return null

        var isDir = false
        var size = 0L
        var modify = ""
        factsPart.split(";").forEach { fact ->
            val eq = fact.indexOf('=')
            if (eq > 0) {
                val k = fact.substring(0, eq).lowercase(Locale.ROOT)
                val v = fact.substring(eq + 1)
                when (k) {
                    "type" -> isDir = v.equals("dir", ignoreCase = true) || v.equals("cdir", ignoreCase = true)
                    "size" -> size = v.toLongOrNull() ?: 0L
                    "modify" -> modify = formatModifyFact(v)
                }
            }
        }
        val fullPath = if (parentPath == "/") "/$name" else "$parentPath/$name"
        return RemoteEntry(
            name = name,
            fullPath = fullPath,
            isDirectory = isDir,
            sizeBytes = size,
            modifiedLabel = modify,
            mediaType = NetworkUtils.detectMediaKind(name, isDir)
        )
    }

    private fun parseUnixOrDosListLine(line: String, parentPath: String): RemoteEntry? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("total ", ignoreCase = true)) return null

        // Unix style: drwxr-xr-x 1 user group 4096 Dec 01 12:00 name
        val unixRegex = Regex("""^([dl\-][rwxstST\-]{9})\s+\S+\s+\S+\s+\S+\s+(\d+)\s+(\S+\s+\S+\s+\S+)\s+(.+)$""")
        unixRegex.matchEntire(trimmed)?.let { m ->
            val perms = m.groupValues[1]
            val size = m.groupValues[2].toLongOrNull() ?: 0L
            val date = m.groupValues[3]
            val name = m.groupValues[4].trim()
            if (name == "." || name == "..") return null
            val isDir = perms.startsWith("d")
            val fullPath = if (parentPath == "/") "/$name" else "$parentPath/$name"
            return RemoteEntry(
                name = name,
                fullPath = fullPath,
                isDirectory = isDir,
                sizeBytes = size,
                modifiedLabel = date,
                mediaType = NetworkUtils.detectMediaKind(name, isDir)
            )
        }

        // DOS style: 12-01-26 12:00PM <DIR> folder
        val dosRegex = Regex("""^(\d{2}-\d{2}-\d{2,4}\s+\d{2}:\d{2}[AP]M)\s+(<DIR>|\d+)\s+(.+)$""", RegexOption.IGNORE_CASE)
        dosRegex.matchEntire(trimmed)?.let { m ->
            val date = m.groupValues[1]
            val sizeOrDir = m.groupValues[2]
            val name = m.groupValues[3].trim()
            if (name == "." || name == "..") return null
            val isDir = sizeOrDir.equals("<DIR>", ignoreCase = true)
            val size = if (isDir) 0L else (sizeOrDir.toLongOrNull() ?: 0L)
            val fullPath = if (parentPath == "/") "/$name" else "$parentPath/$name"
            return RemoteEntry(
                name = name,
                fullPath = fullPath,
                isDirectory = isDir,
                sizeBytes = size,
                modifiedLabel = date,
                mediaType = NetworkUtils.detectMediaKind(name, isDir)
            )
        }

        return null
    }

    private fun formatModifyFact(raw: String): String {
        if (raw.length >= 12) {
            return "${raw.substring(6, 8)}/${raw.substring(4, 6)} ${raw.substring(8, 10)}:${raw.substring(10, 12)}"
        }
        return raw
    }

    private fun normalizePath(raw: String): String {
        val cleaned = raw.trim().ifBlank { "/" }
        return if (cleaned.startsWith("/")) cleaned else "/$cleaned"
    }

    private fun sendCommand(w: BufferedWriter, cmd: String) {
        w.write("$cmd\r\n")
        w.flush()
    }

    private fun readResponse(r: BufferedReader): String {
        val first = r.readLine() ?: throw IllegalStateException("Conexión cerrada por el servidor")
        if (first.length >= 4 && first[3] == '-') {
            val code = first.substring(0, 3)
            val sb = StringBuilder(first).append("\n")
            while (true) {
                val next = r.readLine() ?: break
                sb.append(next).append("\n")
                if (next.startsWith("$code ")) break
            }
            return sb.toString()
        }
        return first
    }

    private class MlsdUnsupportedException(message: String) : IllegalStateException(message)

    private fun ensureConnected() {
        if (controlSocket == null || controlSocket?.isClosed == true) {
            throw IllegalStateException("Sesión FTP desconectada")
        }
    }

    override fun close() {
        runCatching { writer?.write("QUIT\r\n"); writer?.flush() }
        runCatching { controlSocket?.close() }
        controlSocket = null
        reader = null
        writer = null
    }

    class FtpFileStream(
        val inputStream: InputStream,
        private val dataSocket: Socket,
        private val onFinish: () -> Unit
    ) : AutoCloseable {
        override fun close() {
            runCatching { inputStream.close() }
            runCatching { dataSocket.close() }
            onFinish()
        }
    }
}

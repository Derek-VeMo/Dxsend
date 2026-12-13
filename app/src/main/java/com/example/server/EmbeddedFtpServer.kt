package com.example.server

import com.example.model.HostServerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

class EmbeddedFtpServer(
    private val vfs: VirtualFileProvider,
    private val onConnectionCountChanged: (Int) -> Unit,
    private val onLog: (String) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val activeClients = AtomicInteger(0)

    @Volatile
    private var config: HostServerConfig = HostServerConfig()

    fun start(scope: CoroutineScope, serverConfig: HostServerConfig) {
        stop()
        config = serverConfig
        val ss = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(serverConfig.ftpPort))
        }
        serverSocket = ss
        onLog("FTP escuchando en puerto ${serverConfig.ftpPort}")

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !ss.isClosed) {
                try {
                    val client = ss.accept()
                    launch(Dispatchers.IO) {
                        handleClient(client)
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
        activeClients.set(0)
        onConnectionCountChanged(0)
    }

    private fun handleClient(controlSocket: Socket) {
        val remoteIp = controlSocket.inetAddress?.hostAddress ?: "desconocido"
        onConnectionCountChanged(activeClients.incrementAndGet())
        onLog("Cliente FTP conectado: $remoteIp")

        var passiveServer: ServerSocket? = null
        var activeTarget: InetSocketAddress? = null
        var currentCharset: Charset = Charset.forName(config.encoding.charsetName)
        var pendingUser: String? = null
        var authenticated = false
        var cwd = "/"
        var restOffset = 0L

        try {
            controlSocket.soTimeout = 180_000
            val reader = BufferedReader(InputStreamReader(controlSocket.getInputStream(), currentCharset))
            val writer = BufferedWriter(OutputStreamWriter(controlSocket.getOutputStream(), currentCharset))

            fun reply(code: Int, message: String) {
                writer.write("$code $message\r\n")
                writer.flush()
            }

            fun openDataSocket(): Socket? {
                return try {
                    val ps = passiveServer
                    if (ps != null && !ps.isClosed) {
                        ps.soTimeout = 15_000
                        val s = ps.accept()
                        runCatching { ps.close() }
                        passiveServer = null
                        s
                    } else {
                        val target = activeTarget
                        if (target != null) {
                            activeTarget = null
                            Socket().apply {
                                connect(target, 10_000)
                            }
                        } else {
                            null
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            }

            reply(220, "${config.serverName} FTP Server Ready")

            while (true) {
                val line = reader.readLine() ?: break
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue

                val spaceIdx = trimmed.indexOf(' ')
                val cmd = (if (spaceIdx >= 0) trimmed.substring(0, spaceIdx) else trimmed).uppercase(Locale.ROOT)
                val arg = if (spaceIdx >= 0) trimmed.substring(spaceIdx + 1) else ""

                when (cmd) {
                    "USER" -> {
                        pendingUser = arg
                        if (config.allowAnonymous && arg.equals("anonymous", ignoreCase = true)) {
                            authenticated = true
                            reply(230, "Anonymous access granted")
                        } else {
                            reply(331, "User name okay, need password")
                        }
                    }

                    "PASS" -> {
                        val user = pendingUser.orEmpty()
                        if (config.allowAnonymous && user.equals("anonymous", ignoreCase = true)) {
                            authenticated = true
                            reply(230, "Anonymous login ok")
                        } else if (user == config.username && arg == config.password) {
                            authenticated = true
                            reply(230, "User logged in, proceed")
                        } else {
                            authenticated = false
                            reply(530, "Not logged in: invalid credentials")
                        }
                    }

                    "AUTH" -> reply(502, "Plain FTP only on local network")
                    "SYST" -> reply(215, "UNIX Type: L8")
                    "NOOP" -> reply(200, "NOOP ok")

                    "FEAT" -> {
                        writer.write("211-Features:\r\n")
                        writer.write(" UTF8\r\n")
                        writer.write(" SIZE\r\n")
                        writer.write(" MDTM\r\n")
                        writer.write(" REST STREAM\r\n")
                        writer.write(" MLST type*;size*;modify*;\r\n")
                        writer.write(" MLSD\r\n")
                        writer.write(" PASV\r\n")
                        writer.write("211 End\r\n")
                        writer.flush()
                    }

                    "OPTS" -> {
                        if (arg.uppercase(Locale.ROOT).startsWith("UTF8")) {
                            currentCharset = Charsets.UTF_8
                            reply(200, "Always in UTF8 mode")
                        } else {
                            reply(501, "Option not supported")
                        }
                    }

                    "TYPE" -> reply(200, "Type set to ${arg.ifBlank { "I" }}")

                    "QUIT" -> {
                        reply(221, "Goodbye")
                        break
                    }

                    else -> {
                        if (!authenticated) {
                            reply(530, "Please login with USER and PASS")
                            continue
                        }

                        when (cmd) {
                            "PWD", "XPWD" -> reply(257, "\"$cwd\" is current directory")

                            "CWD", "XCWD" -> {
                                val target = vfs.normalizePath(arg.ifBlank { "/" }, cwd)
                                val stat = vfs.stat(target)
                                if (stat != null && stat.isDirectory) {
                                    cwd = target
                                    reply(250, "Directory changed to $cwd")
                                } else {
                                    reply(550, "Directory not found")
                                }
                            }

                            "CDUP", "XCUP" -> {
                                cwd = vfs.normalizePath("..", cwd)
                                reply(250, "Directory changed to $cwd")
                            }

                            "PASV" -> {
                                runCatching { passiveServer?.close() }
                                activeTarget = null
                                val localAddr = controlSocket.localAddress
                                val ps = ServerSocket().apply {
                                    reuseAddress = true
                                    bind(InetSocketAddress(localAddr, 0), 10)
                                }
                                passiveServer = ps
                                val p = ps.localPort
                                val bytes = localAddr.address
                                val ipStr = if (bytes.size == 4) {
                                    "${bytes[0].toInt() and 0xFF},${bytes[1].toInt() and 0xFF},${bytes[2].toInt() and 0xFF},${bytes[3].toInt() and 0xFF}"
                                } else {
                                    "127,0,0,1"
                                }
                                val p1 = (p shr 8) and 0xFF
                                val p2 = p and 0xFF
                                reply(227, "Entering Passive Mode ($ipStr,$p1,$p2)")
                            }

                            "PORT" -> {
                                runCatching { passiveServer?.close() }
                                passiveServer = null
                                val parts = arg.split(",")
                                if (parts.size == 6) {
                                    val parsed = runCatching {
                                        val ip = "${parts[0].toInt()}.${parts[1].toInt()}.${parts[2].toInt()}.${parts[3].toInt()}"
                                        val port = (parts[4].toInt() shl 8) or parts[5].toInt()
                                        InetSocketAddress(InetAddress.getByName(ip), port)
                                    }.getOrNull()
                                    if (parsed != null) {
                                        activeTarget = parsed
                                        reply(200, "PORT command successful")
                                    } else {
                                        reply(501, "Invalid PORT parameters")
                                    }
                                } else {
                                    reply(501, "Syntax error in PORT")
                                }
                            }

                            "SIZE" -> {
                                val target = vfs.normalizePath(arg, cwd)
                                val stat = vfs.stat(target)
                                if (stat != null && !stat.isDirectory) {
                                    reply(213, "${stat.sizeBytes}")
                                } else {
                                    reply(550, "File not found")
                                }
                            }

                            "MDTM" -> {
                                val target = vfs.normalizePath(arg, cwd)
                                val stat = vfs.stat(target)
                                if (stat != null) {
                                    reply(213, formatMdtm(stat.lastModifiedMs))
                                } else {
                                    reply(550, "File not found")
                                }
                            }

                            "REST" -> {
                                val offset = arg.toLongOrNull()
                                if (offset != null && offset >= 0L) {
                                    restOffset = offset
                                    reply(350, "Restarting at $offset")
                                } else {
                                    reply(501, "Invalid REST offset")
                                }
                            }

                            "LIST", "NLST", "MLSD" -> {
                                val cleanArg = arg.split(" ")
                                    .dropWhile { it.startsWith("-") }
                                    .joinToString(" ")
                                val target = if (cleanArg.isBlank()) cwd else vfs.normalizePath(cleanArg, cwd)
                                val entries = vfs.listDirectory(target)
                                if (entries == null) {
                                    reply(550, "Directory not found")
                                    continue
                                }
                                reply(150, "Opening data connection for directory list")
                                val dataSocket = openDataSocket()
                                if (dataSocket == null) {
                                    reply(425, "Can't open data connection")
                                    continue
                                }
                                try {
                                    dataSocket.getOutputStream().use { out ->
                                        val listing = buildString {
                                            for (e in entries) {
                                                when (cmd) {
                                                    "NLST" -> append(e.name).append("\r\n")
                                                    "MLSD" -> {
                                                        val type = if (e.isDirectory) "dir" else "file"
                                                        val mod = formatMdtm(e.lastModifiedMs)
                                                        append("type=$type;size=${e.sizeBytes};modify=$mod; ${e.name}\r\n")
                                                    }
                                                    else -> {
                                                        val perms = if (e.isDirectory) "drwxr-xr-x" else "-rw-r--r--"
                                                        val dateStr = formatUnixListDate(e.lastModifiedMs)
                                                        append("$perms 1 nube nube ${e.sizeBytes} $dateStr ${e.name}\r\n")
                                                    }
                                                }
                                            }
                                        }
                                        out.write(listing.toByteArray(currentCharset))
                                        out.flush()
                                    }
                                    reply(226, "Transfer complete")
                                } catch (_: Exception) {
                                    reply(426, "Connection closed; transfer aborted")
                                } finally {
                                    runCatching { dataSocket.close() }
                                }
                            }

                            "RETR" -> {
                                val target = vfs.normalizePath(arg, cwd)
                                val opened = vfs.openSeekableFile(target)
                                if (opened == null) {
                                    restOffset = 0L
                                    reply(550, "File not found or is directory")
                                    continue
                                }
                                val startOffset = restOffset.coerceIn(0L, opened.sizeBytes)
                                restOffset = 0L
                                reply(150, "Opening BINARY mode data connection for ${opened.name}")
                                val dataSocket = openDataSocket()
                                if (dataSocket == null) {
                                    opened.close()
                                    reply(425, "Can't open data connection")
                                    continue
                                }

                                onLog("Streaming FTP: ${opened.name}")
                                try {
                                    opened.use { file ->
                                        dataSocket.getOutputStream().use { out ->
                                            val channel = file.channel
                                            channel.position(startOffset)
                                            val buffer = ByteBuffer.allocate(64 * 1024)
                                            val byteArray = ByteArray(64 * 1024)
                                            while (true) {
                                                buffer.clear()
                                                val read = channel.read(buffer)
                                                if (read <= 0) break
                                                buffer.flip()
                                                buffer.get(byteArray, 0, read)
                                                out.write(byteArray, 0, read)
                                            }
                                            out.flush()
                                        }
                                    }
                                    reply(226, "Transfer complete")
                                } catch (_: Exception) {
                                    reply(426, "Transfer aborted")
                                } finally {
                                    runCatching { dataSocket.close() }
                                }
                            }

                            "STOR", "DELE", "RMD", "MKD", "RNFR", "RNTO" -> {
                                reply(550, "Servidor en modo solo lectura para proteger tus archivos")
                            }

                            else -> reply(502, "Command $cmd not implemented")
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Connection terminated
        } finally {
            runCatching { passiveServer?.close() }
            runCatching { controlSocket.close() }
            onConnectionCountChanged((activeClients.decrementAndGet()).coerceAtLeast(0))
            onLog("Cliente FTP desconectado: $remoteIp")
        }
    }

    private fun formatMdtm(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(epochMs))
    }

    private fun formatUnixListDate(epochMs: Long): String {
        val sdf = SimpleDateFormat("MMM dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }
        return sdf.format(Date(epochMs))
    }
}

package com.example

import com.example.client.FtpClientSession
import com.example.client.FtpMediaProxyServer
import com.example.data.NetworkUtils
import com.example.model.FtpEncoding
import com.example.model.FtpMode
import com.example.model.HostServerConfig
import com.example.model.MediaKind
import com.example.model.SavedServerProfile
import com.example.server.EmbeddedFtpServer
import com.example.server.SafVirtualFileSystem
import com.example.server.VirtualFileEntry
import com.example.server.VirtualFileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL

class FtpLoopbackTest {

    @Test
    fun ftpPassiveActiveListingAndRangeStreamingWorkEndToEnd() {
        val tempDir = kotlin.io.path.createTempDirectory("nubelocal_test_").toFile()
        val videoFile = File(tempDir, "pelicula_prueba.mp4")
        val payload = ByteArray(128 * 1024) { idx -> (idx % 251).toByte() }
        videoFile.writeBytes(payload)

        val provider = object : VirtualFileProvider {
            override fun normalizePath(rawPath: String, cwd: String): String {
                val combined = if (rawPath.startsWith("/")) rawPath else if (cwd == "/") "/$rawPath" else "$cwd/$rawPath"
                val stack = ArrayDeque<String>()
                combined.split("/").forEach { seg ->
                    when {
                        seg.isEmpty() || seg == "." -> Unit
                        seg == ".." -> if (stack.isNotEmpty()) stack.removeLast()
                        else -> stack.addLast(seg)
                    }
                }
                return if (stack.isEmpty()) "/" else "/" + stack.joinToString("/")
            }

            override fun listDirectory(virtualPath: String): List<VirtualFileEntry>? {
                return when (normalizePath(virtualPath)) {
                    "/" -> listOf(
                        VirtualFileEntry(
                            name = "Videos",
                            virtualPath = "/Videos",
                            isDirectory = true,
                            sizeBytes = 0L,
                            lastModifiedMs = videoFile.lastModified(),
                            mimeType = "vnd.android.document/directory",
                            mediaKind = MediaKind.FOLDER,
                            documentUri = null
                        )
                    )
                    "/Videos" -> listOf(
                        VirtualFileEntry(
                            name = videoFile.name,
                            virtualPath = "/Videos/${videoFile.name}",
                            isDirectory = false,
                            sizeBytes = videoFile.length(),
                            lastModifiedMs = videoFile.lastModified(),
                            mimeType = "video/mp4",
                            mediaKind = MediaKind.VIDEO,
                            documentUri = null
                        )
                    )
                    else -> null
                }
            }

            override fun stat(virtualPath: String): VirtualFileEntry? {
                return when (normalizePath(virtualPath)) {
                    "/", "/Videos" -> VirtualFileEntry(
                        name = "Videos",
                        virtualPath = virtualPath,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMs = videoFile.lastModified(),
                        mimeType = "vnd.android.document/directory",
                        mediaKind = MediaKind.FOLDER,
                        documentUri = null
                    )
                    "/Videos/${videoFile.name}" -> VirtualFileEntry(
                        name = videoFile.name,
                        virtualPath = "/Videos/${videoFile.name}",
                        isDirectory = false,
                        sizeBytes = videoFile.length(),
                        lastModifiedMs = videoFile.lastModified(),
                        mimeType = "video/mp4",
                        mediaKind = MediaKind.VIDEO,
                        documentUri = null
                    )
                    else -> null
                }
            }

            override fun openSeekableFile(virtualPath: String): SafVirtualFileSystem.OpenedFile? {
                if (normalizePath(virtualPath) != "/Videos/${videoFile.name}") return null
                val fis = FileInputStream(videoFile)
                return SafVirtualFileSystem.OpenedFile(
                    pfd = null,
                    stream = fis,
                    channel = fis.channel,
                    sizeBytes = videoFile.length(),
                    mimeType = NetworkUtils.guessMimeType(videoFile.name),
                    name = videoFile.name
                )
            }
        }

        val freePort = ServerSocket(0).use { it.localPort }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val server = EmbeddedFtpServer(
            vfs = provider,
            onConnectionCountChanged = {},
            onLog = {}
        )

        try {
            server.start(
                scope,
                HostServerConfig(
                    ftpPort = freePort,
                    username = "nube",
                    password = "4829",
                    allowAnonymous = false,
                    serverName = "TestNube"
                )
            )

            // 1. Passive Mode listing + REST seek
            val passiveProfile = SavedServerProfile(
                host = "127.0.0.1",
                port = freePort,
                username = "nube",
                password = "4829",
                anonymous = false,
                mode = FtpMode.PASSIVE,
                encoding = FtpEncoding.UTF_8
            )

            FtpClientSession(passiveProfile).use { client ->
                assertTrue(client.connect().isSuccess)
                val rootList = client.listDirectory("/").getOrThrow()
                assertEquals(1, rootList.size)
                assertEquals("Videos", rootList[0].name)

                val subList = client.listDirectory("/Videos").getOrThrow()
                assertEquals(1, subList.size)
                assertEquals("pelicula_prueba.mp4", subList[0].name)
                assertEquals(MediaKind.VIDEO, subList[0].mediaType)
                assertEquals(payload.size.toLong(), subList[0].sizeBytes)
            }

            // 2. Active Mode listing
            val activeProfile = passiveProfile.copy(mode = FtpMode.ACTIVE)
            FtpClientSession(activeProfile).use { client ->
                assertTrue(client.connect().isSuccess)
                val subList = client.listDirectory("/Videos").getOrThrow()
                assertEquals("pelicula_prueba.mp4", subList[0].name)
            }

            // 3. Loopback HTTP Range Proxy streaming (simulating ExoPlayer seek)
            val streamUrl = FtpMediaProxyServer.buildStreamUrl(
                profile = passiveProfile,
                remotePath = "/Videos/pelicula_prueba.mp4",
                knownSize = payload.size.toLong()
            )
            val conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=65536-69631")
            }
            assertEquals(206, conn.responseCode)
            val chunk = conn.inputStream.readBytes()
            assertEquals(4096, chunk.size)
            assertArrayEquals(payload.copyOfRange(65536, 69632), chunk)
            conn.disconnect()
        } finally {
            server.stop()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }
}

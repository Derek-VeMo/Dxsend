package com.example.data

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.model.MediaKind
import com.example.model.NetworkAddressInfo
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

object NetworkUtils {

    fun getLocalIpv4Addresses(): List<NetworkAddressInfo> {
        val results = mutableListOf<NetworkAddressInfo>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val ifaceName = iface.name.lowercase(Locale.ROOT)
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val isHotspot = ifaceName.startsWith("ap") ||
                            ifaceName.contains("swlan") ||
                            ifaceName.contains("softap") ||
                            ifaceName.contains("wlan1") ||
                            ifaceName.contains("rndis") ||
                            ip.startsWith("192.168.43.") ||
                            ip.startsWith("192.168.137.")
                        val isWifi = ifaceName.startsWith("wlan") || ifaceName.startsWith("eth")
                        if (isHotspot || isWifi || ip.startsWith("192.168.") || ip.startsWith("10.")) {
                            results.add(
                                NetworkAddressInfo(
                                    ip = ip,
                                    interfaceName = iface.name,
                                    isHotspotCandidate = isHotspot
                                )
                            )
                        }
                    }
                }
            }
        }
        return results.sortedWith(
            compareByDescending<NetworkAddressInfo> { it.isHotspotCandidate }
                .thenByDescending { it.ip.startsWith("192.168.") }
                .thenBy { it.interfaceName }
        )
    }

    /**
     * Infers likely gateway/hotspot host IPs on the same subnet as the client's local IP.
     */
    fun getCandidateGatewayIps(): List<String> {
        val candidates = linkedSetOf<String>()
        val localIps = getLocalIpv4Addresses()
        for (info in localIps) {
            val parts = info.ip.split(".")
            if (parts.size == 4) {
                val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
                candidates.add("$prefix.1")
            }
        }
        // Common Android / iOS / Windows hotspot gateway fallbacks
        candidates.add("192.168.43.1")
        candidates.add("192.168.137.1")
        candidates.add("192.168.1.1")
        candidates.add("192.168.0.1")
        return candidates.toList()
    }

    fun detectMediaKind(fileName: String, isDirectory: Boolean): MediaKind {
        if (isDirectory) return MediaKind.FOLDER
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "flv" -> MediaKind.VIDEO
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic" -> MediaKind.IMAGE
            "mp3", "aac", "flac", "wav", "ogg", "m4a", "opus" -> MediaKind.AUDIO
            "pdf", "txt", "md", "doc", "docx", "xls", "xlsx", "ppt", "zip", "rar", "apk" -> MediaKind.DOCUMENT
            else -> MediaKind.OTHER
        }
    }

    fun guessMimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            "3gp" -> "video/3gpp"
            "ts" -> "video/mp2t"
            "mp3" -> "audio/mpeg"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "pdf" -> "application/pdf"
            "txt", "md", "log" -> "text/plain; charset=utf-8"
            else -> "application/octet-stream"
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun generateQrCodeBitmap(content: String, sizePx: Int = 512): ImageBitmap? {
        return runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 2)
            val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val width = bitMatrix.width
            val height = bitMatrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (bitMatrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }.asImageBitmap()
        }.getOrNull()
    }
}

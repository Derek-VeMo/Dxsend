package com.example.data

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import com.example.model.VaultItem
import com.example.model.VaultStorageInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

object VaultPinHasher {
    fun generateSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun hashPin(pin: String, saltBase64: String): String {
        val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        var current = digest.digest(pin.toByteArray(Charsets.UTF_8))
        repeat(4_096) {
            digest.reset()
            digest.update(salt)
            current = digest.digest(current)
        }
        return Base64.encodeToString(current, Base64.NO_WRAP)
    }

    fun verifyPin(pin: String, expectedHashBase64: String, saltBase64: String): Boolean {
        if (expectedHashBase64.isBlank() || saltBase64.isBlank()) return false
        val actual = runCatching { Base64.decode(hashPin(pin, saltBase64), Base64.NO_WRAP) }.getOrNull()
            ?: return false
        val expected = runCatching { Base64.decode(expectedHashBase64, Base64.NO_WRAP) }.getOrNull()
            ?: return false
        return MessageDigest.isEqual(actual, expected)
    }
}

class VaultManager private constructor(private val appContext: Context) {

    companion object {
        const val VIRTUAL_FOLDER_NAME = "Bóveda"
        const val VIRTUAL_FOLDER_PATH = "/Bóveda"

        private val KNOWN_GOOD_EXTENSIONS = setOf(
            "mp4", "m4v", "mkv", "webm", "avi", "mov", "3gp", "ts", "flv",
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "avif",
            "mp3", "aac", "flac", "wav", "ogg", "m4a", "opus",
            "pdf", "txt", "md", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "zip", "rar", "7z", "apk"
        )

        private val WEAK_EXTENSIONS = setOf(
            "bin", "dat", "tmp", "part", "download", "unknown", "file", "octet-stream", "enc"
        )

        @Volatile
        private var instance: VaultManager? = null

        fun getInstance(context: Context): VaultManager {
            return instance ?: synchronized(this) {
                instance ?: VaultManager(context.applicationContext).also { instance = it }
            }
        }
    }

    internal val vaultDir: File = File(appContext.filesDir, "vault").apply {
        mkdirs()
        runCatching {
            val nomedia = File(this, ".nomedia")
            if (!nomedia.exists()) nomedia.createNewFile()
        }
    }

    private val stagingDir: File = File(appContext.cacheDir, "vault_staging").apply {
        mkdirs()
    }

    private val _changeVersion = MutableStateFlow(0)
    val changeVersion: StateFlow<Int> = _changeVersion.asStateFlow()

    private fun notifyChanged() {
        _changeVersion.value = _changeVersion.value + 1
    }

    fun sanitizeFileName(raw: String): String {
        val base = raw
            .replace('\\', '/')
            .substringAfterLast('/')
            .trim()
            .replace(Regex("""[\u0000-\u001F\u007F:*?"<>|]"""), "_")
            .trimStart('.')
            .trimEnd('.', ' ')
            .trim()
        return if (base.isBlank()) "archivo_${System.currentTimeMillis()}" else base.take(180)
    }

    /**
     * Resolves an existing file inside [vaultDir] WITHOUT rewriting valid characters
     * already present in the on-disk filename, while strictly preventing path traversal.
     */
    private fun resolveExistingInsideVault(rawName: String): File? {
        if (rawName.isBlank() || rawName == "." || rawName == "..") return null
        if (rawName.contains('/') || rawName.contains('\\') || rawName.contains('\u0000')) return null
        if (rawName == ".nomedia") return null
        val candidate = File(vaultDir, rawName)
        return runCatching {
            val baseCanonical = vaultDir.canonicalPath + File.separator
            val candCanonical = candidate.canonicalPath
            if (candCanonical.startsWith(baseCanonical)) candidate else null
        }.getOrNull()
    }

    private fun resolveNewInsideVault(rawName: String): File? {
        val cleanName = sanitizeFileName(rawName)
        if (cleanName.contains('/') || cleanName.contains('\\') || cleanName.contains("..")) return null
        if (cleanName == ".nomedia") return null
        val candidate = File(vaultDir, cleanName)
        return runCatching {
            val baseCanonical = vaultDir.canonicalPath + File.separator
            val candCanonical = candidate.canonicalPath
            if (candCanonical.startsWith(baseCanonical)) candidate else null
        }.getOrNull()
    }

    fun resolveUniqueFile(desiredName: String): File {
        val clean = sanitizeFileName(desiredName)
        val dotIdx = clean.lastIndexOf('.')
        val stem = if (dotIdx > 0) clean.substring(0, dotIdx) else clean
        val ext = if (dotIdx > 0) clean.substring(dotIdx) else ""
        var candidate = File(vaultDir, clean)
        var counter = 2
        while (candidate.exists()) {
            candidate = File(vaultDir, "${stem}_$counter$ext")
            counter++
        }
        return candidate
    }

    fun sniffExtension(file: File?): String? {
        if (file == null || !file.exists() || !file.isFile || file.length() < 4L) return null
        return runCatching {
            val buf = ByteArray(64)
            val read = FileInputStream(file).use { it.read(buf) }
            if (read < 4) return null
            sniffExtensionFromBytes(buf, read)
        }.getOrNull()
    }

    fun sniffExtensionFromBytes(buf: ByteArray, length: Int): String? {
        if (length < 4) return null

        // ISO BMFF (MP4 / MOV / M4A / 3GP / HEIC / AVIF) -> "ftyp" at offset 4
        if (length >= 12 &&
            buf[4] == 'f'.code.toByte() &&
            buf[5] == 't'.code.toByte() &&
            buf[6] == 'y'.code.toByte() &&
            buf[7] == 'p'.code.toByte()
        ) {
            val brand = String(buf, 8, 4, Charsets.ISO_8859_1)
            return when {
                brand.startsWith("qt") -> "mov"
                brand.startsWith("M4A") || brand.startsWith("M4B") -> "m4a"
                brand.startsWith("3gp") || brand.startsWith("3g2") -> "3gp"
                brand.startsWith("heic") || brand.startsWith("heix") ||
                    brand.startsWith("hevc") || brand.startsWith("hevx") -> "heic"
                brand.startsWith("avif") -> "avif"
                else -> "mp4"
            }
        }

        // EBML (MKV / WebM)
        if (buf[0] == 0x1A.toByte() && buf[1] == 0x45.toByte() &&
            buf[2] == 0xDF.toByte() && buf[3] == 0xA3.toByte()
        ) {
            val headerStr = String(buf, 0, length, Charsets.ISO_8859_1).lowercase(Locale.ROOT)
            return if (headerStr.contains("webm")) "webm" else "mkv"
        }

        // RIFF (AVI / WebP / WAV)
        if (length >= 12 &&
            buf[0] == 'R'.code.toByte() && buf[1] == 'I'.code.toByte() &&
            buf[2] == 'F'.code.toByte() && buf[3] == 'F'.code.toByte()
        ) {
            val form = String(buf, 8, 4, Charsets.ISO_8859_1)
            return when (form) {
                "AVI " -> "avi"
                "WEBP" -> "webp"
                "WAVE" -> "wav"
                else -> null
            }
        }

        // FLV
        if (buf[0] == 'F'.code.toByte() && buf[1] == 'L'.code.toByte() &&
            buf[2] == 'V'.code.toByte() && buf[3] == 0x01.toByte()
        ) return "flv"

        // JPEG
        if ((buf[0].toInt() and 0xFF) == 0xFF &&
            (buf[1].toInt() and 0xFF) == 0xD8 &&
            (buf[2].toInt() and 0xFF) == 0xFF
        ) return "jpg"

        // PNG
        if (length >= 8 &&
            (buf[0].toInt() and 0xFF) == 0x89 && buf[1] == 'P'.code.toByte() &&
            buf[2] == 'N'.code.toByte() && buf[3] == 'G'.code.toByte()
        ) return "png"

        // GIF
        if (buf[0] == 'G'.code.toByte() && buf[1] == 'I'.code.toByte() &&
            buf[2] == 'F'.code.toByte() && buf[3] == '8'.code.toByte()
        ) return "gif"

        // MP3 (ID3 or MPEG frame sync)
        if (buf[0] == 'I'.code.toByte() && buf[1] == 'D'.code.toByte() && buf[2] == '3'.code.toByte()) {
            return "mp3"
        }
        if ((buf[0].toInt() and 0xFF) == 0xFF && (buf[1].toInt() and 0xE0) == 0xE0) {
            return "mp3"
        }

        // FLAC
        if (buf[0] == 'f'.code.toByte() && buf[1] == 'L'.code.toByte() &&
            buf[2] == 'a'.code.toByte() && buf[3] == 'C'.code.toByte()
        ) return "flac"

        // OGG
        if (buf[0] == 'O'.code.toByte() && buf[1] == 'g'.code.toByte() &&
            buf[2] == 'g'.code.toByte() && buf[3] == 'S'.code.toByte()
        ) return "ogg"

        // PDF
        if (buf[0] == '%'.code.toByte() && buf[1] == 'P'.code.toByte() &&
            buf[2] == 'D'.code.toByte() && buf[3] == 'F'.code.toByte()
        ) return "pdf"

        return null
    }

    private fun extensionFromMime(mimeType: String?): String? {
        if (mimeType.isNullOrBlank()) return null
        val clean = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        if (clean == "application/octet-stream" || clean == "*/*") return null
        return when (clean) {
            "video/mp4" -> "mp4"
            "video/x-matroska" -> "mkv"
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "video/x-msvideo" -> "avi"
            "video/3gpp" -> "3gp"
            "video/mp2t" -> "ts"
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/heic" -> "heic"
            "audio/mpeg" -> "mp3"
            "audio/mp4" -> "m4a"
            "audio/flac" -> "flac"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/ogg" -> "ogg"
            "application/pdf" -> "pdf"
            else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(clean)
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it in KNOWN_GOOD_EXTENSIONS }
        }
    }

    fun ensureProperExtension(
        rawName: String,
        contentMimeType: String? = null,
        contentFile: File? = null
    ): String {
        val clean = sanitizeFileName(rawName)
        val dotIdx = clean.lastIndexOf('.')
        val currentExt = if (dotIdx > 0 && dotIdx < clean.length - 1) {
            clean.substring(dotIdx + 1).lowercase(Locale.ROOT)
        } else {
            ""
        }

        if (currentExt in KNOWN_GOOD_EXTENSIONS) {
            return clean
        }

        val detectedExt = sniffExtension(contentFile) ?: extensionFromMime(contentMimeType) ?: return clean
        val isWeakExt = currentExt.isEmpty() ||
            currentExt in WEAK_EXTENSIONS ||
            currentExt.all { it.isDigit() } ||
            currentExt.length > 8

        return if (!isWeakExt) {
            clean
        } else {
            val stem = if (dotIdx > 0) clean.substring(0, dotIdx).trimEnd('.', ' ') else clean
            val safeStem = stem.ifBlank { "archivo_${System.currentTimeMillis()}" }
            "$safeStem.$detectedExt"
        }
    }

    fun listItems(): List<VaultItem> {
        val files = vaultDir.listFiles() ?: return emptyList()
        return files
            .filter { it.isFile && it.name != ".nomedia" }
            .map { toVaultItem(it) }
            .sortedByDescending { it.lastModifiedMs }
    }

    fun countRepairableItems(): Int {
        val files = vaultDir.listFiles() ?: return 0
        return files.count { file ->
            file.isFile && file.name != ".nomedia" && needsExtensionRepair(file)
        }
    }

    private fun needsExtensionRepair(file: File): Boolean {
        val ext = file.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext in KNOWN_GOOD_EXTENSIONS) return false
        val detected = sniffExtension(file) ?: return false
        val repaired = ensureProperExtension(file.name, contentFile = file)
        return repaired != file.name && repaired.endsWith(".$detected", ignoreCase = true)
    }

    fun repairExtensions(): Int {
        val files = vaultDir.listFiles() ?: return 0
        var repairedCount = 0
        files.forEach { file ->
            if (!file.isFile || file.name == ".nomedia") return@forEach
            val ext = file.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext in KNOWN_GOOD_EXTENSIONS) return@forEach
            val sniffed = sniffExtension(file) ?: return@forEach
            val targetName = ensureProperExtension(file.name, contentFile = file)
            if (targetName != file.name && targetName.endsWith(".$sniffed", ignoreCase = true)) {
                val dest = resolveUniqueFile(targetName)
                if (file.renameTo(dest)) {
                    repairedCount++
                }
            }
        }
        if (repairedCount > 0) notifyChanged()
        return repairedCount
    }

    fun getFile(name: String): File? {
        val direct = resolveExistingInsideVault(name)
        if (direct != null && direct.exists() && direct.isFile) return direct
        val fallback = resolveNewInsideVault(name)
        return if (fallback != null && fallback.exists() && fallback.isFile) fallback else null
    }

    fun getItem(name: String): VaultItem? = getFile(name)?.let { toVaultItem(it) }

    fun createStagingFile(): File {
        stagingDir.mkdirs()
        return File(stagingDir, "upload_${System.nanoTime()}.part")
    }

    fun commitStagingFile(
        tempFile: File,
        desiredName: String,
        contentMimeType: String? = null
    ): Result<VaultItem> = runCatching {
        if (!tempFile.exists()) throw IllegalStateException("Archivo temporal no encontrado")
        vaultDir.mkdirs()
        val finalName = ensureProperExtension(desiredName, contentMimeType, tempFile)
        val dest = resolveUniqueFile(finalName)
        if (!tempFile.renameTo(dest)) {
            tempFile.copyTo(dest, overwrite = true)
            tempFile.delete()
        }
        notifyChanged()
        toVaultItem(dest)
    }

    fun importFromUri(
        uri: Uri,
        deleteOriginal: Boolean = false,
        onProgress: ((Long, Long) -> Unit)? = null
    ): Result<VaultItem> = runCatching {
        val (displayName, reportedSize) = queryDisplayNameAndSize(uri)
        val mimeType = runCatching { appContext.contentResolver.getType(uri) }.getOrNull()
        val tempFile = createStagingFile()
        try {
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado")
            input.use { stream ->
                FileOutputStream(tempFile).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var totalRead = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        totalRead += read
                        onProgress?.invoke(totalRead, reportedSize)
                    }
                    out.flush()
                }
            }
            val item = commitStagingFile(tempFile, displayName, mimeType).getOrThrow()
            if (deleteOriginal) {
                runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, uri) }
            }
            item
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    fun renameItem(oldName: String, newRawName: String): Result<VaultItem> = runCatching {
        val source = getFile(oldName) ?: throw IllegalStateException("Archivo no encontrado")
        val trimmedInput = newRawName.trim()
        if (trimmedInput.isEmpty()) throw IllegalStateException("El nombre no puede estar vacío")
        if (trimmedInput.contains('/') || trimmedInput.contains('\\') || trimmedInput.contains("..")) {
            throw IllegalStateException("Nombre de archivo no válido")
        }
        val cleanNew = sanitizeFileName(trimmedInput)
        if (cleanNew == ".nomedia") throw IllegalStateException("Nombre reservado por el sistema")
        if (cleanNew == source.name) return@runCatching toVaultItem(source)

        val directDest = File(vaultDir, cleanNew)
        val baseCanonical = vaultDir.canonicalPath + File.separator
        if (!directDest.canonicalPath.startsWith(baseCanonical)) {
            throw IllegalStateException("Nombre de archivo no válido")
        }

        // Case-only rename on case-insensitive storage
        val isCaseOnlyRename = cleanNew.equals(source.name, ignoreCase = true)
        val finalDest = if (isCaseOnlyRename) {
            directDest
        } else if (directDest.exists()) {
            resolveUniqueFile(cleanNew)
        } else {
            directDest
        }

        val moved = if (isCaseOnlyRename && directDest.exists()) {
            val tmp = File(vaultDir, ".rename_tmp_${System.nanoTime()}")
            source.renameTo(tmp) && tmp.renameTo(finalDest)
        } else {
            source.renameTo(finalDest)
        }

        if (!moved) {
            throw IllegalStateException("No se pudo renombrar el archivo")
        }
        notifyChanged()
        toVaultItem(finalDest)
    }

    fun deleteItem(name: String): Boolean {
        val target = getFile(name) ?: return false
        val deleted = target.delete()
        if (deleted) notifyChanged()
        return deleted
    }

    fun exportItemToUri(name: String, targetUri: Uri): Result<Unit> = runCatching {
        val source = getFile(name) ?: throw IllegalStateException("Archivo no encontrado")
        val out = appContext.contentResolver.openOutputStream(targetUri)
            ?: throw IllegalStateException("No se pudo abrir el destino")
        out.use { output ->
            source.inputStream().use { input ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
            output.flush()
        }
    }

    fun getStorageInfo(): VaultStorageInfo {
        val files = vaultDir.listFiles()?.filter { it.isFile && it.name != ".nomedia" }.orEmpty()
        val used = files.sumOf { it.length() }
        val stat = runCatching { StatFs(vaultDir.absolutePath) }.getOrNull()
        val free = stat?.availableBytes ?: 0L
        val total = stat?.totalBytes ?: 0L
        return VaultStorageInfo(
            usedBytes = used,
            freeBytes = free,
            totalBytes = total,
            itemCount = files.size
        )
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = "video_${System.currentTimeMillis()}"
        var size = -1L
        runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        val candidate = cursor.getString(nameIdx)?.trim().orEmpty()
                        if (candidate.isNotEmpty()) name = candidate
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        return name to size
    }

    private fun toVaultItem(file: File): VaultItem {
        val ext = file.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val effectiveName = if (ext in KNOWN_GOOD_EXTENSIONS) {
            file.name
        } else {
            val sniffed = sniffExtension(file)
            if (sniffed != null) "${file.name}.$sniffed" else file.name
        }
        return VaultItem(
            name = file.name,
            sizeBytes = file.length(),
            lastModifiedMs = file.lastModified(),
            mimeType = NetworkUtils.guessMimeType(effectiveName),
            mediaKind = NetworkUtils.detectMediaKind(effectiveName, isDirectory = false),
            absolutePath = file.absolutePath
        )
    }
}

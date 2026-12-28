package com.example.data

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64
import com.example.model.VaultItem
import com.example.model.VaultStorageInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom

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
        // Multiple rounds for stronger offline resistance without external libs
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

        @Volatile
        private var instance: VaultManager? = null

        fun getInstance(context: Context): VaultManager {
            return instance ?: synchronized(this) {
                instance ?: VaultManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val vaultDir: File = File(appContext.filesDir, "vault").apply {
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
            .trim()
        return if (base.isBlank()) "archivo_${System.currentTimeMillis()}" else base.take(180)
    }

    private fun resolveInsideVault(rawName: String): File? {
        val cleanName = sanitizeFileName(rawName)
        if (cleanName.contains("/") || cleanName.contains("..")) return null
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

    fun listItems(): List<VaultItem> {
        val files = vaultDir.listFiles() ?: return emptyList()
        return files
            .filter { it.isFile && !it.name.startsWith(".") }
            .map { toVaultItem(it) }
            .sortedByDescending { it.lastModifiedMs }
    }

    fun getFile(name: String): File? {
        val file = resolveInsideVault(name) ?: return null
        return if (file.exists() && file.isFile && !file.name.startsWith(".")) file else null
    }

    fun getItem(name: String): VaultItem? = getFile(name)?.let { toVaultItem(it) }

    fun createStagingFile(): File {
        stagingDir.mkdirs()
        return File(stagingDir, "upload_${System.nanoTime()}.part")
    }

    fun commitStagingFile(tempFile: File, desiredName: String): Result<VaultItem> = runCatching {
        if (!tempFile.exists()) throw IllegalStateException("Archivo temporal no encontrado")
        vaultDir.mkdirs()
        val dest = resolveUniqueFile(desiredName)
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
            val item = commitStagingFile(tempFile, displayName).getOrThrow()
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
        val cleanNew = sanitizeFileName(newRawName)
        if (cleanNew.equals(source.name, ignoreCase = false)) return@runCatching toVaultItem(source)
        val dest = resolveUniqueFile(cleanNew)
        if (!source.renameTo(dest)) {
            throw IllegalStateException("No se pudo renombrar el archivo")
        }
        notifyChanged()
        toVaultItem(dest)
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
        val files = vaultDir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }.orEmpty()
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
        var name = "video_${System.currentTimeMillis()}.mp4"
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
                        name = cursor.getString(nameIdx).ifBlank { name }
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
        return VaultItem(
            name = file.name,
            sizeBytes = file.length(),
            lastModifiedMs = file.lastModified(),
            mimeType = NetworkUtils.guessMimeType(file.name),
            mediaKind = NetworkUtils.detectMediaKind(file.name, isDirectory = false),
            absolutePath = file.absolutePath
        )
    }
}

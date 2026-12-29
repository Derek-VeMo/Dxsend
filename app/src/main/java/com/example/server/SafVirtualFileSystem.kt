package com.example.server

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import com.example.data.NetworkUtils
import com.example.data.VaultManager
import com.example.model.MediaKind
import com.example.model.SharedFolder
import com.example.model.VaultItem
import com.example.model.VaultStorageInfo
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap

data class VirtualFileEntry(
    val name: String,
    val virtualPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String,
    val mediaKind: MediaKind,
    val documentUri: Uri?,
    val vaultFile: File? = null,
    val canDelete: Boolean = false,
    val inVault: Boolean = false
)

sealed interface DeleteResult {
    data object Deleted : DeleteResult
    data object NotFound : DeleteResult
    data class Denied(val reason: String) : DeleteResult
}

sealed interface RenameResult {
    data class Renamed(val newName: String, val newPath: String) : RenameResult
    data object NotFound : RenameResult
    data class Denied(val reason: String) : RenameResult
}

interface VirtualFileProvider {
    fun normalizePath(rawPath: String, cwd: String = "/"): String
    fun listDirectory(virtualPath: String): List<VirtualFileEntry>?
    fun stat(virtualPath: String): VirtualFileEntry?
    fun openSeekableFile(virtualPath: String): SafVirtualFileSystem.OpenedFile?
    fun deleteFile(virtualPath: String): DeleteResult = DeleteResult.Denied("Operación no disponible")
    fun renameFile(virtualPath: String, newName: String): RenameResult = RenameResult.Denied("Operación no disponible")
    fun commitVaultUpload(tempFile: File, desiredName: String): Result<VaultItem> =
        Result.failure(UnsupportedOperationException("Subida no disponible"))
    fun createVaultStagingFile(): File? = null
    fun getVaultStorageInfo(): VaultStorageInfo? = null
}

class SafVirtualFileSystem(
    private val context: Context,
    private val vaultManager: VaultManager = VaultManager.getInstance(context)
) : VirtualFileProvider {

    @Volatile
    private var folders: List<SharedFolder> = emptyList()

    @Volatile
    private var vaultShareEnabled: Boolean = true

    private val pathToUriCache = ConcurrentHashMap<String, ResolvedNode>()

    private data class ResolvedNode(
        val treeUri: Uri,
        val docId: String,
        val docUri: Uri,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val mimeType: String,
        val name: String,
        val flags: Int = 0
    )

    fun updateFolders(newFolders: List<SharedFolder>) {
        folders = newFolders
        pathToUriCache.clear()
    }

    fun updateVaultShareEnabled(enabled: Boolean) {
        vaultShareEnabled = enabled
    }

    override fun normalizePath(rawPath: String, cwd: String): String {
        val combined = if (rawPath.startsWith("/")) {
            rawPath
        } else {
            if (cwd == "/") "/$rawPath" else "$cwd/$rawPath"
        }
        val stack = ArrayDeque<String>()
        combined.split("/").forEach { segment ->
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(segment)
            }
        }
        return if (stack.isEmpty()) "/" else "/" + stack.joinToString("/")
    }

    private fun isVaultRootPath(norm: String): Boolean {
        return norm.equals(VaultManager.VIRTUAL_FOLDER_PATH, ignoreCase = true)
    }

    private fun vaultChildName(norm: String): String? {
        val prefix = VaultManager.VIRTUAL_FOLDER_PATH + "/"
        return if (norm.startsWith(prefix, ignoreCase = true)) {
            val rest = norm.substring(prefix.length)
            if (rest.isBlank() || rest.contains("/")) null else rest
        } else {
            null
        }
    }

    override fun listDirectory(virtualPath: String): List<VirtualFileEntry>? {
        val norm = normalizePath(virtualPath)
        if (norm == "/") {
            val roots = mutableListOf<VirtualFileEntry>()
            if (vaultShareEnabled) {
                val info = vaultManager.getStorageInfo()
                roots.add(
                    VirtualFileEntry(
                        name = VaultManager.VIRTUAL_FOLDER_NAME,
                        virtualPath = VaultManager.VIRTUAL_FOLDER_PATH,
                        isDirectory = true,
                        sizeBytes = info.usedBytes,
                        lastModifiedMs = System.currentTimeMillis(),
                        mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                        mediaKind = MediaKind.FOLDER,
                        documentUri = null,
                        vaultFile = null,
                        canDelete = false,
                        inVault = true
                    )
                )
            }
            folders.forEach { folder ->
                val treeUri = Uri.parse(folder.uriString)
                val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                val rootDocUri = rootDocId?.let { DocumentsContract.buildDocumentUriUsingTree(treeUri, it) }
                roots.add(
                    VirtualFileEntry(
                        name = folder.alias,
                        virtualPath = "/${folder.alias}",
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMs = System.currentTimeMillis(),
                        mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                        mediaKind = MediaKind.FOLDER,
                        documentUri = rootDocUri,
                        canDelete = false,
                        inVault = false
                    )
                )
            }
            return roots.sortedWith(
                compareByDescending<VirtualFileEntry> { it.inVault }
                    .thenBy { it.name.lowercase() }
            )
        }

        if (isVaultRootPath(norm)) {
            if (!vaultShareEnabled) return null
            return vaultManager.listItems().map { item ->
                val file = File(item.absolutePath)
                VirtualFileEntry(
                    name = item.name,
                    virtualPath = "${VaultManager.VIRTUAL_FOLDER_PATH}/${item.name}",
                    isDirectory = false,
                    sizeBytes = item.sizeBytes,
                    lastModifiedMs = item.lastModifiedMs,
                    mimeType = item.mimeType,
                    mediaKind = item.mediaKind,
                    documentUri = null,
                    vaultFile = file,
                    canDelete = true,
                    inVault = true
                )
            }
        }

        val resolved = resolveNode(norm) ?: return null
        if (!resolved.isDirectory) return null

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(resolved.treeUri, resolved.docId)
        val entries = mutableListOf<VirtualFileEntry>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )

        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)

                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = cursor.getString(mimeIdx) ?: "application/octet-stream"
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else System.currentTimeMillis()
                    val flags = if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) cursor.getInt(flagsIdx) else 0
                    val canDel = !isDir && (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(resolved.treeUri, docId)
                    val childPath = "$norm/$name"

                    pathToUriCache[childPath] = ResolvedNode(
                        treeUri = resolved.treeUri,
                        docId = docId,
                        docUri = docUri,
                        isDirectory = isDir,
                        sizeBytes = size,
                        lastModifiedMs = modified,
                        mimeType = mime,
                        name = name,
                        flags = flags
                    )

                    entries.add(
                        VirtualFileEntry(
                            name = name,
                            virtualPath = childPath,
                            isDirectory = isDir,
                            sizeBytes = size,
                            lastModifiedMs = modified,
                            mimeType = if (isDir) mime else NetworkUtils.guessMimeType(name).takeIf {
                                mime == "application/octet-stream" || mime.isBlank()
                            } ?: mime,
                            mediaKind = NetworkUtils.detectMediaKind(name, isDir),
                            documentUri = docUri,
                            canDelete = canDel || !isDir,
                            inVault = false
                        )
                    )
                }
            }
        }

        return entries.sortedWith(
            compareByDescending<VirtualFileEntry> { it.isDirectory }
                .thenBy { it.name.lowercase() }
        )
    }

    override fun stat(virtualPath: String): VirtualFileEntry? {
        val norm = normalizePath(virtualPath)
        if (norm == "/") {
            return VirtualFileEntry(
                name = "/",
                virtualPath = "/",
                isDirectory = true,
                sizeBytes = 0L,
                lastModifiedMs = System.currentTimeMillis(),
                mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                mediaKind = MediaKind.FOLDER,
                documentUri = null
            )
        }
        if (isVaultRootPath(norm)) {
            if (!vaultShareEnabled) return null
            val info = vaultManager.getStorageInfo()
            return VirtualFileEntry(
                name = VaultManager.VIRTUAL_FOLDER_NAME,
                virtualPath = VaultManager.VIRTUAL_FOLDER_PATH,
                isDirectory = true,
                sizeBytes = info.usedBytes,
                lastModifiedMs = System.currentTimeMillis(),
                mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                mediaKind = MediaKind.FOLDER,
                documentUri = null,
                canDelete = false,
                inVault = true
            )
        }
        vaultChildName(norm)?.let { name ->
            if (!vaultShareEnabled) return null
            val item = vaultManager.getItem(name) ?: return null
            val file = File(item.absolutePath)
            return VirtualFileEntry(
                name = item.name,
                virtualPath = "${VaultManager.VIRTUAL_FOLDER_PATH}/${item.name}",
                isDirectory = false,
                sizeBytes = item.sizeBytes,
                lastModifiedMs = item.lastModifiedMs,
                mimeType = item.mimeType,
                mediaKind = item.mediaKind,
                documentUri = null,
                vaultFile = file,
                canDelete = true,
                inVault = true
            )
        }

        val node = resolveNode(norm) ?: return null
        return VirtualFileEntry(
            name = node.name,
            virtualPath = norm,
            isDirectory = node.isDirectory,
            sizeBytes = node.sizeBytes,
            lastModifiedMs = node.lastModifiedMs,
            mimeType = node.mimeType,
            mediaKind = NetworkUtils.detectMediaKind(node.name, node.isDirectory),
            documentUri = node.docUri,
            canDelete = !node.isDirectory,
            inVault = false
        )
    }

    override fun openSeekableFile(virtualPath: String): OpenedFile? {
        val norm = normalizePath(virtualPath)
        vaultChildName(norm)?.let { name ->
            if (!vaultShareEnabled) return null
            val item = vaultManager.getItem(name) ?: return null
            val file = File(item.absolutePath)
            val stream = FileInputStream(file)
            val channel = stream.channel
            return OpenedFile(
                pfd = null,
                stream = stream,
                channel = channel,
                sizeBytes = item.sizeBytes,
                mimeType = item.mimeType,
                name = item.name
            )
        }

        val node = resolveNode(norm) ?: return null
        if (node.isDirectory) return null
        val pfd = context.contentResolver.openFileDescriptor(node.docUri, "r") ?: return null
        val inputStream = FileInputStream(pfd.fileDescriptor)
        val channel = inputStream.channel
        val actualSize = runCatching { channel.size() }.getOrElse { node.sizeBytes }.let {
            if (it > 0L) it else node.sizeBytes
        }
        return OpenedFile(
            pfd = pfd,
            stream = inputStream,
            channel = channel,
            sizeBytes = actualSize,
            mimeType = NetworkUtils.guessMimeType(node.name),
            name = node.name
        )
    }

    override fun deleteFile(virtualPath: String): DeleteResult {
        val norm = normalizePath(virtualPath)
        vaultChildName(norm)?.let { name ->
            if (!vaultShareEnabled) return DeleteResult.Denied("La Bóveda no está compartida actualmente")
            return if (vaultManager.deleteItem(name)) {
                DeleteResult.Deleted
            } else {
                DeleteResult.NotFound
            }
        }
        if (norm == "/" || isVaultRootPath(norm)) {
            return DeleteResult.Denied("No se puede eliminar la carpeta raíz")
        }

        val node = resolveNode(norm) ?: return DeleteResult.NotFound
        if (node.isDirectory) return DeleteResult.Denied("Solo se permite eliminar archivos individuales")
        return try {
            val ok = DocumentsContract.deleteDocument(context.contentResolver, node.docUri)
            if (ok) {
                pathToUriCache.remove(norm)
                DeleteResult.Deleted
            } else {
                DeleteResult.Denied("El sistema no permitió eliminar este archivo. Revisa el permiso de escritura de la carpeta.")
            }
        } catch (_: SecurityException) {
            DeleteResult.Denied("Esta carpeta está en modo solo lectura. Quítala y vuelve a añadirla para conceder permiso de borrado.")
        } catch (e: Exception) {
            DeleteResult.Denied(e.message ?: "No se pudo eliminar el archivo")
        }
    }

    override fun renameFile(virtualPath: String, newName: String): RenameResult {
        val norm = normalizePath(virtualPath)
        vaultChildName(norm)?.let { oldName ->
            if (!vaultShareEnabled) return RenameResult.Denied("La Bóveda no está compartida actualmente")
            val res = vaultManager.renameItem(oldName, newName)
            return if (res.isSuccess) {
                val item = res.getOrThrow()
                RenameResult.Renamed(item.name, "${VaultManager.VIRTUAL_FOLDER_PATH}/${item.name}")
            } else {
                RenameResult.Denied(res.exceptionOrNull()?.message ?: "No se pudo renombrar")
            }
        }
        if (norm == "/" || isVaultRootPath(norm)) {
            return RenameResult.Denied("No se puede renombrar la carpeta raíz")
        }
        val node = resolveNode(norm) ?: return RenameResult.NotFound
        if (node.isDirectory) return RenameResult.Denied("Solo se permite renombrar archivos individuales")
        val cleanNew = vaultManager.sanitizeFileName(newName)
        return try {
            val renamedUri = DocumentsContract.renameDocument(context.contentResolver, node.docUri, cleanNew)
            if (renamedUri != null) {
                val parent = normalizePath("..", norm)
                val newPath = if (parent == "/") "/$cleanNew" else "$parent/$cleanNew"
                pathToUriCache.remove(norm)
                RenameResult.Renamed(cleanNew, newPath)
            } else {
                RenameResult.Denied("El sistema no permitió renombrar este archivo.")
            }
        } catch (_: SecurityException) {
            RenameResult.Denied("Esta carpeta está en modo solo lectura.")
        } catch (e: Exception) {
            RenameResult.Denied(e.message ?: "No se pudo renombrar el archivo")
        }
    }

    override fun createVaultStagingFile(): File = vaultManager.createStagingFile()

    override fun commitVaultUpload(tempFile: File, desiredName: String): Result<VaultItem> {
        return vaultManager.commitStagingFile(tempFile, desiredName)
    }

    override fun getVaultStorageInfo(): VaultStorageInfo = vaultManager.getStorageInfo()

    private fun resolveNode(normalizedPath: String): ResolvedNode? {
        if (normalizedPath == "/") return null
        pathToUriCache[normalizedPath]?.let { return it }

        val segments = normalizedPath.trimStart('/').split("/").filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null

        val rootAlias = segments.first()
        val folder = folders.firstOrNull { it.alias.equals(rootAlias, ignoreCase = true) } ?: return null
        val treeUri = Uri.parse(folder.uriString)
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        var current = ResolvedNode(
            treeUri = treeUri,
            docId = rootDocId,
            docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId),
            isDirectory = true,
            sizeBytes = 0L,
            lastModifiedMs = System.currentTimeMillis(),
            mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
            name = folder.alias
        )
        pathToUriCache["/${folder.alias}"] = current

        var runningPath = "/${folder.alias}"
        for (i in 1 until segments.size) {
            if (!current.isDirectory) return null
            val targetName = segments[i]
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(current.treeUri, current.docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_FLAGS
            )

            var matched: ResolvedNode? = null
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)

                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameIdx) ?: continue
                        if (name == targetName) {
                            val docId = cursor.getString(idIdx) ?: continue
                            val mime = cursor.getString(mimeIdx) ?: "application/octet-stream"
                            val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                            val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                            val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else System.currentTimeMillis()
                            val flags = if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) cursor.getInt(flagsIdx) else 0
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            matched = ResolvedNode(
                                treeUri = treeUri,
                                docId = docId,
                                docUri = docUri,
                                isDirectory = isDir,
                                sizeBytes = size,
                                lastModifiedMs = modified,
                                mimeType = mime,
                                name = name,
                                flags = flags
                            )
                            break
                        }
                    }
                }
            }
            current = matched ?: return null
            runningPath = "$runningPath/${current.name}"
            pathToUriCache[runningPath] = current
        }
        return current
    }

    data class OpenedFile(
        val pfd: ParcelFileDescriptor?,
        val stream: FileInputStream,
        val channel: FileChannel,
        val sizeBytes: Long,
        val mimeType: String,
        val name: String
    ) : AutoCloseable {
        override fun close() {
            runCatching { channel.close() }
            runCatching { stream.close() }
            runCatching { pfd?.close() }
        }
    }
}

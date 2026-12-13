package com.example.server

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import com.example.data.NetworkUtils
import com.example.model.MediaKind
import com.example.model.SharedFolder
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
    val documentUri: Uri?
)

interface VirtualFileProvider {
    fun normalizePath(rawPath: String, cwd: String = "/"): String
    fun listDirectory(virtualPath: String): List<VirtualFileEntry>?
    fun stat(virtualPath: String): VirtualFileEntry?
    fun openSeekableFile(virtualPath: String): SafVirtualFileSystem.OpenedFile?
}

class SafVirtualFileSystem(private val context: Context) : VirtualFileProvider {

    @Volatile
    private var folders: List<SharedFolder> = emptyList()

    private val pathToUriCache = ConcurrentHashMap<String, ResolvedNode>()

    private data class ResolvedNode(
        val treeUri: Uri,
        val docId: String,
        val docUri: Uri,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val mimeType: String,
        val name: String
    )

    fun updateFolders(newFolders: List<SharedFolder>) {
        folders = newFolders
        pathToUriCache.clear()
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

    override fun listDirectory(virtualPath: String): List<VirtualFileEntry>? {
        val norm = normalizePath(virtualPath)
        if (norm == "/") {
            return folders.map { folder ->
                val treeUri = Uri.parse(folder.uriString)
                val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                val rootDocUri = rootDocId?.let { DocumentsContract.buildDocumentUriUsingTree(treeUri, it) }
                VirtualFileEntry(
                    name = folder.alias,
                    virtualPath = "/${folder.alias}",
                    isDirectory = true,
                    sizeBytes = 0L,
                    lastModifiedMs = System.currentTimeMillis(),
                    mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                    mediaKind = MediaKind.FOLDER,
                    documentUri = rootDocUri
                )
            }.sortedBy { it.name.lowercase() }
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
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = cursor.getString(mimeIdx) ?: "application/octet-stream"
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else System.currentTimeMillis()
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
                        name = name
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
                            documentUri = docUri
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
        val node = resolveNode(norm) ?: return null
        return VirtualFileEntry(
            name = node.name,
            virtualPath = norm,
            isDirectory = node.isDirectory,
            sizeBytes = node.sizeBytes,
            lastModifiedMs = node.lastModifiedMs,
            mimeType = node.mimeType,
            mediaKind = NetworkUtils.detectMediaKind(node.name, node.isDirectory),
            documentUri = node.docUri
        )
    }

    override fun openSeekableFile(virtualPath: String): OpenedFile? {
        val norm = normalizePath(virtualPath)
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
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )

            var matched: ResolvedNode? = null
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameIdx) ?: continue
                        if (name == targetName) {
                            val docId = cursor.getString(idIdx) ?: continue
                            val mime = cursor.getString(mimeIdx) ?: "application/octet-stream"
                            val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                            val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                            val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else System.currentTimeMillis()
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            matched = ResolvedNode(
                                treeUri = treeUri,
                                docId = docId,
                                docUri = docUri,
                                isDirectory = isDir,
                                sizeBytes = size,
                                lastModifiedMs = modified,
                                mimeType = mime,
                                name = name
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

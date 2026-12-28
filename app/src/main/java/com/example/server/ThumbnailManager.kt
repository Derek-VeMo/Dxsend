package com.example.server

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.model.MediaKind
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

class ThumbnailManager(private val context: Context) {

    private val cacheDir: File = File(context.cacheDir, "thumbs").apply { mkdirs() }
    private val durationCache = ConcurrentHashMap<String, Long>()

    private fun cacheKey(virtualPath: String, lastModifiedMs: Long, sizeBytes: Long): String {
        val raw = "$virtualPath|$lastModifiedMs|$sizeBytes"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun thumbFileFor(virtualPath: String, lastModifiedMs: Long, sizeBytes: Long): File {
        return File(cacheDir, "${cacheKey(virtualPath, lastModifiedMs, sizeBytes)}.jpg")
    }

    fun getCachedDurationMs(virtualPath: String, lastModifiedMs: Long, sizeBytes: Long): Long? {
        return durationCache[cacheKey(virtualPath, lastModifiedMs, sizeBytes)]
    }

    fun getOrCreateThumbnail(
        virtualPath: String,
        lastModifiedMs: Long,
        sizeBytes: Long,
        mediaKind: MediaKind,
        vaultFile: File?,
        documentUri: Uri?
    ): File? {
        if (mediaKind != MediaKind.VIDEO && mediaKind != MediaKind.IMAGE) return null
        val key = cacheKey(virtualPath, lastModifiedMs, sizeBytes)
        val outFile = File(cacheDir, "$key.jpg")
        if (outFile.exists() && outFile.length() > 0L) return outFile

        val bitmap: Bitmap? = when (mediaKind) {
            MediaKind.VIDEO -> extractVideoFrame(vaultFile, documentUri, key)
            MediaKind.IMAGE -> decodeImageThumb(vaultFile, documentUri)
            else -> null
        }

        if (bitmap == null) return null

        return runCatching {
            val scaled = scaleBitmap(bitmap, 420)
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 78, fos)
                fos.flush()
            }
            if (scaled !== bitmap) bitmap.recycle()
            scaled.recycle()
            outFile
        }.getOrElse {
            runCatching { outFile.delete() }
            runCatching { bitmap.recycle() }
            null
        }
    }

    fun invalidate(virtualPath: String, lastModifiedMs: Long, sizeBytes: Long) {
        val key = cacheKey(virtualPath, lastModifiedMs, sizeBytes)
        durationCache.remove(key)
        runCatching { File(cacheDir, "$key.jpg").delete() }
    }

    private fun extractVideoFrame(vaultFile: File?, documentUri: Uri?, key: String): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            when {
                vaultFile != null && vaultFile.exists() -> retriever.setDataSource(vaultFile.absolutePath)
                documentUri != null -> retriever.setDataSource(context, documentUri)
                else -> return null
            }
            val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val durationMs = durStr?.toLongOrNull() ?: 0L
            if (durationMs > 0L) {
                durationCache[key] = durationMs
            }
            val targetUs = if (durationMs > 2_000L) {
                minOf(durationMs * 1_000L / 5L, 5_000_000L)
            } else {
                0L
            }
            retriever.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeImageThumb(vaultFile: File?, documentUri: Uri?): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream(vaultFile, documentUri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while ((bounds.outWidth / sample) > 840 || (bounds.outHeight / sample) > 840) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            openStream(vaultFile, documentUri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        }.getOrNull()
    }

    private fun openStream(vaultFile: File?, documentUri: Uri?) = when {
        vaultFile != null && vaultFile.exists() -> vaultFile.inputStream()
        documentUri != null -> context.contentResolver.openInputStream(documentUri)
        else -> null
    }

    private fun scaleBitmap(src: Bitmap, maxWidth: Int): Bitmap {
        if (src.width <= maxWidth) return src
        val ratio = maxWidth.toFloat() / src.width.toFloat()
        val newHeight = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, maxWidth, newHeight, true)
    }
}

package com.example.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class AppUpdateInfo(
    val tagName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val publishedAt: String
)

sealed interface UpdateCheckResult {
    data object NoRepoConfigured : UpdateCheckResult
    data class UpToDate(val currentTag: String, val latestTag: String) : UpdateCheckResult
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

sealed interface InstallLaunchResult {
    data object Launched : InstallLaunchResult
    data object NeedsUnknownSourcesPermission : InstallLaunchResult
    data class Failed(val message: String, val discardCachedApk: Boolean = false) : InstallLaunchResult
}

object GitHubUpdateManager {

    private val repoRegex = Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""")

    fun normalizeRepo(raw: String): String {
        var cleaned = raw.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
        if (cleaned.startsWith("github.com/", ignoreCase = true)) {
            cleaned = cleaned.substringAfter("github.com/", "")
        }
        cleaned = cleaned.trim('/').removeSuffix(".git").trim('/')
        val parts = cleaned.split("/").filter { it.isNotBlank() }
        if (parts.size >= 2) {
            val candidate = "${parts[0]}/${parts[1]}"
            if (repoRegex.matches(candidate)) return candidate
        }
        return if (repoRegex.matches(cleaned)) cleaned else ""
    }

    fun isRemoteVersionNewer(
        remoteTag: String,
        currentTag: String = BuildConfig.RELEASE_TAG,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): Boolean {
        val cleanRemote = remoteTag.trim()
        if (cleanRemote.isEmpty()) return false

        val remoteParts = extractVersionParts(cleanRemote)
        val currentParts = extractVersionParts(currentTag.ifBlank { currentVersionName })

        if (remoteParts.isNotEmpty() && currentParts.isNotEmpty()) {
            val maxLen = maxOf(remoteParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r > c) return true
                if (r < c) return false
            }
            return false
        }

        val normalizedCurrent = currentTag.trim().removePrefix("v").removePrefix("V")
        val normalizedRemote = cleanRemote.removePrefix("v").removePrefix("V")
        return normalizedRemote.isNotEmpty() && normalizedRemote != normalizedCurrent
    }

    private fun extractVersionParts(raw: String): List<Int> {
        return Regex("""\d+""")
            .findAll(raw)
            .mapNotNull { it.value.toIntOrNull() }
            .toList()
    }

    fun checkLatestRelease(
        rawRepo: String,
        currentTag: String = BuildConfig.RELEASE_TAG,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): UpdateCheckResult {
        val repo = normalizeRepo(rawRepo)
        if (repo.isEmpty()) return UpdateCheckResult.NoRepoConfigured

        return try {
            val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 6_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "NubeLocal-Android-Updater")
            }

            val code = conn.responseCode
            if (code == 404) {
                conn.disconnect()
                return UpdateCheckResult.Error("Aún no hay releases publicados en $repo")
            }
            if (code !in 200..299) {
                conn.disconnect()
                return UpdateCheckResult.Error("No se pudo consultar GitHub (HTTP $code)")
            }

            val bodyText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()

            val json = JSONObject(bodyText)
            val tagName = json.optString("tag_name", "").trim()
            if (tagName.isEmpty()) {
                return UpdateCheckResult.Error("El release de GitHub no tiene etiqueta de versión")
            }

            if (!isRemoteVersionNewer(tagName, currentTag, currentVersionName)) {
                return UpdateCheckResult.UpToDate(
                    currentTag = currentTag.ifBlank { "v$currentVersionName" },
                    latestTag = tagName
                )
            }

            val assets = json.optJSONArray("assets")
            var apkUrl = ""
            var apkSize = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        apkSize = asset.optLong("size", 0L)
                        if (name == "app-debug.apk") break
                    }
                }
            }
            if (apkUrl.isBlank()) {
                apkUrl = "https://github.com/$repo/releases/latest/download/app-debug.apk"
            }

            val title = json.optString("name", tagName).ifBlank { tagName }
            val notes = json.optString("body", "").trim()
            val publishedAt = json.optString("published_at", "")

            UpdateCheckResult.UpdateAvailable(
                AppUpdateInfo(
                    tagName = tagName,
                    releaseTitle = title,
                    releaseNotes = notes,
                    apkDownloadUrl = apkUrl,
                    apkSizeBytes = apkSize,
                    publishedAt = publishedAt
                )
            )
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Sin conexión a GitHub")
        }
    }

    fun downloadApk(
        context: Context,
        downloadUrl: String,
        onProgress: (Int?) -> Unit
    ): Result<File> = runCatching {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetFile = File(updatesDir, "app-debug.apk")
        val tempFile = File(updatesDir, "app-debug.apk.part")
        if (tempFile.exists()) tempFile.delete()

        var currentUrl = downloadUrl
        var connection: HttpURLConnection? = null
        var redirects = 0

        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "NubeLocal-Android-Updater")
                setRequestProperty("Accept", "application/octet-stream")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrBlank()) throw IllegalStateException("Redirección inválida al descargar APK")
                currentUrl = URL(URL(currentUrl), next).toString()
                redirects++
            } else {
                connection = conn
                break
            }
        }

        val finalConn = connection ?: throw IllegalStateException("Demasiadas redirecciones al descargar")
        try {
            val status = finalConn.responseCode
            if (status !in 200..299) {
                throw IllegalStateException("No se pudo descargar el APK (HTTP $status)")
            }
            val totalBytes = finalConn.contentLengthLong
            onProgress(if (totalBytes > 0) 0 else null)

            finalConn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var lastReported = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0) {
                            val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastReported) {
                                lastReported = pct
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            }

            if (totalBytes > 0 && tempFile.length() != totalBytes) {
                tempFile.delete()
                throw IllegalStateException("La descarga del APK quedó incompleta. Intenta de nuevo.")
            }
            if (!hasZipSignature(tempFile)) {
                tempFile.delete()
                throw IllegalStateException("El archivo descargado no es un paquete APK válido.")
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            targetFile
        } finally {
            finalConn.disconnect()
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun installApk(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.exists() || apkFile.length() == 0L || !hasZipSignature(apkFile)) {
            return InstallLaunchResult.Failed(
                "El archivo APK descargado está dañado o incompleto. Intenta descargarlo de nuevo.",
                discardCachedApk = true
            )
        }
        val verificationError = verifyApkMatchesInstalledApp(context, apkFile)
        if (verificationError != null) {
            return verificationError
        }
        if (!canInstallPackages(context)) {
            return InstallLaunchResult.NeedsUnknownSourcesPermission
        }
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            InstallLaunchResult.Launched
        } catch (e: Exception) {
            InstallLaunchResult.Failed(e.message ?: "No se pudo abrir el instalador del sistema")
        }
    }

    private fun hasZipSignature(file: File): Boolean {
        return runCatching {
            if (file.length() < 4L) return false
            val header = ByteArray(4)
            FileInputStream(file).use { it.read(header) == 4 } &&
                header[0] == 0x50.toByte() &&
                header[1] == 0x4B.toByte() &&
                header[2] == 0x03.toByte() &&
                header[3] == 0x04.toByte()
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun verifyApkMatchesInstalledApp(context: Context, apkFile: File): InstallLaunchResult.Failed? {
        return runCatching {
            val pm = context.packageManager
            val sigFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(sigFlag.toLong())
                )
            } else {
                pm.getPackageArchiveInfo(apkFile.absolutePath, sigFlag)
            } ?: return InstallLaunchResult.Failed(
                "No se pudo leer el paquete APK descargado. Puede estar dañado o incompleto.",
                discardCachedApk = true
            )

            if (archiveInfo.packageName != context.packageName) {
                return InstallLaunchResult.Failed(
                    "El paquete descargado (${archiveInfo.packageName}) no coincide con NubeLocal.",
                    discardCachedApk = true
                )
            }

            val installedInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(sigFlag.toLong())
                )
            } else {
                pm.getPackageInfo(context.packageName, sigFlag)
            }

            val archiveVersionCode = packageVersionCode(archiveInfo)
            val installedVersionCode = packageVersionCode(installedInfo)
            if (archiveVersionCode < installedVersionCode) {
                return InstallLaunchResult.Failed(
                    "La actualización tiene una versión interna anterior ($archiveVersionCode < $installedVersionCode). Android no permite degradar la app."
                )
            }

            val archiveSigners = extractSignerSha256Set(archiveInfo)
            val installedSigners = extractSignerSha256Set(installedInfo)
            if (archiveSigners.isEmpty()) {
                return InstallLaunchResult.Failed(
                    "El APK descargado no contiene una firma válida de Android.",
                    discardCachedApk = true
                )
            }
            if (installedSigners.isNotEmpty() && archiveSigners.intersect(installedSigners).isEmpty()) {
                val installedShort = installedSigners.first().take(17)
                val archiveShort = archiveSigners.first().take(17)
                return InstallLaunchResult.Failed(
                    "Conflicto de firma: el APK nuevo está firmado con otra llave.\n" +
                        "Instalada: $installedShort…\n" +
                        "Descargada: $archiveShort…\n" +
                        "Desinstala la app actual una sola vez e instala este APK para que las futuras actualizaciones coincidan."
                )
            }
            null
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun packageVersionCode(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSignerSha256Set(info: PackageInfo): Set<String> {
        val rawCerts = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo == null) {
                emptyArray()
            } else if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            info.signatures ?: emptyArray()
        }
        return rawCerts.mapNotNull { sig ->
            runCatching {
                val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                digest.joinToString(":") { "%02X".format(it) }
            }.getOrNull()
        }.toSet()
    }
}

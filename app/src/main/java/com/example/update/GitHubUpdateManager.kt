package com.example.update

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class AppUpdateInfo(
    val tagName: String,
    val versionCode: Int = 0,
    val versionName: String = "",
    val buildSha: String = "",
    val releaseTitle: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkAssetApiUrl: String = "",
    val apkName: String = "app-debug.apk",
    val apkSizeBytes: Long = 0L,
    val publishedAt: String = "",
    val source: String = "github"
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
    data class SignatureMismatch(
        val installedFingerprintShort: String,
        val downloadedFingerprintShort: String,
        val apkFile: File
    ) : InstallLaunchResult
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

    fun isRemoteUpdateNewer(
        remoteVersionCode: Int,
        remoteTag: String,
        remoteBuildSha: String,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        currentTag: String = BuildConfig.RELEASE_TAG,
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentBuildSha: String = BuildConfig.BUILD_SHA
    ): Boolean {
        if (remoteVersionCode > 0 && currentVersionCode > 0) {
            if (remoteVersionCode > currentVersionCode) return true
            if (remoteVersionCode < currentVersionCode) return false
            // Same versionCode: compare commit SHA if both exist
            val rSha = remoteBuildSha.trim().lowercase()
            val cSha = currentBuildSha.trim().lowercase()
            if (rSha.isNotEmpty() && cSha.isNotEmpty() && rSha != cSha) {
                return true
            }
            return false
        }
        if (isRemoteVersionNewer(remoteTag, currentTag, currentVersionName)) {
            return true
        }
        val rSha = remoteBuildSha.trim().lowercase()
        val cSha = currentBuildSha.trim().lowercase()
        return rSha.isNotEmpty() && cSha.isNotEmpty() && rSha != cSha
    }

    fun parseVersionJson(body: String, fallbackRepo: String): AppUpdateInfo? {
        return runCatching {
            val json = JSONObject(body)
            val tagName = json.optString("tagName", json.optString("tag_name", "")).trim()
            val apkName = json.optString("apkName", "app-debug.apk").ifBlank { "app-debug.apk" }
            val apkUrl = json.optString("apkUrl", "").ifBlank {
                if (tagName.isNotEmpty() && fallbackRepo.isNotEmpty()) {
                    "https://github.com/$fallbackRepo/releases/download/$tagName/$apkName"
                } else {
                    "https://github.com/$fallbackRepo/releases/latest/download/$apkName"
                }
            }
            if (tagName.isEmpty() && apkUrl.isBlank()) return null
            val buildSha = json.optString("buildSha", "").trim()
            val versionCode = json.optInt("versionCode", 0)
            val versionName = json.optString("versionName", tagName.removePrefix("v")).trim()
            val title = buildString {
                append(tagName.ifBlank { "v$versionName" })
                if (buildSha.isNotEmpty()) append(" ($buildSha)")
            }
            AppUpdateInfo(
                tagName = tagName.ifBlank { "v$versionName" },
                versionCode = versionCode,
                versionName = versionName,
                buildSha = buildSha,
                releaseTitle = title,
                releaseNotes = json.optString("notes", "").trim(),
                apkDownloadUrl = apkUrl,
                apkName = apkName,
                apkSizeBytes = json.optLong("apkSize", 0L),
                publishedAt = json.optString("publishedAt", ""),
                source = "version.json"
            )
        }.getOrNull()
    }

    private fun extractVersionParts(raw: String): List<Int> {
        val mainPart = raw.substringBefore("+").substringBefore("-")
        return Regex("""\d+""")
            .findAll(mainPart)
            .mapNotNull { it.value.toIntOrNull() }
            .toList()
    }

    fun checkLatestRelease(
        rawRepo: String,
        githubToken: String = "",
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        currentTag: String = BuildConfig.RELEASE_TAG,
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentBuildSha: String = BuildConfig.BUILD_SHA
    ): UpdateCheckResult {
        val repo = normalizeRepo(rawRepo)
        if (repo.isEmpty()) return UpdateCheckResult.NoRepoConfigured

        var lastError = "No se pudo consultar GitHub"
        val cleanToken = githubToken.trim()

        // 1) Try version.json from latest release (fast direct check)
        val versionJsonCandidate = runCatching {
            val url = "https://github.com/$repo/releases/latest/download/version.json"
            val body = httpGetText(url, token = "", accept = "application/json")
            if (body != null) parseVersionJson(body, repo) else null
        }.getOrNull()

        if (versionJsonCandidate != null) {
            return evaluateCandidate(
                info = versionJsonCandidate,
                currentVersionCode = currentVersionCode,
                currentTag = currentTag,
                currentVersionName = currentVersionName,
                currentBuildSha = currentBuildSha
            )
        }

        // 2) Fallback: GitHub REST API /releases/latest
        try {
            val apiLatest = httpGetTextWithStatus(
                url = "https://api.github.com/repos/$repo/releases/latest",
                token = cleanToken,
                accept = "application/vnd.github+json"
            )
            if (apiLatest.first in 200..299 && apiLatest.second.isNotBlank()) {
                val info = parseGitHubReleaseObject(JSONObject(apiLatest.second), repo)
                if (info != null) {
                    return evaluateCandidate(
                        info = info,
                        currentVersionCode = currentVersionCode,
                        currentTag = currentTag,
                        currentVersionName = currentVersionName,
                        currentBuildSha = currentBuildSha
                    )
                }
            } else if (apiLatest.first == 404) {
                lastError = "Aún no hay releases publicados en $repo"
            } else if (apiLatest.first == 401 || apiLatest.first == 403) {
                lastError = "GitHub rechazó la consulta (HTTP ${apiLatest.first}). Revisa tu token si el repositorio es privado."
            } else {
                lastError = "No se pudo consultar GitHub (HTTP ${apiLatest.first})"
            }
        } catch (e: Exception) {
            lastError = e.message ?: "Sin conexión a GitHub"
        }

        // 3) Fallback: GitHub REST API /releases?per_page=5
        try {
            val apiList = httpGetTextWithStatus(
                url = "https://api.github.com/repos/$repo/releases?per_page=5",
                token = cleanToken,
                accept = "application/vnd.github+json"
            )
            if (apiList.first in 200..299 && apiList.second.isNotBlank()) {
                val arr = JSONArray(apiList.second)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    if (obj.optBoolean("draft", false)) continue
                    val info = parseGitHubReleaseObject(obj, repo) ?: continue
                    return evaluateCandidate(
                        info = info,
                        currentVersionCode = currentVersionCode,
                        currentTag = currentTag,
                        currentVersionName = currentVersionName,
                        currentBuildSha = currentBuildSha
                    )
                }
                return UpdateCheckResult.Error("No se encontró ningún APK en los últimos releases de $repo")
            }
        } catch (e: Exception) {
            lastError = e.message ?: lastError
        }

        return UpdateCheckResult.Error(lastError)
    }

    private fun evaluateCandidate(
        info: AppUpdateInfo,
        currentVersionCode: Int,
        currentTag: String,
        currentVersionName: String,
        currentBuildSha: String
    ): UpdateCheckResult {
        val isNewer = isRemoteUpdateNewer(
            remoteVersionCode = info.versionCode,
            remoteTag = info.tagName,
            remoteBuildSha = info.buildSha,
            currentVersionCode = currentVersionCode,
            currentTag = currentTag,
            currentVersionName = currentVersionName,
            currentBuildSha = currentBuildSha
        )
        return if (isNewer) {
            UpdateCheckResult.UpdateAvailable(info)
        } else {
            val currentLabel = buildString {
                append(currentTag.ifBlank { "v$currentVersionName" })
                if (currentBuildSha.isNotBlank()) append(" ($currentBuildSha)")
            }
            UpdateCheckResult.UpToDate(currentTag = currentLabel, latestTag = info.tagName)
        }
    }

    private fun parseGitHubReleaseObject(json: JSONObject, repo: String): AppUpdateInfo? {
        val tagName = json.optString("tag_name", "").trim()
        if (tagName.isEmpty()) return null
        val assets = json.optJSONArray("assets")
        var apkUrl = ""
        var apkAssetApiUrl = ""
        var apkName = "app-debug.apk"
        var apkSize = 0L

        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url", "")
                    apkAssetApiUrl = asset.optString("url", "")
                    apkName = name
                    apkSize = asset.optLong("size", 0L)
                    if (name == "app-release.apk" || name == "app-debug.apk") break
                }
            }
        }
        if (apkUrl.isBlank()) {
            apkUrl = "https://github.com/$repo/releases/download/$tagName/$apkName"
        }

        val bodyNotes = json.optString("body", "").trim()
        val parsedVersionCode = Regex("""versionCode[:\s`]*(\d+)""", RegexOption.IGNORE_CASE)
            .find(bodyNotes)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val parsedBuildSha = Regex("""commit[:\s`]*([0-9a-f]{7,12})""", RegexOption.IGNORE_CASE)
            .find(bodyNotes)?.groupValues?.getOrNull(1).orEmpty()

        return AppUpdateInfo(
            tagName = tagName,
            versionCode = parsedVersionCode,
            versionName = tagName.removePrefix("v"),
            buildSha = parsedBuildSha,
            releaseTitle = json.optString("name", tagName).ifBlank { tagName },
            releaseNotes = bodyNotes,
            apkDownloadUrl = apkUrl,
            apkAssetApiUrl = apkAssetApiUrl,
            apkName = apkName,
            apkSizeBytes = apkSize,
            publishedAt = json.optString("published_at", ""),
            source = "api"
        )
    }

    private fun isGitHubHost(url: String): Boolean {
        val host = runCatching { URL(url).host.lowercase() }.getOrDefault("")
        return host == "api.github.com" || host == "github.com"
    }

    private fun httpGetText(url: String, token: String, accept: String): String? {
        val res = httpGetTextWithStatus(url, token, accept)
        return if (res.first in 200..299) res.second else null
    }

    private fun httpGetTextWithStatus(
        url: String,
        token: String,
        accept: String
    ): Pair<Int, String> {
        var currentUrl = url
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 7_000
                readTimeout = 7_000
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "NubeLocal-Android-Updater")
                if (token.isNotBlank() && isGitHubHost(currentUrl)) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrBlank()) return code to ""
                currentUrl = URL(URL(currentUrl), next).toString()
                redirects++
            } else {
                val body = if (code in 200..299) {
                    conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } else {
                    ""
                }
                conn.disconnect()
                return code to body
            }
        }
        return 0 to ""
    }

    fun cleanupOldApks(context: Context, keepFile: File? = null) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates")
            if (!updatesDir.exists()) return
            updatesDir.listFiles()?.forEach { file ->
                val isKeep = keepFile != null && file.canonicalPath == keepFile.canonicalPath
                if (!isKeep) {
                    file.delete()
                }
            }
        }
    }

    fun downloadApk(
        context: Context,
        info: AppUpdateInfo,
        githubToken: String = "",
        onProgress: (Int?) -> Unit
    ): Result<File> = runCatching {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeName = info.apkName.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "app-debug.apk" }
        val targetFile = File(updatesDir, "${info.tagName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")}_$safeName")
        val tempFile = File(updatesDir, "$safeName.part")
        if (tempFile.exists()) tempFile.delete()

        val cleanToken = githubToken.trim()
        val initialUrl = if (cleanToken.isNotBlank() && info.apkAssetApiUrl.isNotBlank()) {
            info.apkAssetApiUrl
        } else {
            info.apkDownloadUrl
        }

        var currentUrl = initialUrl
        var connection: HttpURLConnection? = null
        var redirects = 0

        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "NubeLocal-Android-Updater")
                setRequestProperty("Accept", "application/octet-stream")
                if (cleanToken.isNotBlank() && isGitHubHost(currentUrl)) {
                    setRequestProperty("Authorization", "Bearer $cleanToken")
                }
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
            cleanupOldApks(context, keepFile = targetFile)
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

    fun openAppInfoSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun saveApkToDownloads(context: Context, apkFile: File): Result<String> = runCatching {
        if (!apkFile.exists() || apkFile.length() == 0L) {
            throw IllegalStateException("El APK ya no está disponible en caché.")
        }
        val cleanName = apkFile.name.ifBlank { "NubeLocal.apk" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/NubeLocal")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("No se pudo crear el archivo en Descargas.")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(apkFile).use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
                out.flush()
            } ?: throw IllegalStateException("No se pudo escribir en Descargas.")
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            "Descargas/NubeLocal/$cleanName"
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "NubeLocal").apply {
                mkdirs()
            }
            val dest = File(dir, cleanName)
            apkFile.copyTo(dest, overwrite = true)
            dest.absolutePath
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
    private fun verifyApkMatchesInstalledApp(context: Context, apkFile: File): InstallLaunchResult? {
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
                return InstallLaunchResult.SignatureMismatch(
                    installedFingerprintShort = installedSigners.first().take(17),
                    downloadedFingerprintShort = archiveSigners.first().take(17),
                    apkFile = apkFile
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

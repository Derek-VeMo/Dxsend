package com.example.update

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SignatureMismatchInfo(
    val installedFingerprintShort: String,
    val downloadedFingerprintShort: String,
    val apkFile: File
)

data class UpdateUiState(
    val configuredRepo: String = "",
    val configuredToken: String = "",
    val currentVersionLabel: String = buildCurrentVersionLabel(),
    val isChecking: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val showUpdateDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Int? = null,
    val downloadedApk: File? = null,
    val downloadedApkTag: String? = null,
    val needsInstallPermission: Boolean = false,
    val signatureMismatch: SignatureMismatchInfo? = null,
    val savedApkLocation: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

private fun buildCurrentVersionLabel(): String {
    val base = BuildConfig.RELEASE_TAG.ifBlank { "v${BuildConfig.VERSION_NAME}" }
    val sha = BuildConfig.BUILD_SHA.trim()
    return if (sha.isNotEmpty()) "$base ($sha)" else base
}

class UpdateViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SettingsRepository(application)

    private val _uiState = MutableStateFlow(UpdateUiState())
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                GitHubUpdateManager.cleanupOldApks(getApplication())
            }
        }
        viewModelScope.launch {
            repository.githubRepoFlow.collect { repo ->
                _uiState.update { it.copy(configuredRepo = repo) }
            }
        }
        viewModelScope.launch {
            repository.githubTokenFlow.collect { token ->
                _uiState.update { it.copy(configuredToken = token) }
            }
        }
        viewModelScope.launch {
            val repo = repository.githubRepoFlow.first()
            if (repo.isNotBlank()) {
                checkUpdates(manual = false)
            }
        }
    }

    fun saveGithubSettings(rawRepo: String, rawToken: String) {
        val normalized = GitHubUpdateManager.normalizeRepo(rawRepo)
        viewModelScope.launch {
            repository.setGithubRepo(rawRepo)
            repository.setGithubToken(rawToken)
            _uiState.update {
                it.copy(
                    configuredRepo = normalized,
                    configuredToken = rawToken.trim(),
                    statusMessage = if (normalized.isNotEmpty()) {
                        "Configuración guardada: $normalized"
                    } else {
                        "Formato inválido. Usa usuario/repositorio"
                    },
                    errorMessage = null
                )
            }
            if (normalized.isNotEmpty()) {
                checkUpdates(manual = true)
            }
        }
    }

    fun checkUpdates(manual: Boolean = true) {
        if (_uiState.value.isChecking || _uiState.value.isDownloading) return
        viewModelScope.launch {
            val repo = repository.githubRepoFlow.first()
            val token = repository.githubTokenFlow.first()
            if (repo.isBlank()) {
                if (manual) {
                    _uiState.update {
                        it.copy(statusMessage = "Configura tu repositorio de GitHub (usuario/repositorio) primero")
                    }
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    isChecking = true,
                    errorMessage = null,
                    signatureMismatch = null,
                    savedApkLocation = null,
                    statusMessage = if (manual) "Buscando actualizaciones en GitHub…" else null
                )
            }

            val result = withContext(Dispatchers.IO) {
                GitHubUpdateManager.checkLatestRelease(
                    rawRepo = repo,
                    githubToken = token
                )
            }

            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            availableUpdate = result.info,
                            showUpdateDialog = true,
                            signatureMismatch = null,
                            savedApkLocation = null,
                            statusMessage = "Nueva versión disponible: ${result.info.tagName}",
                            errorMessage = null
                        )
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            availableUpdate = null,
                            showUpdateDialog = false,
                            statusMessage = if (manual) "Ya tienes la última versión (${result.latestTag})" else null,
                            errorMessage = null
                        )
                    }
                }
                is UpdateCheckResult.NoRepoConfigured -> {
                    _uiState.update { it.copy(isChecking = false) }
                }
                is UpdateCheckResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            statusMessage = if (manual) result.message else null
                        )
                    }
                }
            }
        }
    }

    fun startDownloadAndInstall() {
        val info = _uiState.value.availableUpdate ?: return
        if (_uiState.value.isDownloading) return

        val cached = _uiState.value.downloadedApk
        val cachedTag = _uiState.value.downloadedApkTag
        if (cached != null && cachedTag == info.tagName && cached.exists() && cached.length() > 0L) {
            launchInstaller(cached)
            return
        }

        val ctx = getApplication<Application>()
        _uiState.update {
            it.copy(
                isDownloading = true,
                downloadProgress = 0,
                needsInstallPermission = false,
                signatureMismatch = null,
                savedApkLocation = null,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            val token = repository.githubTokenFlow.first()
            val downloadResult = withContext(Dispatchers.IO) {
                GitHubUpdateManager.downloadApk(ctx, info, githubToken = token) { pct ->
                    _uiState.update { it.copy(downloadProgress = pct) }
                }
            }

            downloadResult.onSuccess { apkFile ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 100,
                        downloadedApk = apkFile,
                        downloadedApkTag = info.tagName,
                        errorMessage = null
                    )
                }
                launchInstaller(apkFile)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = null,
                        errorMessage = err.message ?: "Error al descargar la actualización"
                    )
                }
            }
        }
    }

    fun saveMismatchApkToDownloads() {
        val apk = _uiState.value.signatureMismatch?.apkFile ?: _uiState.value.downloadedApk ?: return
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                GitHubUpdateManager.saveApkToDownloads(getApplication(), apk)
            }
            res.onSuccess { location ->
                _uiState.update {
                    it.copy(
                        savedApkLocation = location,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "No se pudo guardar el APK en Descargas")
                }
            }
        }
    }

    fun openAppInfoSettings() {
        GitHubUpdateManager.openAppInfoSettings(getApplication())
    }

    fun openInstallPermissionSettings() {
        GitHubUpdateManager.openInstallPermissionSettings(getApplication())
    }

    fun onAppResumed() {
        val state = _uiState.value
        val apk = state.downloadedApk
        if (state.needsInstallPermission && apk != null && apk.exists()) {
            if (GitHubUpdateManager.canInstallPackages(getApplication())) {
                _uiState.update { it.copy(needsInstallPermission = false) }
                launchInstaller(apk)
            }
        }
    }

    fun dismissDialog() {
        if (_uiState.value.isDownloading) return
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    private fun launchInstaller(apkFile: File) {
        when (val outcome = GitHubUpdateManager.installApk(getApplication(), apkFile)) {
            InstallLaunchResult.Launched -> {
                _uiState.update {
                    it.copy(
                        needsInstallPermission = false,
                        signatureMismatch = null,
                        errorMessage = null
                    )
                }
            }
            InstallLaunchResult.NeedsUnknownSourcesPermission -> {
                _uiState.update {
                    it.copy(
                        needsInstallPermission = true,
                        signatureMismatch = null,
                        errorMessage = null
                    )
                }
            }
            is InstallLaunchResult.SignatureMismatch -> {
                _uiState.update {
                    it.copy(
                        signatureMismatch = SignatureMismatchInfo(
                            installedFingerprintShort = outcome.installedFingerprintShort,
                            downloadedFingerprintShort = outcome.downloadedFingerprintShort,
                            apkFile = outcome.apkFile
                        ),
                        needsInstallPermission = false,
                        errorMessage = null
                    )
                }
            }
            is InstallLaunchResult.Failed -> {
                if (outcome.discardCachedApk) {
                    runCatching { apkFile.delete() }
                }
                _uiState.update {
                    it.copy(
                        downloadedApk = if (outcome.discardCachedApk) null else it.downloadedApk,
                        downloadedApkTag = if (outcome.discardCachedApk) null else it.downloadedApkTag,
                        signatureMismatch = null,
                        errorMessage = outcome.message
                    )
                }
            }
        }
    }
}

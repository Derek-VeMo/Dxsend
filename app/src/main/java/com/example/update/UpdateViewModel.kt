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

data class UpdateUiState(
    val configuredRepo: String = "",
    val currentVersionLabel: String = BuildConfig.RELEASE_TAG.ifBlank { "v${BuildConfig.VERSION_NAME}" },
    val isChecking: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val showUpdateDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Int? = null,
    val downloadedApk: File? = null,
    val downloadedApkTag: String? = null,
    val needsInstallPermission: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class UpdateViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SettingsRepository(application)

    private val _uiState = MutableStateFlow(UpdateUiState())
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.githubRepoFlow.collect { repo ->
                _uiState.update { it.copy(configuredRepo = repo) }
            }
        }
        viewModelScope.launch {
            val repo = repository.githubRepoFlow.first()
            if (repo.isNotBlank()) {
                checkUpdates(manual = false)
            }
        }
    }

    fun saveGithubRepo(rawRepo: String) {
        val normalized = GitHubUpdateManager.normalizeRepo(rawRepo)
        viewModelScope.launch {
            repository.setGithubRepo(rawRepo)
            _uiState.update {
                it.copy(
                    configuredRepo = normalized,
                    statusMessage = if (normalized.isNotEmpty()) {
                        "Repositorio guardado: $normalized"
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
                    statusMessage = if (manual) "Buscando actualizaciones en GitHub…" else null
                )
            }

            val result = withContext(Dispatchers.IO) {
                GitHubUpdateManager.checkLatestRelease(repo)
            }

            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            availableUpdate = result.info,
                            showUpdateDialog = true,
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
                errorMessage = null
            )
        }

        viewModelScope.launch {
            val downloadResult = withContext(Dispatchers.IO) {
                GitHubUpdateManager.downloadApk(ctx, info.apkDownloadUrl) { pct ->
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
                    it.copy(needsInstallPermission = false, errorMessage = null)
                }
            }
            InstallLaunchResult.NeedsUnknownSourcesPermission -> {
                _uiState.update {
                    it.copy(
                        needsInstallPermission = true,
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
                        errorMessage = outcome.message
                    )
                }
            }
        }
    }
}

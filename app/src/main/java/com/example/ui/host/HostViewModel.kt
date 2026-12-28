package com.example.ui.host

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.SettingsRepository
import com.example.model.HostRuntimeState
import com.example.model.HostRuntimeStatus
import com.example.model.HostServerConfig
import com.example.model.SharedFolder
import com.example.server.HostServerController
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HostUiState(
    val config: HostServerConfig = HostServerConfig(),
    val folders: List<SharedFolder> = emptyList(),
    val runtime: HostRuntimeState = HostRuntimeState()
)

class HostViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SettingsRepository(application)

    val uiState: StateFlow<HostUiState> = combine(
        repository.hostConfigFlow,
        repository.sharedFoldersFlow,
        HostServerController.state
    ) { config, folders, runtime ->
        HostUiState(config = config, folders = folders, runtime = runtime)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HostUiState()
    )

    init {
        refreshIps()
    }

    fun toggleServer() {
        val ctx = getApplication<Application>()
        val status = uiState.value.runtime.status
        if (status == HostRuntimeStatus.RUNNING || status == HostRuntimeStatus.STARTING) {
            HostServerController.stopServer(ctx)
        } else {
            HostServerController.startServer(ctx)
        }
    }

    fun refreshIps() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            HostServerController.refreshNetworkIps()
        }
    }

    fun onFolderPicked(treeUri: Uri) {
        val ctx = getApplication<Application>()
        val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(treeUri, rwFlags)
        }.onFailure {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val doc = DocumentFile.fromTreeUri(ctx, treeUri)
        val displayName = doc?.name?.takeIf { it.isNotBlank() } ?: "Carpeta"
        viewModelScope.launch {
            repository.addSharedFolder(
                SharedFolder(
                    uriString = treeUri.toString(),
                    displayName = displayName,
                    alias = displayName
                )
            )
        }
    }

    fun removeFolder(uriString: String) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.releasePersistableUriPermission(
                Uri.parse(uriString),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        viewModelScope.launch {
            repository.removeSharedFolder(uriString)
        }
    }

    fun updateConfig(config: HostServerConfig) {
        viewModelScope.launch {
            repository.updateHostConfig(config)
        }
    }

    fun regeneratePassword() {
        val current = uiState.value.config
        updateConfig(current.copy(password = repository.generatePin()))
    }
}

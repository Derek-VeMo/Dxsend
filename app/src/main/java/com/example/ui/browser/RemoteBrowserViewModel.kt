package com.example.ui.browser

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.client.FtpClientSession
import com.example.client.FtpMediaProxyServer
import com.example.model.MediaKind
import com.example.model.RemoteEntry
import com.example.model.SavedServerProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BrowserFilter(val labelEs: String) {
    ALL("Todos"),
    VIDEO("Vídeos"),
    IMAGE("Imágenes"),
    OTHER("Otros")
}

data class BrowserUiState(
    val profile: SavedServerProfile? = null,
    val currentPath: String = "/",
    val entries: List<RemoteEntry> = emptyList(),
    val filter: BrowserFilter = BrowserFilter.ALL,
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val previewImageUrl: String? = null,
    val previewImageTitle: String? = null
)

class RemoteBrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    fun openServer(profile: SavedServerProfile) {
        _uiState.value = BrowserUiState(profile = profile, currentPath = "/", isLoading = true)
        loadDirectory(profile, "/")
    }

    fun refresh() {
        val state = _uiState.value
        val profile = state.profile ?: return
        loadDirectory(profile, state.currentPath)
    }

    fun navigateToFolder(path: String) {
        val profile = _uiState.value.profile ?: return
        loadDirectory(profile, path)
    }

    fun navigateUp(): Boolean {
        val current = _uiState.value.currentPath
        if (current == "/" || current.isBlank()) return false
        val parent = current.substringBeforeLast('/', "").ifBlank { "/" }
        navigateToFolder(parent)
        return true
    }

    fun setFilter(filter: BrowserFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun buildStreamUrl(entry: RemoteEntry): String? {
        val profile = _uiState.value.profile ?: return null
        return FtpMediaProxyServer.buildStreamUrl(profile, entry.fullPath, entry.sizeBytes)
    }

    fun openImagePreview(entry: RemoteEntry) {
        val url = buildStreamUrl(entry) ?: return
        _uiState.update {
            it.copy(previewImageUrl = url, previewImageTitle = entry.name)
        }
    }

    fun closeImagePreview() {
        _uiState.update {
            it.copy(previewImageUrl = null, previewImageTitle = null)
        }
    }

    private fun loadDirectory(profile: SavedServerProfile, path: String) {
        _uiState.update {
            it.copy(
                currentPath = path,
                isLoading = true,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                FtpClientSession(profile).use { session ->
                    val conn = session.connect()
                    if (conn.isFailure) {
                        Result.failure(conn.exceptionOrNull() ?: IllegalStateException("Error de conexión"))
                    } else {
                        session.listDirectory(path)
                    }
                }
            }
            if (result.isSuccess) {
                _uiState.update {
                    it.copy(
                        entries = result.getOrDefault(emptyList()),
                        isLoading = false,
                        errorMessage = null
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.message ?: "No se pudo leer la carpeta"
                    )
                }
            }
        }
    }

    fun filteredEntries(): List<RemoteEntry> {
        val s = _uiState.value
        val q = s.searchQuery.trim()
        return s.entries.filter { entry ->
            val matchesQuery = q.isEmpty() || entry.name.contains(q, ignoreCase = true)
            val matchesFilter = when (s.filter) {
                BrowserFilter.ALL -> true
                BrowserFilter.VIDEO -> entry.isDirectory || entry.mediaType == MediaKind.VIDEO
                BrowserFilter.IMAGE -> entry.isDirectory || entry.mediaType == MediaKind.IMAGE
                BrowserFilter.OTHER -> entry.isDirectory ||
                    (entry.mediaType != MediaKind.VIDEO && entry.mediaType != MediaKind.IMAGE)
            }
            matchesQuery && matchesFilter
        }
    }
}

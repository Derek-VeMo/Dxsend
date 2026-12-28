package com.example.ui.connect

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.client.FtpClientSession
import com.example.client.LanServerScanner
import com.example.data.SettingsRepository
import com.example.model.DiscoveredServer
import com.example.model.FtpEncoding
import com.example.model.FtpMode
import com.example.model.SavedServerProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ConnectFormState(
    val host: String = "",
    val portText: String = "2121",
    val username: String = "",
    val password: String = "",
    val anonymous: Boolean = false,
    val serverName: String = "",
    val mode: FtpMode = FtpMode.PASSIVE,
    val encoding: FtpEncoding = FtpEncoding.UTF_8,
    val httpPortHint: Int? = null,
    val isScanning: Boolean = false,
    val hasScannedOnce: Boolean = false,
    val discoveredServers: List<DiscoveredServer> = emptyList(),
    val isConnecting: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class ConnectViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SettingsRepository(application)
    private val scanner = LanServerScanner(application)
    private var scanJob: Job? = null

    private val _formState = MutableStateFlow(ConnectFormState())
    val formState: StateFlow<ConnectFormState> = _formState.asStateFlow()

    val savedServers: StateFlow<List<SavedServerProfile>> = repository.savedServersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun updateHost(value: String) = _formState.update { it.copy(host = value, errorMessage = null, statusMessage = null) }
    fun updatePort(value: String) = _formState.update {
        val filtered = value.filter { ch -> ch.isDigit() }.take(5)
        it.copy(portText = filtered, errorMessage = null, statusMessage = null)
    }

    fun updateUsername(value: String) = _formState.update { it.copy(username = value, errorMessage = null) }
    fun updatePassword(value: String) = _formState.update { it.copy(password = value, errorMessage = null) }
    fun updateAnonymous(value: Boolean) = _formState.update { it.copy(anonymous = value, errorMessage = null) }
    fun updateServerName(value: String) = _formState.update { it.copy(serverName = value) }
    fun updateMode(mode: FtpMode) = _formState.update { it.copy(mode = mode) }
    fun updateEncoding(encoding: FtpEncoding) = _formState.update { it.copy(encoding = encoding) }

    fun clearForm() {
        _formState.update {
            it.copy(
                host = "",
                portText = "2121",
                username = "",
                password = "",
                anonymous = false,
                serverName = "",
                mode = FtpMode.PASSIVE,
                encoding = FtpEncoding.UTF_8,
                httpPortHint = null,
                statusMessage = null,
                errorMessage = null
            )
        }
    }

    fun applyDiscoveredServer(server: DiscoveredServer) {
        _formState.update {
            it.copy(
                host = server.host,
                portText = server.ftpPort.toString(),
                serverName = server.serviceName,
                httpPortHint = server.httpPort,
                statusMessage = null,
                errorMessage = null
            )
        }
    }

    fun applySavedProfile(profile: SavedServerProfile) {
        _formState.update {
            it.copy(
                host = profile.host,
                portText = profile.port.toString(),
                username = profile.username,
                password = profile.password,
                anonymous = profile.anonymous,
                serverName = profile.serverName,
                mode = profile.mode,
                encoding = profile.encoding,
                httpPortHint = profile.httpPort,
                statusMessage = null,
                errorMessage = null
            )
        }
    }

    fun scanNetwork() {
        scanJob?.cancel()
        _formState.update {
            it.copy(
                isScanning = true,
                hasScannedOnce = true,
                discoveredServers = emptyList(),
                statusMessage = null,
                errorMessage = null
            )
        }
        scanJob = viewModelScope.launch {
            val results = scanner.scan(durationMs = 2_800L) { partial ->
                _formState.update { it.copy(discoveredServers = partial) }
            }
            _formState.update {
                it.copy(isScanning = false, discoveredServers = results)
            }
        }
    }

    fun connectWithForm(onSuccess: (SavedServerProfile) -> Unit) {
        val s = _formState.value
        val host = s.host.trim()
        val port = s.portText.toIntOrNull()
        if (host.isEmpty()) {
            _formState.update { it.copy(errorMessage = "Ingresa la dirección IP o nubelocal.local") }
            return
        }
        if (port == null || port !in 1..65535) {
            _formState.update { it.copy(errorMessage = "Ingresa un puerto válido (1–65535)") }
            return
        }
        if (!s.anonymous && s.username.isBlank()) {
            _formState.update { it.copy(errorMessage = "Ingresa usuario o activa conexión anónima") }
            return
        }

        val profile = SavedServerProfile(
            serverName = s.serverName.trim(),
            host = host,
            port = port,
            username = s.username.trim(),
            password = s.password,
            anonymous = s.anonymous,
            mode = s.mode,
            encoding = s.encoding,
            httpPort = s.httpPortHint,
            hostname = if (host.endsWith(".local", ignoreCase = true)) host else ""
        )
        connectProfile(profile, onSuccess)
    }

    fun connectProfile(profile: SavedServerProfile, onSuccess: (SavedServerProfile) -> Unit) {
        if (_formState.value.isConnecting) return
        _formState.update {
            it.copy(
                isConnecting = true,
                errorMessage = null,
                statusMessage = "Conectando con ${profile.displayTitle()}…"
            )
        }
        viewModelScope.launch {
            // 1. Direct attempt with saved host / hostname
            val directResult = tryConnect(profile)
            if (directResult.isSuccess) {
                repository.upsertSavedServer(profile)
                _formState.update { it.copy(isConnecting = false, statusMessage = null, errorMessage = null) }
                onSuccess(profile)
                return@launch
            }

            // 2. Smart auto-rediscovery: try hostname (.local) if available, then scan LAN by serverName/port
            _formState.update {
                it.copy(
                    statusMessage = "IP cambiada o sin respuesta. Buscando ${profile.displayTitle()} en la red…"
                )
            }

            if (profile.hostname.isNotBlank() && !profile.host.equals(profile.hostname, ignoreCase = true)) {
                val hostProfile = profile.copy(host = profile.hostname)
                if (tryConnect(hostProfile).isSuccess) {
                    repository.upsertSavedServer(hostProfile)
                    _formState.update { it.copy(isConnecting = false, statusMessage = null, errorMessage = null) }
                    onSuccess(hostProfile)
                    return@launch
                }
            }

            val discovered = scanner.scan(durationMs = 2_600L) {}
            val rankedCandidates = discovered.sortedWith(
                compareByDescending<DiscoveredServer> {
                    profile.serverName.isNotBlank() && it.serviceName.equals(profile.serverName, ignoreCase = true)
                }.thenByDescending {
                    profile.serverName.isNotBlank() && it.serviceName.contains(profile.serverName, ignoreCase = true)
                }.thenByDescending {
                    it.ftpPort == profile.port
                }
            )

            for (candidate in rankedCandidates) {
                if (candidate.host == profile.host && candidate.ftpPort == profile.port) continue
                val updated = profile.copy(
                    host = candidate.host,
                    port = candidate.ftpPort,
                    serverName = profile.serverName.ifBlank { candidate.serviceName },
                    httpPort = candidate.httpPort ?: profile.httpPort
                )
                if (tryConnect(updated).isSuccess) {
                    repository.upsertSavedServer(updated)
                    _formState.update {
                        it.copy(
                            isConnecting = false,
                            host = updated.host,
                            portText = updated.port.toString(),
                            statusMessage = null,
                            errorMessage = null
                        )
                    }
                    onSuccess(updated)
                    return@launch
                }
            }

            val msg = directResult.exceptionOrNull()?.message ?: "No se pudo conectar al servidor"
            _formState.update {
                it.copy(
                    isConnecting = false,
                    statusMessage = null,
                    errorMessage = "Error de conexión: $msg (no se detectó una nueva IP activa)"
                )
            }
        }
    }

    private suspend fun tryConnect(profile: SavedServerProfile): Result<Unit> = withContext(Dispatchers.IO) {
        FtpClientSession(profile).use { session ->
            session.connect().map { Unit }
        }
    }

    fun deleteSavedServer(id: String) {
        viewModelScope.launch {
            repository.deleteSavedServer(id)
        }
    }
}

package com.example.ui.vault

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.SettingsRepository
import com.example.data.VaultManager
import com.example.model.VaultItem
import com.example.model.VaultStorageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class VaultPinMode {
    SETUP,
    CONFIRM_SETUP,
    UNLOCK,
    CHANGE_CURRENT,
    CHANGE_NEW,
    CHANGE_CONFIRM
}

data class VaultUiState(
    val isPinStatusLoaded: Boolean = false,
    val isPinConfigured: Boolean = false,
    val isUnlocked: Boolean = false,
    val pinMode: VaultPinMode = VaultPinMode.SETUP,
    val pinInput: String = "",
    val pinError: String? = null,
    val vaultShareEnabled: Boolean = true,
    val items: List<VaultItem> = emptyList(),
    val repairableCount: Int = 0,
    val storageInfo: VaultStorageInfo = VaultStorageInfo(0L, 0L, 0L, 0),
    val searchQuery: String = "",
    val isImporting: Boolean = false,
    val importStatusText: String? = null,
    val feedbackMessage: String? = null
) {
    val filteredItems: List<VaultItem>
        get() = if (searchQuery.isBlank()) {
            items
        } else {
            val q = searchQuery.trim().lowercase()
            items.filter { it.name.lowercase().contains(q) }
        }
}

class VaultViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val PIN_LENGTH = 4
    }

    private val repository = SettingsRepository(application)
    private val vaultManager = VaultManager.getInstance(application)

    private var pendingNewPin: String = ""

    private val _uiState = MutableStateFlow(VaultUiState())
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val configured = repository.vaultPinConfiguredFlow.first()
            _uiState.update {
                it.copy(
                    isPinStatusLoaded = true,
                    isPinConfigured = configured,
                    pinMode = if (configured) VaultPinMode.UNLOCK else VaultPinMode.SETUP
                )
            }
        }
        viewModelScope.launch {
            repository.vaultShareEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(vaultShareEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            vaultManager.changeVersion.collect {
                refreshFiles()
            }
        }
    }

    fun onDigit(digit: String) {
        val current = _uiState.value
        if (current.pinInput.length >= PIN_LENGTH) return
        val updated = current.pinInput + digit
        _uiState.update { it.copy(pinInput = updated, pinError = null) }
        if (updated.length == PIN_LENGTH) {
            processCompletedPin(updated)
        }
    }

    fun onBackspace() {
        _uiState.update {
            if (it.pinInput.isEmpty()) it
            else it.copy(pinInput = it.pinInput.dropLast(1), pinError = null)
        }
    }

    fun onClearPin() {
        _uiState.update { it.copy(pinInput = "", pinError = null) }
    }

    fun lockVault() {
        pendingNewPin = ""
        _uiState.update {
            it.copy(
                isUnlocked = false,
                pinMode = if (it.isPinConfigured) VaultPinMode.UNLOCK else VaultPinMode.SETUP,
                pinInput = "",
                pinError = null
            )
        }
    }

    fun startChangePin() {
        pendingNewPin = ""
        _uiState.update {
            it.copy(
                isUnlocked = false,
                pinMode = VaultPinMode.CHANGE_CURRENT,
                pinInput = "",
                pinError = null
            )
        }
    }

    fun cancelChangePin() {
        pendingNewPin = ""
        _uiState.update {
            it.copy(
                isUnlocked = true,
                pinMode = VaultPinMode.UNLOCK,
                pinInput = "",
                pinError = null
            )
        }
    }

    private fun processCompletedPin(pin: String) {
        when (_uiState.value.pinMode) {
            VaultPinMode.SETUP -> {
                pendingNewPin = pin
                _uiState.update {
                    it.copy(
                        pinMode = VaultPinMode.CONFIRM_SETUP,
                        pinInput = "",
                        pinError = null
                    )
                }
            }

            VaultPinMode.CONFIRM_SETUP -> {
                if (pin == pendingNewPin) {
                    viewModelScope.launch {
                        repository.setVaultPin(pin)
                        pendingNewPin = ""
                        refreshFiles()
                        _uiState.update {
                            it.copy(
                                isPinConfigured = true,
                                isUnlocked = true,
                                pinMode = VaultPinMode.UNLOCK,
                                pinInput = "",
                                pinError = null,
                                feedbackMessage = "PIN de la Bóveda configurado"
                            )
                        }
                    }
                } else {
                    pendingNewPin = ""
                    _uiState.update {
                        it.copy(
                            pinMode = VaultPinMode.SETUP,
                            pinInput = "",
                            pinError = "Los PIN no coinciden. Inténtalo de nuevo."
                        )
                    }
                }
            }

            VaultPinMode.UNLOCK -> {
                viewModelScope.launch {
                    val ok = repository.verifyVaultPin(pin)
                    if (ok) {
                        refreshFiles()
                        _uiState.update {
                            it.copy(
                                isUnlocked = true,
                                pinInput = "",
                                pinError = null
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                pinInput = "",
                                pinError = "PIN incorrecto"
                            )
                        }
                    }
                }
            }

            VaultPinMode.CHANGE_CURRENT -> {
                viewModelScope.launch {
                    val ok = repository.verifyVaultPin(pin)
                    if (ok) {
                        _uiState.update {
                            it.copy(
                                pinMode = VaultPinMode.CHANGE_NEW,
                                pinInput = "",
                                pinError = null
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                pinInput = "",
                                pinError = "PIN actual incorrecto"
                            )
                        }
                    }
                }
            }

            VaultPinMode.CHANGE_NEW -> {
                pendingNewPin = pin
                _uiState.update {
                    it.copy(
                        pinMode = VaultPinMode.CHANGE_CONFIRM,
                        pinInput = "",
                        pinError = null
                    )
                }
            }

            VaultPinMode.CHANGE_CONFIRM -> {
                if (pin == pendingNewPin) {
                    viewModelScope.launch {
                        repository.setVaultPin(pin)
                        pendingNewPin = ""
                        _uiState.update {
                            it.copy(
                                isUnlocked = true,
                                pinMode = VaultPinMode.UNLOCK,
                                pinInput = "",
                                pinError = null,
                                feedbackMessage = "PIN actualizado correctamente"
                            )
                        }
                    }
                } else {
                    pendingNewPin = ""
                    _uiState.update {
                        it.copy(
                            pinMode = VaultPinMode.CHANGE_NEW,
                            pinInput = "",
                            pinError = "Los PIN no coinciden"
                        )
                    }
                }
            }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setVaultShareEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setVaultShareEnabled(enabled)
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    fun refreshFiles() {
        viewModelScope.launch {
            val triple = withContext(Dispatchers.IO) {
                Triple(
                    vaultManager.listItems(),
                    vaultManager.getStorageInfo(),
                    vaultManager.countRepairableItems()
                )
            }
            _uiState.update {
                it.copy(
                    items = triple.first,
                    storageInfo = triple.second,
                    repairableCount = triple.third
                )
            }
        }
    }

    fun repairExtensions() {
        viewModelScope.launch {
            val fixed = withContext(Dispatchers.IO) {
                vaultManager.repairExtensions()
            }
            refreshFiles()
            _uiState.update {
                it.copy(
                    feedbackMessage = if (fixed > 0) {
                        "$fixed archivo(s) reparados con su extensión correcta"
                    } else {
                        "No se encontraron archivos para reparar"
                    }
                )
            }
        }
    }

    fun importUris(uris: List<Uri>, deleteOriginal: Boolean) {
        if (uris.isEmpty() || _uiState.value.isImporting) return
        _uiState.update {
            it.copy(
                isImporting = true,
                importStatusText = "Importando 1 de ${uris.size}…",
                feedbackMessage = null
            )
        }
        viewModelScope.launch {
            var successCount = 0
            var failCount = 0
            withContext(Dispatchers.IO) {
                uris.forEachIndexed { idx, uri ->
                    _uiState.update { it.copy(importStatusText = "Importando ${idx + 1} de ${uris.size}…") }
                    val res = vaultManager.importFromUri(uri, deleteOriginal = deleteOriginal)
                    if (res.isSuccess) successCount++ else failCount++
                }
            }
            refreshFiles()
            val msg = when {
                failCount == 0 -> "$successCount archivo(s) guardados en la Bóveda"
                successCount == 0 -> "No se pudieron importar los archivos seleccionados"
                else -> "$successCount importados, $failCount con error"
            }
            _uiState.update {
                it.copy(
                    isImporting = false,
                    importStatusText = null,
                    feedbackMessage = msg
                )
            }
        }
    }

    fun deleteItem(name: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                vaultManager.deleteItem(name)
            }
            refreshFiles()
            _uiState.update {
                it.copy(
                    feedbackMessage = if (ok) "Eliminado de la Bóveda" else "No se pudo eliminar"
                )
            }
        }
    }

    fun renameItem(oldName: String, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                vaultManager.renameItem(oldName, newName)
            }
            refreshFiles()
            _uiState.update {
                it.copy(
                    feedbackMessage = res.fold(
                        onSuccess = { item -> "Renombrado a ${item.name}" },
                        onFailure = { err -> err.message ?: "No se pudo renombrar" }
                    )
                )
            }
        }
    }

    fun exportItem(name: String, destUri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                vaultManager.exportItemToUri(name, destUri)
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = if (res.isSuccess) "Exportado correctamente" else "No se pudo exportar el archivo"
                )
            }
        }
    }
}

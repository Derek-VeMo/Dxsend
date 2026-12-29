package com.example.ui.vault

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.NetworkUtils
import com.example.model.MediaKind
import com.example.model.VaultItem
import com.example.ui.theme.BorderHairline
import com.example.ui.theme.CharcoalAbysmal
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnAccentInk
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextSecondary
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun VaultScreen(
    uiState: VaultUiState,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearPin: () -> Unit,
    onCancelChangePin: () -> Unit,
    onLockVault: () -> Unit,
    onStartChangePin: () -> Unit,
    onShareToggle: (Boolean) -> Unit,
    onSearchChange: (String) -> Unit,
    onImportUris: (List<Uri>, Boolean) -> Unit,
    onDeleteItem: (String) -> Unit,
    onRenameItem: (String, String) -> Unit,
    onRepairExtensions: () -> Unit,
    onExportItem: (String, Uri) -> Unit,
    onPlayItem: (VaultItem) -> Unit,
    onClearFeedback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    LaunchedEffect(uiState.feedbackMessage) {
        val msg = uiState.feedbackMessage
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            onClearFeedback()
        }
    }

    if (!uiState.isPinStatusLoaded) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
        return
    }

    if (!uiState.isUnlocked) {
        VaultPinLockContent(
            uiState = uiState,
            onDigit = onDigit,
            onBackspace = onBackspace,
            onClear = onClearPin,
            onCancelChange = onCancelChangePin,
            modifier = modifier
        )
    } else {
        VaultUnlockedContent(
            uiState = uiState,
            onLockVault = onLockVault,
            onStartChangePin = onStartChangePin,
            onShareToggle = onShareToggle,
            onSearchChange = onSearchChange,
            onImportUris = onImportUris,
            onDeleteItem = onDeleteItem,
            onRenameItem = onRenameItem,
            onRepairExtensions = onRepairExtensions,
            onExportItem = onExportItem,
            onPlayItem = onPlayItem,
            modifier = modifier
        )
    }
}

@Composable
private fun VaultPinLockContent(
    uiState: VaultUiState,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onCancelChange: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (title, subtitle) = when (uiState.pinMode) {
        VaultPinMode.SETUP -> "Crear PIN de Bóveda" to "Define un PIN numérico de 4 dígitos para proteger tus archivos privados en esta app."
        VaultPinMode.CONFIRM_SETUP -> "Confirmar PIN" to "Vuelve a escribir los 4 dígitos para guardar tu PIN."
        VaultPinMode.UNLOCK -> "Bóveda protegida" to "Introduce tu PIN de 4 dígitos para acceder."
        VaultPinMode.CHANGE_CURRENT -> "PIN actual" to "Introduce tu PIN actual para cambiarlo."
        VaultPinMode.CHANGE_NEW -> "Nuevo PIN" to "Elige el nuevo PIN de 4 dígitos."
        VaultPinMode.CHANGE_CONFIRM -> "Confirmar nuevo PIN" to "Vuelve a escribir el nuevo PIN."
    }

    val isChanging = uiState.pinMode in setOf(
        VaultPinMode.CHANGE_CURRENT,
        VaultPinMode.CHANGE_NEW,
        VaultPinMode.CHANGE_CONFIRM
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CharcoalAbysmal)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.widthIn(max = 360.dp)
        ) {
            Surface(
                color = GraphiteElevated,
                border = BorderStroke(1.dp, BorderHairline),
                shape = CircleShape,
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(26.dp))

            // 4-digit dots indicator
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(VaultViewModel.PIN_LENGTH) { idx ->
                    val filled = idx < uiState.pinInput.length
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(if (filled) Color.White else Color.Transparent)
                            .then(
                                if (!filled) Modifier.background(SlateSurface) else Modifier
                            )
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Box(modifier = Modifier.height(22.dp), contentAlignment = Alignment.Center) {
                if (uiState.pinError != null) {
                    Text(
                        text = uiState.pinError,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("C", "0", "DEL")
            )

            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        row.forEach { key ->
                            when (key) {
                                "C" -> {
                                    Surface(
                                        color = Color.Transparent,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .size(68.dp)
                                            .clip(CircleShape)
                                            .clickable { onClear() }
                                            .testTag("vault_pin_clear")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "C",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                }

                                "DEL" -> {
                                    Surface(
                                        color = Color.Transparent,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .size(68.dp)
                                            .clip(CircleShape)
                                            .clickable { onBackspace() }
                                            .testTag("vault_pin_backspace")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                                contentDescription = "Borrar dígito",
                                                tint = Color.White
                                            )
                                        }
                                    }
                                }

                                else -> {
                                    Surface(
                                        color = GraphiteElevated,
                                        border = BorderStroke(1.dp, BorderHairline),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .size(68.dp)
                                            .clip(CircleShape)
                                            .clickable { onDigit(key) }
                                            .testTag("vault_pin_digit_$key")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = key,
                                                style = MaterialTheme.typography.headlineSmall,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isChanging) {
                Spacer(modifier = Modifier.height(16.dp))
                TextButton(
                    onClick = onCancelChange,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text(stringResource(R.string.connect_cancel), color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun VaultUnlockedContent(
    uiState: VaultUiState,
    onLockVault: () -> Unit,
    onStartChangePin: () -> Unit,
    onShareToggle: (Boolean) -> Unit,
    onSearchChange: (String) -> Unit,
    onImportUris: (List<Uri>, Boolean) -> Unit,
    onDeleteItem: (String) -> Unit,
    onRenameItem: (String, String) -> Unit,
    onRepairExtensions: () -> Unit,
    onExportItem: (String, Uri) -> Unit,
    onPlayItem: (VaultItem) -> Unit,
    modifier: Modifier = Modifier
) {
    var deleteOriginalOnImport by remember { mutableStateOf(false) }
    var itemToDelete by remember { mutableStateOf<VaultItem?>(null) }
    var itemToRename by remember { mutableStateOf<VaultItem?>(null) }
    var renameText by remember { mutableStateOf("") }
    var pendingExportItem by remember { mutableStateOf<VaultItem?>(null) }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) onImportUris(uris, deleteOriginalOnImport)
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onImportUris(uris, deleteOriginalOnImport)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { destUri ->
        val item = pendingExportItem
        pendingExportItem = null
        if (destUri != null && item != null) {
            onExportItem(item.name, destUri)
        }
    }

    val dateFormatter = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
                    border = BorderStroke(1.dp, BorderHairline),
                    shape = MaterialTheme.shapes.extraLarge
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    color = Color.White,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.LockOpen,
                                            contentDescription = null,
                                            tint = OnAccentInk
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.vault_title),
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "${uiState.storageInfo.itemCount} archivos • ${NetworkUtils.formatFileSize(uiState.storageInfo.usedBytes)} usados",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        fontFamily = JetBrainsMonoFontFamily
                                    )
                                }
                            }
                            Row {
                                IconButton(
                                    onClick = onStartChangePin,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("vault_change_pin_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Key,
                                        contentDescription = "Cambiar PIN",
                                        tint = TextSecondary
                                    )
                                }
                                IconButton(
                                    onClick = onLockVault,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("vault_lock_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "Bloquear Bóveda",
                                        tint = Color.White
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Surface(
                            color = SlateSurface,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Visible en web y FTP (/Bóveda)",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "Libre: ${NetworkUtils.formatFileSize(uiState.storageInfo.freeBytes)} en el móvil",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                                Switch(
                                    checked = uiState.vaultShareEnabled,
                                    onCheckedChange = onShareToggle,
                                    modifier = Modifier.testTag("vault_share_switch")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    mediaPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                },
                                enabled = !uiState.isImporting,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = OnAccentInk
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("vault_import_media_button")
                            ) {
                                Icon(Icons.Default.PermMedia, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Vídeos/Fotos", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { documentPicker.launch(arrayOf("*/*")) },
                                enabled = !uiState.isImporting,
                                border = BorderStroke(1.dp, BorderHairline),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("vault_import_files_button")
                            ) {
                                Icon(Icons.Default.FileUpload, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Archivos", color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable { deleteOriginalOnImport = !deleteOriginalOnImport }
                        ) {
                            Checkbox(
                                checked = deleteOriginalOnImport,
                                onCheckedChange = { deleteOriginalOnImport = it }
                            )
                            Text(
                                text = "Intentar borrar el original tras importar",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }

                        if (uiState.isImporting) {
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                color = Color.White,
                                trackColor = SlateSurface,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = uiState.importStatusText ?: "Importando…",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // Repair corrupted/missing extensions banner
            if (uiState.repairableCount > 0) {
                item {
                    Surface(
                        color = GraphiteElevated,
                        border = BorderStroke(1.dp, Color.White),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Detectamos ${uiState.repairableCount} archivo(s) con extensión faltante o incorrecta (por ejemplo, vídeos .mp4).",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White
                            )
                            Button(
                                onClick = onRepairExtensions,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = OnAccentInk
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("vault_repair_extensions_button")
                            ) {
                                Text("Reparar extensiones automáticamente")
                            }
                        }
                    }
                }
            }

            // MX Player Tip Card
            item {
                Surface(
                    color = GraphiteElevated,
                    border = BorderStroke(1.dp, BorderHairline),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier
                                .size(18.dp)
                                .padding(top = 2.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Los vídeos guardados aquí son privados y no aparecen en tu galería. Para traer vídeos desde la bóveda de MX Player, sácalos una vez a una carpeta y luego impórtalos aquí.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Search bar
            item {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Buscar en la Bóveda…") },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary)
                    },
                    trailingIcon = if (uiState.searchQuery.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { onSearchChange("") },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Limpiar búsqueda", tint = TextSecondary)
                            }
                        }
                    } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_search_input")
                )
            }

            // Items list
            val visibleItems = uiState.filteredItems
            if (visibleItems.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
                        border = BorderStroke(1.dp, BorderHairline),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = if (uiState.searchQuery.isBlank()) {
                                    "Tu Bóveda está vacía. Importa vídeos o súbelos directamente desde el cliente web."
                                } else {
                                    "Sin resultados para \"${uiState.searchQuery}\""
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(visibleItems, key = { it.name }) { item ->
                    VaultItemRow(
                        item = item,
                        formattedDate = dateFormatter.format(Date(item.lastModifiedMs)),
                        onClick = { onPlayItem(item) },
                        onRename = {
                            itemToRename = item
                            renameText = item.name
                        },
                        onExport = {
                            pendingExportItem = item
                            exportLauncher.launch(item.name)
                        },
                        onDelete = { itemToDelete = item }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (itemToDelete != null) {
        val target = itemToDelete!!
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            containerColor = GraphiteElevated,
            title = { Text("Eliminar archivo", color = Color.White) },
            text = {
                Text(
                    "¿Eliminar permanentemente \"${target.name}\" de la Bóveda?",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteItem(target.name)
                        itemToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = OnAccentInk
                    )
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToDelete = null }) {
                    Text(stringResource(R.string.connect_cancel), color = TextSecondary)
                }
            }
        )
    }

    if (itemToRename != null) {
        val target = itemToRename!!
        AlertDialog(
            onDismissRequest = { itemToRename = null },
            containerColor = GraphiteElevated,
            title = { Text("Renombrar archivo", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        label = { Text("Nuevo nombre (con extensión)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_rename_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(".mp4", ".mkv", ".webm", ".jpg").forEach { ext ->
                            Surface(
                                color = SlateSurface,
                                border = BorderStroke(1.dp, BorderHairline),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable {
                                        val base = renameText.trim().let { current ->
                                            val dot = current.lastIndexOf('.')
                                            if (dot > 0) current.substring(0, dot) else current
                                        }
                                        renameText = "${base.ifBlank { "video" }}$ext"
                                    }
                            ) {
                                Text(
                                    text = ext,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameItem(target.name, renameText.trim())
                        itemToRename = null
                    },
                    enabled = renameText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = OnAccentInk
                    ),
                    modifier = Modifier.testTag("vault_rename_save_button")
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToRename = null }) {
                    Text(stringResource(R.string.connect_cancel), color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun VaultItemRow(
    item: VaultItem,
    formattedDate: String,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val icon = when (item.mediaKind) {
        MediaKind.VIDEO -> Icons.Default.Movie
        MediaKind.IMAGE -> Icons.Default.Image
        MediaKind.AUDIO -> Icons.Default.AudioFile
        else -> Icons.Default.Description
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
        border = BorderStroke(1.dp, BorderHairline),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .testTag("vault_item_${item.name}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${NetworkUtils.formatFileSize(item.sizeBytes)} • $formattedDate",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontFamily = JetBrainsMonoFontFamily
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Más opciones",
                        tint = TextSecondary
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = GraphiteElevated
                ) {
                    DropdownMenuItem(
                        text = { Text("Renombrar", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = Color.White) },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Exportar", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Download, contentDescription = null, tint = Color.White) },
                        onClick = {
                            menuExpanded = false
                            onExport()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Eliminar", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = Color.White) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

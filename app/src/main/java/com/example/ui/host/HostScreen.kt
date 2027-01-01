package com.example.ui.host

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import java.net.URLEncoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.NetworkUtils
import com.example.model.FtpEncoding
import com.example.model.FtpMode
import com.example.model.HostRuntimeStatus
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.BorderHairline
import com.example.ui.theme.CharcoalAbysmal
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CoralContainer
import com.example.ui.theme.CoralError
import com.example.ui.theme.DeepBlueContainer
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnAccentInk
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextSecondary

@Composable
fun HostScreen(
    uiState: HostUiState,
    updateState: com.example.update.UpdateUiState,
    onToggleServer: () -> Unit,
    onRefreshIps: () -> Unit,
    onFolderPicked: (android.net.Uri) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onUpdateConfig: (com.example.model.HostServerConfig) -> Unit,
    onRegeneratePassword: () -> Unit,
    onSaveGithubSettings: (String, String) -> Unit,
    onCheckForUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showQrDialog by remember { mutableStateOf(false) }
    var showConfigSection by remember { mutableStateOf(false) }
    var showPasswordPlain by remember { mutableStateOf(true) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            onFolderPicked(uri)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onToggleServer()
    }

    val isRunning = uiState.runtime.status == HostRuntimeStatus.RUNNING ||
        uiState.runtime.status == HostRuntimeStatus.STARTING

    val displayIp = uiState.runtime.primaryIp ?: "192.168.43.1"
    val hasLiveIp = uiState.runtime.primaryIp != null
    val hasHotspotIp = uiState.runtime.addresses.any { it.isHotspotCandidate }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Hero Server Control Card
            item {
                HostHeroCard(
                    uiState = uiState,
                    isRunning = isRunning,
                    hasLiveIp = hasLiveIp,
                    hasHotspotIp = hasHotspotIp,
                    onToggleClick = {
                        if (!isRunning && uiState.folders.isEmpty()) {
                            Toast.makeText(
                                context,
                                "Añade al menos una carpeta compartida primero",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        if (!isRunning && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                return@HostHeroCard
                            }
                        }
                        onToggleServer()
                    },
                    onOpenHotspotSettings = {
                        val wirelessIntent = Intent(Settings.ACTION_WIRELESS_SETTINGS)
                        val wifiIntent = Intent(Settings.ACTION_WIFI_SETTINGS)
                        runCatching { context.startActivity(wirelessIntent) }
                            .onFailure { runCatching { context.startActivity(wifiIntent) } }
                    },
                    onRefreshIps = onRefreshIps
                )
            }

            // 2. Credentials Card mirroring screenshot fields
            item {
                ConnectionCredentialsCard(
                    uiState = uiState,
                    displayIp = displayIp,
                    hasLiveIp = hasLiveIp,
                    isRunning = isRunning,
                    showPasswordPlain = showPasswordPlain,
                    onTogglePasswordVisibility = { showPasswordPlain = !showPasswordPlain },
                    onCopyValue = { label, value ->
                        copyToClipboard(context, label, value)
                    },
                    onCopySummary = {
                        val userStr = if (uiState.config.allowAnonymous) "Anónimo" else uiState.config.username
                        val passStr = if (uiState.config.allowAnonymous) "(sin contraseña)" else uiState.config.password
                        val hostLocal = "${uiState.config.localHostname}.local"
                        val summary = buildString {
                            appendLine("Servidor FTP (${uiState.config.serverName})")
                            appendLine("Nombre fijo: $hostLocal")
                            appendLine("Servidor (IP): $displayIp")
                            appendLine("Puerto: ${uiState.config.ftpPort}")
                            appendLine("Usuario: $userStr")
                            appendLine("Contraseña: $passStr")
                            appendLine("Modo: ${uiState.config.preferredMode.labelEs}")
                            appendLine("Codificación: ${uiState.config.encoding.charsetName}")
                            appendLine("Web (mDNS): http://$hostLocal:${uiState.config.httpPort}")
                            append("Web (IP): http://$displayIp:${uiState.config.httpPort}")
                        }
                        copyToClipboard(context, "Datos FTP", summary)
                    },
                    onShowQr = { showQrDialog = true }
                )
            }

            // 3. Shared Folders Section
            item {
                SharedFoldersCard(
                    folders = uiState.folders,
                    onAddFolder = { folderPicker.launch(null) },
                    onRemoveFolder = onRemoveFolder
                )
            }

            // 4. Collapsible Server Configuration
            item {
                ServerConfigCard(
                    config = uiState.config,
                    expanded = showConfigSection,
                    onToggleExpanded = { showConfigSection = !showConfigSection },
                    onUpdateConfig = onUpdateConfig,
                    onRegeneratePassword = onRegeneratePassword
                )
            }

            // 5. GitHub In-App Updates Card
            item {
                AppUpdatesCard(
                    updateState = updateState,
                    onSaveGithubSettings = onSaveGithubSettings,
                    onCheckForUpdate = onCheckForUpdate
                )
            }

            // 6. Activity Log (when running or logs exist)
            if (uiState.runtime.logs.isNotEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
                        border = BorderStroke(1.dp, BorderHairline),
                        shape = MaterialTheme.shapes.large
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Actividad reciente",
                                style = MaterialTheme.typography.titleSmall,
                                color = ElectricBlue
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            uiState.runtime.logs.take(5).forEach { logLine ->
                                Text(
                                    text = logLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showQrDialog) {
        val cfg = uiState.config
        var qrModeIsWeb by remember { mutableStateOf(true) }
        var useMdnsHost by remember { mutableStateOf(false) }

        val localHost = "${cfg.localHostname}.local"
        val targetHost = if (useMdnsHost) localHost else displayIp
        val webUrl = "http://$targetHost:${cfg.httpPort}/"
        val encodedUser = remember(cfg.username) {
            URLEncoder.encode(cfg.username, "UTF-8").replace("+", "%20")
        }
        val encodedPass = remember(cfg.password) {
            URLEncoder.encode(cfg.password, "UTF-8").replace("+", "%20")
        }
        val ftpUri = if (cfg.allowAnonymous) {
            "ftp://$targetHost:${cfg.ftpPort}/"
        } else {
            "ftp://$encodedUser:$encodedPass@$targetHost:${cfg.ftpPort}/"
        }
        val activeQrText = if (qrModeIsWeb) webUrl else ftpUri
        val qrBitmap = remember(activeQrText) { NetworkUtils.generateQrCodeBitmap(activeQrText, 640) }

        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            containerColor = GraphiteElevated,
            title = {
                Text(
                    text = "Código QR de acceso",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Web / FTP mode toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = if (qrModeIsWeb) Color.White else SlateSurface,
                            border = BorderStroke(1.dp, if (qrModeIsWeb) Color.White else BorderHairline),
                            shape = RoundedCornerShape(10.dp),
                            onClick = { qrModeIsWeb = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("qr_mode_web_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Web",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (qrModeIsWeb) OnAccentInk else Color.White
                                )
                            }
                        }
                        Surface(
                            color = if (!qrModeIsWeb) Color.White else SlateSurface,
                            border = BorderStroke(1.dp, if (!qrModeIsWeb) Color.White else BorderHairline),
                            shape = RoundedCornerShape(10.dp),
                            onClick = { qrModeIsWeb = false },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("qr_mode_ftp_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "FTP",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (!qrModeIsWeb) OnAccentInk else Color.White
                                )
                            }
                        }
                    }

                    // IP / mDNS hostname toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = if (!useMdnsHost) Color.White else SlateSurface,
                            border = BorderStroke(1.dp, BorderHairline),
                            shape = RoundedCornerShape(8.dp),
                            onClick = { useMdnsHost = false },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("qr_host_ip_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = displayIp,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = if (!useMdnsHost) OnAccentInk else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )
                            }
                        }
                        Surface(
                            color = if (useMdnsHost) Color.White else SlateSurface,
                            border = BorderStroke(1.dp, BorderHairline),
                            shape = RoundedCornerShape(8.dp),
                            onClick = { useMdnsHost = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("qr_host_mdns_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = localHost,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = if (useMdnsHost) OnAccentInk else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )
                            }
                        }
                    }

                    if (qrBitmap != null) {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Image(
                                bitmap = qrBitmap,
                                contentDescription = if (qrModeIsWeb) "Código QR Web" else "Código QR FTP",
                                modifier = Modifier
                                    .size(216.dp)
                                    .padding(14.dp)
                            )
                        }
                    }

                    Text(
                        text = activeQrText,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (qrModeIsWeb && !cfg.allowAnonymous) {
                        Surface(
                            color = SlateSurface,
                            border = BorderStroke(1.dp, BorderHairline),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Si el navegador pide acceso:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                                Text(
                                    text = "Usuario: ${cfg.username}  •  Clave: ${cfg.password}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    if (!hasLiveIp && !useMdnsHost) {
                        Text(
                            text = "Enciende el servidor o conéctate a Wi-Fi/Hotspot para obtener tu IP real.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                copyToClipboard(
                                    context,
                                    if (qrModeIsWeb) "URL Web" else "URL FTP",
                                    activeQrText
                                )
                            },
                            border = BorderStroke(1.dp, BorderHairline),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("qr_copy_url_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copiar", color = Color.White, maxLines = 1)
                        }

                        if (qrModeIsWeb) {
                            Button(
                                onClick = {
                                    runCatching {
                                        val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(webUrl))
                                        context.startActivity(browserIntent)
                                    }.onFailure {
                                        Toast.makeText(
                                            context,
                                            "No se encontró un navegador para abrir la URL",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = OnAccentInk
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("qr_open_web_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.OpenInBrowser,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Abrir web", maxLines = 1)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrDialog = false }) {
                    Text(stringResource(R.string.action_close), color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun HostHeroCard(
    uiState: HostUiState,
    isRunning: Boolean,
    hasLiveIp: Boolean,
    hasHotspotIp: Boolean,
    onToggleClick: () -> Unit,
    onOpenHotspotSettings: () -> Unit,
    onRefreshIps: () -> Unit
) {
    val badgeBg by animateColorAsState(
        targetValue = if (isRunning) EmeraldContainer else SlateSurface,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "status_bg"
    )
    val badgeFg by animateColorAsState(
        targetValue = if (isRunning) EmeraldOnline else TextSecondary,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "status_fg"
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
        border = BorderStroke(1.dp, if (isRunning) ElectricBlue.copy(alpha = 0.55f) else BorderHairline),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_network_hero),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.24f,
                modifier = Modifier
                    .matchParentSize()
                    .clip(MaterialTheme.shapes.extraLarge)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                CharcoalAbysmal.copy(alpha = 0.55f),
                                GraphiteElevated.copy(alpha = 0.94f)
                            )
                        )
                    )
            )

            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = badgeBg,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, badgeFg.copy(alpha = 0.4f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(badgeFg)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when (uiState.runtime.status) {
                                    HostRuntimeStatus.RUNNING -> stringResource(R.string.host_status_active)
                                    HostRuntimeStatus.STARTING -> stringResource(R.string.host_status_starting)
                                    else -> stringResource(R.string.host_status_stopped)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeFg,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isRunning) {
                            Surface(
                                color = DeepBlueContainer,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = "${uiState.runtime.activeConnections} conectados",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricBlue,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        IconButton(
                            onClick = onRefreshIps,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("refresh_ip_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.action_refresh),
                                tint = TextSecondary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.host_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.host_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                if (uiState.runtime.errorMessage != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        color = CoralContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiState.runtime.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = CoralError,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = onToggleClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRunning) SlateSurface else CobaltPrimary,
                        contentColor = if (isRunning) Color.White else OnAccentInk
                    ),
                    border = if (isRunning) BorderStroke(1.dp, Color.White) else null,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("toggle_server_button")
                ) {
                    Icon(
                        imageVector = if (isRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isRunning) {
                            stringResource(R.string.host_stop_server)
                        } else {
                            stringResource(R.string.host_start_server)
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                if (!hasHotspotIp || !hasLiveIp) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        color = AmberContainer.copy(alpha = 0.75f),
                        border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.35f)),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.WifiTethering,
                                    contentDescription = null,
                                    tint = AmberWarn,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (!hasLiveIp) {
                                        "Sin IP de Hotspot/Wi-Fi detectada aún"
                                    } else {
                                        "Red Wi-Fi detectada (${uiState.runtime.primaryIp})"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AmberWarn
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.host_hotspot_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onOpenHotspotSettings,
                                border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.5f)),
                                modifier = Modifier.testTag("open_hotspot_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WifiTethering,
                                    contentDescription = null,
                                    tint = AmberWarn,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.host_open_hotspot_settings),
                                    color = AmberWarn
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionCredentialsCard(
    uiState: HostUiState,
    displayIp: String,
    hasLiveIp: Boolean,
    isRunning: Boolean,
    showPasswordPlain: Boolean,
    onTogglePasswordVisibility: () -> Unit,
    onCopyValue: (String, String) -> Unit,
    onCopySummary: () -> Unit,
    onShowQr: () -> Unit
) {
    val cfg = uiState.config
    Card(
        colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
        border = BorderStroke(1.dp, BorderHairline),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.SettingsEthernet,
                        contentDescription = null,
                        tint = ElectricBlue
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.host_credentials_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
                if (isRunning) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Listo",
                        tint = EmeraldOnline,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.host_credentials_desc),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Exact fields corresponding to user's FTP screenshot
            CredentialRow(
                label = stringResource(R.string.field_server),
                value = if (hasLiveIp) displayIp else "$displayIp (típica Hotspot)",
                copyValue = displayIp,
                highlight = true,
                onCopy = { onCopyValue("Servidor IP", displayIp) }
            )
            CredentialRow(
                label = stringResource(R.string.field_port),
                value = cfg.ftpPort.toString(),
                copyValue = cfg.ftpPort.toString(),
                highlight = true,
                onCopy = { onCopyValue("Puerto", cfg.ftpPort.toString()) }
            )
            CredentialRow(
                label = stringResource(R.string.field_username),
                value = if (cfg.allowAnonymous) "anonymous (Anónimo)" else cfg.username,
                copyValue = if (cfg.allowAnonymous) "anonymous" else cfg.username,
                onCopy = {
                    onCopyValue("Usuario", if (cfg.allowAnonymous) "anonymous" else cfg.username)
                }
            )
            CredentialRow(
                label = stringResource(R.string.field_password),
                value = when {
                    cfg.allowAnonymous -> "No requerida (anónimo)"
                    showPasswordPlain -> cfg.password
                    else -> "•".repeat(cfg.password.length.coerceAtLeast(4))
                },
                copyValue = if (cfg.allowAnonymous) "" else cfg.password,
                trailingExtra = if (!cfg.allowAnonymous) {
                    {
                        IconButton(
                            onClick = onTogglePasswordVisibility,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = if (showPasswordPlain) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Mostrar u ocultar contraseña",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                } else null,
                onCopy = {
                    if (!cfg.allowAnonymous) onCopyValue("Contraseña", cfg.password)
                }
            )
            CredentialRow(
                label = stringResource(R.string.field_anonymous),
                value = if (cfg.allowAnonymous) "Activado" else "Desactivado",
                copyValue = null,
                onCopy = null
            )
            CredentialRow(
                label = stringResource(R.string.field_server_name),
                value = cfg.serverName,
                copyValue = cfg.serverName,
                onCopy = { onCopyValue("Nombre del servidor", cfg.serverName) }
            )
            CredentialRow(
                label = stringResource(R.string.field_mode),
                value = "${cfg.preferredMode.labelEs} (soporta Pasivo y Activo)",
                copyValue = null,
                onCopy = null
            )
            CredentialRow(
                label = stringResource(R.string.field_encoding),
                value = cfg.encoding.charsetName,
                copyValue = null,
                onCopy = null
            )

            HorizontalDivider(
                color = BorderHairline,
                modifier = Modifier.padding(vertical = 10.dp)
            )

            // Fixed local hostname & Web HTTP Streaming link
            val localHostUrl = "http://${cfg.localHostname}.local:${cfg.httpPort}"
            val httpUrl = "http://$displayIp:${cfg.httpPort}"
            CredentialRow(
                label = "Nombre fijo local (mDNS)",
                value = localHostUrl,
                copyValue = localHostUrl,
                highlight = true,
                onCopy = { onCopyValue("Nombre fijo local", localHostUrl) }
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Http,
                        contentDescription = null,
                        tint = ElectricBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.host_web_streaming_title),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Text(
                            text = httpUrl,
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricBlue,
                            fontFamily = JetBrainsMonoFontFamily
                        )
                        Text(
                            text = "Si tu router cambia la IP, usa ${cfg.localHostname}.local o reserva una IP fija (DHCP) en los ajustes del router Wi-Fi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
                IconButton(
                    onClick = { onCopyValue("URL Web HTTP", httpUrl) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("copy_http_url_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.action_copy),
                        tint = ElectricBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCopySummary,
                    border = BorderStroke(1.dp, BorderHairline),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("copy_summary_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.host_copy_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                FilledTonalButton(
                    onClick = onShowQr,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = DeepBlueContainer,
                        contentColor = ElectricBlue
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("show_qr_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCode2,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.host_show_qr), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun CredentialRow(
    label: String,
    value: String,
    copyValue: String?,
    highlight: Boolean = false,
    trailingExtra: (@Composable () -> Unit)? = null,
    onCopy: (() -> Unit)?
) {
    Surface(
        color = SlateSurface.copy(alpha = 0.65f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    text = value,
                    style = if (highlight) {
                        MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                    } else {
                        MaterialTheme.typography.labelMedium
                    },
                    color = if (highlight) ElectricBlue else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                trailingExtra?.invoke()
                if (onCopy != null && !copyValue.isNullOrEmpty()) {
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copiar $label",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedFoldersCard(
    folders: List<com.example.model.SharedFolder>,
    onAddFolder: () -> Unit,
    onRemoveFolder: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
        border = BorderStroke(1.dp, BorderHairline),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.host_shared_folders_title),
                    style = MaterialTheme.typography.titleLarge
                )
                FilledTonalButton(
                    onClick = onAddFolder,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = DeepBlueContainer,
                        contentColor = ElectricBlue
                    ),
                    modifier = Modifier.testTag("add_folder_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.host_add_folder))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (folders.isEmpty()) {
                Surface(
                    color = SlateSurface.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, BorderHairline),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = ElectricBlue.copy(alpha = 0.7f),
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.host_empty_folders),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    folders.forEach { folder ->
                        Surface(
                            color = SlateSurface,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = ElectricBlue
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folder.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Ruta FTP: /${folder.alias}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveFolder(folder.uriString) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("remove_folder_${folder.alias}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = stringResource(R.string.action_delete),
                                        tint = CoralError
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerConfigCard(
    config: com.example.model.HostServerConfig,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onUpdateConfig: (com.example.model.HostServerConfig) -> Unit,
    onRegeneratePassword: () -> Unit
) {
    var ftpPortText by remember(config.ftpPort) { mutableStateOf(config.ftpPort.toString()) }
    var httpPortText by remember(config.httpPort) { mutableStateOf(config.httpPort.toString()) }
    var usernameText by remember(config.username) { mutableStateOf(config.username) }
    var passwordText by remember(config.password) { mutableStateOf(config.password) }
    var serverNameText by remember(config.serverName) { mutableStateOf(config.serverName) }
    var hostnameText by remember(config.localHostname) { mutableStateOf(config.localHostname) }
    var encodingMenuExpanded by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
        border = BorderStroke(1.dp, BorderHairline),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.host_config_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Puerto FTP ${config.ftpPort} • HTTP ${config.httpPort}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                IconButton(
                    onClick = onToggleExpanded,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("toggle_server_config_button")
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Expandir configuración"
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Android reserva los puertos menores a 1024 (como el 21) para el sistema; por defecto usamos 2121.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = ftpPortText,
                            onValueChange = { raw ->
                                val clean = raw.filter { it.isDigit() }.take(5)
                                ftpPortText = clean
                                clean.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { port ->
                                    onUpdateConfig(config.copy(ftpPort = port))
                                }
                            },
                            label = { Text("Puerto FTP") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = httpPortText,
                            onValueChange = { raw ->
                                val clean = raw.filter { it.isDigit() }.take(5)
                                httpPortText = clean
                                clean.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { port ->
                                    onUpdateConfig(config.copy(httpPort = port))
                                }
                            },
                            label = { Text("Puerto HTTP") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = serverNameText,
                        onValueChange = {
                            serverNameText = it
                            onUpdateConfig(config.copy(serverName = it))
                        },
                        label = { Text(stringResource(R.string.field_server_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = hostnameText,
                        onValueChange = { raw ->
                            val clean = raw.lowercase().replace(Regex("""[^a-z0-9-]"""), "").take(32)
                            hostnameText = clean
                            if (clean.isNotBlank()) {
                                onUpdateConfig(config.copy(localHostname = clean))
                            }
                        },
                        label = { Text("Nombre fijo mDNS (.local)") },
                        supportingText = { Text("Accesible como http://${hostnameText.ifBlank { "nubelocal" }}.local:${config.httpPort}") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.field_anonymous),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Permite entrar sin usuario ni contraseña",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = config.allowAnonymous,
                            onCheckedChange = { onUpdateConfig(config.copy(allowAnonymous = it)) }
                        )
                    }

                    if (!config.allowAnonymous) {
                        OutlinedTextField(
                            value = usernameText,
                            onValueChange = {
                                usernameText = it
                                onUpdateConfig(config.copy(username = it))
                            },
                            label = { Text(stringResource(R.string.field_username)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = passwordText,
                            onValueChange = {
                                passwordText = it
                                onUpdateConfig(config.copy(password = it))
                            },
                            label = { Text(stringResource(R.string.field_password)) },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(onClick = onRegeneratePassword) {
                                    Icon(
                                        imageVector = Icons.Default.Casino,
                                        contentDescription = "Generar PIN aleatorio",
                                        tint = ElectricBlue
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "${stringResource(R.string.field_mode)}:",
                            style = MaterialTheme.typography.titleSmall
                        )
                        FtpMode.entries.forEach { mode ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = config.preferredMode == mode,
                                    onClick = { onUpdateConfig(config.copy(preferredMode = mode)) }
                                )
                                Text(mode.labelEs, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    ExposedDropdownMenuBox(
                        expanded = encodingMenuExpanded,
                        onExpandedChange = { encodingMenuExpanded = !encodingMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = config.encoding.charsetName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.field_encoding)) },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = encodingMenuExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = encodingMenuExpanded,
                            onDismissRequest = { encodingMenuExpanded = false }
                        ) {
                            FtpEncoding.entries.forEach { enc ->
                                DropdownMenuItem(
                                    text = { Text(enc.charsetName) },
                                    onClick = {
                                        onUpdateConfig(config.copy(encoding = enc))
                                        encodingMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppUpdatesCard(
    updateState: com.example.update.UpdateUiState,
    onSaveGithubSettings: (String, String) -> Unit,
    onCheckForUpdate: () -> Unit
) {
    var repoText by remember(updateState.configuredRepo) { mutableStateOf(updateState.configuredRepo) }
    var tokenText by remember(updateState.configuredToken) { mutableStateOf(updateState.configuredToken) }
    var expanded by remember { mutableStateOf(updateState.configuredRepo.isBlank()) }

    Card(
        colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
        border = BorderStroke(1.dp, BorderHairline),
        shape = MaterialTheme.shapes.large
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
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = ElectricBlue
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.update_card_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Versión instalada: ${updateState.currentVersionLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = TextSecondary
                        )
                    }
                }
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("toggle_updates_card_button")
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Expandir actualizaciones"
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Cuando subas cambios a GitHub, la app detectará automáticamente los nuevos releases y te mostrará el botón para descargar e instalar aquí mismo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    OutlinedTextField(
                        value = repoText,
                        onValueChange = { repoText = it },
                        label = { Text(stringResource(R.string.update_repo_label)) },
                        placeholder = { Text("Derek-VeMo/Dxsend") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_repo_input")
                    )

                    OutlinedTextField(
                        value = tokenText,
                        onValueChange = { tokenText = it },
                        label = { Text("Token de GitHub (opcional, solo repos privados)") },
                        placeholder = { Text("ghp_…") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_token_input")
                    )

                    if (updateState.statusMessage != null) {
                        Text(
                            text = updateState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = ElectricBlue
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onSaveGithubSettings(repoText, tokenText) },
                            border = BorderStroke(1.dp, BorderHairline),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_github_repo_button")
                        ) {
                            Text("Guardar", color = Color.White)
                        }
                        Button(
                            onClick = onCheckForUpdate,
                            enabled = !updateState.isChecking,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CobaltPrimary,
                                contentColor = OnAccentInk
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("check_updates_button")
                        ) {
                            Text(
                                text = if (updateState.isChecking) "Buscando…" else stringResource(R.string.update_check_now),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label copiado al portapapeles", Toast.LENGTH_SHORT).show()
}

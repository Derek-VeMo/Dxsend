package com.example.ui.connect

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.DiscoveredServer
import com.example.model.DiscoverySource
import com.example.model.FtpEncoding
import com.example.model.FtpMode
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(
    formState: ConnectFormState,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onAnonymousChange: (Boolean) -> Unit,
    onServerNameChange: (String) -> Unit,
    onModeChange: (FtpMode) -> Unit,
    onEncodingChange: (FtpEncoding) -> Unit,
    onScanClick: () -> Unit,
    onSelectDiscovered: (DiscoveredServer) -> Unit,
    onCancelClick: () -> Unit,
    onConnectClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var passwordVisible by remember { mutableStateOf(false) }
    var encodingExpanded by remember { mutableStateOf(false) }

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
            // Top "Redes" visual header
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
                    border = BorderStroke(1.dp, BorderHairline),
                    shape = MaterialTheme.shapes.extraLarge
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_network_hero),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = 0.28f,
                            modifier = Modifier
                                .matchParentSize()
                                .clip(MaterialTheme.shapes.extraLarge)
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            CharcoalAbysmal.copy(alpha = 0.85f),
                                            GraphiteElevated.copy(alpha = 0.75f)
                                        )
                                    )
                                )
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    color = DeepBlueContainer,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.size(46.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Lan,
                                            contentDescription = null,
                                            tint = ElectricBlue
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.connect_title),
                                        style = MaterialTheme.typography.headlineMedium
                                    )
                                    Text(
                                        text = "Conéctate al Hotspot o Wi-Fi del servidor",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onScanClick,
                                enabled = !formState.isScanning,
                                border = BorderStroke(1.dp, ElectricBlue),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("scan_network_button")
                            ) {
                                if (formState.isScanning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = ElectricBlue
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.connect_scanning), color = ElectricBlue)
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Radar,
                                        contentDescription = null,
                                        tint = ElectricBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.connect_scan), color = ElectricBlue)
                                }
                            }
                        }
                    }
                }
            }

            // Discovered servers list
            item {
                AnimatedVisibility(visible = formState.hasScannedOnce || formState.discoveredServers.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
                        border = BorderStroke(1.dp, BorderHairline),
                        shape = MaterialTheme.shapes.large
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = stringResource(R.string.connect_discovered_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = ElectricBlue
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            if (formState.discoveredServers.isEmpty()) {
                                Text(
                                    text = if (formState.isScanning) {
                                        "Buscando servidores FTP en la red local…"
                                    } else {
                                        stringResource(R.string.connect_no_discovered)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    formState.discoveredServers.forEach { srv ->
                                        Surface(
                                            color = SlateSurface,
                                            border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.35f)),
                                            shape = MaterialTheme.shapes.medium,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onSelectDiscovered(srv) }
                                                .testTag("discovered_server_${srv.host}_${srv.ftpPort}")
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Dns,
                                                    contentDescription = null,
                                                    tint = EmeraldOnline
                                                )
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = srv.serviceName,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${srv.host}:${srv.ftpPort}" +
                                                            if (srv.httpPort != null) " • HTTP :${srv.httpPort}" else "",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = JetBrainsMonoFontFamily,
                                                        color = ElectricBlue
                                                    )
                                                }
                                                Surface(
                                                    color = EmeraldContainer,
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Text(
                                                        text = if (srv.source == DiscoverySource.MDNS) "mDNS" else "LAN",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = EmeraldOnline,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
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
            }

            // "Nuevo servidor FTP" Card (matching screenshot structure cleanly)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = GraphiteElevated),
                    border = BorderStroke(1.dp, BorderHairline),
                    shape = MaterialTheme.shapes.extraLarge
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.connect_new_ftp_server),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("2121", "21").forEach { quickPort ->
                                    FilterChip(
                                        selected = formState.portText == quickPort,
                                        onClick = { onPortChange(quickPort) },
                                        label = {
                                            Text(
                                                text = ":$quickPort",
                                                fontFamily = JetBrainsMonoFontFamily
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = DeepBlueContainer,
                                            selectedLabelColor = ElectricBlue
                                        )
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = formState.host,
                            onValueChange = onHostChange,
                            label = { Text(stringResource(R.string.field_server)) },
                            placeholder = { Text("nubelocal.local o 192.168.43.1") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("connect_host_input")
                        )

                        OutlinedTextField(
                            value = formState.portText,
                            onValueChange = onPortChange,
                            label = { Text(stringResource(R.string.field_port)) },
                            placeholder = { Text("2121") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("connect_port_input")
                        )

                        OutlinedTextField(
                            value = formState.username,
                            onValueChange = onUsernameChange,
                            enabled = !formState.anonymous,
                            label = { Text(stringResource(R.string.field_username)) },
                            placeholder = { Text("nube") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("connect_username_input")
                        )

                        OutlinedTextField(
                            value = formState.password,
                            onValueChange = onPasswordChange,
                            enabled = !formState.anonymous,
                            label = { Text(stringResource(R.string.field_password)) },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Mostrar contraseña"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("connect_password_input")
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onAnonymousChange(!formState.anonymous) }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = formState.anonymous,
                                onCheckedChange = onAnonymousChange,
                                modifier = Modifier.testTag("connect_anonymous_checkbox")
                            )
                            Text(
                                text = stringResource(R.string.field_anonymous),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }

                        OutlinedTextField(
                            value = formState.serverName,
                            onValueChange = onServerNameChange,
                            label = { Text(stringResource(R.string.field_server_name)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("connect_server_name_input")
                        )

                        // Mode Active / Passive
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.field_mode),
                                style = MaterialTheme.typography.titleSmall,
                                color = TextSecondary
                            )
                            FtpMode.entries.forEach { mode ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(MaterialTheme.shapes.small)
                                        .clickable { onModeChange(mode) }
                                        .padding(end = 8.dp)
                                ) {
                                    RadioButton(
                                        selected = formState.mode == mode,
                                        onClick = { onModeChange(mode) }
                                    )
                                    Text(text = mode.labelEs, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }

                        // Encoding dropdown
                        ExposedDropdownMenuBox(
                            expanded = encodingExpanded,
                            onExpandedChange = { encodingExpanded = !encodingExpanded }
                        ) {
                            OutlinedTextField(
                                value = formState.encoding.charsetName,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.field_encoding)) },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = encodingExpanded)
                                },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = encodingExpanded,
                                onDismissRequest = { encodingExpanded = false }
                            ) {
                                FtpEncoding.entries.forEach { enc ->
                                    DropdownMenuItem(
                                        text = { Text(enc.charsetName) },
                                        onClick = {
                                            onEncodingChange(enc)
                                            encodingExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        if (formState.statusMessage != null) {
                            Surface(
                                color = DeepBlueContainer,
                                border = BorderStroke(1.dp, BorderHairline),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = formState.statusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ElectricBlue,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        if (formState.errorMessage != null) {
                            Surface(
                                color = CoralContainer,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = formState.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CoralError,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = onCancelClick,
                                enabled = !formState.isConnecting,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("connect_cancel_button")
                            ) {
                                Text(stringResource(R.string.connect_cancel), color = TextSecondary)
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Button(
                                onClick = onConnectClick,
                                enabled = !formState.isConnecting,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CobaltPrimary,
                                    contentColor = OnAccentInk
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("connect_submit_button")
                            ) {
                                if (formState.isConnecting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = OnAccentInk
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(stringResource(R.string.connect_action))
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

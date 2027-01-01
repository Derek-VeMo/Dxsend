package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.model.MediaKind
import com.example.ui.browser.RemoteBrowserScreen
import com.example.ui.browser.RemoteBrowserViewModel
import com.example.ui.connect.ConnectScreen
import com.example.ui.connect.ConnectViewModel
import com.example.ui.host.HostScreen
import com.example.ui.host.HostViewModel
import com.example.ui.player.PlayerQueueItem
import com.example.ui.player.VideoPlayerScreen
import com.example.ui.saved.SavedServersScreen
import com.example.ui.theme.CharcoalAbysmal
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.NubeLocalTheme
import com.example.ui.theme.OnAccentInk
import com.example.ui.theme.TextSecondary
import com.example.ui.vault.VaultScreen
import com.example.ui.vault.VaultViewModel
import com.example.update.UpdateAvailableDialog
import com.example.update.UpdateViewModel
import java.io.File

private object Routes {
    const val HOST = "host"
    const val VAULT = "vault"
    const val CONNECT = "connect"
    const val SAVED = "saved"
    const val BROWSER = "browser"
    const val PLAYER = "player"
}

private data class TopTabItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NubeLocalTheme {
                NubeLocalApp()
            }
        }
    }
}

@Composable
fun NubeLocalApp() {
    val context = LocalContext.current
    val navController = rememberNavController()
    val hostViewModel: HostViewModel = viewModel()
    val vaultViewModel: VaultViewModel = viewModel()
    val connectViewModel: ConnectViewModel = viewModel()
    val browserViewModel: RemoteBrowserViewModel = viewModel()
    val updateViewModel: UpdateViewModel = viewModel()

    val hostUiState by hostViewModel.uiState.collectAsStateWithLifecycle()
    val vaultUiState by vaultViewModel.uiState.collectAsStateWithLifecycle()
    val connectFormState by connectViewModel.formState.collectAsStateWithLifecycle()
    val savedServers by connectViewModel.savedServers.collectAsStateWithLifecycle()
    val browserUiState by browserViewModel.uiState.collectAsStateWithLifecycle()
    val updateUiState by updateViewModel.uiState.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> updateViewModel.onAppResumed()
                Lifecycle.Event.ON_STOP -> vaultViewModel.lockVault()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var activeVideoTitle by remember { mutableStateOf("") }
    var activeVideoUrl by remember { mutableStateOf("") }
    var activePlaylist by remember { mutableStateOf<List<PlayerQueueItem>>(emptyList()) }
    var activePlaylistIndex by remember { mutableIntStateOf(0) }

    val topTabs = remember {
        listOf(
            TopTabItem(
                route = Routes.HOST,
                labelRes = R.string.nav_server,
                selectedIcon = Icons.Filled.CloudUpload,
                unselectedIcon = Icons.Outlined.CloudUpload,
                testTag = "nav_tab_server"
            ),
            TopTabItem(
                route = Routes.VAULT,
                labelRes = R.string.nav_vault,
                selectedIcon = Icons.Filled.Lock,
                unselectedIcon = Icons.Outlined.Lock,
                testTag = "nav_tab_vault"
            ),
            TopTabItem(
                route = Routes.CONNECT,
                labelRes = R.string.nav_connect,
                selectedIcon = Icons.Filled.Lan,
                unselectedIcon = Icons.Outlined.Lan,
                testTag = "nav_tab_connect"
            ),
            TopTabItem(
                route = Routes.SAVED,
                labelRes = R.string.nav_saved,
                selectedIcon = Icons.Filled.Bookmarks,
                unselectedIcon = Icons.Outlined.Bookmarks,
                testTag = "nav_tab_saved"
            )
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val showTopLevelNav = currentDestination?.route in setOf(Routes.HOST, Routes.VAULT, Routes.CONNECT, Routes.SAVED)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = CharcoalAbysmal,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showTopLevelNav && !useRail) {
                    NavigationBar(
                        containerColor = GraphiteElevated,
                        tonalElevation = 0.dp
                    ) {
                        topTabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = OnAccentInk,
                                    selectedTextColor = ElectricBlue,
                                    indicatorColor = Color.White,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showTopLevelNav && useRail) {
                    NavigationRail(
                        containerColor = GraphiteElevated
                    ) {
                        topTabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = OnAccentInk,
                                    selectedTextColor = ElectricBlue,
                                    indicatorColor = Color.White,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = Routes.HOST,
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable(Routes.HOST) {
                        HostScreen(
                            uiState = hostUiState,
                            updateState = updateUiState,
                            onToggleServer = hostViewModel::toggleServer,
                            onRefreshIps = hostViewModel::refreshIps,
                            onFolderPicked = hostViewModel::onFolderPicked,
                            onRemoveFolder = hostViewModel::removeFolder,
                            onUpdateConfig = hostViewModel::updateConfig,
                            onRegeneratePassword = hostViewModel::regeneratePassword,
                            onSaveGithubSettings = updateViewModel::saveGithubSettings,
                            onCheckForUpdate = { updateViewModel.checkUpdates(manual = true) },
                            modifier = Modifier.statusBarsPadding()
                        )
                    }

                    composable(Routes.VAULT) {
                        VaultScreen(
                            uiState = vaultUiState,
                            onDigit = vaultViewModel::onDigit,
                            onBackspace = vaultViewModel::onBackspace,
                            onClearPin = vaultViewModel::onClearPin,
                            onCancelChangePin = vaultViewModel::cancelChangePin,
                            onLockVault = vaultViewModel::lockVault,
                            onStartChangePin = vaultViewModel::startChangePin,
                            onShareToggle = vaultViewModel::setVaultShareEnabled,
                            onSearchChange = vaultViewModel::setSearchQuery,
                            onImportUris = vaultViewModel::importUris,
                            onDeleteItem = vaultViewModel::deleteItem,
                            onRenameItem = vaultViewModel::renameItem,
                            onRepairExtensions = vaultViewModel::repairExtensions,
                            onExportItem = vaultViewModel::exportItem,
                            onPlayItem = { item ->
                                if (item.mediaKind == MediaKind.VIDEO || item.mediaKind == MediaKind.AUDIO) {
                                    val playable = vaultUiState.filteredItems.filter {
                                        it.mediaKind == MediaKind.VIDEO || it.mediaKind == MediaKind.AUDIO
                                    }
                                    activePlaylist = playable.map { v ->
                                        PlayerQueueItem(
                                            title = v.name,
                                            streamUrl = Uri.fromFile(File(v.absolutePath)).toString(),
                                            subtitle = com.example.data.NetworkUtils.formatFileSize(v.sizeBytes)
                                        )
                                    }
                                    val idx = playable.indexOfFirst { it.name == item.name }.coerceAtLeast(0)
                                    activePlaylistIndex = idx
                                    activeVideoTitle = item.name
                                    activeVideoUrl = Uri.fromFile(File(item.absolutePath)).toString()
                                    navController.navigate(Routes.PLAYER)
                                } else {
                                    runCatching {
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            File(item.absolutePath)
                                        )
                                        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, item.mimeType)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(viewIntent)
                                    }.onFailure {
                                        Toast.makeText(
                                            context,
                                            "No hay una app para abrir este tipo de archivo",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            onClearFeedback = vaultViewModel::clearFeedback,
                            modifier = Modifier.statusBarsPadding()
                        )
                    }

                    composable(Routes.CONNECT) {
                        ConnectScreen(
                            formState = connectFormState,
                            onHostChange = connectViewModel::updateHost,
                            onPortChange = connectViewModel::updatePort,
                            onUsernameChange = connectViewModel::updateUsername,
                            onPasswordChange = connectViewModel::updatePassword,
                            onAnonymousChange = connectViewModel::updateAnonymous,
                            onServerNameChange = connectViewModel::updateServerName,
                            onModeChange = connectViewModel::updateMode,
                            onEncodingChange = connectViewModel::updateEncoding,
                            onScanClick = connectViewModel::scanNetwork,
                            onSelectDiscovered = connectViewModel::applyDiscoveredServer,
                            onCancelClick = connectViewModel::clearForm,
                            onConnectClick = {
                                connectViewModel.connectWithForm { profile ->
                                    browserViewModel.openServer(profile)
                                    navController.navigate(Routes.BROWSER)
                                }
                            },
                            modifier = Modifier.statusBarsPadding()
                        )
                    }

                    composable(Routes.SAVED) {
                        SavedServersScreen(
                            servers = savedServers,
                            isConnecting = connectFormState.isConnecting,
                            statusMessage = connectFormState.statusMessage,
                            errorMessage = connectFormState.errorMessage,
                            onConnectClick = { profile ->
                                connectViewModel.connectProfile(profile) { connected ->
                                    browserViewModel.openServer(connected)
                                    navController.navigate(Routes.BROWSER)
                                }
                            },
                            onEditClick = { profile ->
                                connectViewModel.applySavedProfile(profile)
                                navController.navigate(Routes.CONNECT) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onDeleteClick = connectViewModel::deleteSavedServer,
                            modifier = Modifier.statusBarsPadding()
                        )
                    }

                    composable(Routes.BROWSER) {
                        val filtered = remember(
                            browserUiState.entries,
                            browserUiState.filter,
                            browserUiState.searchQuery
                        ) {
                            browserViewModel.filteredEntries()
                        }
                        RemoteBrowserScreen(
                            uiState = browserUiState,
                            filteredEntries = filtered,
                            onBackPressed = { navController.popBackStack() },
                            onNavigateUp = browserViewModel::navigateUp,
                            onRefresh = browserViewModel::refresh,
                            onFilterChange = browserViewModel::setFilter,
                            onSearchChange = browserViewModel::setSearchQuery,
                            onEntryClick = { entry ->
                                when {
                                    entry.isDirectory -> browserViewModel.navigateToFolder(entry.fullPath)
                                    entry.mediaType == MediaKind.VIDEO || entry.mediaType == MediaKind.AUDIO -> {
                                        val playable = filtered.filter {
                                            !it.isDirectory && (it.mediaType == MediaKind.VIDEO || it.mediaType == MediaKind.AUDIO)
                                        }
                                        val queue = playable.mapNotNull { candidate ->
                                            val candidateUrl = browserViewModel.buildStreamUrl(candidate) ?: return@mapNotNull null
                                            candidate to PlayerQueueItem(
                                                title = candidate.name,
                                                streamUrl = candidateUrl,
                                                subtitle = com.example.data.NetworkUtils.formatFileSize(candidate.sizeBytes)
                                            )
                                        }
                                        val url = browserViewModel.buildStreamUrl(entry)
                                        if (url != null) {
                                            activePlaylist = queue.map { it.second }
                                            activePlaylistIndex = queue.indexOfFirst { it.first.fullPath == entry.fullPath }.coerceAtLeast(0)
                                            activeVideoTitle = entry.name
                                            activeVideoUrl = url
                                            navController.navigate(Routes.PLAYER)
                                        }
                                    }
                                    entry.mediaType == MediaKind.IMAGE -> {
                                        browserViewModel.openImagePreview(entry)
                                    }
                                    else -> {
                                        val url = browserViewModel.buildStreamUrl(entry)
                                        if (url != null) {
                                            activePlaylist = listOf(
                                                PlayerQueueItem(
                                                    title = entry.name,
                                                    streamUrl = url,
                                                    subtitle = com.example.data.NetworkUtils.formatFileSize(entry.sizeBytes)
                                                )
                                            )
                                            activePlaylistIndex = 0
                                            activeVideoTitle = entry.name
                                            activeVideoUrl = url
                                            navController.navigate(Routes.PLAYER)
                                        }
                                    }
                                }
                            },
                            onCloseImagePreview = browserViewModel::closeImagePreview
                        )
                    }

                    composable(Routes.PLAYER) {
                        VideoPlayerScreen(
                            title = activeVideoTitle,
                            streamUrl = activeVideoUrl,
                            playlist = activePlaylist,
                            initialIndex = activePlaylistIndex,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }

        if (updateUiState.showUpdateDialog && updateUiState.availableUpdate != null) {
            UpdateAvailableDialog(
                state = updateUiState,
                onDownloadAndInstall = updateViewModel::startDownloadAndInstall,
                onOpenPermissionSettings = updateViewModel::openInstallPermissionSettings,
                onSaveApkToDownloads = updateViewModel::saveMismatchApkToDownloads,
                onOpenAppInfo = updateViewModel::openAppInfoSettings,
                onDismiss = updateViewModel::dismissDialog
            )
        }
    }
}

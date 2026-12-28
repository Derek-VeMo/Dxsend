package com.example.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.NetworkUtils
import com.example.data.SettingsRepository
import com.example.model.HostRuntimeState
import com.example.model.HostRuntimeStatus
import com.example.model.HostServerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object HostServerController {
    private val _state = MutableStateFlow(HostRuntimeState())
    val state: StateFlow<HostRuntimeState> = _state.asStateFlow()

    internal fun updateState(transform: (HostRuntimeState) -> HostRuntimeState) {
        _state.update(transform)
    }

    internal fun appendLog(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        _state.update { current ->
            val updated = (listOf("[$time] $message") + current.logs).take(25)
            current.copy(logs = updated)
        }
    }

    fun startServer(context: Context) {
        val intent = Intent(context, LocalShareForegroundService::class.java).apply {
            action = LocalShareForegroundService.ACTION_START
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopServer(context: Context) {
        val intent = Intent(context, LocalShareForegroundService::class.java).apply {
            action = LocalShareForegroundService.ACTION_STOP
        }
        context.startService(intent)
    }

    fun refreshNetworkIps() {
        val addrs = NetworkUtils.getLocalIpv4Addresses()
        _state.update { it.copy(addresses = addrs, primaryIp = addrs.firstOrNull()?.ip) }
    }
}

class LocalShareForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_HOST"
        const val ACTION_STOP = "com.example.action.STOP_HOST"
        private const val CHANNEL_ID = "nubelocal_host_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: SettingsRepository
    private lateinit var vfs: SafVirtualFileSystem
    private lateinit var thumbnailManager: ThumbnailManager
    private lateinit var mdnsResponder: MdnsHostnameResponder
    private lateinit var ftpServer: EmbeddedFtpServer
    private lateinit var httpServer: EmbeddedHttpServer

    private var configJob: Job? = null
    private var foldersJob: Job? = null
    private var ipMonitorJob: Job? = null

    private var nsdManager: NsdManager? = null
    private var ftpRegListener: NsdManager.RegistrationListener? = null
    private var httpRegListener: NsdManager.RegistrationListener? = null

    override fun onCreate() {
        super.onCreate()
        repository = SettingsRepository(applicationContext)
        vfs = SafVirtualFileSystem(applicationContext)
        thumbnailManager = ThumbnailManager(applicationContext)
        mdnsResponder = MdnsHostnameResponder(
            context = applicationContext,
            onLog = { msg -> HostServerController.appendLog(msg) }
        )
        ftpServer = EmbeddedFtpServer(
            vfs = vfs,
            onConnectionCountChanged = { count ->
                HostServerController.updateState { it.copy(activeConnections = count) }
            },
            onLog = { msg -> HostServerController.appendLog(msg) }
        )
        httpServer = EmbeddedHttpServer(
            vfs = vfs,
            thumbnailManager = thumbnailManager,
            onLog = { msg -> HostServerController.appendLog(msg) }
        )
        nsdManager = getSystemService(Context.NSD_SERVICE) as? NsdManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAll()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                startForeground(NOTIFICATION_ID, buildNotification("Iniciando servidor local…"))
                startAll()
                return START_STICKY
            }
        }
    }

    private fun startAll() {
        HostServerController.updateState {
            it.copy(status = HostRuntimeStatus.STARTING, errorMessage = null)
        }

        serviceScope.launch {
            try {
                val initialFolders = repository.sharedFoldersFlow.first()
                vfs.updateFolders(initialFolders)

                val initialConfig = repository.hostConfigFlow.first()
                vfs.updateVaultShareEnabled(initialConfig.vaultShareEnabled)
                ftpServer.start(serviceScope, initialConfig)
                httpServer.start(serviceScope, initialConfig)

                val addresses = NetworkUtils.getLocalIpv4Addresses()
                val primaryIp = addresses.firstOrNull()?.ip

                mdnsResponder.start(serviceScope, initialConfig.localHostname, primaryIp)

                HostServerController.updateState {
                    it.copy(
                        status = HostRuntimeStatus.RUNNING,
                        primaryIp = primaryIp,
                        addresses = addresses,
                        ftpPort = initialConfig.ftpPort,
                        httpPort = initialConfig.httpPort,
                        localHostname = "${initialConfig.localHostname}.local",
                        mdnsActive = mdnsResponder.isActiveResponder,
                        errorMessage = null
                    )
                }
                HostServerController.appendLog(
                    "Servidor activo (${primaryIp ?: "Sin IP"}:${initialConfig.ftpPort}) • ${initialConfig.localHostname}.local"
                )

                updateNotification(
                    "Activo en ${initialConfig.localHostname}.local (${primaryIp ?: "red local"})"
                )

                registerNsdServices(initialConfig)
                observeLiveUpdates()
                startIpWatcher(initialConfig)
            } catch (e: Exception) {
                HostServerController.updateState {
                    it.copy(
                        status = HostRuntimeStatus.ERROR,
                        errorMessage = "No se pudo iniciar en el puerto configurado: ${e.message}"
                    )
                }
                HostServerController.appendLog("Error: ${e.message}")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun observeLiveUpdates() {
        foldersJob?.cancel()
        foldersJob = serviceScope.launch {
            repository.sharedFoldersFlow.collect { folders ->
                vfs.updateFolders(folders)
            }
        }

        configJob?.cancel()
        configJob = serviceScope.launch {
            var lastFtpPort = HostServerController.state.value.ftpPort
            var lastHttpPort = HostServerController.state.value.httpPort
            repository.hostConfigFlow.collect { cfg ->
                vfs.updateVaultShareEnabled(cfg.vaultShareEnabled)
                ftpServer.updateConfig(cfg)
                httpServer.updateConfig(cfg)
                mdnsResponder.updateTarget(cfg.localHostname, HostServerController.state.value.primaryIp)
                HostServerController.updateState {
                    it.copy(
                        localHostname = "${cfg.localHostname}.local",
                        mdnsActive = mdnsResponder.isActiveResponder
                    )
                }
                if (cfg.ftpPort != lastFtpPort || cfg.httpPort != lastHttpPort) {
                    lastFtpPort = cfg.ftpPort
                    lastHttpPort = cfg.httpPort
                    runCatching {
                        ftpServer.start(serviceScope, cfg)
                        httpServer.start(serviceScope, cfg)
                        unregisterNsdServices()
                        registerNsdServices(cfg)
                        HostServerController.updateState {
                            it.copy(ftpPort = cfg.ftpPort, httpPort = cfg.httpPort)
                        }
                    }
                }
            }
        }
    }

    private fun startIpWatcher(initialConfig: HostServerConfig) {
        ipMonitorJob?.cancel()
        ipMonitorJob = serviceScope.launch {
            var prevPrimary = HostServerController.state.value.primaryIp
            while (isActive) {
                delay(4_000)
                val addrs = NetworkUtils.getLocalIpv4Addresses()
                val newPrimary = addrs.firstOrNull()?.ip
                HostServerController.updateState {
                    it.copy(addresses = addrs, primaryIp = newPrimary)
                }
                if (newPrimary != prevPrimary) {
                    prevPrimary = newPrimary
                    val cfg = HostServerController.state.value
                    mdnsResponder.updateTarget(cfg.localHostname.removeSuffix(".local"), newPrimary)
                    updateNotification(
                        "Activo en ${cfg.localHostname} (${newPrimary ?: "red local"})"
                    )
                }
            }
        }
    }

    private fun registerNsdServices(config: HostServerConfig) {
        unregisterNsdServices()
        val mgr = nsdManager ?: return

        val ftpInfo = NsdServiceInfo().apply {
            serviceName = config.serverName.ifBlank { "NubeLocal" }
            serviceType = "_ftp._tcp."
            port = config.ftpPort
        }
        val ftpListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        ftpRegListener = ftpListener
        runCatching { mgr.registerService(ftpInfo, NsdManager.PROTOCOL_DNS_SD, ftpListener) }

        val httpInfo = NsdServiceInfo().apply {
            serviceName = "${config.serverName.ifBlank { "NubeLocal" }}-Web"
            serviceType = "_http._tcp."
            port = config.httpPort
        }
        val httpListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        httpRegListener = httpListener
        runCatching { mgr.registerService(httpInfo, NsdManager.PROTOCOL_DNS_SD, httpListener) }
    }

    private fun unregisterNsdServices() {
        val mgr = nsdManager ?: return
        ftpRegListener?.let { runCatching { mgr.unregisterService(it) } }
        httpRegListener?.let { runCatching { mgr.unregisterService(it) } }
        ftpRegListener = null
        httpRegListener = null
    }

    private fun stopAll() {
        configJob?.cancel()
        foldersJob?.cancel()
        ipMonitorJob?.cancel()
        unregisterNsdServices()
        mdnsResponder.stop()
        ftpServer.stop()
        httpServer.stop()
        HostServerController.updateState {
            it.copy(status = HostRuntimeStatus.STOPPED, activeConnections = 0)
        }
        HostServerController.appendLog("Servidor detenido")
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        stopAll()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Servidor Local NubeLocal",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Mantiene activo el servidor FTP y streaming HTTP en red local"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LocalShareForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_nubelocal)
            .setContentTitle("NubeLocal — Servidor en red local")
            .setContentText(contentText)
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(0, "Detener", stopPending)
            .build()
    }

    private fun updateNotification(contentText: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification(contentText))
    }
}

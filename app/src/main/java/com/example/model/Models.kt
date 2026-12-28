package com.example.model

import java.util.UUID

enum class FtpMode(val labelEs: String) {
    PASSIVE("Pasivo"),
    ACTIVE("Activo")
}

enum class FtpEncoding(val charsetName: String) {
    UTF_8("UTF-8"),
    ISO_8859_1("ISO-8859-1")
}

enum class HostRuntimeStatus {
    STOPPED,
    STARTING,
    RUNNING,
    ERROR
}

enum class MediaKind {
    FOLDER,
    VIDEO,
    IMAGE,
    AUDIO,
    DOCUMENT,
    OTHER
}

enum class DiscoverySource {
    MDNS,
    GATEWAY_PROBE
}

data class SharedFolder(
    val uriString: String,
    val displayName: String,
    val alias: String
)

data class NetworkAddressInfo(
    val ip: String,
    val interfaceName: String,
    val isHotspotCandidate: Boolean
)

data class HostServerConfig(
    val ftpPort: Int = 2121,
    val httpPort: Int = 8080,
    val username: String = "nube",
    val password: String = "4829",
    val allowAnonymous: Boolean = false,
    val serverName: String = "NubeLocal",
    val preferredMode: FtpMode = FtpMode.PASSIVE,
    val encoding: FtpEncoding = FtpEncoding.UTF_8,
    val localHostname: String = "nubelocal",
    val vaultShareEnabled: Boolean = true
)

data class HostRuntimeState(
    val status: HostRuntimeStatus = HostRuntimeStatus.STOPPED,
    val primaryIp: String? = null,
    val addresses: List<NetworkAddressInfo> = emptyList(),
    val activeConnections: Int = 0,
    val logs: List<String> = emptyList(),
    val errorMessage: String? = null,
    val ftpPort: Int = 2121,
    val httpPort: Int = 8080,
    val localHostname: String = "nubelocal.local",
    val mdnsActive: Boolean = false
)

data class SavedServerProfile(
    val id: String = UUID.randomUUID().toString(),
    val serverName: String = "",
    val host: String = "",
    val port: Int = 2121,
    val username: String = "",
    val password: String = "",
    val anonymous: Boolean = false,
    val mode: FtpMode = FtpMode.PASSIVE,
    val encoding: FtpEncoding = FtpEncoding.UTF_8,
    val httpPort: Int? = null,
    val lastConnectedEpochMs: Long = 0L,
    val hostname: String = ""
) {
    fun displayTitle(): String = serverName.ifBlank { "$host:$port" }
}

data class DiscoveredServer(
    val serviceName: String,
    val host: String,
    val ftpPort: Int,
    val httpPort: Int? = null,
    val source: DiscoverySource
)

data class RemoteEntry(
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedLabel: String,
    val mediaType: MediaKind
)

data class VaultItem(
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String,
    val mediaKind: MediaKind,
    val absolutePath: String
)

data class VaultStorageInfo(
    val usedBytes: Long,
    val freeBytes: Long,
    val totalBytes: Long,
    val itemCount: Int
)

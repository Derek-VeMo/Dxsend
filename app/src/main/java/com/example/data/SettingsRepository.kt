package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.model.FtpEncoding
import com.example.model.FtpMode
import com.example.model.HostServerConfig
import com.example.model.SavedServerProfile
import com.example.model.SharedFolder
import com.example.update.GitHubUpdateManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

private val Context.nubeDataStore: DataStore<Preferences> by preferencesDataStore(name = "nubelocal_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val FTP_PORT = intPreferencesKey("host_ftp_port")
        val HTTP_PORT = intPreferencesKey("host_http_port")
        val USERNAME = stringPreferencesKey("host_username")
        val PASSWORD = stringPreferencesKey("host_password")
        val ALLOW_ANONYMOUS = booleanPreferencesKey("host_allow_anonymous")
        val SERVER_NAME = stringPreferencesKey("host_server_name")
        val PREFERRED_MODE = stringPreferencesKey("host_preferred_mode")
        val ENCODING = stringPreferencesKey("host_encoding")
        val LOCAL_HOSTNAME = stringPreferencesKey("host_local_hostname")
        val VAULT_SHARE_ENABLED = booleanPreferencesKey("vault_share_enabled")
        val VAULT_PIN_HASH = stringPreferencesKey("vault_pin_hash")
        val VAULT_PIN_SALT = stringPreferencesKey("vault_pin_salt")
        val SHARED_FOLDERS_JSON = stringPreferencesKey("shared_folders_json")
        val SAVED_SERVERS_JSON = stringPreferencesKey("saved_servers_json")
        val GITHUB_REPO = stringPreferencesKey("github_repo_slug")
        val GITHUB_TOKEN = stringPreferencesKey("github_api_token")
    }

    val hostConfigFlow: Flow<HostServerConfig> = context.nubeDataStore.data.map { prefs ->
        HostServerConfig(
            ftpPort = prefs[Keys.FTP_PORT] ?: 2121,
            httpPort = prefs[Keys.HTTP_PORT] ?: 8080,
            username = prefs[Keys.USERNAME] ?: "nube",
            password = prefs[Keys.PASSWORD] ?: "4829",
            allowAnonymous = prefs[Keys.ALLOW_ANONYMOUS] ?: false,
            serverName = prefs[Keys.SERVER_NAME] ?: "NubeLocal",
            preferredMode = runCatching {
                FtpMode.valueOf(prefs[Keys.PREFERRED_MODE] ?: FtpMode.PASSIVE.name)
            }.getOrDefault(FtpMode.PASSIVE),
            encoding = runCatching {
                FtpEncoding.valueOf(prefs[Keys.ENCODING] ?: FtpEncoding.UTF_8.name)
            }.getOrDefault(FtpEncoding.UTF_8),
            localHostname = sanitizeHostname(prefs[Keys.LOCAL_HOSTNAME] ?: "nubelocal"),
            vaultShareEnabled = prefs[Keys.VAULT_SHARE_ENABLED] ?: true
        )
    }

    val sharedFoldersFlow: Flow<List<SharedFolder>> = context.nubeDataStore.data.map { prefs ->
        parseSharedFolders(prefs[Keys.SHARED_FOLDERS_JSON] ?: "[]")
    }

    val savedServersFlow: Flow<List<SavedServerProfile>> = context.nubeDataStore.data.map { prefs ->
        parseSavedServers(prefs[Keys.SAVED_SERVERS_JSON] ?: "[]")
            .sortedByDescending { it.lastConnectedEpochMs }
    }

    val githubRepoFlow: Flow<String> = context.nubeDataStore.data.map { prefs ->
        val stored = prefs[Keys.GITHUB_REPO]?.trim().orEmpty()
        when {
            stored.isNotEmpty() -> stored
            BuildConfig.GITHUB_REPO.isNotBlank() -> GitHubUpdateManager.normalizeRepo(BuildConfig.GITHUB_REPO)
            else -> "Derek-VeMo/Dxsend"
        }
    }

    val githubTokenFlow: Flow<String> = context.nubeDataStore.data.map { prefs ->
        prefs[Keys.GITHUB_TOKEN]?.trim().orEmpty()
    }

    val vaultPinConfiguredFlow: Flow<Boolean> = context.nubeDataStore.data.map { prefs ->
        !prefs[Keys.VAULT_PIN_HASH].isNullOrBlank() && !prefs[Keys.VAULT_PIN_SALT].isNullOrBlank()
    }

    val vaultShareEnabledFlow: Flow<Boolean> = context.nubeDataStore.data.map { prefs ->
        prefs[Keys.VAULT_SHARE_ENABLED] ?: true
    }

    suspend fun setVaultPin(pin: String) {
        val salt = VaultPinHasher.generateSalt()
        val hash = VaultPinHasher.hashPin(pin, salt)
        context.nubeDataStore.edit { prefs ->
            prefs[Keys.VAULT_PIN_SALT] = salt
            prefs[Keys.VAULT_PIN_HASH] = hash
        }
    }

    suspend fun verifyVaultPin(pin: String): Boolean {
        val prefs = context.nubeDataStore.data.first()
        val hash = prefs[Keys.VAULT_PIN_HASH].orEmpty()
        val salt = prefs[Keys.VAULT_PIN_SALT].orEmpty()
        return VaultPinHasher.verifyPin(pin, hash, salt)
    }

    suspend fun setVaultShareEnabled(enabled: Boolean) {
        context.nubeDataStore.edit { prefs ->
            prefs[Keys.VAULT_SHARE_ENABLED] = enabled
        }
    }

    suspend fun updateHostConfig(config: HostServerConfig) {
        context.nubeDataStore.edit { prefs ->
            prefs[Keys.FTP_PORT] = config.ftpPort.coerceIn(1024, 65535)
            prefs[Keys.HTTP_PORT] = config.httpPort.coerceIn(1024, 65535)
            prefs[Keys.USERNAME] = config.username.ifBlank { "nube" }
            prefs[Keys.PASSWORD] = config.password.ifBlank { generatePin() }
            prefs[Keys.ALLOW_ANONYMOUS] = config.allowAnonymous
            prefs[Keys.SERVER_NAME] = config.serverName.ifBlank { "NubeLocal" }
            prefs[Keys.PREFERRED_MODE] = config.preferredMode.name
            prefs[Keys.ENCODING] = config.encoding.name
            prefs[Keys.LOCAL_HOSTNAME] = sanitizeHostname(config.localHostname)
            prefs[Keys.VAULT_SHARE_ENABLED] = config.vaultShareEnabled
        }
    }

    suspend fun addSharedFolder(folder: SharedFolder) {
        context.nubeDataStore.edit { prefs ->
            val current = parseSharedFolders(prefs[Keys.SHARED_FOLDERS_JSON] ?: "[]")
                .filterNot { it.uriString == folder.uriString }
                .toMutableList()

            // Ensure unique alias and avoid colliding with /Bóveda
            var baseAlias = sanitizeAlias(folder.alias)
            if (baseAlias.equals(VaultManager.VIRTUAL_FOLDER_NAME, ignoreCase = true)) {
                baseAlias = "Carpeta_${baseAlias}"
            }
            var candidateAlias = baseAlias
            var counter = 2
            while (current.any { it.alias.equals(candidateAlias, ignoreCase = true) }) {
                candidateAlias = "${baseAlias}_$counter"
                counter++
            }

            current.add(folder.copy(alias = candidateAlias))
            prefs[Keys.SHARED_FOLDERS_JSON] = serializeSharedFolders(current)
        }
    }

    suspend fun removeSharedFolder(uriString: String) {
        context.nubeDataStore.edit { prefs ->
            val updated = parseSharedFolders(prefs[Keys.SHARED_FOLDERS_JSON] ?: "[]")
                .filterNot { it.uriString == uriString }
            prefs[Keys.SHARED_FOLDERS_JSON] = serializeSharedFolders(updated)
        }
    }

    suspend fun upsertSavedServer(profile: SavedServerProfile) {
        context.nubeDataStore.edit { prefs ->
            val current = parseSavedServers(prefs[Keys.SAVED_SERVERS_JSON] ?: "[]")
                .filterNot {
                    it.id == profile.id ||
                        (it.host.equals(profile.host, ignoreCase = true) && it.port == profile.port) ||
                        (profile.serverName.isNotBlank() &&
                            it.serverName.equals(profile.serverName, ignoreCase = true) &&
                            it.port == profile.port)
                }
                .toMutableList()
            current.add(profile.copy(lastConnectedEpochMs = System.currentTimeMillis()))
            prefs[Keys.SAVED_SERVERS_JSON] = serializeSavedServers(current)
        }
    }

    suspend fun deleteSavedServer(id: String) {
        context.nubeDataStore.edit { prefs ->
            val updated = parseSavedServers(prefs[Keys.SAVED_SERVERS_JSON] ?: "[]")
                .filterNot { it.id == id }
            prefs[Keys.SAVED_SERVERS_JSON] = serializeSavedServers(updated)
        }
    }

    suspend fun setGithubRepo(rawRepo: String) {
        val normalized = GitHubUpdateManager.normalizeRepo(rawRepo)
        context.nubeDataStore.edit { prefs ->
            prefs[Keys.GITHUB_REPO] = normalized
        }
    }

    suspend fun setGithubToken(rawToken: String) {
        context.nubeDataStore.edit { prefs ->
            prefs[Keys.GITHUB_TOKEN] = rawToken.trim()
        }
    }

    fun generatePin(): String = (1000..9999).random(Random).toString()

    fun sanitizeHostname(raw: String): String {
        val cleaned = raw.trim()
            .lowercase()
            .removeSuffix(".local")
            .replace(Regex("""[^a-z0-9-]"""), "")
            .trim('-')
        return cleaned.ifBlank { "nubelocal" }.take(32)
    }

    private fun sanitizeAlias(raw: String): String {
        val cleaned = raw.trim().replace("/", "_").replace("\\", "_")
        return cleaned.ifBlank { "Carpeta" }
    }

    private fun parseSharedFolders(json: String): List<SharedFolder> {
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        SharedFolder(
                            uriString = obj.getString("uri"),
                            displayName = obj.optString("displayName", "Carpeta"),
                            alias = obj.optString("alias", "Carpeta")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeSharedFolders(list: List<SharedFolder>): String {
        val arr = JSONArray()
        list.forEach { folder ->
            arr.put(
                JSONObject().apply {
                    put("uri", folder.uriString)
                    put("displayName", folder.displayName)
                    put("alias", folder.alias)
                }
            )
        }
        return arr.toString()
    }

    private fun parseSavedServers(json: String): List<SavedServerProfile> {
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        SavedServerProfile(
                            id = obj.getString("id"),
                            serverName = obj.optString("serverName", ""),
                            host = obj.getString("host"),
                            port = obj.optInt("port", 2121),
                            username = obj.optString("username", ""),
                            password = obj.optString("password", ""),
                            anonymous = obj.optBoolean("anonymous", false),
                            mode = runCatching {
                                FtpMode.valueOf(obj.optString("mode", FtpMode.PASSIVE.name))
                            }.getOrDefault(FtpMode.PASSIVE),
                            encoding = runCatching {
                                FtpEncoding.valueOf(obj.optString("encoding", FtpEncoding.UTF_8.name))
                            }.getOrDefault(FtpEncoding.UTF_8),
                            httpPort = if (obj.has("httpPort") && !obj.isNull("httpPort")) {
                                obj.getInt("httpPort")
                            } else null,
                            lastConnectedEpochMs = obj.optLong("lastConnectedEpochMs", 0L),
                            hostname = obj.optString("hostname", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeSavedServers(list: List<SavedServerProfile>): String {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("serverName", s.serverName)
                    put("host", s.host)
                    put("port", s.port)
                    put("username", s.username)
                    put("password", s.password)
                    put("anonymous", s.anonymous)
                    put("mode", s.mode.name)
                    put("encoding", s.encoding.name)
                    if (s.httpPort != null) put("httpPort", s.httpPort)
                    put("lastConnectedEpochMs", s.lastConnectedEpochMs)
                    if (s.hostname.isNotBlank()) put("hostname", s.hostname)
                }
            )
        }
        return arr.toString()
    }
}

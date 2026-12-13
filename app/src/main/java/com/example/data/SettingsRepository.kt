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
        val SHARED_FOLDERS_JSON = stringPreferencesKey("shared_folders_json")
        val SAVED_SERVERS_JSON = stringPreferencesKey("saved_servers_json")
        val GITHUB_REPO = stringPreferencesKey("github_repo_slug")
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
            }.getOrDefault(FtpEncoding.UTF_8)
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
        if (stored.isNotEmpty()) stored else GitHubUpdateManager.normalizeRepo(BuildConfig.GITHUB_REPO)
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
        }
    }

    suspend fun addSharedFolder(folder: SharedFolder) {
        context.nubeDataStore.edit { prefs ->
            val current = parseSharedFolders(prefs[Keys.SHARED_FOLDERS_JSON] ?: "[]")
                .filterNot { it.uriString == folder.uriString }
                .toMutableList()

            // Ensure unique alias
            var candidateAlias = sanitizeAlias(folder.alias)
            var counter = 2
            while (current.any { it.alias.equals(candidateAlias, ignoreCase = true) }) {
                candidateAlias = "${sanitizeAlias(folder.alias)}_$counter"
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
                        (it.host.equals(profile.host, ignoreCase = true) && it.port == profile.port)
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

    fun generatePin(): String = (1000..9999).random(Random).toString()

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
                            lastConnectedEpochMs = obj.optLong("lastConnectedEpochMs", 0L)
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
                }
            )
        }
        return arr.toString()
    }
}

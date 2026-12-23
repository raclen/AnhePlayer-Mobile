package com.dd3boh.outertune.source.subsonic

import android.content.Context
import android.content.SharedPreferences
import com.dd3boh.outertune.source.account.AccountCookieCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/** 服务器信息和凭据统一加密保存；访问令牌只在发请求时临时生成。 */
class SubsonicServerStore private constructor(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cipher = AccountCookieCipher(KEY_ALIAS)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutableServers = MutableStateFlow(readServers())
    val servers: StateFlow<List<SubsonicServerAccount>> = mutableServers.asStateFlow()

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_SERVERS) mutableServers.value = readServers()
    }

    init {
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    fun getServer(id: String): SubsonicServerAccount? =
        mutableServers.value.firstOrNull { it.id == id }

    @Synchronized
    fun save(account: SubsonicServerAccount) {
        val normalized = account.copy(
            name = account.name.trim(),
            baseUrl = account.baseUrl.trim().trimEnd('/'),
            username = account.username.trim(),
        )
        val updated = mutableServers.value.filterNot { it.id == normalized.id } + normalized
        writeServers(updated)
        mutableServers.value = updated
        SubsonicClient.invalidateServerCache(normalized.id)
        SubsonicSearch.invalidateServer(normalized.id)
    }

    @Synchronized
    fun remove(id: String) {
        val updated = mutableServers.value.filterNot { it.id == id }
        writeServers(updated)
        mutableServers.value = updated
        SubsonicClient.invalidateServerCache(id)
        SubsonicSearch.invalidateServer(id)
    }

    private fun readServers(): List<SubsonicServerAccount> {
        val encrypted = preferences.getString(KEY_SERVERS, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(SubsonicServerAccount.serializer()), cipher.open(encrypted))
                .distinctBy(SubsonicServerAccount::id)
        }.getOrDefault(emptyList())
    }

    private fun writeServers(servers: List<SubsonicServerAccount>) {
        val editor = preferences.edit()
        if (servers.isEmpty()) {
            editor.remove(KEY_SERVERS)
        } else {
            val plainText = json.encodeToString(ListSerializer(SubsonicServerAccount.serializer()), servers)
            editor.putString(KEY_SERVERS, cipher.seal(plainText))
        }
        check(editor.commit()) { "音乐服务器设置保存失败" }
    }

    companion object {
        const val PREFS_NAME = "subsonic_servers_secure"
        const val KEY_SERVERS = "servers_enc_v1"
        const val KEY_ALIAS = "anhe.subsonic.servers.v1"

        @Volatile
        private var instance: SubsonicServerStore? = null

        fun get(context: Context): SubsonicServerStore = instance ?: synchronized(this) {
            instance ?: SubsonicServerStore(context.applicationContext).also { instance = it }
        }
    }
}

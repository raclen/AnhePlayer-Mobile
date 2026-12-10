package com.dd3boh.outertune.source.netease

import android.content.Context
import android.content.SharedPreferences
import com.dd3boh.outertune.source.account.AccountCookieCipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

internal class NeteaseSession(val cookie: String, val profile: NeteaseAccountProfile, val scopeId: String)

internal class NeteaseAccountStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("netease_account_prefs", Context.MODE_PRIVATE)
    private val cipher = AccountCookieCipher("anhe.netease.session.v1")
    private val changes = Mutex()
    private val _session = MutableStateFlow<NeteaseSession?>(null)
    val session = _session.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialized = scope.launch {
        val existing = changes.withLock { loadSession().also { _session.value = it } }
        if (existing != null) scope.launch { refreshProfile(existing) }
    }

    suspend fun awaitSession(): NeteaseSession? {
        initialized.join()
        return _session.value
    }

    private fun loadSession(): NeteaseSession? {
        val uid = prefs.getString("uid", "").orEmpty()
        val sealed = prefs.getString(KEY_ENCRYPTED_COOKIE, null)
        val legacy = prefs.getString(KEY_LEGACY_COOKIE, null)
        if (sealed == null && legacy == null) return null
        return try {
            require(isNeteaseId(uid))
            val cookie = neteaseCookie(if (sealed != null) cipher.open(sealed) else legacy.orEmpty())?.header
                ?: error("缺少网易云账号凭证")
            val savedScope = prefs.getString("scope", null)
            val scopeId = savedScope ?: UUID.randomUUID().toString()
            if (legacy != null || savedScope == null) {
                // 密文与明文键的移除一起提交；迁移失败时不回退到明文。
                val editor = prefs.edit().remove(KEY_LEGACY_COOKIE).putString("scope", scopeId)
                if (sealed == null) editor.putString(KEY_ENCRYPTED_COOKIE, cipher.seal(cookie))
                check(editor.commit())
            }
            NeteaseSession(
                cookie,
                NeteaseAccountProfile(
                    userId = uid,
                    nickname = prefs.getString("nickname", "").orEmpty(),
                    avatarUrl = prefs.getString("avatar", "").orEmpty(),
                    vipType = prefs.getInt("vip", 0),
                    signature = prefs.getString("signature", "").orEmpty(),
                ),
                scopeId,
            )
        } catch (_: Exception) {
            prefs.edit().clear().apply()
            null
        }
    }

    suspend fun saveLogin(rawCookie: String): Result<NeteaseAccountProfile> = withContext(Dispatchers.IO) {
        initialized.join()
        val cookie = neteaseCookie(rawCookie, allowBareToken = true)?.header
            ?: return@withContext Result.failure(IOException("未找到有效的网易云登录凭证"))
        val result = NeteaseApi.getProfile(cookie)
        val profile = result.getOrElse { return@withContext Result.failure(it) }
        try {
            val sealed = cipher.seal(cookie)
            changes.withLock {
                currentCoroutineContext().ensureActive()
                val scopeId = UUID.randomUUID().toString()
                check(prefs.edit().writeProfile(profile).remove(KEY_LEGACY_COOKIE)
                    .putString(KEY_ENCRYPTED_COOKIE, sealed).putString("scope", scopeId).commit())
                _session.value = NeteaseSession(cookie, profile, scopeId)
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.failure(IOException("无法安全保存网易云账号，请重试"))
        }
    }

    private suspend fun refreshProfile(existing: NeteaseSession) {
        val result = NeteaseApi.getProfile(existing.cookie)
        changes.withLock {
            if (_session.value !== existing) return
            val profile = result.getOrNull()
            if (profile != null && profile.userId == existing.profile.userId) {
                prefs.edit().writeProfile(profile).apply()
                _session.value = NeteaseSession(existing.cookie, profile, existing.scopeId)
            } else if (result.exceptionOrNull() is NeteaseLoginExpired || profile != null) {
                clearSession()
            }
        }
    }

    suspend fun logout(expectedScope: String? = null) = withContext(Dispatchers.IO) {
        initialized.join()
        changes.withLock {
            if (expectedScope == null || _session.value?.scopeId == expectedScope) clearSession()
        }
    }

    private fun clearSession() {
        prefs.edit().clear().apply()
        _session.value = null
    }

    private fun SharedPreferences.Editor.writeProfile(profile: NeteaseAccountProfile) =
        putString("uid", profile.userId)
            .putString("nickname", profile.nickname)
            .putString("avatar", profile.avatarUrl)
            .putInt("vip", profile.vipType)
            .putString("signature", profile.signature)

    companion object {
        private const val KEY_LEGACY_COOKIE = "cookie"
        private const val KEY_ENCRYPTED_COOKIE = "encrypted_cookie_v1"
        @Volatile private var instance: NeteaseAccountStore? = null

        fun getInstance(context: Context): NeteaseAccountStore = instance ?: synchronized(this) {
            instance ?: NeteaseAccountStore(context.applicationContext).also { instance = it }
        }
    }
}

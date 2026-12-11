package com.dd3boh.outertune.source.qishui

import android.content.Context
import com.dd3boh.outertune.source.account.AccountCookieCipher
import com.dd3boh.outertune.source.account.readMusicCookieHeader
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
import java.util.UUID

internal fun qishuiSessionId(cookie: String): String? {
    val entries = readMusicCookieHeader(cookie)
    return (entries["sessionid"] ?: entries["sessionid_ss"])?.takeIf { it.isNotBlank() }
}

internal fun qishuiCookieHasSession(cookie: String, expectedSessionId: String? = null): Boolean {
    val sessionId = qishuiSessionId(cookie) ?: return false
    return expectedSessionId == null || sessionId == expectedSessionId
}

internal class QishuiAccountStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("qishui_account", Context.MODE_PRIVATE)
    // 登录设备身份独立于账号会话持久化；退出登录或会话损坏时不能清除。
    private val cipher = AccountCookieCipher("anhe.qishui.account.v1")

    init {
        QishuiDeviceIdentity.load(prefs).also(QishuiAccountApi::useDeviceIdentity)
    }

    private val changes = Mutex()
    private val _session = MutableStateFlow<QishuiSession?>(null)
    val session = _session.asStateFlow()
    private val initialized = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        changes.withLock {
            val encrypted = prefs.getString("session", null) ?: return@withLock
            try {
                val cookie = cipher.open(encrypted)
                // 加密 Cookie 自身带认证，恢复时只需确认仍含可用的 sessionid。
                check(qishuiCookieHasSession(cookie))
                val uid = prefs.getString("uid", null)?.takeIf { it.isNotBlank() } ?: error("缺少账号 ID")
                val scopeId = prefs.getString("scope", null)?.takeIf { it.isNotBlank() } ?: error("缺少会话标记")
                val profile = QishuiProfile(
                    uid = uid,
                    nickname = prefs.getString("nick", "").orEmpty(),
                    avatarUrl = prefs.getString("avatar", null),
                    douyinId = prefs.getString("douyin", "").orEmpty(),
                    isVip = prefs.getBoolean("vip", false),
                )
                _session.value = QishuiSession(cookie, profile, scopeId)
            } catch (_: Exception) {
                clearAccountPrefs()
            }
        }
    }

    suspend fun awaitSession(): QishuiSession? {
        initialized.join()
        return _session.value
    }

    suspend fun signIn(credentials: QishuiLoginCredentials, profile: QishuiProfile): String? =
        withContext(Dispatchers.IO) {
            initialized.join()
            if (profile.uid.isBlank()) return@withContext "汽水账号资料无效，请重新登录"
            if (!qishuiCookieHasSession(credentials.cookie, credentials.sessionId)) {
                return@withContext "登录凭证无效，请重新登录"
            }
            try {
                val encrypted = cipher.seal(credentials.cookie)
                changes.withLock {
                    currentCoroutineContext().ensureActive()
                    val scopeId = UUID.randomUUID().toString()
                    check(
                        prefs.edit()
                            .putString("session", encrypted)
                            .remove("sessionid")
                            .putString("uid", profile.uid)
                            .putString("nick", profile.nickname)
                            .putString("avatar", profile.avatarUrl)
                            .putString("douyin", profile.douyinId)
                            .putBoolean("vip", profile.isVip)
                            .putString("scope", scopeId)
                            .commit(),
                    )
                    _session.value = QishuiSession(credentials.cookie, profile, scopeId)
                }
                null
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                "无法安全保存汽水账号，请重试"
            }
        }

    suspend fun logout(expected: QishuiSession? = null) = withContext(Dispatchers.IO) {
        initialized.join()
        changes.withLock {
            if (expected == null || _session.value === expected) {
                clearAccountPrefs()
                _session.value = null
            }
        }
    }

    private fun clearAccountPrefs() {
        prefs.edit()
            .remove("session")
            .remove("sessionid")
            .remove("uid")
            .remove("nick")
            .remove("avatar")
            .remove("douyin")
            .remove("vip")
            .remove("scope")
            .apply()
    }

    companion object {
        @Volatile
        private var instance: QishuiAccountStore? = null

        fun getInstance(context: Context): QishuiAccountStore = instance ?: synchronized(this) {
            instance ?: QishuiAccountStore(context.applicationContext).also { instance = it }
        }
    }
}

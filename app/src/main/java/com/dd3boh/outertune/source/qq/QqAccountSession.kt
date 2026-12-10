package com.dd3boh.outertune.source.qq

import android.content.Context
import com.dd3boh.outertune.source.account.AccountCookieCipher
import com.dd3boh.outertune.source.account.MusicWebCookie
import com.dd3boh.outertune.source.account.MusicWebSession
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
import java.io.IOException
import java.util.UUID

private val qqCookieNames = setOf("qqmusic_key", "qqmusic_uin", "uin", "p_uin", "wxuin", "login_type", "tmeLoginType")

internal class QqCookie(val header: String, val key: String, val uid: String, val loginType: Int)

internal fun qqUid(raw: String): String? = raw.removePrefix("o").trimStart('0')
    .takeIf { it.length in 5..19 && it.all { char -> char in '0'..'9' } }

internal fun qqCookie(raw: String): QqCookie? {
    val entries = readMusicCookieHeader(raw)
    val key = entries["qqmusic_key"]?.takeIf { it.length <= 8192 } ?: return null
    val loginType = if ((entries["tmeLoginType"] ?: entries["login_type"]) == "2") 2 else 1
    val uid = (if (loginType == 2) listOf("wxuin", "qqmusic_uin", "uin") else listOf("qqmusic_uin", "uin", "p_uin"))
        .firstNotNullOfOrNull { entries[it]?.let(::qqUid) } ?: return null
    val header = qqCookieNames.mapNotNull { name -> entries[name]?.let { "$name=$it" } }.joinToString("; ")
    return QqCookie(header, key, uid, loginType)
}

internal val qqWebLogin = MusicWebSession(
    entryUrl = "https://y.qq.com/n/ryqq_v2/profile/",
    profileName = "anhe_qq_music_login",
    pages = setOf(
        "y.qq.com", "c.y.qq.com", "u.y.qq.com", "i.y.qq.com", "graph.qq.com", "xui.ptlogin2.qq.com",
        "ssl.ptlogin2.qq.com", "ptlogin2.qq.com", "open.weixin.qq.com", "login.weixin.qq.com",
    ),
    cookieUrls = listOf("https://y.qq.com/", "https://y.qq.com/n/ryqq_v2/profile/"),
    cookieDomains = setOf("y.qq.com", "qq.com"),
    authCookieNames = setOf("qqmusic_key", "qqmusic_uin", "login_type", "tmeLoginType"),
    parse = { qqCookie(it)?.let { cookie -> MusicWebCookie(cookie.header, "${cookie.uid}:${cookie.key}") } },
    thirdPartyCookies = true,
    widePage = true,
)

internal data class QqProfile(val uid: String, val nickname: String, val avatarUrl: String?)
internal class QqSession(val cookie: QqCookie, val profile: QqProfile, val scopeId: String)
internal class QqLoginExpired : IOException("QQ 音乐登录已失效，请重新登录")

internal class QqAccountStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("qq_music_account", Context.MODE_PRIVATE)
    private val cipher = AccountCookieCipher("anhe.qq.music.session.v1")
    private val changes = Mutex()
    private val _session = MutableStateFlow<QqSession?>(null)
    val session = _session.asStateFlow()
    private val initialized = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        changes.withLock {
            val encrypted = prefs.getString("session", null) ?: return@withLock
            try {
                val cookie = qqCookie(cipher.open(encrypted)) ?: error("缺少有效会话")
                val uid = prefs.getString("uid", null)
                check(uid == cookie.uid)
                val scopeId = prefs.getString("scope", null) ?: error("缺少会话标记")
                val profile = QqProfile(cookie.uid, prefs.getString("nick", "").orEmpty(), prefs.getString("avatar", null))
                _session.value = QqSession(cookie, profile, scopeId)
            } catch (_: Exception) {
                prefs.edit().clear().apply()
            }
        }
    }

    suspend fun awaitSession(): QqSession? {
        initialized.join()
        return _session.value
    }

    suspend fun signIn(raw: String): String? = withContext(Dispatchers.IO) {
        initialized.join()
        val candidate = qqCookie(raw) ?: return@withContext "还没有检测到有效的 QQ 音乐登录凭证"
        val profile = QqAccountApi.profile(candidate).getOrElse {
            return@withContext it.message ?: "无法验证 QQ 音乐账号，请重试"
        }
        try {
            val encrypted = cipher.seal(candidate.header)
            changes.withLock {
                currentCoroutineContext().ensureActive()
                val scopeId = UUID.randomUUID().toString()
                check(prefs.edit().putString("session", encrypted).putString("uid", profile.uid)
                    .putString("nick", profile.nickname).putString("avatar", profile.avatarUrl)
                    .putString("scope", scopeId).commit())
                _session.value = QqSession(candidate, profile, scopeId)
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            "无法安全保存 QQ 音乐账号，请重试"
        }
    }

    suspend fun logout(expected: QqSession? = null) = withContext(Dispatchers.IO) {
        initialized.join()
        changes.withLock {
            if (expected == null || _session.value === expected) {
                prefs.edit().clear().apply()
                _session.value = null
            }
        }
    }

    companion object {
        @Volatile private var instance: QqAccountStore? = null
        fun getInstance(context: Context): QqAccountStore = instance ?: synchronized(this) {
            instance ?: QqAccountStore(context.applicationContext).also { instance = it }
        }
    }
}

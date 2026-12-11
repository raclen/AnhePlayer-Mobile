package com.dd3boh.outertune.source.account

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume

internal class MusicWebCookie(val header: String, val identity: String)

/** 仅在内存中承接官方登录会话，保留上游 Cookie 的原始作用域。 */
internal class MusicWebCookieSeed(val origin: String, val header: String) {
    override fun toString(): String = "MusicWebCookieSeed"
}

internal class MusicWebSession(
    val entryUrl: String,
    private val profileName: String,
    private val pages: Set<String>,
    private val cookieUrls: List<String>,
    private val cookieDomains: Set<String>,
    private val authCookieNames: Set<String>,
    private val parse: (String) -> MusicWebCookie?,
    val thirdPartyCookies: Boolean = false,
    val widePage: Boolean = false,
    private val disposableProfile: Boolean = false,
) {
    fun allowsNavigation(uri: Uri): Boolean =
        uri.scheme == "https" && uri.userInfo == null && uri.port in setOf(-1, 443) && uri.host in pages

    fun createCookieManager(view: WebView): CookieManager {
        if (hasProfiles()) WebViewCompat.setProfile(view, profileName)
        val manager = manager()
        manager.setAcceptThirdPartyCookies(view, thirdPartyCookies)
        return manager
    }

    fun canIsolateLogin(): Boolean = hasProfiles()

    fun forLoginAttempt(): MusicWebSession = MusicWebSession(
        entryUrl, "$profileName-${UUID.randomUUID()}", pages, cookieUrls, cookieDomains,
        authCookieNames, parse, thirdPartyCookies, widePage, disposableProfile = true,
    )

    fun releaseAfterWebView() {
        if (disposableProfile && hasProfiles()) {
            // 个别 WebView 的原生释放会延后；清理失败不能让退出登录页崩溃。
            runCatching { ProfileStore.getInstance().deleteProfile(profileName) }
        }
    }

    fun cookies(manager: CookieManager, currentUrl: String?): Sequence<MusicWebCookie> = sequence {
        val current = currentUrl?.let(Uri::parse)?.takeIf(::allowsNavigation)
        val currentHost = current?.host
        if (current != null && currentHost in cookieDomains) {
            val url = "https://$currentHost${current.encodedPath.orEmpty()}"
            parse(manager.getCookie(url).orEmpty())?.let { yield(it) }
        }
        for (url in cookieUrls) parse(manager.getCookie(url).orEmpty())?.let { yield(it) }
    }

    suspend fun seedCookies(manager: CookieManager, seeds: List<MusicWebCookieSeed>) {
        // 设置回调完成后才加载授权页，避免 WebView 抢跑或将凭据扩散到其他域。
        withTimeout(5_000) {
            for (seed in seeds) {
                val origin = seed.origin.toHttpUrlOrNull()
                    ?: throw IOException("官方授权会话无效，请重新扫码")
                if (!allowsNavigation(Uri.parse(seed.origin)) || seed.header.length > 32_768 ||
                    seed.header.any { it == '\r' || it == '\n' }) {
                    throw IOException("官方授权会话无效，请重新扫码")
                }
                val cookie = Cookie.parse(origin, seed.header)
                    ?: throw IOException("官方授权会话无效，请重新扫码")
                if (cookie.expiresAt <= System.currentTimeMillis() || !cookie.matches(origin)) {
                    throw IOException("官方授权会话已失效，请重新扫码")
                }
                val accepted = suspendCancellableCoroutine { continuation ->
                    manager.setCookie(seed.origin, seed.header) { result ->
                        if (continuation.isActive) continuation.resume(result)
                    }
                }
                if (!accepted) throw IOException("无法承接官方授权会话，请重新扫码")
            }
        }
    }

    suspend fun clear() = withContext(Dispatchers.Main.immediate) {
        val manager = manager()
        // 旧版 WebView 未隔离 Cookie 时只移除本平台授权键，不影响其他专区。
        withTimeoutOrNull(2_500) {
            if (hasProfiles()) {
                suspendCancellableCoroutine { continuation ->
                    manager.removeAllCookies { if (continuation.isActive) continuation.resume(Unit) }
                }
            } else {
                for (url in cookieUrls) {
                    val uri = Uri.parse(url)
                    val present = readMusicCookieHeader(manager.getCookie(url).orEmpty())
                    for (name in authCookieNames.intersect(present.keys)) {
                        val segments = uri.pathSegments
                        val paths = (0..segments.size).flatMap {
                            val path = "/" + segments.take(it).joinToString("/")
                            if (path == "/") listOf(path) else listOf(path, "$path/")
                        }
                        val domains = listOf(null) + cookieDomains.filter { domain ->
                            uri.host == domain || uri.host?.endsWith(".$domain") == true
                        }
                        for (path in paths) for (domain in domains) {
                            val cookie = "$name=; Max-Age=0; Path=$path; Secure" +
                                if (domain == null) "" else "; Domain=$domain"
                            // FIFO：最后一个回调完成后，这个键的各作用域删除才算结束。
                            suspendCancellableCoroutine { continuation ->
                                manager.setCookie(url, cookie) { if (continuation.isActive) continuation.resume(Unit) }
                            }
                        }
                    }
                }
            }
        }
        withContext(Dispatchers.IO) { manager.flush() }
    }

    private fun manager(): CookieManager = if (hasProfiles()) {
        ProfileStore.getInstance().getOrCreateProfile(profileName).cookieManager
    } else {
        CookieManager.getInstance()
    }

    private fun hasProfiles(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
}

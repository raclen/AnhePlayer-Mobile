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
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume

internal class MusicWebCookie(
    val header: String,
    val identity: String,
    val accountIdentity: String = identity,
    val sourceUrl: String = "",
) {
    fun at(url: String) = MusicWebCookie(header, identity, accountIdentity, url)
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
    private val priorIdentities: ((String) -> List<String>)? = null,
) {
    fun allowsNavigation(uri: Uri): Boolean =
        uri.scheme == "https" && uri.userInfo == null && uri.port in setOf(-1, 443) && uri.host in pages

    fun createCookieManager(view: WebView): CookieManager {
        if (hasProfiles()) WebViewCompat.setProfile(view, profileName)
        val manager = manager()
        manager.setAcceptThirdPartyCookies(view, thirdPartyCookies)
        return manager
    }

    fun forLoginAttempt(): MusicWebSession = MusicWebSession(
        entryUrl, "$profileName-${UUID.randomUUID()}", pages, cookieUrls, cookieDomains,
        authCookieNames, parse, thirdPartyCookies, widePage, disposableProfile = true, priorIdentities = priorIdentities,
    )

    fun releaseAfterWebView() {
        if (disposableProfile && hasProfiles()) {
            // 个别 WebView 的原生释放会延后；清理失败不能让退出登录页崩溃。
            runCatching { ProfileStore.getInstance().deleteProfile(profileName) }
        }
    }

    private fun cookieSources(currentUrl: String?): Sequence<String> = sequence {
        val current = currentUrl?.let(Uri::parse)?.takeIf(::allowsNavigation)
        val currentHost = current?.host
        if (current != null && currentHost in cookieDomains) {
            yield("https://$currentHost${current.encodedPath.orEmpty()}")
        }
        yieldAll(cookieUrls)
    }.distinct()

    // 每个官方地址的 Cookie 独立解析，不拼接不同地址的身份和凭据。
    fun cookies(manager: CookieManager, currentUrl: String?): Sequence<MusicWebCookie> =
        cookieSources(currentUrl).mapNotNull { url -> parse(manager.getCookie(url).orEmpty())?.at(url) }

    fun existingIdentities(manager: CookieManager): Set<String> = cookieSources(null).flatMap { url ->
        val header = manager.getCookie(url).orEmpty()
        (priorIdentities?.invoke(header) ?: listOfNotNull(parse(header)?.identity)).asSequence()
    }.toSet()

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

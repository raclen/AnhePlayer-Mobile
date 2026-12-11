package com.dd3boh.outertune.source.qishui

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** 登录流程内隔离的 Cookie 容器；不写入磁盘，也不在日志中输出。 */
internal class QishuiCookieJar : CookieJar {
    private val cookies = LinkedHashMap<String, Cookie>()

    private fun key(cookie: Cookie): String = "${cookie.domain}|${cookie.path}|${cookie.name}"

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val now = System.currentTimeMillis()
        for (cookie in cookies) {
            val stored = key(cookie)
            if (cookie.expiresAt <= now) this.cookies.remove(stored) else this.cookies[stored] = cookie
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        cookies.values.filter { cookie -> cookie.matches(url) }

    @Synchronized
    fun hasSessionCookie(): Boolean = activeCookies().any { it.name in SESSION_COOKIE_NAMES }

    @Synchronized
    fun sessionId(): String? = activeCookies()
        .firstOrNull { it.name == "sessionid" || it.name == "sessionid_ss" }?.value

    /** 保存到本机前按名字去重；登录态 Cookie 可能带路径，持久化时不按路径裁剪。 */
    @Synchronized
    fun headerFor(url: HttpUrl): String = activeCookies()
        .filter { domainMatches(it.domain, url.host) }
        .distinctBy { it.name }
        .joinToString("; ") { "${it.name}=${it.value}" }

    private fun domainMatches(cookieDomain: String, host: String): Boolean {
        val domain = cookieDomain.removePrefix(".")
        return host == domain || host.endsWith(".$domain")
    }

    private fun activeCookies(): List<Cookie> {
        val now = System.currentTimeMillis()
        return cookies.values.filter { it.expiresAt > now }
    }

    private companion object {
        val SESSION_COOKIE_NAMES = setOf("sessionid", "sessionid_ss", "sid_guard", "sid_tt")
    }
}

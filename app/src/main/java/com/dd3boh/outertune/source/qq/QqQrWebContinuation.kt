package com.dd3boh.outertune.source.qq

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 只在当前扫码事务中使用；禁止输出授权地址或中间 Cookie。 */
internal class QqQrWebContinuation internal constructor(
    val url: String,
    val cookies: List<QqQrWebCookie>,
) {
    override fun toString(): String = "QqQrWebContinuation"
}

internal class QqQrWebCookie internal constructor(val origin: String, val header: String) {
    override fun toString(): String = "QqQrWebCookie"
}

internal object QqQrWebProtocol {
    private val checkSigHosts = setOf(
        "ssl.ptlogin2.graph.qq.com", "ssl.ptlogin2.qq.com", "xui.ptlogin2.qq.com",
    )
    private val cookieHosts = checkSigHosts + setOf("graph.qq.com", "ptlogin2.qq.com", "y.qq.com")
    internal val cookieNames = setOf(
        "qrsig", "pt_login_sig", "pt_guid_sig", "pt_local_token", "pt_clientip", "pt_serverip",
        "p_skey", "p_uin", "skey", "uin", "ptcz", "RK", "uikey", "pt_login_type",
    )

    private fun secure(url: HttpUrl): Boolean =
        url.isHttps && url.toUri().rawUserInfo == null && url.port == 443

    fun checkSigUrl(raw: String): HttpUrl? = raw.toHttpUrlOrNull()?.takeIf { url ->
        secure(url) && url.host in checkSigHosts && url.encodedPath in setOf("/check_sig", "/ssl/check_sig") &&
            url.fragment == null
    }

    fun checkSigRedirect(url: HttpUrl): Boolean = secure(url) && url.fragment == null && (
        checkSigUrl(url.toString()) != null ||
            (url.host == "graph.qq.com" && url.encodedPath == "/oauth2.0/login_jump")
        )

    fun cookieOrigin(url: HttpUrl): Boolean = secure(url) && url.host in cookieHosts

    fun authorizeUrl(state: String): String {
        require(state.matches(Regex("[A-Za-z0-9-]{16,80}")))
        return "https://graph.qq.com/oauth2.0/authorize".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("client_id", "100497308")
            .addQueryParameter("redirect_uri", "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/")
            .addQueryParameter("response_type", "code")
            .addQueryParameter("scope", "get_user_info,get_app_friends")
            .addQueryParameter("state", state)
            .addQueryParameter("redirect_type", "parent")
            .build().toString()
    }
}

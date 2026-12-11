package com.dd3boh.outertune.source.qq

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 只核对官方回调的来源和本次事务，不读取或兑换授权码。 */
internal object QqWebLoginProtocol {
    fun isCallback(raw: String): Boolean = raw.toHttpUrlOrNull()?.let { url ->
        url.host == "y.qq.com" && url.encodedPath == "/portal/wx_redirect.html"
    } == true

    // HTTP 资源请求不一定带有浏览器的 fragment；不在缺少查询字段时抢先否决页面导航。
    fun hasCallbackQuery(raw: String): Boolean = raw.toHttpUrlOrNull()?.let { url ->
        "state" in url.queryParameterNames && "code" in url.queryParameterNames
    } == true

    fun matchesCallback(raw: String, expectedState: String): Boolean = raw.toHttpUrlOrNull()?.let { url ->
        if (!url.isHttps || url.toUri().rawUserInfo != null || url.port != 443 ||
            url.host != "y.qq.com" || url.encodedPath != "/portal/wx_redirect.html" || expectedState.isBlank()) {
            return@let false
        }
        // 官方回调页同时读取查询串与 fragment；重复字段不能以其中一个来源覆盖另一个。
        val fragmentParams = url.encodedFragment?.let { fragment ->
            url.newBuilder().encodedQuery(fragment.removePrefix("?")).fragment(null).build()
        }
        fun params(name: String): List<String?> =
            url.queryParameterValues(name) + fragmentParams?.queryParameterValues(name).orEmpty()
        params("state") == listOf(expectedState) && params("login_type") == listOf("1") &&
            params("code").singleOrNull()?.isNotBlank() == true
    } == true
}

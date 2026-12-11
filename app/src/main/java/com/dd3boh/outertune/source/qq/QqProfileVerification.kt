package com.dd3boh.outertune.source.qq

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException

internal enum class QqProfileFailure(val hint: String) {
    TIMEOUT("QQ 音乐账号验证超时，请重试验证"),
    NETWORK("无法连接 QQ 音乐账号服务，请检查网络后重试"),
    REJECTED("QQ 音乐未能核对本次登录，请重试验证"),
    RESPONSE("QQ 音乐未返回可验证的账号资料，请重试验证"),
    IDENTITY("QQ 音乐返回的身份与本次登录不一致，请刷新后重新登录"),
}

internal class QqProfileVerificationError(val reason: QqProfileFailure, val code: Int? = null) : IOException(reason.hint)

internal object QqProfileVerification {
    private const val SELF_PROFILE = "https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg"
    private const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    suspend fun verify(cookie: QqCookie, fetch: suspend (Request) -> JsonObject): QqProfile {
        // 必须先验证当前登录者。这个请求不把待验证的账号号填入任何查询参数。
        val self = creator(fetch(request(cookie, userId = "0")))
        if (!matchesNumericId(self, cookie.uid)) {
            // 现代官网可能隐藏数字 UIN。仅在已有当前登录者的证明后，才核对其服务端标识。
            val currentIdentity = marker(self) ?: throw QqProfileVerificationError(QqProfileFailure.RESPONSE)
            val matched = creator(fetch(request(cookie, userId = cookie.uid)))
            matchesNumericId(matched, cookie.uid)
            if (currentIdentity != marker(matched)) throw QqProfileVerificationError(QqProfileFailure.IDENTITY)
        }
        return QqProfile(cookie.uid, self.text("nick").ifBlank { self.text("nickname") }, avatar(self.text("headpic")))
    }

    private fun request(cookie: QqCookie, userId: String): Request {
        val csrf = cookie.webCsrf().toString()
        val url = SELF_PROFILE.toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("ct", "24")
            .addQueryParameter("cid", "205360838")
            .addQueryParameter("userid", userId)
            .addQueryParameter("hostUin", "0")
            .addQueryParameter("reqfrom", "1")
            .addQueryParameter("reqtype", "0")
            .addQueryParameter("needNewCode", "0")
            .addQueryParameter("g_tk", csrf)
            .addQueryParameter("g_tk_new_20200303", csrf)
            .build()
        return qqAccountRequest(cookie, WEB_UA).url(url).get().build()
    }

    private fun creator(root: JsonObject): JsonObject {
        when (val code = root.text("code").toIntOrNull()) {
            0 -> Unit
            1000 -> throw QqLoginExpired()
            null -> throw QqProfileVerificationError(QqProfileFailure.RESPONSE)
            else -> throw QqProfileVerificationError(QqProfileFailure.REJECTED, code)
        }
        val creator = (root["data"] as? JsonObject)?.get("creator") as? JsonObject
            ?: throw QqProfileVerificationError(QqProfileFailure.RESPONSE)
        if (creator.text("ishost") !in setOf("1", "true")) throw QqProfileVerificationError(QqProfileFailure.IDENTITY)
        return creator
    }

    private fun matchesNumericId(creator: JsonObject, expected: String): Boolean {
        val ids = listOf("uin", "uin_web").mapNotNull { qqUid(creator.text(it)) }
        if (ids.any { it != expected }) throw QqProfileVerificationError(QqProfileFailure.IDENTITY)
        return ids.isNotEmpty()
    }

    private fun marker(creator: JsonObject): String? = (creator["encrypt_uin"] as? JsonPrimitive)
        ?.takeIf { it.isString }?.content?.takeIf { it.length in 4..256 && it.all { char -> char in '!'..'~' } }

    private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun avatar(value: String): String? = when {
        value.startsWith("//") -> "https:$value"
        value.startsWith("http://") -> "https://${value.removePrefix("http://")}"
        value.startsWith("https://") -> value
        else -> null
    }
}

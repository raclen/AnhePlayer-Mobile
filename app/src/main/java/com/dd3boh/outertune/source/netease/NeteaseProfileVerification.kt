package com.dd3boh.outertune.source.netease

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.net.SocketTimeoutException

internal class NeteaseLoginExpired : IOException("登录凭证已失效，请重新登录")

internal suspend fun verifyNeteaseProfile(
    timeoutMillis: Long = 20_000,
    fetch: suspend () -> String,
): Result<NeteaseAccountProfile> = try {
    val body = withTimeoutOrNull(timeoutMillis) { fetch() } ?: throw SocketTimeoutException()
    val json = Json.parseToJsonElement(body).jsonObject
    fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    when (json.text("code")) {
        "200" -> Unit
        "301", "401" -> throw NeteaseLoginExpired()
        else -> throw IOException()
    }
    val profile = json["profile"] as? JsonObject
    val account = json["account"] as? JsonObject
    val uid = listOfNotNull(profile?.text("userId"), account?.text("id"))
        .firstOrNull { (it.toLongOrNull() ?: 0) > 0 } ?: throw IOException()
    Result.success(
        NeteaseAccountProfile(
            userId = uid,
            nickname = profile?.text("nickname").orEmpty().trim(),
            avatarUrl = profile?.text("avatarUrl").orEmpty().replace("http://", "https://"),
            vipType = profile?.text("vipType")?.toIntOrNull() ?: 0,
            signature = profile?.text("signature").orEmpty().trim(),
        )
    )
} catch (e: CancellationException) {
    throw e
} catch (_: SocketTimeoutException) {
    Result.failure(IOException("验证超时，请检查网络后重试"))
} catch (e: NeteaseLoginExpired) {
    Result.failure(e)
} catch (_: Exception) {
    // 不把网络异常、响应正文或凭证带入界面和日志。
    Result.failure(IOException("未能验证网易云账号，请重试或重新登录"))
}

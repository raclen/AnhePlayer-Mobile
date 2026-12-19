package com.dd3boh.outertune.source.subsonic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

internal enum class ServerStreamFailure { HTTP, HTML, JSON, XML, TEXT }

/** 不保留响应正文、URL、头部原文或原始异常。 */
internal class ServerStreamException(
    val failure: ServerStreamFailure,
    val httpCode: Int,
    val subsonicCode: Int? = null,
) : IOException("音乐服务器没有返回音频") {
    val canRetry: Boolean
        get() = subsonicCode == null && (failure != ServerStreamFailure.HTTP || httpCode in 500..599)
}

/** 在响应交给媒体解析器之前识别 Subsonic 错误和反向代理错误页。 */
internal object SubsonicStreamResponse : Interceptor {
    private const val MAX_ERROR_PREFIX = 8192L
    private val xmlErrorCode = Regex("<error\\b[^>]*?\\bcode\\s*=\\s*[\"']([0-9]{1,9})[\"']", RegexOption.IGNORE_CASE)
    private val xmlEnvelope = Regex("^\\s*(?:<\\?xml[^>]*>\\s*)?<subsonic-response\\b", RegexOption.IGNORE_CASE)

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request().newBuilder().header("Cache-Control", "no-cache, no-store").build()
        val response = chain.proceed(request)
        try {
            val failure = classify(response) ?: return response
            throw failure
        } catch (error: Exception) {
            response.close()
            throw error
        }
    }

    internal fun classify(response: Response): ServerStreamException? {
        val code = response.code
        // 保留 Media3 对正常范围 EOF 的处理；其它 416 走普通的安全 HTTP 报错。
        if (code == 416) {
            val offset = response.request.header("Range")?.substringAfter("bytes=", "")?.substringBefore('-')?.toLongOrNull()
            val size = response.header("Content-Range")?.takeIf { it.startsWith("bytes */") }?.substringAfter('/')?.toLongOrNull()
            if (offset != null && offset == size) return null
        }
        val contentType = response.body.contentType()
        val mime = if (contentType != null) "${contentType.type}/${contentType.subtype}" else ""
        val type = when {
            mime == "text/html" || mime == "application/xhtml+xml" -> ServerStreamFailure.HTML
            mime == "application/json" || mime == "text/json" || mime.endsWith("+json") -> ServerStreamFailure.JSON
            mime == "application/xml" || mime == "text/xml" || mime.endsWith("+xml") -> ServerStreamFailure.XML
            mime.startsWith("text/") -> ServerStreamFailure.TEXT
            else -> null
        }
        if (response.isSuccessful && type == null) return null
        val protocolCode = if (type == ServerStreamFailure.JSON || type == ServerStreamFailure.XML ||
            type == ServerStreamFailure.TEXT) {
            val prefix = response.peekBody(MAX_ERROR_PREFIX).string().trimStart('\uFEFF', ' ', '\r', '\n', '\t')
            readProtocolCode(prefix)
        } else null
        return ServerStreamException(
            failure = if (response.isSuccessful) checkNotNull(type) else ServerStreamFailure.HTTP,
            httpCode = code,
            subsonicCode = protocolCode,
        )
    }

    private fun readProtocolCode(prefix: String): Int? = when {
        prefix.startsWith('{') -> {
            val root = runCatching { Json.parseToJsonElement(prefix) }.getOrNull() as? JsonObject
            val envelope = root?.get("subsonic-response") as? JsonObject
            val error = envelope?.get("error") as? JsonObject
            (error?.get("code") as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
        }
        xmlEnvelope.containsMatchIn(prefix) -> xmlErrorCode.find(prefix)?.groupValues?.get(1)?.toIntOrNull()
        else -> null
    }
}

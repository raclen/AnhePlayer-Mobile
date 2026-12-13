package com.dd3boh.outertune.source.lx

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.headers
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.security.MessageDigest
import kotlin.io.encoding.Base64
import kotlin.random.Random

private const val SIGNED_URL = "https://u.y.qq.com/cgi-bin/musics.fcg"
private const val LEGACY_URL = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp"
private const val REQUEST_TIMEOUT_MS = 5_000L
internal const val QQ_SEARCH_MAX_BODY_BYTES = 1_048_576L

/** QQ 公共目录使用独立客户端，不安装账号 Cookie 或跟随重定向。 */
internal object QqSearchClient {
    private val client by lazy {
        HttpClient(OkHttp) {
            followRedirects = false
            engine {
                config {
                    followRedirects(false)
                    followSslRedirects(false)
                    retryOnConnectionFailure(false)
                }
            }
        }
    }

    private val api = QqSearchApi { request ->
        client.prepareRequest(request.url) {
            method = request.method
            headers {
                append(HttpHeaders.UserAgent, request.userAgent)
                if (request.method == HttpMethod.Get) append("Referer", "https://y.qq.com/")
            }
            request.body?.let { setBody(TextContent(it, ContentType.Application.Json)) }
        }.execute { response ->
            val body = if (response.status.isSuccess()) {
                response.bodyAsChannel().readRemaining(QQ_SEARCH_MAX_BODY_BYTES + 1).readByteArray()
            } else {
                ByteArray(0)
            }
            QqSearchResponse(response.status.value, body)
        }
    }

    suspend fun searchPage(query: String, page: Int): LxPage<LxMusicInfo> = api.searchPage(query, page)
}

internal class QqSearchRequest(val url: String, val body: String? = null) {
    val method = if (body != null) HttpMethod.Post else HttpMethod.Get
    val userAgent = if (body != null) "QQMusic 14090508(android 12)"
        else "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
}

internal class QqSearchResponse(val status: Int, val body: ByteArray)

internal class QqSearchApi(
    private val searchId: () -> String = ::newQqSearchId,
    private val requestTimeoutMillis: Long = REQUEST_TIMEOUT_MS,
    private val transport: suspend (QqSearchRequest) -> QqSearchResponse,
) {
    suspend fun searchPage(query: String, page: Int): LxPage<LxMusicInfo> {
        currentCoroutineContext().ensureActive()
        val body = signedSearchBody(query, page, searchId())
        val signed = QqSearchRequest("$SIGNED_URL?sign=${qqSearchSignature(body)}", body)
        attempt(signed, page, ::parseSignedPage)?.let { return it }

        val legacyUrl = URLBuilder(LEGACY_URL).apply {
            parameters.append("p", page.toString())
            parameters.append("n", LxSearchClient.RESULT_LIMIT.toString())
            parameters.append("w", query)
            parameters.append("format", "json")
            parameters.append("new_json", "1")
        }.buildString()
        return attempt(QqSearchRequest(legacyUrl), page, ::parseLegacyPage)
            ?: error("QQ 音乐搜索失败，请稍后重试")
    }

    private suspend fun attempt(
        request: QqSearchRequest,
        page: Int,
        parse: (JsonObject, Int) -> LxPage<LxMusicInfo>?,
    ): LxPage<LxMusicInfo>? {
        val result = try {
            withTimeoutOrNull(requestTimeoutMillis) {
                currentCoroutineContext().ensureActive()
                val response = transport(request)
                if (response.status !in 200..299 || response.body.size.toLong() > QQ_SEARCH_MAX_BODY_BYTES) {
                    return@withTimeoutOrNull null
                }
                val text = response.body.decodeToString(throwOnInvalidSequence = true)
                val root = lxJson.parseToJsonElement(text) as? JsonObject ?: return@withTimeoutOrNull null
                parse(root, page)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 底层异常可能含签名、搜索词或响应正文，只保留同平台回退信号。
            null
        }
        currentCoroutineContext().ensureActive()
        return result
    }

    private fun parseSignedPage(root: JsonObject, page: Int): LxPage<LxMusicInfo>? {
        val req = root["req"] as? JsonObject ?: return null
        if (!root.isSuccessful() || !req.isSuccessful()) return null
        val data = req["data"] as? JsonObject ?: return null
        val meta = data["meta"] as? JsonObject
        val body = data["body"]?.takeUnless { it == JsonNull }
        if (body != null && body !is JsonObject) return null
        val song = (body as? JsonObject)?.get("song")?.takeUnless { it == JsonNull }
        if (song != null && song !is JsonObject) return null
        return parsePage((song as? JsonObject)?.get("list"), page, meta?.nonNegativeTotal("sum"))
    }

    private fun parseLegacyPage(root: JsonObject, page: Int): LxPage<LxMusicInfo>? {
        if (!root.isSuccessful()) return null
        val data = root["data"] as? JsonObject ?: return null
        val song = data["song"] as? JsonObject ?: return null
        return parsePage(song["list"], page, song.nonNegativeTotal("totalnum"))
    }

    private fun parsePage(rows: JsonElement?, page: Int, total: Long?): LxPage<LxMusicInfo>? {
        val items = when (rows) {
            is JsonArray -> rows
            null, JsonNull -> if (total == 0L) JsonArray(emptyList()) else return null
            else -> return null
        }
        return LxSearchClient.songPage(items, page, total, LxSearchClient::parseQqMusicInfo)
    }

    private fun JsonObject.isSuccessful() = (this["code"] as? JsonPrimitive)?.intOrNull == 0

    private fun JsonObject.nonNegativeTotal(key: String) =
        (this[key] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }
}

// 协议参考 any-listen/any-listen-extension-online-metadata @ 0047b3c6e7d48ac0b4a35947f29cf606d29660d1
// src/onlineResource/tx/musicSearch.ts、utils/index.ts、utils/crypto.ts。对实际发送的紧凑 UTF-8 JSON 签名。
private fun signedSearchBody(query: String, page: Int, searchId: String): String = buildJsonObject {
    putJsonObject("comm") {
        put("_channelid", "0")
        put("_os_version", "6.2.9200-2")
        put("ct", "19")
        put("cv", "2151")
        put("guid", "1F70E520B2EAA7D25E11760783C53CA9")
        put("patch", "118")
        put("psrf_access_token_expiresAt", 0)
        put("psrf_qqaccess_token", "")
        put("psrf_qqopenid", "")
        put("psrf_qqunionid", "")
        put("tmeAppID", "qqmusic")
        put("tmeLoginType", 0)
        put("uin", "0")
        put("wid", "7223299733393904640")
    }
    putJsonObject("req") {
        put("module", "music.search.SearchCgiService")
        put("method", "DoSearchForQQMusicDesktop")
        putJsonObject("param") {
            put("grp", 1)
            put("num_per_page", LxSearchClient.RESULT_LIMIT)
            put("page_num", page)
            put("query", query)
            put("remoteplace", "txt.newclient.top")
            put("search_type", 0)
            put("searchid", searchId)
        }
    }
}.toString()

private fun newQqSearchId(): String = buildString(37) {
    repeat(32) { append("0123456789ABCDEF"[Random.nextInt(16)]) }
    append(Random.nextInt(100_000).toString().padStart(5, '0'))
}

private val signPrefixPositions = intArrayOf(23, 14, 6, 36, 16, 40, 7, 19)
private val signSuffixPositions = intArrayOf(16, 1, 32, 12, 19, 27, 8, 5)
private val signXorMask = intArrayOf(89, 39, 179, 150, 218, 82, 58, 252, 177, 52, 186, 123, 120, 64, 242, 133, 143, 161, 121, 179)

internal fun qqSearchSignature(body: String): String {
    val digest = MessageDigest.getInstance("SHA-1").digest(body.encodeToByteArray())
    val hex = digest.toHexString()
    val masked = ByteArray(digest.size) { i -> (digest[i].toInt() xor signXorMask[i]).toByte() }
    val middle = Base64.encode(masked).filterNot { it == '+' || it == '/' || it == '=' }
    return buildString {
        append("zzc")
        // SHA-1 只有 40 个十六进制字符，兼容 JS map(...).join('') 跳过索引 40。
        for (index in signPrefixPositions) hex.getOrNull(index)?.let { append(it) }
        append(middle)
        for (index in signSuffixPositions) append(hex[index])
    }.lowercase()
}

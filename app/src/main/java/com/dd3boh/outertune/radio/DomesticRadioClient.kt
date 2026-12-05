package com.dd3boh.outertune.radio

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 免登录的国内广播目录，播放地址只为当前频道请求，不写入磁盘。 */
internal object DomesticRadioClient {
    internal const val PAGE_LIMIT = 1000
    private const val MAX_PAGES = 3
    const val DIRECTORY_LIMIT = PAGE_LIMIT * MAX_PAGES
    private const val MAX_RESPONSE_BYTES = 1024 * 1024L
    private val base = "https://music.163.com/api/voice/broadcast/channel/".toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS).followRedirects(false).build()

    @Serializable private data class Result<T>(val code: Int, val data: T? = null)
    @Serializable private data class ChannelList(val list: List<Channel>, val hasMore: Boolean)
    @Serializable private data class Channel(
        val id: Long, val name: String? = null, val regionName: String? = null, val source: String? = null, val score: Long? = null,
    )
    @Serializable private data class Stream(val id: Long, val playUrl: String = "")
    internal data class Cursor(val id: Long = 0, val score: Long = -1)
    internal data class DirectoryPage(val stations: List<RadioStation>, val next: Cursor?, val count: Int)

    fun listUrl(categoryId: Int, cursor: Cursor = Cursor()): HttpUrl = base.newBuilder().addPathSegment("list")
        .addQueryParameter("categoryId", categoryId.toString())
        .addQueryParameter("regionId", "0")
        .addQueryParameter("limit", PAGE_LIMIT.toString())
        .addQueryParameter("lastId", cursor.id.toString())
        .addQueryParameter("score", cursor.score.toString())
        .build()

    internal fun parseDirectory(body: String): DirectoryPage {
        val result = json.decodeFromString<Result<ChannelList>>(body)
        val page = result.data?.takeIf { result.code == 200 } ?: throw IOException("广播目录响应无效")
        if (page.list.size > PAGE_LIMIT) throw IOException("广播目录超过容量")
        val stations = page.list.mapNotNull { channel ->
            val name = channel.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val region = channel.regionName ?: if (channel.id == 619L) "内蒙古" else return@mapNotNull null
            if (channel.source != "QT" || !DomesticRadioCatalog.isStationId("wyfm:${channel.id}") ||
                region == "全国" || region !in DomesticRadioCatalog.regions) return@mapNotNull null
            RadioStation("wyfm:${channel.id}", name.take(160), country = region,
                countryCode = "CN", requiresStreamLookup = true)
        }.distinctBy(RadioStation::stationUuid)
        val cursor = if (page.hasMore) {
            page.list.lastOrNull()?.takeIf { it.id > 0 }?.let { row -> row.score?.let { Cursor(row.id, it) } }
                ?: throw IOException("广播目录缺少游标")
        } else null
        return DirectoryPage(stations, cursor, page.list.size)
    }

    suspend fun fetchDirectory(categoryId: Int): RadioStationPage {
        var cursor = Cursor()
        val seen = mutableSetOf(cursor)
        val stations = mutableListOf<RadioStation>()
        var count = 0
        var canCache = true
        repeat(MAX_PAGES) {
            val response = request(listUrl(categoryId, cursor))
            canCache = canCache && response.second
            val page = parseDirectory(response.first)
            count += page.count
            stations += page.stations
            cursor = page.next ?: return RadioStationPage(stations.distinctBy(RadioStation::stationUuid), count, false, canCache)
            if (!seen.add(cursor)) throw IOException("广播目录游标重复")
        }
        throw IOException("广播目录超过分页上限")
    }

    internal fun parseStream(body: String, expectedId: String): String {
        val result = json.decodeFromString<Result<Stream>>(body)
        val stream = result.data?.takeIf { result.code == 200 && it.id.toString() == expectedId }
            ?: throw IOException("广播直播响应无效")
        val url = stream.playUrl.trim().toHttpUrlOrNull()
        if (url == null || !url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            !(url.host.endsWith(".qtfm.cn") || url.host.endsWith(".qingting.fm"))) {
            throw IOException("广播直播地址无效")
        }
        return url.toString()
    }

    suspend fun resolveStream(stationId: String): String {
        DomesticRadioCatalog.presetStream(stationId)?.let { return it }
        DomesticRadioCatalog.qingtingStream(stationId)?.let { return it }
        val id = DomesticRadioCatalog.neteaseId(stationId) ?: throw IOException("未知国内电台")
        val url = base.newBuilder().addPathSegment("currentinfo").addQueryParameter("channelId", id).build()
        return parseStream(request(url).first, id)
    }

    private suspend fun request(url: HttpUrl): Pair<String, Boolean> = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url).header("User-Agent", "AnhePlayer-Mobile/2.0")
            .header("Accept", "application/json").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("国内电台暂时无法连接"))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val value = response.use {
                        if (!it.isSuccessful) throw IOException("国内电台请求失败")
                        val source = it.body.source()
                        if (source.request(MAX_RESPONSE_BYTES + 1)) throw IOException("国内电台响应超出容量")
                        val cache = it.cacheControl
                        source.readUtf8() to (!cache.noStore && !cache.noCache && !cache.mustRevalidate)
                    }
                    if (continuation.isActive) continuation.resume(value)
                } catch (_: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(IOException("国内电台响应无法读取"))
                }
            }
        })
    }
}

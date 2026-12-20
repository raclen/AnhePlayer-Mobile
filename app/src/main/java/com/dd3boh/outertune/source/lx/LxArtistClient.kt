package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.source.SearchArtist
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** 只读取公开歌手目录元数据；播放仍经统一来源边界。 */
object LxArtistClient {
    private val api by lazy {
        LxArtistApi { url, parameters, referer ->
            val response = LxPlaylistClient.client.get(url) {
                parameters.forEach { (key, value) -> parameter(key, value) }
                header("Referer", referer)
            }
            LxPlaylistHttpResponse(response.status.value, response.body<String>())
        }
    }

    fun supports(source: LxSearchSource): Boolean = true

    suspend fun search(query: String, source: LxSearchSource, page: Int = 1): Result<LxPage<SearchArtist>> =
        if (source == LxSearchSource.QISHUI) QishuiSearchClient.searchArtists(query, page)
        else api.search(query, source, page)
}

private class ArtistResponseException(message: String) : IllegalStateException(message)

/** 注入 HTTP 与时钟以验证协议；错误提示不回显 URL、关键词或上游正文。 */
internal class LxArtistApi(
    private val request: suspend (String, Map<String, String>, String) -> LxPlaylistHttpResponse,
) {
    suspend fun search(query: String, source: LxSearchSource, page: Int = 1): Result<LxPage<SearchArtist>> = safe(source) {
        if (page < 1) throw ArtistResponseException("歌手页码必须大于零")
        val normalized = query.trim()
        if (normalized.isEmpty()) throw ArtistResponseException("搜索关键词不能为空")
        val offset = offset(page)
        val root = when (source) {
            LxSearchSource.KUGOU -> get(source, "https://mobiles.kugou.com/api/v3/search/singer", mapOf(
                "format" to "json", "keyword" to normalized, "page" to "$page", "pagesize" to "$PLAYLIST_LIMIT",
            ))
            LxSearchSource.NETEASE -> get(source, "https://music.163.com/api/search/get/web", mapOf(
                "s" to normalized, "type" to "100", "offset" to "$offset", "total" to "true",
                "limit" to "$PLAYLIST_LIMIT", "csrf_token" to "",
            ))
            LxSearchSource.QQ -> get(source, "https://c.y.qq.com/soso/fcgi-bin/client_search_cp", mapOf(
                "w" to normalized, "t" to "9", "p" to "$page", "n" to "$PLAYLIST_LIMIT", "format" to "json",
            ))
            LxSearchSource.KUWO -> get(source, "https://search.kuwo.cn/r.s", mapOf(
                "all" to normalized, "ft" to "artist", "itemset" to "new2012", "client" to "kt",
                "pn" to (page - 1).toString(), "rn" to "$PLAYLIST_LIMIT", "rformat" to "json",
                "encoding" to "utf8", "mobi" to "1",
            ))
            LxSearchSource.QISHUI -> invalidArtist(source)
        }
        when (source) {
            LxSearchSource.KUGOU -> {
                val data = root["data"]
                val rows = when (data) {
                    is JsonArray -> data
                    is JsonObject -> data["info"] as? JsonArray ?: invalidArtist(source)
                    else -> invalidArtist(source)
                }
                val total = (data as? JsonObject)?.count("total")
                artistPage(rows, page, total, source, { it.id }, ::parseKugouArtist)
            }
            LxSearchSource.NETEASE -> {
                val container = root.obj("result") ?: invalidArtist(source)
                val total = container.count("artistCount")
                val rows = container["artists"] as? JsonArray
                    ?: if (total == 0L) JsonArray(emptyList()) else invalidArtist(source)
                artistPage(rows, page, total, source, { it.id }, ::parseNeteaseArtist)
            }
            LxSearchSource.QQ -> {
                val container = root.obj("data") ?: invalidArtist(source)
                val singer = container.obj("singer") ?: invalidArtist(source)
                val total = singer.count("totalnum")
                val rows = singer["list"] as? JsonArray
                    ?: if (total == 0L) JsonArray(emptyList()) else invalidArtist(source)
                artistPage(rows, page, total, source, { it.id }, ::parseQqArtist)
            }
            LxSearchSource.KUWO -> {
                val total = root.count("TOTAL")
                val rows = root["abslist"] as? JsonArray
                    ?: if (total == 0L) JsonArray(emptyList()) else invalidArtist(source)
                val base = root.string("BASEPICPATH")
                artistPage(rows, page, total, source, { it.id }) { parseKuwoArtist(it, base) }
            }
            LxSearchSource.QISHUI -> invalidArtist(source)
        }
    }

    private suspend fun get(source: LxSearchSource, url: String, parameters: Map<String, String>): JsonObject {
        val referer = when (source) {
            LxSearchSource.KUWO -> "https://www.kuwo.cn/"
            LxSearchSource.NETEASE -> "https://music.163.com/"
            LxSearchSource.KUGOU -> "https://www.kugou.com/"
            LxSearchSource.QQ -> "https://y.qq.com/"
            LxSearchSource.QISHUI -> invalidArtist(source)
        }
        val response = request(url, parameters, referer)
        if (response.status !in 200..299 || response.body.isBlank()) invalidArtist(source)
        val root = try {
            artistJson.parseToJsonElement(response.body) as? JsonObject ?: invalidArtist(source)
        } catch (error: ArtistResponseException) {
            throw error
        } catch (_: Exception) {
            invalidArtist(source)
        }
        when (source) {
            LxSearchSource.NETEASE -> if (root.string("code") != "200") invalidArtist(source)
            LxSearchSource.KUGOU -> if (root.string("status") != "1" ||
                root.string("errcode").let { it.isNotBlank() && it != "0" }
            ) invalidArtist(source)
            LxSearchSource.QQ -> if (root.string("code") != "0") invalidArtist(source)
            LxSearchSource.KUWO -> {
                if (root.string("result").let { it.isNotBlank() && it != "ok" }) invalidArtist(source)
                if (root.string("code").let { it.isNotBlank() && it != "200" && it != "0" }) invalidArtist(source)
            }
            LxSearchSource.QISHUI -> invalidArtist(source)
        }
        return root
    }

    private suspend fun <T : Any> safe(source: LxSearchSource, action: suspend () -> T): Result<T> = try {
        currentCoroutineContext().ensureActive()
        val value = withTimeoutOrNull(PLAYLIST_TIMEOUT_MS) { action() }
            ?: throw ArtistResponseException("${source.displayName}歌手搜索请求超时，请稍后重试")
        currentCoroutineContext().ensureActive()
        Result.success(value)
    } catch (error: CancellationException) {
        throw error
    } catch (error: ArtistResponseException) {
        Result.failure(error)
    } catch (_: Exception) {
        Result.failure(ArtistResponseException("${source.displayName}歌手搜索失败，请检查网络或稍后重试"))
    }
}

private val artistJson = Json { ignoreUnknownKeys = true; isLenient = true }

private fun invalidArtist(source: LxSearchSource): Nothing =
    throw ArtistResponseException("${source.displayName}歌手服务暂不可用或返回了无效数据")

internal fun <T> artistPage(
    rows: JsonArray,
    page: Int,
    total: Long?,
    source: LxSearchSource,
    identity: (T) -> String,
    parse: (JsonObject) -> T?,
): LxPage<T> {
    val items = rows.take(PLAYLIST_LIMIT).mapNotNull { (it as? JsonObject)?.let(parse) }.distinctBy(identity)
    if (rows.isNotEmpty() && items.isEmpty()) invalidArtist(source)
    if (rows.isEmpty() && total != null && total > offset(page)) invalidArtist(source)
    // 分页按上游原始条数与页跨度推进，不因去重后不足 15 条提前截断。
    val hasMore = rows.isNotEmpty() && (total?.let { page.toLong() * PLAYLIST_LIMIT < it } ?: (rows.size >= PLAYLIST_LIMIT))
    return LxPage(items, hasMore)
}

internal fun parseKugouArtist(item: JsonObject): SearchArtist? {
    val id = item.string("singerid", "singer_id", "id").takeIf(String::isNotBlank) ?: return null
    val name = playlistText(item.string("singername", "name")).takeIf(String::isNotBlank) ?: return null
    return SearchArtist(
        id = "kg_$id",
        name = name,
        routeSource = LxSearchSource.KUGOU.sourceId,
        artistId = id,
        thumbnailUrl = playlistCover(item.string("pic", "image", "imgurl", "avatar")),
        songCount = item.string("songcount", "song_count").toIntOrNull()?.takeIf { it > 0 },
        albumCount = item.string("albumcount", "album_count").toIntOrNull()?.takeIf { it > 0 },
    )
}

internal fun parseNeteaseArtist(item: JsonObject): SearchArtist? {
    val id = item.string("id").takeIf(String::isNotBlank) ?: return null
    val name = playlistText(item.string("name")).takeIf(String::isNotBlank) ?: return null
    return SearchArtist(
        id = "wy_$id",
        name = name,
        routeSource = LxSearchSource.NETEASE.sourceId,
        artistId = id,
        thumbnailUrl = playlistCover(item.string("picUrl", "img1v1Url")),
        songCount = item.string("musicSize", "songSize").toIntOrNull()?.takeIf { it > 0 },
        albumCount = item.string("albumSize").toIntOrNull()?.takeIf { it > 0 },
    )
}

internal fun parseQqArtist(item: JsonObject): SearchArtist? {
    val id = item.string("singerMID", "singerID", "mid", "id").takeIf(String::isNotBlank) ?: return null
    val name = playlistText(item.string("singerName", "name")).takeIf(String::isNotBlank) ?: return null
    return SearchArtist(
        id = "tx_$id",
        name = name,
        routeSource = LxSearchSource.QQ.sourceId,
        artistId = id,
        thumbnailUrl = playlistCover(item.string("singerPic", "pic")),
        songCount = item.string("songNum").toIntOrNull()?.takeIf { it > 0 },
        albumCount = item.string("albumNum").toIntOrNull()?.takeIf { it > 0 },
    )
}

internal fun parseKuwoArtist(item: JsonObject, basePicPath: String = ""): SearchArtist? {
    val id = item.string("ARTISTID", "artistid", "id").takeIf(playlistIdPattern::matches) ?: return null
    val name = playlistText(item.string("ARTIST", "artist", "name")).takeIf(String::isNotBlank) ?: return null
    val picPath = item.string("PICPATH", "picpath")
    val base = item.string("BASEPICPATH").ifBlank { basePicPath }
    val cover = when {
        picPath.startsWith("http") -> picPath
        base.isNotBlank() && picPath.isNotBlank() -> base + picPath
        else -> ""
    }
    return SearchArtist(
        id = "kw_$id",
        name = name,
        routeSource = LxSearchSource.KUWO.sourceId,
        artistId = id,
        thumbnailUrl = playlistCover(cover),
        songCount = item.string("SONGNUM", "songnum").toIntOrNull()?.takeIf { it > 0 },
        albumCount = item.string("ALBUMNUM", "albumnum").toIntOrNull()?.takeIf { it > 0 },
    )
}

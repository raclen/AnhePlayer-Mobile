package com.dd3boh.outertune.source.lx

import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** 歌手详情的公开曲目列表；只读目录元数据，播放仍交给统一来源边界。 */
object LxArtistSongsClient {
    private val api by lazy {
        LxArtistSongsApi(
            request = { url, parameters, referer ->
                val response = LxPlaylistClient.client.get(url) {
                    parameters.forEach { (key, value) -> parameter(key, value) }
                    header("Referer", referer)
                }
                LxPlaylistHttpResponse(response.status.value, response.body<String>())
            },
            postRequest = { url, body, referer ->
                val response = LxPlaylistClient.client.post(url) {
                    header("Referer", referer)
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
                LxPlaylistHttpResponse(response.status.value, response.body<String>())
            },
        )
    }

    suspend fun songs(
        source: LxSearchSource,
        artistId: String,
        artistName: String,
        page: Int = 1,
    ): Result<LxPage<LxMusicInfo>> = when (source) {
        LxSearchSource.QISHUI -> QishuiSearchClient.artistTracks(artistId, page)
        else -> api.songs(source, artistId, artistName, page)
    }
}

private class ArtistSongsException(message: String) : IllegalStateException(message)

internal class LxArtistSongsApi(
    private val request: suspend (String, Map<String, String>, String) -> LxPlaylistHttpResponse,
    private val postRequest: suspend (String, String, String) -> LxPlaylistHttpResponse = { _, _, _ ->
        LxPlaylistHttpResponse(404, "")
    },
) {
    suspend fun songs(source: LxSearchSource, artistId: String, artistName: String, page: Int): Result<LxPage<LxMusicInfo>> =
        safe(source) {
            if (page < 1) throw ArtistSongsException("歌手页码必须大于零")
            val id = artistId.trim()
            if (id.isEmpty()) throw ArtistSongsException("歌手编号无效")
            when (source) {
                LxSearchSource.NETEASE -> neteaseSongs(source, id, page)
                LxSearchSource.QQ -> qqSongs(source, id, artistName, page)
                LxSearchSource.KUGOU -> kugouSongs(source, id, page)
                LxSearchSource.KUWO -> kuwoSongs(source, id, artistName, page)
                LxSearchSource.QISHUI -> throw ArtistSongsException("汽水歌手曲目由目录客户端处理")
            }
        }

    private suspend fun neteaseSongs(source: LxSearchSource, id: String, page: Int): LxPage<LxMusicInfo> {
        val limit = ARTIST_SONGS_PAGE_SIZE
        val root = get(source, "https://music.163.com/api/v1/artist/songs", mapOf(
            "id" to id, "offset" to "${(page - 1) * limit}", "limit" to "$limit",
        ))
        val songs = root["songs"] as? JsonArray
            ?: if (root.string("code") == "200") JsonArray(emptyList()) else invalidArtistSongs(source)
        val items = songs.take(limit).mapNotNull { (it as? JsonObject)?.let(LxSearchClient::parseNeteaseMusicInfo) }
            .distinctBy { it.id }
        val more = root.string("more").toBooleanStrictOrNull() ?: (songs.size >= limit)
        return LxPage(items, more && songs.isNotEmpty())
    }

    private suspend fun qqSongs(
        source: LxSearchSource,
        id: String,
        artistName: String,
        page: Int,
    ): LxPage<LxMusicInfo> {
        val limit = ARTIST_SONGS_PAGE_SIZE
        // QQ 歌手曲目接口按歌手 MID 查询；数字 ID 无法直接查询时回退按歌手名搜索歌曲。
        if (!qqMidPattern.matches(id)) return fallbackByName(source, artistName, page)
        val payload = buildJsonObject {
            putJsonObject("comm") {
                put("ct", 24); put("cv", 0); put("uin", "0"); put("format", "json")
            }
            putJsonObject("req_0") {
                put("module", "musichall.song_list_server")
                put("method", "GetSingerSongList")
                putJsonObject("param") {
                    put("singerMid", id)
                    put("begin", (page - 1) * limit)
                    put("num", limit)
                    put("order", 1)
                }
            }
        }.toString()
        val response = postRequest("https://u.y.qq.com/cgi-bin/musicu.fcg", payload, "https://y.qq.com/")
        if (response.status !in 200..299 || response.body.isBlank()) invalidArtistSongs(source)
        val root = artistSongsJson.parseToJsonElement(response.body) as? JsonObject ?: invalidArtistSongs(source)
        if (root.string("code") != "0") invalidArtistSongs(source)
        val req = root.obj("req_0") ?: invalidArtistSongs(source)
        if (req.string("code") != "0") invalidArtistSongs(source)
        val data = req.obj("data") ?: invalidArtistSongs(source)
        val list = data["songList"] as? JsonArray ?: JsonArray(emptyList())
        val items = list.take(limit).mapNotNull { entry ->
            val song = ((entry as? JsonObject)?.get("songInfo") as? JsonObject) ?: return@mapNotNull null
            LxSearchClient.parseQqMusicInfo(song)
        }.distinctBy { it.id }
        val total = data.string("totalNum").toLongOrNull()
        val hasMore = list.isNotEmpty() && (total?.let { page.toLong() * limit < it } ?: (list.size >= limit))
        return LxPage(items, hasMore)
    }

    private suspend fun kugouSongs(source: LxSearchSource, id: String, page: Int): LxPage<LxMusicInfo> {
        val limit = ARTIST_SONGS_PAGE_SIZE
        val root = get(source, "https://mobiles.kugou.com/api/v3/singer/song", mapOf(
            "singerid" to id, "page" to "$page", "pagesize" to "$limit", "version" to "9108", "plat" to "0",
        ))
        val data = root.obj("data") ?: invalidArtistSongs(source)
        val info = data["info"] as? JsonArray ?: if (data.count("total") == 0L) JsonArray(emptyList()) else invalidArtistSongs(source)
        val items = info.take(limit).mapNotNull { (it as? JsonObject)?.let(::parseKugouSong) }.distinctBy { it.id }
        val total = data.count("total")
        val hasMore = info.isNotEmpty() && (total?.let { page.toLong() * limit < it } ?: (info.size >= limit))
        return LxPage(items, hasMore)
    }

    /**
     * 酷我暂无公开无登录的歌手曲目接口，这里用歌手名搜索歌曲并按结果中的 ARTISTID 过滤，
     * 只保留确实属于该歌手的曲目；分页按上游原始页推进。
     */
    private suspend fun kuwoSongs(source: LxSearchSource, id: String, artistName: String, page: Int): LxPage<LxMusicInfo> {
        val name = artistName.trim()
        if (name.isEmpty()) return LxPage(emptyList(), false)
        val limit = ARTIST_SONGS_PAGE_SIZE
        val root = get(source, "https://search.kuwo.cn/r.s", mapOf(
            "all" to name, "ft" to "music", "itemset" to "web_2013", "client" to "kt",
            "pn" to "${page - 1}", "rn" to "$limit", "rformat" to "json", "encoding" to "utf8", "mobi" to "1",
        ))
        val rows = root["abslist"] as? JsonArray ?: if (root.count("TOTAL") == 0L) JsonArray(emptyList()) else invalidArtistSongs(source)
        val items = rows.take(limit).mapNotNull { row ->
            val item = row as? JsonObject ?: return@mapNotNull null
            if (item.string("ARTISTID") != id) return@mapNotNull null
            KuwoSearchClient.parseMusicInfo(item)
        }.distinctBy { it.id }
        val total = root.count("TOTAL")
        val hasMore = rows.isNotEmpty() && (total?.let { page.toLong() * limit < it } ?: (rows.size >= limit))
        return LxPage(items, hasMore)
    }

    private suspend fun fallbackByName(source: LxSearchSource, artistName: String, page: Int): LxPage<LxMusicInfo> {
        val name = artistName.trim()
        if (name.isEmpty()) return LxPage(emptyList(), false)
        val result = LxSearchClient.searchPage(name, source, page).getOrThrow()
        val items = result.items.filter { song ->
            song.singer.split('/', '、', ',', '&').any { it.trim().contains(name, ignoreCase = true) }
        }
        return LxPage(items, result.hasMore)
    }

    private suspend fun get(source: LxSearchSource, url: String, parameters: Map<String, String>): JsonObject {
        val referer = when (source) {
            LxSearchSource.KUWO -> "https://www.kuwo.cn/"
            LxSearchSource.NETEASE -> "https://music.163.com/"
            LxSearchSource.KUGOU -> "https://www.kugou.com/"
            LxSearchSource.QQ -> "https://y.qq.com/"
            LxSearchSource.QISHUI -> invalidArtistSongs(source)
        }
        val response = request(url, parameters, referer)
        if (response.status !in 200..299 || response.body.isBlank()) invalidArtistSongs(source)
        val root = try {
            artistSongsJson.parseToJsonElement(response.body) as? JsonObject ?: invalidArtistSongs(source)
        } catch (error: ArtistSongsException) {
            throw error
        } catch (_: Exception) {
            invalidArtistSongs(source)
        }
        when (source) {
            LxSearchSource.NETEASE -> if (root.string("code").let { it.isNotBlank() && it != "200" }) invalidArtistSongs(source)
            LxSearchSource.KUGOU -> if (root.string("status").let { it.isNotBlank() && it != "1" }) invalidArtistSongs(source)
            LxSearchSource.QQ -> if (root.string("code").let { it.isNotBlank() && it != "0" }) invalidArtistSongs(source)
            LxSearchSource.KUWO -> {
                if (root.string("result").let { it.isNotBlank() && it != "ok" }) invalidArtistSongs(source)
                if (root.string("code").let { it.isNotBlank() && it != "200" && it != "0" }) invalidArtistSongs(source)
            }
            LxSearchSource.QISHUI -> invalidArtistSongs(source)
        }
        return root
    }

    private suspend fun <T : Any> safe(source: LxSearchSource, action: suspend () -> T): Result<T> = try {
        currentCoroutineContext().ensureActive()
        val value = withTimeoutOrNull(PLAYLIST_TIMEOUT_MS) { action() }
            ?: throw ArtistSongsException("${source.displayName}歌手歌曲请求超时，请稍后重试")
        currentCoroutineContext().ensureActive()
        Result.success(value)
    } catch (error: CancellationException) {
        throw error
    } catch (error: ArtistSongsException) {
        Result.failure(error)
    } catch (error: IllegalStateException) {
        // 洛雪搜索缓存/回退抛出的安全中文提示可以直接展示。
        Result.failure(error)
    } catch (_: Exception) {
        Result.failure(ArtistSongsException("${source.displayName}歌手歌曲加载失败，请检查网络或稍后重试"))
    }
}

private val artistSongsJson = Json { ignoreUnknownKeys = true; isLenient = true }
private val qqMidPattern = Regex("[A-Za-z0-9]{1,32}")
private const val ARTIST_SONGS_PAGE_SIZE = 30

private fun invalidArtistSongs(source: LxSearchSource): Nothing =
    throw ArtistSongsException("${source.displayName}歌手歌曲服务暂不可用或返回了无效数据")

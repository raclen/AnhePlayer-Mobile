package com.dd3boh.outertune.source.tag

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okio.ByteString.Companion.decodeBase64
import java.time.Instant
import java.time.ZoneOffset

enum class TagSearchSource(val displayName: String, val badge: String) {
    NETEASE("网易云", "163"),
    QQ("QQ 音乐", "QQ"),
    KUGOU("酷狗", "KG"),
    ITUNES("Apple", "Apple"),
}

data class TagSearchCandidate(
    val id: String,
    val source: TagSearchSource,
    val title: String,
    val artist: String,
    val album: String,
    val year: String = "",
    val trackNumber: String = "",
    val discNumber: String = "",
    val genre: String = "",
    val albumArtist: String = "",
    val composer: String = "",
    val thumbnailUrl: String? = null,
    val detailCoverUrl: String? = null,
    val resolutionHint: String = "",
    val durationText: String = "",
    val durationSeconds: Int = 0,
    val supportsLyrics: Boolean = false,
    val rawSongId: String = "",
)

data class TagSearchPage(
    val items: List<TagSearchCandidate>,
    val hasMore: Boolean,
)

data class ResolvedTagDetail(
    val title: String,
    val artist: String,
    val album: String,
    val year: String = "",
    val trackNumber: String = "",
    val discNumber: String = "",
    val genre: String = "",
    val albumArtist: String = "",
    val composer: String = "",
    val coverUrl: String? = null,
    val lyrics: String? = null,
    val sourceBadge: String,
)

/**
 * 独立于洛雪脚本的公开音乐标签检索客户端（直连官方公开元数据接口）。
 */
object PublicTagSearchClient {
    internal const val PAGE_SIZE = 15
    private const val REQUEST_TIMEOUT_MS = 8_000L
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = REQUEST_TIMEOUT_MS
                connectTimeoutMillis = REQUEST_TIMEOUT_MS
                socketTimeoutMillis = REQUEST_TIMEOUT_MS
            }
            defaultRequest {
                headers.append("User-Agent", USER_AGENT)
            }
        }
    }

    suspend fun search(
        query: String,
        sourceFilter: TagSearchSource? = null,
        page: Int = 1,
    ): TagSearchPage {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank() || page < 1) return TagSearchPage(emptyList(), hasMore = false)
        val targets = if (sourceFilter != null) {
            listOf(sourceFilter)
        } else {
            listOf(TagSearchSource.NETEASE, TagSearchSource.QQ, TagSearchSource.KUGOU, TagSearchSource.ITUNES)
        }
        return coroutineScope {
            val pages = targets.map { source ->
                async {
                    withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                        runCatching { searchBySource(cleanQuery, source, page) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull()
                    }
                }
            }.awaitAll()

            val nonEmpty = targets.zip(pages).mapNotNull { (src, result) ->
                result?.let { src to it }
            }
            val anyHasMore = nonEmpty.any { it.second.hasMore }
            val merged = ArrayList<TagSearchCandidate>()
            val maxItems = nonEmpty.maxOfOrNull { it.second.items.size } ?: 0
            for (index in 0 until maxItems) {
                for ((_, pageResult) in nonEmpty) {
                    pageResult.items.getOrNull(index)?.let(merged::add)
                }
            }
            TagSearchPage(items = merged.distinctBy { it.id }, hasMore = anyHasMore)
        }
    }

    suspend fun fetchDetail(candidate: TagSearchCandidate): ResolvedTagDetail {
        val fallback = ResolvedTagDetail(
            title = candidate.title,
            artist = candidate.artist,
            album = candidate.album,
            year = candidate.year,
            trackNumber = candidate.trackNumber,
            discNumber = candidate.discNumber,
            genre = candidate.genre,
            albumArtist = candidate.albumArtist,
            composer = candidate.composer,
            coverUrl = candidate.detailCoverUrl ?: candidate.thumbnailUrl,
            lyrics = null,
            sourceBadge = candidate.source.badge,
        )
        if (candidate.source == TagSearchSource.ITUNES || candidate.rawSongId.isBlank()) {
            return fallback
        }
        return try {
            coroutineScope {
                val detailDeferred = async {
                    withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                        when (candidate.source) {
                            TagSearchSource.NETEASE -> fetchNeteaseDetail(candidate.rawSongId, fallback)
                            TagSearchSource.QQ -> fetchQqDetail(candidate.rawSongId, fallback)
                            TagSearchSource.KUGOU -> fetchKugouDetail(candidate.rawSongId, fallback)
                            TagSearchSource.ITUNES -> fallback
                        }
                    }
                }
                val lyricsDeferred = async {
                    withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                        when (candidate.source) {
                            TagSearchSource.NETEASE -> fetchNeteaseLyrics(candidate.rawSongId)
                            TagSearchSource.QQ -> fetchQqLyrics(candidate.rawSongId)
                            TagSearchSource.KUGOU -> fetchKugouLyrics(
                                hash = candidate.rawSongId,
                                durationSeconds = candidate.durationSeconds,
                                keyword = "${candidate.artist} - ${candidate.title}".trim(' ', '-'),
                            )
                            TagSearchSource.ITUNES -> null
                        }
                    }
                }
                val detail = detailDeferred.await() ?: fallback
                val lyrics = lyricsDeferred.await()?.takeIf(String::isNotBlank)
                detail.copy(lyrics = lyrics)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            fallback
        }
    }

    private suspend fun searchBySource(query: String, source: TagSearchSource, page: Int): TagSearchPage =
        when (source) {
            TagSearchSource.NETEASE -> searchNetease(query, page)
            TagSearchSource.QQ -> searchQq(query, page)
            TagSearchSource.KUGOU -> searchKugou(query, page)
            TagSearchSource.ITUNES -> searchItunes(query, page)
        }

    private suspend fun searchNetease(query: String, page: Int): TagSearchPage {
        val response = client.get("https://music.163.com/api/cloudsearch/pc") {
            parameter("s", query)
            parameter("type", 1)
            parameter("offset", (page - 1) * PAGE_SIZE)
            parameter("limit", PAGE_SIZE)
            parameter("total", true)
            header("Referer", "https://music.163.com/")
        }
        if (!response.status.isSuccess()) return TagSearchPage(emptyList(), hasMore = false)
        return parseNeteaseCloudSearch(response.body<String>(), page)
    }

    private suspend fun searchQq(query: String, page: Int): TagSearchPage {
        val response = client.get("https://c.y.qq.com/soso/fcgi-bin/client_search_cp") {
            parameter("p", page)
            parameter("n", PAGE_SIZE)
            parameter("w", query)
            parameter("format", "json")
            parameter("new_json", 1)
            header("Referer", "https://y.qq.com/")
        }
        if (!response.status.isSuccess()) return TagSearchPage(emptyList(), hasMore = false)
        return parseQqSearch(response.body<String>(), page)
    }

    private suspend fun searchKugou(query: String, page: Int): TagSearchPage {
        val response = client.get("https://mobiles.kugou.com/api/v3/search/song") {
            parameter("format", "json")
            parameter("keyword", query)
            parameter("page", page)
            parameter("pagesize", PAGE_SIZE)
            parameter("showtype", 1)
            header("Referer", "https://www.kugou.com/")
        }
        if (!response.status.isSuccess()) return TagSearchPage(emptyList(), hasMore = false)
        return parseKugouSearch(response.body<String>(), page)
    }

    private suspend fun searchItunes(query: String, page: Int): TagSearchPage {
        if (page > 5) return TagSearchPage(emptyList(), hasMore = false)
        val response = client.get("https://itunes.apple.com/search") {
            parameter("term", query)
            parameter("media", "music")
            parameter("limit", PAGE_SIZE)
            parameter("offset", (page - 1) * PAGE_SIZE)
        }
        if (!response.status.isSuccess()) return TagSearchPage(emptyList(), hasMore = false)
        return parseItunesSearch(response.body<String>(), page)
    }

    private suspend fun fetchNeteaseDetail(songId: String, fallback: ResolvedTagDetail): ResolvedTagDetail? {
        val response = client.get("https://music.163.com/api/song/detail/") {
            parameter("ids", "[$songId]")
            header("Referer", "https://music.163.com/")
        }
        if (!response.status.isSuccess()) return null
        return parseNeteaseSongDetail(response.body<String>(), fallback)
    }

    private suspend fun fetchQqDetail(songMid: String, fallback: ResolvedTagDetail): ResolvedTagDetail? {
        val response = client.get("https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg") {
            parameter("songmid", songMid)
            parameter("tpl", "yqq_song_detail")
            parameter("format", "json")
            header("Referer", "https://y.qq.com/")
        }
        if (!response.status.isSuccess()) return null
        return parseQqSongDetail(response.body<String>(), fallback)
    }

    private suspend fun fetchKugouDetail(hash: String, fallback: ResolvedTagDetail): ResolvedTagDetail? {
        val response = client.get("https://m.kugou.com/app/i/getSongInfo.php") {
            parameter("cmd", "playInfo")
            parameter("hash", hash)
            header("Referer", "https://www.kugou.com/")
        }
        if (!response.status.isSuccess()) return null
        return parseKugouSongDetail(response.body<String>(), fallback)
    }

    private suspend fun fetchNeteaseLyrics(songId: String): String? {
        val response = client.get("https://music.163.com/api/song/lyric") {
            parameter("id", songId)
            parameter("lv", 1)
            parameter("kv", 1)
            parameter("tv", -1)
            header("Referer", "https://music.163.com/")
        }
        if (!response.status.isSuccess()) return null
        val root = parseJsonObject(response.body<String>()) ?: return null
        return root.obj("lrc")?.text("lyric")?.takeIf(String::isNotBlank)
            ?: root.obj("klyric")?.text("lyric")?.takeIf(String::isNotBlank)
            ?: root.obj("tlyric")?.text("lyric")?.takeIf(String::isNotBlank)
    }

    private suspend fun fetchQqLyrics(songMid: String): String? {
        val response = client.get("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg") {
            parameter("songmid", songMid)
            parameter("format", "json")
            parameter("nobase64", 1)
            parameter("g_tk", 5381)
            header("Referer", "https://y.qq.com/")
        }
        if (!response.status.isSuccess()) return null
        val root = parseJsonObject(response.body<String>()) ?: return null
        val raw = root.text("lyric")
        if (raw.isBlank()) return null
        val decoded = if (raw.contains('[') && raw.contains(']')) {
            raw
        } else {
            raw.replace("\n", "").replace("\r", "").decodeBase64()?.toByteArray()?.toString(Charsets.UTF_8) ?: raw
        }
        return decodeHtmlEntities(decoded).takeIf(String::isNotBlank)
    }

    private suspend fun fetchKugouLyrics(hash: String, durationSeconds: Int, keyword: String): String? {
        val searchResponse = client.get("https://lyrics.kugou.com/search") {
            parameter("ver", "1")
            parameter("man", "yes")
            parameter("client", "pc")
            parameter("keyword", keyword)
            if (durationSeconds > 0) parameter("duration", (durationSeconds * 1000L).toString())
            if (hash.isNotBlank()) parameter("hash", hash)
            header("Referer", "https://www.kugou.com/")
        }
        if (!searchResponse.status.isSuccess()) return null
        val searchRoot = parseJsonObject(searchResponse.body<String>()) ?: return null
        val candidates = (searchRoot["candidates"] as? JsonArray)
            ?: (searchRoot.obj("data")?.get("candidates") as? JsonArray)
            ?: return null
        val first = candidates.asSequence()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it.text("id").isNotBlank() && it.text("accesskey").isNotBlank() }
            ?: return null
        val dl = client.get("https://lyrics.kugou.com/download") {
            parameter("ver", "1")
            parameter("client", "pc")
            parameter("id", first.text("id"))
            parameter("accesskey", first.text("accesskey"))
            parameter("fmt", "lrc")
            parameter("charset", "utf8")
            header("Referer", "https://www.kugou.com/")
        }
        if (!dl.status.isSuccess()) return null
        val dlRoot = parseJsonObject(dl.body<String>()) ?: return null
        val encoded = dlRoot.text("content").ifBlank { dlRoot.obj("data")?.text("content").orEmpty() }
        if (encoded.isBlank()) return null
        return encoded.decodeBase64()?.toByteArray()?.toString(Charsets.UTF_8)
            ?.removePrefix("\uFEFF")?.takeIf(String::isNotBlank)
    }

    internal fun parseNeteaseCloudSearch(body: String, page: Int): TagSearchPage {
        val root = parseJsonObject(body) ?: return TagSearchPage(emptyList(), hasMore = false)
        if (root.long("code") != 200L) return TagSearchPage(emptyList(), hasMore = false)
        val result = root.obj("result") ?: return TagSearchPage(emptyList(), hasMore = false)
        val songs = result.array("songs") ?: return TagSearchPage(emptyList(), hasMore = false)
        val total = result.long("songCount")
        val items = songs.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val songId = obj.text("id").ifBlank { return@mapNotNull null }
            val album = obj.obj("al") ?: obj.obj("album")
            val artists = (obj.array("ar") ?: obj.array("artists")).orEmpty()
                .mapNotNull { (it as? JsonObject)?.text("name")?.takeIf(String::isNotBlank) }
                .joinToString(" / ")
            val fullPic = normalizeHttps(album?.text("picUrl").orEmpty())
            val thumbPic = fullPic?.let { url ->
                if ("music.126.net" in url && "?" !in url) "$url?param=200y200" else url
            }
            val durationSec = obj.long("dt", "duration")?.div(1000L)?.toInt() ?: 0
            val year = yearFromEpochMs(obj.long("publishTime") ?: album?.long("publishTime"))
            val trackNo = obj.long("no")?.takeIf { it > 0L }?.toString().orEmpty()
            val discNo = obj.text("cd").filter(Char::isDigit).takeIf { it.toIntOrNull()?.let { n -> n > 0 } == true }.orEmpty()
            TagSearchCandidate(
                id = "163_$songId",
                source = TagSearchSource.NETEASE,
                title = decodeHtmlEntities(obj.text("name")),
                artist = decodeHtmlEntities(artists),
                album = decodeHtmlEntities(album?.text("name").orEmpty()),
                year = year,
                trackNumber = trackNo,
                discNumber = discNo,
                thumbnailUrl = thumbPic,
                detailCoverUrl = fullPic,
                resolutionHint = if (fullPic != null) "高清原图" else "",
                durationText = formatDuration(durationSec),
                durationSeconds = durationSec,
                supportsLyrics = true,
                rawSongId = songId,
            )
        }
        val hasMore = items.isNotEmpty() && (total?.let { page.toLong() * PAGE_SIZE < it } ?: (items.size >= PAGE_SIZE))
        return TagSearchPage(items = items, hasMore = hasMore)
    }

    internal fun parseQqSearch(body: String, page: Int): TagSearchPage {
        val root = parseJsonObject(body) ?: return TagSearchPage(emptyList(), hasMore = false)
        if (root.long("code") != 0L) return TagSearchPage(emptyList(), hasMore = false)
        val songObj = root.obj("data")?.obj("song") ?: return TagSearchPage(emptyList(), hasMore = false)
        val list = songObj.array("list") ?: return TagSearchPage(emptyList(), hasMore = false)
        val total = songObj.long("totalnum")
        val items = list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val mid = obj.text("mid", "songmid").ifBlank { return@mapNotNull null }
            val album = obj.obj("album")
            val albumMid = obj.text("albummid").ifBlank { album?.text("mid").orEmpty() }
                .takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,32}")) }
            val artists = obj.array("singer").orEmpty()
                .mapNotNull { (it as? JsonObject)?.text("name")?.takeIf(String::isNotBlank) }
                .joinToString(" / ")
            val thumb = albumMid?.let { "https://y.gtimg.cn/music/photo_new/T002R300x300M000$it.jpg" }
            val full = albumMid?.let { "https://y.gtimg.cn/music/photo_new/T002R800x800M000$it.jpg" }
            val durationSec = obj.long("interval")?.toInt() ?: 0
            val year = yearPrefix(obj.text("time_public", "pubtime"))
                .ifBlank { yearPrefix(album?.text("time_public").orEmpty()) }
            val trackNo = obj.long("index_album")?.takeIf { it > 0L }?.toString().orEmpty()
            val discNo = obj.long("index_cd")?.takeIf { it > 0L }?.toString().orEmpty()
            TagSearchCandidate(
                id = "qq_$mid",
                source = TagSearchSource.QQ,
                title = decodeHtmlEntities(obj.text("title", "songname", "name")),
                artist = decodeHtmlEntities(artists),
                album = decodeHtmlEntities(obj.text("albumname").ifBlank { album?.text("name").orEmpty() }),
                year = year,
                trackNumber = trackNo,
                discNumber = discNo,
                thumbnailUrl = thumb,
                detailCoverUrl = full,
                resolutionHint = if (full != null) "800×800" else "",
                durationText = formatDuration(durationSec),
                durationSeconds = durationSec,
                supportsLyrics = true,
                rawSongId = mid,
            )
        }
        val hasMore = items.isNotEmpty() && (total?.let { page.toLong() * PAGE_SIZE < it } ?: (items.size >= PAGE_SIZE))
        return TagSearchPage(items = items, hasMore = hasMore)
    }

    internal fun parseKugouSearch(body: String, page: Int): TagSearchPage {
        val root = parseJsonObject(body) ?: return TagSearchPage(emptyList(), hasMore = false)
        if (root.long("status") != 1L) return TagSearchPage(emptyList(), hasMore = false)
        val data = root.obj("data") ?: return TagSearchPage(emptyList(), hasMore = false)
        val infoList = data.array("info") ?: return TagSearchPage(emptyList(), hasMore = false)
        val total = data.long("total")
        val items = infoList.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val hash = obj.text("hash").ifBlank { return@mapNotNull null }
            val rawCover = obj.text("image").ifBlank { obj.obj("trans_param")?.text("union_cover").orEmpty() }
            val thumb = normalizeHttps(rawCover.replace("{size}", "150"))
            val full = normalizeHttps(rawCover.replace("{size}", "480"))
            val durationSec = obj.long("duration")?.toInt() ?: 0
            TagSearchCandidate(
                id = "kg_$hash",
                source = TagSearchSource.KUGOU,
                title = decodeHtmlEntities(obj.text("songname")),
                artist = decodeHtmlEntities(obj.text("singername")),
                album = decodeHtmlEntities(obj.text("album_name")),
                year = yearPrefix(obj.text("publish_date")),
                thumbnailUrl = thumb,
                detailCoverUrl = full,
                resolutionHint = if (full != null) "480×480" else "",
                durationText = formatDuration(durationSec),
                durationSeconds = durationSec,
                supportsLyrics = true,
                rawSongId = hash,
            )
        }
        val hasMore = items.isNotEmpty() && (total?.let { page.toLong() * PAGE_SIZE < it } ?: (items.size >= PAGE_SIZE))
        return TagSearchPage(items = items, hasMore = hasMore)
    }

    internal fun parseItunesSearch(body: String, page: Int): TagSearchPage {
        val root = parseJsonObject(body) ?: return TagSearchPage(emptyList(), hasMore = false)
        val results = root.array("results") ?: return TagSearchPage(emptyList(), hasMore = false)
        val items = results.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val trackId = obj.text("trackId").ifBlank { return@mapNotNull null }
            val art100 = normalizeHttps(obj.text("artworkUrl100"))
            val thumb = art100?.replace("100x100bb", "200x200bb")
            val full = art100?.replace("100x100bb", "1200x1200bb")
            val durationSec = obj.long("trackTimeMillis")?.div(1000L)?.toInt() ?: 0
            TagSearchCandidate(
                id = "itunes_$trackId",
                source = TagSearchSource.ITUNES,
                title = obj.text("trackName"),
                artist = obj.text("artistName"),
                album = obj.text("collectionName"),
                year = yearPrefix(obj.text("releaseDate")),
                trackNumber = obj.long("trackNumber")?.takeIf { it > 0L }?.toString().orEmpty(),
                discNumber = obj.long("discNumber")?.takeIf { it > 0L }?.toString().orEmpty(),
                genre = obj.text("primaryGenreName"),
                albumArtist = obj.text("collectionArtistName").ifBlank { obj.text("artistName") },
                thumbnailUrl = thumb,
                detailCoverUrl = full,
                resolutionHint = if (full != null) "1200×1200" else "",
                durationText = formatDuration(durationSec),
                durationSeconds = durationSec,
                supportsLyrics = false,
                rawSongId = trackId,
            )
        }
        return TagSearchPage(items = items, hasMore = items.size >= PAGE_SIZE && page < 5)
    }

    internal fun parseNeteaseSongDetail(body: String, fallback: ResolvedTagDetail): ResolvedTagDetail? {
        val root = parseJsonObject(body) ?: return null
        val song = (root.array("songs")?.firstOrNull() as? JsonObject) ?: return null
        val album = song.obj("album") ?: song.obj("al")
        val artists = (song.array("artists") ?: song.array("ar")).orEmpty()
            .mapNotNull { (it as? JsonObject)?.text("name")?.takeIf(String::isNotBlank) }
            .joinToString(" / ")
        val albumArtists = album?.array("artists").orEmpty()
            .mapNotNull { (it as? JsonObject)?.text("name")?.takeIf(String::isNotBlank) }
            .joinToString(" / ")
            .ifBlank { album?.obj("artist")?.text("name").orEmpty() }
        val year = yearFromEpochMs(album?.long("publishTime") ?: song.long("publishTime"))
        val trackNo = song.long("no")?.takeIf { it > 0L }?.toString().orEmpty()
        val discNo = song.text("disc").filter(Char::isDigit).takeIf { it.toIntOrNull()?.let { n -> n > 0 } == true }.orEmpty()
        val cover = normalizeHttps(album?.text("picUrl").orEmpty()) ?: fallback.coverUrl
        return fallback.copy(
            title = decodeHtmlEntities(song.text("name")).ifBlank { fallback.title },
            artist = decodeHtmlEntities(artists).ifBlank { fallback.artist },
            album = decodeHtmlEntities(album?.text("name").orEmpty()).ifBlank { fallback.album },
            year = year.ifBlank { fallback.year },
            trackNumber = trackNo.ifBlank { fallback.trackNumber },
            discNumber = discNo.ifBlank { fallback.discNumber },
            genre = album?.text("tags")?.takeIf(String::isNotBlank) ?: fallback.genre,
            albumArtist = decodeHtmlEntities(albumArtists).ifBlank { fallback.albumArtist },
            coverUrl = cover,
        )
    }

    internal fun parseQqSongDetail(body: String, fallback: ResolvedTagDetail): ResolvedTagDetail? {
        val root = parseJsonObject(body) ?: return null
        val song = (root.array("data")?.firstOrNull() as? JsonObject) ?: return null
        val album = song.obj("album")
        val albumMid = album?.text("mid")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,32}")) }
        val artists = song.array("singer").orEmpty()
            .mapNotNull { (it as? JsonObject)?.text("name")?.takeIf(String::isNotBlank) }
            .joinToString(" / ")
        val year = yearPrefix(song.text("time_public"))
            .ifBlank { yearPrefix(album?.text("time_public").orEmpty()) }
            .ifBlank { fallback.year }
        val trackNo = song.long("index_album")?.takeIf { it > 0L }?.toString().orEmpty()
        val discNo = song.long("index_cd")?.takeIf { it > 0L }?.toString().orEmpty()
        val cover = albumMid?.let { "https://y.gtimg.cn/music/photo_new/T002R800x800M000$it.jpg" } ?: fallback.coverUrl
        return fallback.copy(
            title = decodeHtmlEntities(song.text("title", "name")).ifBlank { fallback.title },
            artist = decodeHtmlEntities(artists).ifBlank { fallback.artist },
            album = decodeHtmlEntities(album?.text("name").orEmpty()).ifBlank { fallback.album },
            year = year,
            trackNumber = trackNo.ifBlank { fallback.trackNumber },
            discNumber = discNo.ifBlank { fallback.discNumber },
            coverUrl = cover,
        )
    }

    internal fun parseKugouSongDetail(body: String, fallback: ResolvedTagDetail): ResolvedTagDetail? {
        val root = parseJsonObject(body) ?: return null
        val rawCover = root.text("imgUrl").ifBlank { root.text("album_img") }.replace("{size}", "480")
        val cover = normalizeHttps(rawCover) ?: fallback.coverUrl
        return fallback.copy(
            title = decodeHtmlEntities(root.text("songName")).ifBlank { fallback.title },
            artist = decodeHtmlEntities(root.text("singerName")).ifBlank { fallback.artist },
            album = decodeHtmlEntities(root.text("album_name")).ifBlank { fallback.album },
            coverUrl = cover,
        )
    }

    private fun parseJsonObject(body: String): JsonObject? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        val jsonText = if (trimmed.startsWith("{")) {
            trimmed
        } else {
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            if (start >= 0 && end > start) trimmed.substring(start, end + 1) else return null
        }
        return runCatching { json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull()
    }

    private fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return ""
        return "%02d:%02d".format(seconds / 60, seconds % 60)
    }

    private fun yearFromEpochMs(ms: Long?): String {
        val value = ms?.takeIf { it > 0L } ?: return ""
        return runCatching {
            Instant.ofEpochMilli(value).atZone(ZoneOffset.UTC).year
                .takeIf { it in 1900..2100 }?.toString().orEmpty()
        }.getOrDefault("")
    }

    private fun yearPrefix(raw: String): String =
        Regex("^(\\d{4})").find(raw.trim())?.groupValues?.getOrNull(1)
            ?.takeIf { it.toIntOrNull() in 1900..2100 }
            .orEmpty()

    private fun normalizeHttps(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        val fixed = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed.replaceFirst("http://", "https://")
        return fixed.takeIf { it.startsWith("https://") }
    }

    private val htmlEntityRegex = Regex("&(?:amp|lt|gt|quot|apos|nbsp|#\\d+|#x[0-9a-fA-F]+);")

    private fun decodeHtmlEntities(value: String): String {
        if ('&' !in value) return value
        return htmlEntityRegex.replace(value) { match ->
            when (val entity = match.value) {
                "&amp;" -> "&"
                "&lt;" -> "<"
                "&gt;" -> ">"
                "&quot;" -> "\""
                "&apos;" -> "'"
                "&nbsp;" -> " "
                else -> {
                    val code = if (entity.startsWith("&#x", ignoreCase = true)) {
                        entity.substring(3, entity.length - 1).toIntOrNull(16)
                    } else {
                        entity.substring(2, entity.length - 1).toIntOrNull()
                    }
                    code?.takeIf { Character.isValidCodePoint(it) && it !in 0xD800..0xDFFF }
                        ?.let { String(Character.toChars(it)) } ?: ""
                }
            }
        }
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.text(vararg keys: String): String =
        keys.firstNotNullOfOrNull { (this[it] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank) }.orEmpty()
    private fun JsonObject.long(vararg keys: String): Long? =
        keys.firstNotNullOfOrNull { (this[it] as? JsonPrimitive)?.longOrNull }
}

package com.dd3boh.outertune.source.subsonic

import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 无 UI/DI 依赖的 Subsonic 协议客户端，每个实例绑定一台服务器账号。
 *
 * 支持随机 salt + MD5 token 认证，以及仅发送 apiKey 的 API Key 认证。
 * 不对失败请求自动重试，避免服务器登录限流或重复写操作。
 */
class SubsonicClient(val account: SubsonicServerAccount) {
    private val restBaseUrl: HttpUrl by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        normalizeRestBaseUrl(account.baseUrl)
    }

    private val apiVersion: String
        get() = account.apiVersion.trim().ifBlank { DEFAULT_API_VERSION }

    /** 仅用于进程内目录缓存和协议能力记忆的脱敏键，不包含任何凭据。 */
    private val cacheScopeKey: String
        get() = "${account.id}|${account.baseUrl}|${account.username}|${account.authMode.name}|$apiVersion"

    /**
     * 测试连接并探测服务器能力。
     *
     * OpenSubsonic 服务器会额外探测 getOpenSubsonicExtensions；该探测失败不影响 ping 成功，
     * 此时扩展集合为空。调用方可把返回值写回账号配置。
     */
    suspend fun ping(): SubsonicServerInfo {
        val envelope = requestEnvelope("ping")
        val openSubsonic = envelope.bool("openSubsonic") == true
        val extensions = if (openSubsonic) loadOpenSubsonicExtensions() else emptySet()
        return SubsonicServerInfo(
            serverType = envelope.text("type").orEmpty(),
            serverVersion = envelope.text("serverVersion").orEmpty(),
            apiVersion = envelope.text("version")?.takeIf { it.isNotBlank() } ?: apiVersion,
            openSubsonic = openSubsonic,
            extensions = extensions,
        )
    }

    /** 搜索歌曲、专辑和艺人；空白关键词直接返回空结果。 */
    suspend fun search(query: String): SubsonicSearchResult {
        val keyword = query.trim()
        if (keyword.isEmpty()) return SubsonicSearchResult()
        val params = listOf(
            "query" to keyword,
            "songCount" to DEFAULT_SEARCH_SONG_COUNT.toString(),
            "songOffset" to "0",
            "albumCount" to DEFAULT_SEARCH_ALBUM_COUNT.toString(),
            "albumOffset" to "0",
            "artistCount" to DEFAULT_SEARCH_ARTIST_COUNT.toString(),
            "artistOffset" to "0",
        )
        val payload = searchResultPayload(params)
        return withContext(Dispatchers.Default) {
            SubsonicSearchResult(
                songs = parseSongs(payload.objects("song")).songs,
                albums = payload.objects("album").mapNotNull { parseAlbum(it) },
                artists = payload.objects("artist").mapNotNull { parseArtist(it) },
            )
        }
    }

    /** 仅按歌曲维度搜索并支持偏移分页，供统一搜索列表翻页使用。 */
    suspend fun searchSongs(
        query: String,
        songCount: Int = DEFAULT_SEARCH_SONG_COUNT,
        songOffset: Int = 0,
    ): List<MediaMetadata> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return emptyList()
        val params = listOf(
            "query" to keyword,
            "songCount" to songCount.coerceIn(1, MAX_SEARCH_SONG_COUNT).toString(),
            "songOffset" to songOffset.coerceAtLeast(0).toString(),
            "albumCount" to "0",
            "artistCount" to "0",
        )
        val parsed = searchWithFallback(params, "song") { objects ->
            parseSongs(objects).songs
        }
        return parsed
    }

    /** 仅按专辑维度搜索并支持偏移分页，避免附带查询歌曲和艺人。 */
    suspend fun searchAlbums(
        query: String,
        albumCount: Int = DEFAULT_SEARCH_ALBUM_COUNT,
        albumOffset: Int = 0,
    ): List<SubsonicAlbum> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return emptyList()
        val params = listOf(
            "query" to keyword,
            "songCount" to "0",
            "albumCount" to albumCount.coerceIn(1, MAX_SEARCH_ALBUM_COUNT).toString(),
            "albumOffset" to albumOffset.coerceAtLeast(0).toString(),
            "artistCount" to "0",
        )
        return searchWithFallback(params, "album") { objects ->
            objects.mapNotNull(::parseAlbum).distinctBy { it.id }
        }
    }

    /** 仅按艺人维度搜索并支持偏移分页；search3/search2 均为空时回退全量艺人子串匹配。 */
    suspend fun searchArtists(
        query: String,
        artistCount: Int = DEFAULT_SEARCH_ARTIST_COUNT,
        artistOffset: Int = 0,
    ): List<SubsonicArtist> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return emptyList()
        val count = artistCount.coerceIn(1, MAX_SEARCH_ARTIST_COUNT)
        val offset = artistOffset.coerceAtLeast(0)
        val params = listOf(
            "query" to keyword,
            "songCount" to "0",
            "albumCount" to "0",
            "artistCount" to count.toString(),
            "artistOffset" to offset.toString(),
        )
        val remote = searchWithFallback(params, "artist") { objects ->
            objects.mapNotNull(::parseArtist).distinctBy { it.id }
        }
        if (remote.isNotEmpty()) return remote
        // 部分服务器对中文/非前缀艺人名检索不完整，空结果时回退本地不区分大小写子串匹配。
        val allArtists = artists()
        return withContext(Dispatchers.Default) {
            filterArtistsByQuery(allArtists, keyword)
                .drop(offset)
                .take(count)
        }
    }

    /**
     * 在服务器歌单目录中按名称搜索并支持偏移分页。
     * Subsonic 没有服务端歌单搜索接口，这里复用短时目录缓存并在后台线程过滤。
     */
    suspend fun searchPlaylists(
        query: String,
        playlistCount: Int = DEFAULT_SEARCH_PLAYLIST_COUNT,
        playlistOffset: Int = 0,
    ): List<SubsonicPlaylist> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return emptyList()
        val allPlaylists = playlists()
        return withContext(Dispatchers.Default) {
            allPlaylists
                .filter { it.name.contains(keyword, ignoreCase = true) }
                .drop(playlistOffset.coerceAtLeast(0))
                .take(playlistCount.coerceIn(1, MAX_SEARCH_PLAYLIST_COUNT))
        }
    }

    /** 在服务器收藏歌曲中按歌名或歌手过滤并支持偏移分页，复用短时收藏缓存避免翻页重拉全量目录。 */
    suspend fun searchFavorites(
        query: String,
        songCount: Int = DEFAULT_SEARCH_SONG_COUNT,
        songOffset: Int = 0,
    ): List<MediaMetadata> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return emptyList()
        val allStarred = starred()
        return withContext(Dispatchers.Default) {
            allStarred
                .filter { song ->
                    song.title.contains(keyword, ignoreCase = true) ||
                        song.artists.any { it.name.contains(keyword, ignoreCase = true) }
                }
                .drop(songOffset.coerceAtLeast(0))
                .take(songCount.coerceIn(1, MAX_SEARCH_SONG_COUNT))
        }
    }

    /** 获取有限数量的专辑列表，默认按名称排序。 */
    suspend fun albums(): List<SubsonicAlbum> =
        loadAlbums(type = "alphabeticalByName", size = DEFAULT_ALBUM_LIMIT, offset = 0)

    /** 分页获取专辑列表，供音乐服务器页面按需滚动加载。 */
    suspend fun albumsPage(
        size: Int = DEFAULT_ALBUM_PAGE_SIZE,
        offset: Int = 0,
    ): List<SubsonicAlbum> =
        loadAlbums(type = "alphabeticalByName", size = size, offset = offset)

    /** 获取全部艺人（合并 getArtists 的各索引分组，短时复用内存缓存）。 */
    suspend fun artists(forceRefresh: Boolean = false): List<SubsonicArtist> {
        val scopeKey = cacheScopeKey
        if (!forceRefresh) {
            ARTISTS_CACHE.get(scopeKey)?.let { return it }
        }
        val envelope = requestEnvelope("getArtists")
        val container = envelope.obj("artists") ?: return emptyList()
        val parsed = withContext(Dispatchers.Default) {
            val indexed = container.objects("index").flatMap { it.objects("artist") }
            (indexed + container.objects("artist"))
                .mapNotNull { parseArtist(it) }
                .distinctBy { it.id }
        }
        ARTISTS_CACHE.put(scopeKey, parsed)
        return parsed
    }

    /** 获取服务器账号可见的歌单，短时间内复用进程内缓存避免翻页和换词重复全量拉取。 */
    suspend fun playlists(forceRefresh: Boolean = false): List<SubsonicPlaylist> {
        val scopeKey = cacheScopeKey
        if (!forceRefresh) {
            PLAYLISTS_CACHE.get(scopeKey)?.let { return it }
        }
        val envelope = requestEnvelope("getPlaylists")
        val parsed = withContext(Dispatchers.Default) {
            val container = envelope.obj("playlists") ?: return@withContext emptyList()
            container.objects("playlist")
                .mapNotNull { parsePlaylist(it) }
                .distinctBy { it.id }
        }
        PLAYLISTS_CACHE.put(scopeKey, parsed)
        return parsed
    }

    /** 获取当前账号收藏的歌曲；老服务器自动回退 getStarred 并记住能力，短时间内复用进程内缓存。 */
    suspend fun starred(forceRefresh: Boolean = false): List<MediaMetadata> {
        val scopeKey = cacheScopeKey
        if (!forceRefresh) {
            STARRED_CACHE.get(scopeKey)?.let { return it }
        }
        val parsed = if (scopeKey in LEGACY_STARRED_SERVERS) {
            fetchLegacyStarred()
        } else {
            val primaryEnvelope = try {
                requestEnvelope("getStarred2")
            } catch (error: SubsonicException) {
                if (error.code !in LEGACY_FALLBACK_CODES) throw error
                null
            }
            val primaryPayload = primaryEnvelope?.obj("starred2")
            if (primaryPayload != null) {
                withContext(Dispatchers.Default) {
                    parseSongs(primaryPayload.objects("song"), defaultStarred = true).songs
                }
            } else {
                fetchLegacyStarred().also { LEGACY_STARRED_SERVERS.add(scopeKey) }
            }
        }
        STARRED_CACHE.put(scopeKey, parsed)
        return parsed
    }

    private suspend fun fetchLegacyStarred(): List<MediaMetadata> {
        val fallbackEnvelope = try {
            requestEnvelope("getStarred")
        } catch (error: SubsonicException) {
            if (error.code == 70) return emptyList()
            throw error
        }
        val payload = fallbackEnvelope.obj("starred")
            ?: fallbackEnvelope.obj("starred2")
            ?: return emptyList()
        return withContext(Dispatchers.Default) {
            parseSongs(payload.objects("song"), defaultStarred = true).songs
        }
    }

    /** 获取专辑曲目；专辑不存在时返回空列表。 */
    suspend fun albumSongs(id: String): List<MediaMetadata> {
        val safeId = requireId(id, "专辑 ID")
        val album = try {
            requestEnvelope("getAlbum", listOf("id" to safeId)).obj("album")
        } catch (error: SubsonicException) {
            if (error.code == 70) return emptyList()
            throw error
        } ?: return emptyList()
        return parseSongs(album.objects("song"), parentAlbum = album).songs
    }

    /**
     * 获取艺人的曲目：先读取艺人专辑列表，再合并有限数量专辑中的歌曲。
     *
     * 为避免大型艺人生成过多请求，最多读取前 [MAX_ARTIST_ALBUMS] 张专辑。
     */
    suspend fun artistSongs(id: String): List<MediaMetadata> {
        val safeId = requireId(id, "艺人 ID")
        val artist = try {
            requestEnvelope("getArtist", listOf("id" to safeId)).obj("artist")
        } catch (error: SubsonicException) {
            if (error.code == 70) return emptyList()
            throw error
        } ?: return emptyList()
        val albumIds = artist.objects("album")
            .mapNotNull { it.text("id")?.takeIf { value -> value.isNotBlank() } }
            .distinct()
            .take(MAX_ARTIST_ALBUMS)
        if (albumIds.isEmpty()) return emptyList()

        val semaphore = Semaphore(ARTIST_ALBUM_CONCURRENCY)
        val albumSongs = coroutineScope {
            albumIds.map { albumId ->
                async {
                    semaphore.withPermit {
                        val album = try {
                            requestEnvelope("getAlbum", listOf("id" to albumId)).obj("album")
                        } catch (error: SubsonicException) {
                            if (error.code == 70) return@withPermit emptyList()
                            throw error
                        } ?: return@withPermit emptyList()
                        withContext(Dispatchers.Default) {
                            parseSongs(album.objects("song"), parentAlbum = album).songs
                        }
                    }
                }
            }.awaitAll()
        }
        return albumSongs.flatten().distinctBy { it.id }
    }

    /** 获取歌单曲目；歌单不存在时返回空列表。 */
    suspend fun playlistSongs(id: String): List<MediaMetadata> {
        val safeId = requireId(id, "歌单 ID")
        val playlist = try {
            requestEnvelope("getPlaylist", listOf("id" to safeId)).obj("playlist")
        } catch (error: SubsonicException) {
            if (error.code == 70) return emptyList()
            throw error
        } ?: return emptyList()
        return withContext(Dispatchers.Default) {
            parseSongs(playlist.objects("entry")).songs
        }
    }

    /** 收藏或取消收藏一首歌曲。 */
    suspend fun star(songId: String, starred: Boolean) {
        val safeId = requireId(songId, "歌曲 ID")
        requestEnvelope(
            endpoint = if (starred) "star" else "unstar",
            params = listOf("id" to safeId),
        )
        invalidateStarredCache(account.id)
        SubsonicSearch.invalidateFavorites(account.id)
    }

    /**
     * 获取歌词文本：结构化歌词转为 LRC，旧接口返回纯文本；没有歌词时返回 null。
     */
    suspend fun lyrics(songId: String): String? =
        structuredLyrics(songId)?.toLrc()?.takeIf { it.isNotBlank() }

    /**
     * 获取结构化歌词。
     *
     * 支持 OpenSubsonic getLyricsBySongId 时读取 structuredLyrics；否则通过 getSong 取
     * 艺人/标题后调用 getLyrics 读取纯文本歌词。没有歌词时返回 null。
     */
    suspend fun structuredLyrics(songId: String): SubsonicLyrics? {
        val safeId = requireId(songId, "歌曲 ID")
        val scopeKey = cacheScopeKey
        val knownUnsupported = (account.openSubsonic && account.extensions.isNotEmpty() && "songLyrics" !in account.extensions) ||
            scopeKey in LEGACY_LYRICS_SERVERS
        if (!knownUnsupported) {
            try {
                val envelope = requestEnvelope("getLyricsBySongId", listOf("id" to safeId))
                parseStructuredLyrics(envelope)?.let { return it }
            } catch (error: SubsonicException) {
                if (error.code in LEGACY_FALLBACK_CODES) {
                    LEGACY_LYRICS_SERVERS.add(scopeKey)
                } else {
                    throw error
                }
            }
        }

        val song = try {
            requestEnvelope("getSong", listOf("id" to safeId)).obj("song")
        } catch (error: SubsonicException) {
            if (error.code == 70) return null
            throw error
        } ?: return null
        val artist = song.text("artist")?.takeIf { it.isNotBlank() }
            ?: song.text("displayArtist")?.takeIf { it.isNotBlank() }
            ?: return null
        val title = song.text("title")?.takeIf { it.isNotBlank() } ?: return null
        val legacyEnvelope = try {
            requestEnvelope("getLyrics", listOf("artist" to artist, "title" to title))
        } catch (error: SubsonicException) {
            if (error.code == 70) return null
            throw error
        }
        val lyricsObject = legacyEnvelope.obj("lyrics") ?: return null
        val value = listOf("value", "content", "text").firstNotNullOfOrNull { key ->
            lyricsObject.text(key)?.takeIf { it.isNotBlank() }
        } ?: return null
        return SubsonicLyrics(plainText = value)
    }

    /**
     * 生成带认证参数的直出流地址（format=raw），尽量保留原文件与 Range 能力。
     *
     * 返回值含临时认证参数，只用于当前请求，不要写入日志。
     */
    fun streamUrl(songId: String): String {
        val safeId = requireId(songId, "歌曲 ID")
        return authenticatedUrl(
            endpoint = "stream",
            params = listOf("id" to safeId, "format" to "raw"),
            // f 只决定协议错误的响应格式，不改变原始音频格式。
            includeJson = true,
        )
    }

    /** 生成带认证参数的下载地址；返回值含临时认证参数，不要写入日志。 */
    fun downloadUrl(songId: String): String {
        val safeId = requireId(songId, "歌曲 ID")
        return authenticatedUrl("download", listOf("id" to safeId), includeJson = false)
    }

    /** 只有真正加载图片时才生成认证地址，且不把它交给图片缓存或错误报告。 */
    internal suspend fun coverArtBytes(id: String, sizePx: Int? = null): ByteArray {
        val request = Request.Builder()
            .url(authenticatedUrl("getCoverArt", coverArtParams(id, sizePx), includeJson = false))
            .header("User-Agent", USER_AGENT)
            .build()
        // 封面请求走独立 OkHttpClient 与 Dispatcher，避免大图下载占满单 host 队列阻塞搜索 API。
        return executeRequest(ARTWORK_HTTP_CLIENT, request) { response ->
            if (!response.isSuccessful) throw IOException("音乐服务器封面请求失败（HTTP ${response.code}）")
            val source = response.body.source()
            if (source.request(MAX_COVER_BYTES + 1L)) throw IOException("音乐服务器封面过大")
            source.readByteArray()
        }
    }

    internal fun coverArtParams(id: String, sizePx: Int?): List<Pair<String, String>> = buildList {
        add("id" to id)
        sizePx?.takeIf { it > 0 }?.let { add("size" to it.toString()) }
    }

    private suspend fun loadAlbums(type: String, size: Int, offset: Int): List<SubsonicAlbum> {
        val params = listOf(
            "type" to type,
            "size" to size.coerceIn(1, MAX_ALBUM_PAGE_SIZE).toString(),
            "offset" to offset.coerceAtLeast(0).toString(),
        )
        val envelope = try {
            requestEnvelope("getAlbumList2", params)
        } catch (error: SubsonicException) {
            if (error.code !in LEGACY_FALLBACK_CODES) throw error
            return legacyAlbums(params)
        }
        val container = envelope.obj("albumList2") ?: return legacyAlbums(params)
        return container.objects("album").mapNotNull { parseAlbum(it) }
    }

    private suspend fun legacyAlbums(params: List<Pair<String, String>>): List<SubsonicAlbum> =
        requestEnvelope("getAlbumList", params)
            .obj("albumList")
            ?.objects("album")
            ?.mapNotNull { parseAlbum(it) }
            ?: throw IOException("音乐服务器专辑列表响应格式无效")

    private suspend fun loadOpenSubsonicExtensions(): Set<String> {
        return try {
            val envelope = requestEnvelope("getOpenSubsonicExtensions", authenticated = false)
            val names = LinkedHashSet<String>()
            envelope.array("openSubsonicExtensions").forEach { element ->
                when (element) {
                    is JsonObject -> element.text("name")?.takeIf { it.isNotBlank() }?.let(names::add)
                    is JsonPrimitive -> element.contentOrNull?.takeIf { it.isNotBlank() }?.let(names::add)
                    else -> Unit
                }
            }
            names
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            emptySet()
        }
    }

    private suspend fun <T> searchWithFallback(
        params: List<Pair<String, String>>,
        itemKey: String,
        parse: (List<JsonObject>) -> List<T>,
    ): List<T> {
        val scopeKey = cacheScopeKey
        if (scopeKey in LEGACY_SEARCH2_SERVERS) {
            val payload = requestSearch2(params)
            return withContext(Dispatchers.Default) { parse(payload.objects(itemKey)) }
        }
        val primary = try {
            requestEnvelope("search3", params)
        } catch (error: SubsonicException) {
            if (error.code !in LEGACY_FALLBACK_CODES) throw error
            val payload = requestSearch2(params).also { LEGACY_SEARCH2_SERVERS.add(scopeKey) }
            return withContext(Dispatchers.Default) { parse(payload.objects(itemKey)) }
        }
        val primaryPayload = primary.obj("searchResult3") ?: primary.obj("searchResult2")
        if (primaryPayload != null) {
            val parsed = withContext(Dispatchers.Default) { parse(primaryPayload.objects(itemKey)) }
            if (parsed.isNotEmpty()) return parsed
            // search3 对中文/子串返回空时，再尝试一次 search2，不永久标记为旧服务器。
            val fallbackPayload = runCatching { requestSearch2(params) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: return parsed
            val fallbackParsed = withContext(Dispatchers.Default) { parse(fallbackPayload.objects(itemKey)) }
            return fallbackParsed.ifEmpty { parsed }
        }
        val payload = requestSearch2(params).also { LEGACY_SEARCH2_SERVERS.add(scopeKey) }
        return withContext(Dispatchers.Default) { parse(payload.objects(itemKey)) }
    }

    private suspend fun searchResultPayload(params: List<Pair<String, String>>): JsonObject {
        val scopeKey = cacheScopeKey
        if (scopeKey in LEGACY_SEARCH2_SERVERS) {
            return requestSearch2(params)
        }
        val primary = try {
            requestEnvelope("search3", params)
        } catch (error: SubsonicException) {
            if (error.code !in LEGACY_FALLBACK_CODES) throw error
            return requestSearch2(params).also { LEGACY_SEARCH2_SERVERS.add(scopeKey) }
        }
        primary.obj("searchResult3")?.let { return it }
        primary.obj("searchResult2")?.let { return it }
        return requestSearch2(params).also { LEGACY_SEARCH2_SERVERS.add(scopeKey) }
    }

    private suspend fun requestSearch2(params: List<Pair<String, String>>): JsonObject =
        requestEnvelope("search2", params).obj("searchResult2")
            ?: throw IOException("音乐服务器搜索响应格式无效")

    private fun parseAlbum(item: JsonObject, fallbackArtist: String? = null): SubsonicAlbum? {
        val id = item.text("id")?.takeIf { it.isNotBlank() } ?: return null
        val title = item.text("name")?.takeIf { it.isNotBlank() }
            ?: item.text("title")?.takeIf { it.isNotBlank() }
            ?: item.text("album").orEmpty()
        val artist = item.text("artist")?.takeIf { it.isNotBlank() }
            ?: fallbackArtist.orEmpty()
        return SubsonicAlbum(
            id = id,
            title = title,
            artist = artist,
            artistId = item.text("artistId")?.takeIf { it.isNotBlank() },
            coverArt = item.text("coverArt")?.takeIf { it.isNotBlank() },
            songCount = item.int("songCount") ?: item.objects("song").size,
            year = item.int("year")?.takeIf { it > 0 },
        )
    }

    private fun parseArtist(item: JsonObject): SubsonicArtist? {
        val id = item.text("id")?.takeIf { it.isNotBlank() } ?: return null
        val name = item.text("name")?.takeIf { it.isNotBlank() } ?: return null
        return SubsonicArtist(
            id = id,
            name = name,
            albumCount = item.int("albumCount") ?: item.objects("album").size,
            coverArt = item.text("coverArt")?.takeIf { it.isNotBlank() },
        )
    }

    private fun parsePlaylist(item: JsonObject): SubsonicPlaylist? {
        val id = item.text("id")?.takeIf { it.isNotBlank() } ?: return null
        val name = item.text("name")?.takeIf { it.isNotBlank() }
            ?: item.text("title")?.takeIf { it.isNotBlank() }
            ?: ""
        return SubsonicPlaylist(
            id = id,
            name = name,
            songCount = item.int("songCount") ?: item.objects("entry").size,
            coverArt = item.text("coverArt")?.takeIf { it.isNotBlank() },
        )
    }

    private fun parseSongs(
        items: List<JsonObject>,
        parentAlbum: JsonObject? = null,
        defaultStarred: Boolean = false,
    ): ParsedSongs {
        val songs = ArrayList<MediaMetadata>(items.size)
        items.forEach { item ->
            parseSong(item, parentAlbum, defaultStarred)?.let(songs::add)
        }
        return ParsedSongs(songs)
    }

    private fun parseSong(
        item: JsonObject,
        parentAlbum: JsonObject? = null,
        defaultStarred: Boolean = false,
    ): MediaMetadata? {
        val remoteId = item.text("id")?.takeIf { it.isNotBlank() } ?: return null
        val albumName = item.text("album")?.takeIf { it.isNotBlank() }
            ?: parentAlbum?.text("name")?.takeIf { it.isNotBlank() }
            ?: parentAlbum?.text("title")?.takeIf { it.isNotBlank() }
        val albumId = item.text("albumId")?.takeIf { it.isNotBlank() }
            ?: parentAlbum?.text("id")?.takeIf { it.isNotBlank() }
        val album = if (albumName != null || albumId != null) {
            MediaMetadata.Album(id = albumId.orEmpty(), title = albumName.orEmpty())
        } else null

        val namedArtists = item.objects("artists").mapNotNull { artist ->
            val artistName = artist.text("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            MediaMetadata.Artist(
                id = artist.text("id")?.takeIf { it.isNotBlank() },
                name = artistName,
            )
        }
        val artists = if (namedArtists.isNotEmpty()) {
            namedArtists
        } else {
            val artistName = item.text("displayArtist")?.takeIf { it.isNotBlank() }
                ?: item.text("artist")?.takeIf { it.isNotBlank() }
                ?: "未知艺人"
            listOf(
                MediaMetadata.Artist(
                    id = item.text("artistId")?.takeIf { it.isNotBlank() }
                        ?: parentAlbum?.text("artistId")?.takeIf { it.isNotBlank() },
                    name = artistName,
                ),
            )
        }

        val suffix = item.text("suffix")
            ?.trim()
            ?.removePrefix(".")
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        val coverArtId = item.text("coverArt")?.takeIf { it.isNotBlank() }
            ?: parentAlbum?.text("coverArt")?.takeIf { it.isNotBlank() }
        val genreName = item.text("genre")?.takeIf { it.isNotBlank() }
            ?: parentAlbum?.text("genre")?.takeIf { it.isNotBlank() }
        val year = item.int("year")?.takeIf { it > 0 }
            ?: parentAlbum?.int("year")?.takeIf { it > 0 }
        return MediaMetadata(
            id = "subsonic:${account.id}:$remoteId",
            title = item.text("title")?.takeIf { it.isNotBlank() } ?: "未知歌曲",
            artists = artists,
            duration = item.int("duration")?.coerceAtLeast(0) ?: 0,
            thumbnailUrl = SubsonicArtwork.reference(account.id, coverArtId),
            trackNumber = item.int("track")?.takeIf { it > 0 },
            discNumber = item.int("discNumber")?.takeIf { it > 0 },
            album = album,
            genre = genreName?.let { listOf(MediaMetadata.Genre(id = null, title = it)) },
            year = year,
            source = "subsonic:${account.id}",
            sourceId = remoteId,
            sourceData = suffix,
            liked = defaultStarred || item.isStarred(),
            isLocal = false,
        )
    }

    private fun parseStructuredLyrics(envelope: JsonObject): SubsonicLyrics? {
        val entries = envelope.obj("lyricsList")?.objects("structuredLyrics")
            ?: envelope.objects("structuredLyrics").takeIf { it.isNotEmpty() }
            ?: return null
        val groups = entries.mapNotNull { item ->
            val lines = item.objects("line").mapNotNull { line ->
                val value = line.text("value") ?: line.text("text") ?: return@mapNotNull null
                val startMs = line.long("start")
                if (value.isEmpty() && startMs == null) return@mapNotNull null
                SubsonicLyricLine(
                    startMs = startMs?.takeIf { it >= 0 },
                    text = value,
                )
            }
            if (lines.none { it.text.isNotBlank() }) return@mapNotNull null
            val synced = item.bool("synced") ?: lines.any { it.startMs != null }
            SubsonicStructuredLyrics(
                language = item.text("lang").orEmpty(),
                displayArtist = item.text("displayArtist").orEmpty(),
                displayTitle = item.text("displayTitle").orEmpty(),
                offsetMs = item.long("offset") ?: 0L,
                synced = synced,
                lines = lines,
                kind = item.text("kind").orEmpty(),
            )
        }
        val selected = selectPreferredStructuredLyrics(groups) ?: return null
        val plainText = if (!selected.synced && selected.lines.none { it.startMs != null }) {
            selected.lines.joinToString("\n") { it.text }
        } else ""
        return SubsonicLyrics(
            lines = selected.lines,
            synced = selected.synced,
            offsetMs = selected.offsetMs,
            language = selected.language,
            displayArtist = selected.displayArtist,
            displayTitle = selected.displayTitle,
            plainText = plainText,
            structuredLyrics = groups,
        )
    }

    private fun languagePriority(language: String): Int = when (language.trim().lowercase(Locale.ROOT)) {
        "eng", "en" -> 0
        "zho", "chi", "zh", "zh-cn", "zh-hans" -> 1
        "", "none", "xxx", "und" -> 2
        else -> 3
    }

    private fun authenticatedUrl(
        endpoint: String,
        params: List<Pair<String, String>>,
        includeJson: Boolean,
    ): String {
        val builder = restBaseUrl.newBuilder().addPathSegment("$endpoint.view")
        appendCommonParameters(builder, includeJson)
        appendAuthenticationParameters(builder)
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build().toString()
    }

    private suspend fun requestEnvelope(
        endpoint: String,
        params: List<Pair<String, String>> = emptyList(),
        authenticated: Boolean = true,
    ): JsonObject {
        val builder = restBaseUrl.newBuilder().addPathSegment("$endpoint.view")
        appendCommonParameters(builder, includeJson = true)
        if (authenticated) appendAuthenticationParameters(builder)
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val request = Request.Builder()
            .url(builder.build())
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        // JSON 解析在 OkHttp 后台线程完成，避免大响应体反序列化阻塞主线程。
        return executeRequest(API_HTTP_CLIENT, request) { response ->
            val source = response.body.source()
            if (source.request(MAX_RESPONSE_BYTES + 1L)) throw IOException("音乐服务器响应过大")
            val rawBody = source.readUtf8()
            if (!response.isSuccessful) {
                parseFailure(rawBody)?.let { throw it }
                throw IOException("音乐服务器请求失败（HTTP ${response.code}）")
            }
            parseEnvelope(rawBody)
        }
    }

    private fun appendCommonParameters(builder: HttpUrl.Builder, includeJson: Boolean) {
        if (includeJson) builder.addQueryParameter("f", "json")
        builder.addQueryParameter("v", apiVersion)
        builder.addQueryParameter("c", CLIENT_NAME)
    }

    private fun appendAuthenticationParameters(builder: HttpUrl.Builder) {
        when (account.authMode) {
            SubsonicAuthMode.TOKEN -> {
                val salt = randomSaltHex()
                builder.addQueryParameter("u", account.username)
                builder.addQueryParameter("t", md5Hex(account.secret + salt))
                builder.addQueryParameter("s", salt)
            }

            SubsonicAuthMode.API_KEY -> {
                // API Key 模式不能同时携带 u/p/t/s，否则部分服务器返回错误码 43。
                builder.addQueryParameter("apiKey", account.secret)
            }
        }
    }

    private fun normalizeRestBaseUrl(rawBaseUrl: String): HttpUrl {
        val trimmed = rawBaseUrl.trim()
        require(trimmed.isNotEmpty()) { "服务器地址不能为空" }
        val parsed = trimmed.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("服务器地址格式无效，请填写 http:// 或 https:// 开头的地址")
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
            "请不要在服务器地址中填写用户名或密码"
        }
        val lastSegment = parsed.pathSegments.lastOrNull { it.isNotEmpty() }
        val basePath = parsed.encodedPath.trimEnd('/')
        val restPath = if (lastSegment.equals("rest", ignoreCase = true)) {
            basePath.ifEmpty { "/rest" }
        } else {
            if (basePath.isEmpty()) "/rest" else "$basePath/rest"
        }
        return parsed.newBuilder()
            .query(null)
            .fragment(null)
            .encodedPath(restPath)
            .build()
    }

    private fun parseEnvelope(rawBody: String): JsonObject {
        val root = try {
            JSON.parseToJsonElement(rawBody)
        } catch (_: Exception) {
            throw IOException("音乐服务器返回了无法解析的响应")
        }
        val rootObject = root as? JsonObject ?: throw IOException("音乐服务器返回的 JSON 格式无效")
        val envelope = rootObject.obj("subsonic-response")
            ?: rootObject.takeIf { it.containsKey("status") }
            ?: throw IOException("音乐服务器响应缺少 subsonic-response")
        if (envelope.text("status")?.equals("ok", ignoreCase = true) != true) {
            val error = envelope.obj("error")
            throw SubsonicException(
                code = error?.int("code") ?: 0,
                serverMessage = error?.text("message").orEmpty(),
                helpUrl = error?.text("helpUrl")?.takeIf { it.isNotBlank() },
            )
        }
        return envelope
    }

    private fun parseFailure(rawBody: String): SubsonicException? {
        if (!rawBody.trimStart().startsWith("{")) return null
        return try {
            parseEnvelope(rawBody)
            null
        } catch (error: SubsonicException) {
            error
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun <T> executeRequest(
        client: OkHttpClient,
        request: Request,
        read: (Response) -> T,
    ): T = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(IOException("无法连接音乐服务器"))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                val outcome = runCatching { response.use(read) }
                if (!continuation.isActive) return
                outcome.fold(
                    onSuccess = { continuation.resume(it) },
                    onFailure = { error ->
                        continuation.resumeWithException(
                            error as? IOException ?: IOException("音乐服务器响应读取失败"),
                        )
                    },
                )
            }
        })
    }

    private data class ParsedSongs(val songs: List<MediaMetadata>)

    companion object {
        private const val CLIENT_NAME = "AnhePlayer"
        private const val USER_AGENT = "AnhePlayer-Mobile"
        private const val DEFAULT_API_VERSION = "1.16.1"
        private const val DEFAULT_SEARCH_SONG_COUNT = 30
        private const val MAX_SEARCH_SONG_COUNT = 100
        private const val DEFAULT_SEARCH_ALBUM_COUNT = 20
        private const val MAX_SEARCH_ALBUM_COUNT = 100
        private const val DEFAULT_SEARCH_ARTIST_COUNT = 20
        private const val MAX_SEARCH_ARTIST_COUNT = 100
        private const val DEFAULT_SEARCH_PLAYLIST_COUNT = 15
        private const val MAX_SEARCH_PLAYLIST_COUNT = 100
        private const val DEFAULT_ALBUM_LIMIT = 200
        const val DEFAULT_ALBUM_PAGE_SIZE = 50
        private const val MAX_ALBUM_PAGE_SIZE = 500
        private const val MAX_ARTIST_ALBUMS = 40
        private const val ARTIST_ALBUM_CONCURRENCY = 4
        private const val MAX_RESPONSE_BYTES = 8L * 1024L * 1024L
        private const val MAX_COVER_BYTES = 8L * 1024L * 1024L
        private const val DIRECTORY_CACHE_CAPACITY = 16
        private const val DIRECTORY_CACHE_TTL_MS = 60_000L
        private val LEGACY_FALLBACK_CODES = setOf(0, 70)

        private val ARTISTS_CACHE = SubsonicTimedCache<String, List<SubsonicArtist>>(
            capacity = DIRECTORY_CACHE_CAPACITY,
            ttlMs = DIRECTORY_CACHE_TTL_MS,
        )
        private val PLAYLISTS_CACHE = SubsonicTimedCache<String, List<SubsonicPlaylist>>(
            capacity = DIRECTORY_CACHE_CAPACITY,
            ttlMs = DIRECTORY_CACHE_TTL_MS,
        )
        private val STARRED_CACHE = SubsonicTimedCache<String, List<MediaMetadata>>(
            capacity = DIRECTORY_CACHE_CAPACITY,
            ttlMs = DIRECTORY_CACHE_TTL_MS,
        )
        private val LEGACY_SEARCH2_SERVERS = ConcurrentHashMap.newKeySet<String>()
        private val LEGACY_STARRED_SERVERS = ConcurrentHashMap.newKeySet<String>()
        private val LEGACY_LYRICS_SERVERS = ConcurrentHashMap.newKeySet<String>()

        internal fun filterArtistsByQuery(artists: List<SubsonicArtist>, query: String): List<SubsonicArtist> {
            val needle = query.trim()
            if (needle.isEmpty()) return emptyList()
            return artists.filter { it.name.contains(needle, ignoreCase = true) }
        }

        internal fun selectPreferredStructuredLyrics(groups: List<SubsonicStructuredLyrics>): SubsonicStructuredLyrics? {
            if (groups.isEmpty()) return null
            val isMain = { group: SubsonicStructuredLyrics ->
                group.kind.isEmpty() || group.kind.equals("main", ignoreCase = true)
            }
            return groups.withIndex().minWithOrNull(
                compareBy<IndexedValue<SubsonicStructuredLyrics>>(
                    {
                        when {
                            isMain(it.value) && it.value.synced -> 0
                            it.value.synced -> 1
                            isMain(it.value) -> 2
                            else -> 3
                        }
                    },
                    { lyricLanguagePriority(it.value.language) },
                    { it.index },
                ),
            )?.value
        }

        private fun lyricLanguagePriority(language: String): Int = when (language.trim().lowercase(Locale.ROOT)) {
            "eng", "en" -> 0
            "zho", "chi", "zh", "zh-cn", "zh-hans" -> 1
            "", "none", "xxx", "und" -> 2
            else -> 3
        }

        internal fun invalidateServerCache(serverId: String) {
            val prefix = "$serverId|"
            ARTISTS_CACHE.removeWhere { it.startsWith(prefix) }
            PLAYLISTS_CACHE.removeWhere { it.startsWith(prefix) }
            STARRED_CACHE.removeWhere { it.startsWith(prefix) }
            LEGACY_SEARCH2_SERVERS.removeIf { it.startsWith(prefix) }
            LEGACY_STARRED_SERVERS.removeIf { it.startsWith(prefix) }
            LEGACY_LYRICS_SERVERS.removeIf { it.startsWith(prefix) }
            SubsonicArtworkFetcher.clearFailedForServer(serverId)
        }

        internal fun invalidateStarredCache(serverId: String) {
            val prefix = "$serverId|"
            STARRED_CACHE.removeWhere { it.startsWith(prefix) }
        }

        private val API_HTTP_CLIENT: OkHttpClient = OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 8
            })
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        private val ARTWORK_HTTP_CLIENT: OkHttpClient = OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply {
                maxRequests = 16
                maxRequestsPerHost = 4
            })
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}

private val JSON = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private val SECURE_RANDOM = SecureRandom()
private const val HEX_DIGITS = "0123456789abcdef"

private fun requireId(value: String, label: String): String {
    val normalized = value.trim()
    require(normalized.isNotEmpty()) { "${label}不能为空" }
    return normalized
}

private fun randomSaltHex(): String {
    val bytes = ByteArray(12)
    SECURE_RANDOM.nextBytes(bytes)
    return bytes.toHexLower()
}

private fun md5Hex(value: String): String =
    MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8)).toHexLower()

private fun ByteArray.toHexLower(): String {
    val chars = CharArray(size * 2)
    forEachIndexed { index, byte ->
        val value = byte.toInt() and 0xFF
        chars[index * 2] = HEX_DIGITS[value ushr 4]
        chars[index * 2 + 1] = HEX_DIGITS[value and 0x0F]
    }
    return chars.concatToString()
}

private fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.let { primitive ->
        primitive.intOrNull ?: primitive.contentOrNull?.toIntOrNull()
    }

private fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.let { primitive ->
        primitive.longOrNull ?: primitive.contentOrNull?.toLongOrNull()
    }

private fun JsonObject.bool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.let { primitive ->
        primitive.booleanOrNull ?: primitive.contentOrNull?.toBooleanStrictOrNull()
    }

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.array(key: String): List<JsonElement> = when (val value = this[key]) {
    is JsonArray -> value
    is JsonObject -> listOf(value)
    else -> emptyList()
}

private fun JsonObject.objects(key: String): List<JsonObject> =
    array(key).mapNotNull { it as? JsonObject }

private fun JsonObject.isStarred(): Boolean {
    val value = this["starred"] as? JsonPrimitive ?: return false
    return value.booleanOrNull ?: value.contentOrNull?.isNotBlank() == true
}

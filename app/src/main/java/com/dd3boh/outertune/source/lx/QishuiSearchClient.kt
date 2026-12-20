package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.source.SearchArtist
import com.dd3boh.outertune.source.qishui.QISHUI_CAR_PLAYLIST_PATH
import com.dd3boh.outertune.source.qishui.QishuiDeviceIdentity
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.headers
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.io.readByteArray
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.UUID

/** 官方公共目录，播放和下载仍交给用户导入的洛雪脚本。 */
object QishuiSearchClient {
    private const val MAX_DIRECTORY_BODY_BYTES = 4_000_000L
    private val client by lazy {
        HttpClient(OkHttp) {
            followRedirects = false
            engine { config { followRedirects(false); followSslRedirects(false); retryOnConnectionFailure(false) } }
            install(HttpTimeout) { requestTimeoutMillis = 15_000 }
        }
    }
    private val api by lazy {
        // 复用账号登录的 19 位车机设备身份，使目录请求与账号票据始终同一设备号。
        QishuiSearchApi(deviceIdProvider = { QishuiDeviceIdentity.carDeviceId() }) { method, url, requestHeaders, body ->
            client.prepareRequest(url) {
                this.method = HttpMethod.parse(method)
                headers { requestHeaders.forEach { (name, value) -> append(name, value) } }
                body?.let { setBody(it) }
            }.execute { response ->
                val bytes = response.bodyAsChannel().readRemaining(MAX_DIRECTORY_BODY_BYTES + 1).readByteArray()
                if (bytes.size > MAX_DIRECTORY_BODY_BYTES) {
                    throw QishuiResponseException("汽水目录返回的数据过大，请稍后重试")
                }
                QishuiHttpResponse(response.status.value, bytes.decodeToString())
            }
        }
    }

    suspend fun search(query: String, limit: Int = 15): Result<List<LxMusicInfo>> = api.search(query, limit)

    suspend fun searchArtists(query: String, page: Int = 1, limit: Int = 15): Result<LxPage<SearchArtist>> =
        api.searchArtists(query, page, limit)

    suspend fun artistTracks(artistId: String, page: Int = 1, limit: Int = 30): Result<LxPage<LxMusicInfo>> =
        api.artistTracks(artistId, page, limit)

    internal suspend fun publicPlaylistDirectory(body: JsonObject, userId: String? = null): JsonObject =
        api.publicPlaylistDirectory(body, userId)

    internal fun parseResponse(body: String, limit: Int = 15): List<LxMusicInfo> =
        parseSearchResponse(checkedResponse(QishuiHttpResponse(200, body)), limit)

    internal fun parseArtists(body: String, limit: Int = 15): LxPage<SearchArtist> =
        parseArtistResponse(checkedResponse(QishuiHttpResponse(200, body)), limit)

    internal fun coverUrl(cover: JsonElement?): String? {
        if (cover is JsonPrimitive) return cover.contentOrNull?.takeIf { it.startsWith("http") }
        val info = cover as? JsonObject ?: return null
        val uri = info.string("uri")
        val template = info.string("template_prefix")
        if (uri.isNotBlank() && template.isNotBlank()) {
            return "https://p3-luna.douyinpic.com/img/$uri~$template-resize:960:960.png"
        }
        val first = (info["urls"] as? JsonArray)?.firstOrNull()
            ?.let { (it as? JsonPrimitive)?.contentOrNull }?.takeIf { it.startsWith("http") } ?: return null
        return if (uri.isBlank() || first.contains(uri)) first else "$first$uri"
    }
}

internal data class QishuiHttpResponse(val status: Int, val body: String)

/** 注入传输与时钟，便于验证非 UI 协议；令牌与查询缓存均只存在于当前进程内存。 */
internal class QishuiSearchApi(
    private val now: () -> Long = System::currentTimeMillis,
    // 车机设备号必须与账号票据一致，按需读取而不是构造时快照。
    private val deviceIdProvider: () -> String? = { null },
    private val request: suspend (String, String, Map<String, String>, String?) -> QishuiHttpResponse,
) {
    private data class TokenEntry(val value: String, val expiresAt: Long)
    private data class CacheEntry(val createdAt: Long, val songs: List<LxMusicInfo>)
    private data class ArtistCacheEntry(val createdAt: Long, val page: LxPage<SearchArtist>)
    private data class ArtistTrackCacheEntry(val createdAt: Long, val page: LxPage<LxMusicInfo>)

    private val random = SecureRandom()
    private val fallbackDeviceId =
        "${random.nextInt(9) + 1}" + (1..18).joinToString("") { random.nextInt(10).toString() }
    private val deviceId: String get() =
        deviceIdProvider()?.takeIf { it.matches(Regex("[1-9][0-9]{18}")) } ?: fallbackDeviceId
    private val tokenMutex = Mutex()
    private var tokenEntry: TokenEntry? = null
    private val cache = object : LinkedHashMap<String, CacheEntry>(20, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean = size > 20
    }
    private val artistCache = object : LinkedHashMap<String, ArtistCacheEntry>(20, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ArtistCacheEntry>?): Boolean = size > 20
    }
    private val artistTrackCache = object : LinkedHashMap<String, ArtistTrackCacheEntry>(20, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ArtistTrackCacheEntry>?): Boolean = size > 20
    }

    suspend fun search(query: String, limit: Int = 15): Result<List<LxMusicInfo>> = runCatching {
        val normalizedQuery = query.trim()
        check(normalizedQuery.isNotEmpty()) { "搜索关键词不能为空" }
        val resultLimit = limit.coerceIn(1, 15)
        val cacheKey = "$normalizedQuery|$resultLimit"
        synchronized(cache) {
            cache[cacheKey]?.takeIf { now() - it.createdAt in 0 until 300_000L }?.songs
        }?.let { return@runCatching it }

        // 移动端当前只展示首屏，保持 15 条上限，不新增分页 UI 或逐首资源请求。
        val searchId = UUID.randomUUID().toString()
        val body = JsonObject(mapOf(
            "q" to JsonPrimitive(normalizedQuery),
            "cursor" to JsonPrimitive("0"),
            "search_id" to JsonPrimitive(searchId),
            "from_search_id" to JsonPrimitive(searchId),
            "search_method" to JsonPrimitive("input"),
            "search_type" to JsonPrimitive("track"),
            "search_scene" to JsonPrimitive("normal"),
            "scene_name" to JsonPrimitive("search"),
            "ab_param" to JsonPrimitive(""),
            "last_viewed_media" to JsonObject(emptyMap()),
            "common_params" to JsonObject(emptyMap()),
        )).toString()
        parseSearchResponse(directoryRequest("/search/", body), resultLimit).also { songs ->
            synchronized(cache) { cache[cacheKey] = CacheEntry(now(), songs) }
        }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun searchArtists(query: String, page: Int = 1, limit: Int = 15): Result<LxPage<SearchArtist>> = runCatching {
        val normalizedQuery = query.trim()
        check(normalizedQuery.isNotEmpty()) { "搜索关键词不能为空" }
        require(page >= 1) { "搜索页码无效" }
        val resultLimit = limit.coerceIn(1, 15)
        val cacheKey = "$normalizedQuery|$page|$resultLimit"
        synchronized(artistCache) {
            artistCache[cacheKey]?.takeIf { now() - it.createdAt in 0 until 300_000L }?.page
        }?.let { return@runCatching it }
        val searchId = UUID.randomUUID().toString()
        // 上游按游标返回 20 条一组，用页首偏移作为游标；重复项由调用方去重。
        val cursor = ((page - 1) * resultLimit).toString()
        val body = JsonObject(mapOf(
            "q" to JsonPrimitive(normalizedQuery),
            "cursor" to JsonPrimitive(cursor),
            "search_id" to JsonPrimitive(searchId),
            "from_search_id" to JsonPrimitive(searchId),
            "search_method" to JsonPrimitive("input"),
            "search_type" to JsonPrimitive("artist"),
            "search_scene" to JsonPrimitive("normal"),
            "scene_name" to JsonPrimitive("search"),
            "ab_param" to JsonPrimitive(""),
            "last_viewed_media" to JsonObject(emptyMap()),
            "common_params" to JsonObject(emptyMap()),
        )).toString()
        parseArtistResponse(directoryRequest("/search/", body), resultLimit).also { result ->
            synchronized(artistCache) { artistCache[cacheKey] = ArtistCacheEntry(now(), result) }
        }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun artistTracks(artistId: String, page: Int = 1, limit: Int = 30): Result<LxPage<LxMusicInfo>> = runCatching {
        val normalizedId = artistId.trim()
        check(normalizedId.isNotEmpty()) { "歌手编号无效" }
        require(page >= 1) { "搜索页码无效" }
        val pageSize = limit.coerceIn(1, 30)
        val cacheKey = "$normalizedId|$page|$pageSize"
        synchronized(artistTrackCache) {
            artistTrackCache[cacheKey]?.takeIf { now() - it.createdAt in 0 until 300_000L }?.page
        }?.let { return@runCatching it }
        val cursor = ((page - 1) * pageSize).toString()
        val body = JsonObject(mapOf(
            "artist_id" to JsonPrimitive(normalizedId),
            "cursor" to JsonPrimitive(cursor),
            "count" to JsonPrimitive(pageSize),
        )).toString()
        val response = directoryRequest("/artist/tracks/", body)
        val data = response["data"] as? JsonObject
            ?: throw QishuiResponseException("汽水歌手曲目接口返回无效数据，请稍后重试")
        val tracks = data["tracks"] as? JsonArray
            ?: throw QishuiResponseException("汽水歌手曲目接口缺少曲目列表，请稍后重试")
        val items = tracks.mapNotNull { entry ->
            (entry as? JsonObject)?.let { track ->
                try {
                    qishuiSearchTrack(track)
                } catch (_: IllegalStateException) {
                    null
                }
            }
        }.distinctBy { it.id }
        val hasMore = (data["has_more"] as? JsonPrimitive)?.let { primitive ->
            primitive.booleanOrNull ?: primitive.contentOrNull?.toBooleanStrictOrNull()
        } == true && tracks.isNotEmpty()
        LxPage(items, hasMore).also { result ->
            synchronized(artistTrackCache) { artistTrackCache[cacheKey] = ArtistTrackCacheEntry(now(), result) }
        }
    }.onFailure { if (it is CancellationException) throw it }

    internal suspend fun publicPlaylistDirectory(body: JsonObject, userId: String? = null): JsonObject {
        // 车机目录接口只接受公共客户端令牌；登录态只用 common_params.user_id 标识，
        // 不发送账号票据或 Cookie，也不信任请求体里自带的 common_params。
        val common = userId?.takeIf { value ->
            value.isNotEmpty() && value.length <= 512 && value.none { it.isWhitespace() || it.isISOControl() }
        }?.let { value ->
            JsonObject(mapOf("user_id" to JsonPrimitive(value)))
        } ?: JsonObject(emptyMap())
        val request = JsonObject(body + ("common_params" to common))
        return directoryRequest(QISHUI_CAR_PLAYLIST_PATH, request.toString())["data"] as? JsonObject
            ?: throw QishuiResponseException("汽水目录未返回歌单详情，请稍后重试")
    }

    private suspend fun directoryRequest(path: String, body: String): JsonObject {
        var entry = getToken()
        for (attempt in 0..1) {
            try {
                return call("POST", buildUrl("open.douyin.com", path), body, entry.value)
            } catch (error: QishuiResponseException) {
                if (error.code != 28001008) throw error
                // 旧并发请求不能清空已刷新的令牌；令牌失效最多重试一次。
                tokenMutex.withLock { if (tokenEntry === entry) tokenEntry = null }
                if (attempt == 1) throw error
                entry = getToken()
            }
        }
        error("汽水目录客户端初始化失败，请稍后重试")
    }

    private suspend fun getToken(): TokenEntry = tokenMutex.withLock {
        tokenEntry?.takeIf { it.expiresAt > now() }?.let { return@withLock it }
        val response = call("GET", buildUrl("open.qishui.com", "/client/token/get/", mapOf("trigger_type" to "cold_start")))
        val value = (response["client_token"] as? JsonPrimitive)?.takeIf { it.isString }
            ?.contentOrNull?.takeIf(String::isNotBlank)
            ?: throw QishuiResponseException("汽水目录客户端初始化失败，请稍后重试")
        val currentTime = now()
        val serverExpiry = response.string("expires_time").toLongOrNull()
            ?.takeIf { it in 1..(Long.MAX_VALUE / 1000) }?.times(1000)
        if (serverExpiry != null && serverExpiry <= currentTime) {
            throw QishuiResponseException("汽水目录客户端返回已过期令牌，请稍后重试")
        }
        val expiresAt = serverExpiry?.minus(30_000)?.coerceAtLeast(currentTime) ?: (currentTime + 300_000)
        TokenEntry(value, minOf(expiresAt, currentTime + 3_600_000)).also { tokenEntry = it }
    }

    private suspend fun call(method: String, url: String, body: String? = null, token: String? = null): JsonObject {
        val headers = mutableMapOf("User-Agent" to "LunaOpenSDK/1.0.10")
        if (body != null) headers["Content-Type"] = "application/json; charset=UTF-8"
        if (token != null) headers["access-token"] = token
        val response = try {
            request(method, url, headers, body)
        } catch (error: CancellationException) {
            throw error
        } catch (error: QishuiResponseException) {
            throw error
        } catch (_: Exception) {
            // 底层异常可能包含请求 URL 或 Header，不传到界面或日志。
            throw QishuiResponseException("汽水目录服务连接失败，请检查网络或稍后重试")
        }
        return checkedResponse(response)
    }

    private fun buildUrl(host: String, path: String, extra: Map<String, String> = emptyMap()): String {
        val currentDeviceId = deviceId
        val params = COMMON_PARAMS + mapOf(
            "device_id" to currentDeviceId,
            "did" to currentDeviceId,
            "iid" to currentDeviceId,
            "vehicle_id" to "qishui-$currentDeviceId",
            "_timestamp" to (now() / 1000).toString(),
            "_nonce" to random.nextInt(65536).toString(),
        ) + extra
        val query = params.entries.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
        }
        return "https://$host/api/luna/v1/platform$path?$query"
    }

    companion object {
        private val COMMON_PARAMS = mapOf(
            "aid" to "765213", "app_id" to "765213", "app_name" to "byte_autoservice_lite",
            "version_code" to "100010", "version_name" to "1.0.10", "channel" to "bydSong",
            "sdk_aid" to "753999", "caller_name" to "luna_open_sdk",
            "sdk_version_code" to "100000100", "sdk_version_name" to "0.0.1", "sdk_channel" to "Test",
            "vehicle_type" to "BYD", "device_brand" to "BYD", "device_type" to "BYD",
            "device_platform" to "android", "resolution" to "1920x1080", "os_version" to "13", "ac" to "wifi",
        )
    }
}

internal class QishuiResponseException(message: String, val code: Int? = null) : IllegalStateException(message)

private fun checkedResponse(response: QishuiHttpResponse): JsonObject {
    if (response.status !in 200..299) {
        throw QishuiResponseException("汽水目录请求失败（HTTP ${response.status}），请稍后重试")
    }
    val root = try {
        lxJson.parseToJsonElement(response.body) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    } ?: throw QishuiResponseException("汽水目录接口返回空响应或无效数据，请稍后重试")
    val code = (root["err_no"] as? JsonPrimitive)?.intOrNull
        ?: throw QishuiResponseException("汽水目录接口返回了无法识别的数据，请稍后重试")
    val nestedValue = (root["data"] as? JsonObject)?.get("error_code")
    val nestedCode = if (nestedValue == null) 0 else (nestedValue as? JsonPrimitive)?.intOrNull
        ?: throw QishuiResponseException("汽水目录接口返回了无法识别的数据，请稍后重试")
    val errorCode = if (code != 0) code else nestedCode
    if (errorCode != 0) {
        throw QishuiResponseException("汽水目录服务暂不可用（错误码 $errorCode），请稍后重试", errorCode)
    }
    return root
}

private fun parseSearchResponse(root: JsonObject, limit: Int): List<LxMusicInfo> {
    val groups = (root["data"] as? JsonObject)?.get("result_groups") as? JsonArray
        ?: throw QishuiResponseException("汽水搜索接口缺少结果列表，请稍后重试")
    val checkedGroups = groups.map { entry ->
        val item = entry as? JsonObject
            ?: throw QishuiResponseException("汽水搜索结果分组格式异常，请稍后重试")
        val id = (item["id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        if (id.isNullOrBlank()) throw QishuiResponseException("汽水搜索结果分组格式异常，请稍后重试")
        item
    }
    val group = checkedGroups.firstOrNull { it.string("id") == "tracks" } ?: return emptyList()
    val entries = group["data"] as? JsonArray
        ?: throw QishuiResponseException("汽水搜索结果格式异常，请稍后重试")
    return entries.map { entry ->
        val track = ((entry as? JsonObject)?.get("entity") as? JsonObject)?.get("track") as? JsonObject
            ?: throw QishuiResponseException("汽水搜索结果缺少歌曲信息，请稍后重试")
        try {
            qishuiSearchTrack(track)
        } catch (error: IllegalStateException) {
            throw QishuiResponseException(error.message ?: "汽水搜索结果格式异常，请稍后重试")
        }
    }.distinctBy { it.id }.take(limit.coerceIn(1, 15))
}

private fun parseArtistResponse(root: JsonObject, limit: Int): LxPage<SearchArtist> {
    val groups = (root["data"] as? JsonObject)?.get("result_groups") as? JsonArray
        ?: throw QishuiResponseException("汽水歌手搜索接口缺少结果列表，请稍后重试")
    val checkedGroups = groups.map { entry ->
        val item = entry as? JsonObject
            ?: throw QishuiResponseException("汽水歌手搜索结果分组格式异常，请稍后重试")
        val id = (item["id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        if (id.isNullOrBlank()) throw QishuiResponseException("汽水歌手搜索结果分组格式异常，请稍后重试")
        item
    }
    val group = checkedGroups.firstOrNull { it.string("id") == "artists" } ?: return LxPage(emptyList(), false)
    val entries = group["data"] as? JsonArray
        ?: throw QishuiResponseException("汽水歌手搜索结果格式异常，请稍后重试")
    val items = entries.mapNotNull { entry ->
        val artist = ((entry as? JsonObject)?.get("entity") as? JsonObject)?.get("artist") as? JsonObject
        val base = artist?.get("base_info") as? JsonObject ?: return@mapNotNull null
        val id = base.qishuiText("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
        val name = qishuiCleanText(base.qishuiText("full_display_name").ifBlank { base.qishuiText("name") })
            .takeIf(String::isNotBlank) ?: return@mapNotNull null
        SearchArtist(
            id = "qs_$id",
            name = name,
            routeSource = LxSearchSource.QISHUI.sourceId,
            artistId = id,
            thumbnailUrl = QishuiSearchClient.coverUrl(base["url_avatar"]),
            songCount = base.qishuiText("count_tracks").toIntOrNull()?.takeIf { it > 0 },
            albumCount = base.qishuiText("count_albums").toIntOrNull()?.takeIf { it > 0 },
        )
    }.distinctBy { it.id }.take(limit.coerceIn(1, 15))
    val hasMore = (group["has_more"] as? JsonPrimitive)?.let { primitive ->
        primitive.booleanOrNull ?: primitive.contentOrNull?.toBooleanStrictOrNull()
    } == true && items.isNotEmpty()
    return LxPage(items, hasMore)
}

private fun JsonObject.string(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

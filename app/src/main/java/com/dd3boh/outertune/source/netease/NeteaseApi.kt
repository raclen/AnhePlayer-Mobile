package com.dd3boh.outertune.source.netease

import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

/**
 * 网易云音乐 API 客户端
 *
 * 网易云账号验证、每日推荐、私人雷达和账号歌单。
 */
object NeteaseApi {
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val NETEASE_ORIGIN = "https://music.163.com"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    private fun weapiRequest(path: String, data: JSONObject, cookie: String): Request {
        // 自动注入 csrf_token
        if (!data.has("csrf_token")) {
            val csrf = extractCookieValue(cookie, "__csrf")
            data.put("csrf_token", csrf)
        }

        val encrypted = NeteaseCrypto.encryptWeapi(data.toString())
        val body = encrypted.toFormBody().toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType())

        val reqBuilder = Request.Builder()
            .url(NETEASE_ORIGIN + path)
            .post(body)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Referer", "$NETEASE_ORIGIN/")
            .header("Origin", NETEASE_ORIGIN)

        if (cookie.isNotBlank()) {
            reqBuilder.header("Cookie", cookie)
        }

        return reqBuilder.build()
    }

    private suspend fun execute(request: Request): Pair<String, List<String>> = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (!continuation.isActive) return
                    continuation.resumeWith(runCatching {
                        if (it.code == 401) throw NeteaseLoginExpired()
                        if (!it.isSuccessful) throw IOException()
                        val source = it.body.source()
                        if (source.request(6_000_001)) throw IOException()
                        source.readUtf8() to it.headers("Set-Cookie")
                    })
                }
            }
        })
    }

    private suspend fun postWeapi(path: String, data: JSONObject, cookie: String = ""): Pair<JSONObject, List<String>> {
        val (body, cookies) = execute(weapiRequest(path, data, cookie))
        val json = JSONObject(body)
        if (json.optInt("code") in setOf(301, 401)) throw NeteaseLoginExpired()
        return json to cookies
    }

    private suspend fun <T> withNeteaseResult(message: String, block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: NeteaseLoginExpired) {
                Result.failure(e)
            } catch (_: Exception) {
                Result.failure(IOException(message))
            }
        }

    private fun extractCookieValue(cookieHeader: String, name: String): String {
        val regex = Regex("""(?:^|;\s*)$name=([^;]*)""")
        return regex.find(cookieHeader)?.groupValues?.get(1).orEmpty()
    }

    /**
     * 生成登录二维码的 unikey
     */
    suspend fun createQrKey(): Result<String> = withNeteaseResult("获取登录二维码失败，请重试") {
        val (json, _) = postWeapi("/weapi/login/qrcode/unikey", JSONObject().put("type", 1))
        val unikey = json.optString("unikey")
        if (unikey.isBlank()) throw IOException()
        unikey
    }

    /**
     * 检查二维码扫码状态
     */
    suspend fun checkQrLogin(unikey: String): QrLoginStatus = withContext(Dispatchers.IO) {
        try {
            val data = JSONObject().put("key", unikey).put("type", 1)
            val (json, setCookies) = postWeapi("/weapi/login/qrcode/client/login", data)
            val code = json.optInt("code", -1)

            when (code) {
                800 -> QrLoginStatus.Expired
                801 -> QrLoginStatus.WaitingScan
                802 -> QrLoginStatus.WaitingConfirm
                803 -> {
                    // 授权成功，从 Set-Cookie 中提取完整的 cookie，或者读取 body 里的 cookie 字段
                    val cookiesFromHeader = setCookies.joinToString("; ") { it.substringBefore(";") }
                    val cookieFromBody = json.optString("cookie")
                    val combinedCookie = buildString {
                        if (cookiesFromHeader.isNotBlank()) append(cookiesFromHeader)
                        if (cookieFromBody.isNotBlank()) {
                            if (isNotEmpty()) append("; ")
                            append(cookieFromBody)
                        }
                    }
                    QrLoginStatus.Success(combinedCookie)
                }
                else -> QrLoginStatus.Error("获取扫码状态失败")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            QrLoginStatus.Error("获取扫码状态失败")
        }
    }

    /**
     * 获取当前账号资料
     */
    suspend fun getProfile(cookie: String): Result<NeteaseAccountProfile> = withContext(Dispatchers.IO) {
        verifyNeteaseProfile {
            if (cookie.isBlank()) throw NeteaseLoginExpired()
            execute(weapiRequest("/weapi/w/nuser/account/get", JSONObject(), cookie)).first
        }
    }

    /**
     * 获取每日推荐歌曲
     */
    suspend fun getDailyRecommendSongs(cookie: String): Result<List<NeteaseSongItem>> =
        withNeteaseResult("获取网易云每日推荐失败，请重试") {
            if (cookie.isBlank()) throw NeteaseLoginExpired()
            val data = JSONObject().put("offset", 0).put("total", true).put("limit", 30)
            val (json, _) = postWeapi("/weapi/v3/discovery/recommend/songs", data, cookie)
            if (json.optInt("code") != 200) throw IOException()
            val dailySongsArray = json.optJSONObject("data")?.optJSONArray("dailySongs")
                ?: json.optJSONArray("recommend")
                ?: throw IOException()

            val list = mutableListOf<NeteaseSongItem>()
            for (i in 0 until dailySongsArray.length()) {
                val songObj = dailySongsArray.optJSONObject(i) ?: continue
                parseSong(songObj)?.let { list.add(it) }
            }
            list
        }

    internal suspend fun getUserPlaylists(cookie: String, uid: String, offset: Int): Result<NeteasePlaylistPage> =
        withNeteaseResult("加载网易云账号歌单失败，请重试") {
            require(isNeteaseId(uid) && offset in 0..100_000)
            val body = JSONObject().put("uid", uid).put("offset", offset)
                .put("limit", NETEASE_PLAYLIST_PAGE_SIZE).put("includeVideo", false)
            val (response, _) = execute(weapiRequest("/weapi/user/playlist", body, cookie))
            NeteasePlaylists.userPage(response, offset)
        }

    internal suspend fun getPlaylistTrackIds(cookie: String, playlistId: String): Result<NeteasePlaylistTracks> =
        withNeteaseResult("加载网易云歌单失败，请重试") {
            require(isNeteaseId(playlistId))
            val data = JSONObject().put("id", playlistId).put("n", 1).put("s", 0)
            val (response, _) = execute(weapiRequest("/weapi/v6/playlist/detail", data, cookie))
            NeteasePlaylists.trackIds(response, playlistId)
        }

    internal suspend fun getPlaylistSongs(cookie: String, ids: List<String>, hasMore: Boolean): Result<LxPage<LxMusicInfo>> =
        withNeteaseResult("加载网易云歌单歌曲失败，请重试") {
            require(ids.size <= NETEASE_PLAYLIST_PAGE_SIZE && ids.all(::isNeteaseId))
            if (ids.isEmpty()) return@withNeteaseResult LxPage(emptyList(), false)
            val url = "$NETEASE_ORIGIN/api/song/detail/".toHttpUrl().newBuilder()
                .addQueryParameter("ids", ids.distinct().joinToString(prefix = "[", postfix = "]")).build()
            val request = Request.Builder().url(url).header("Referer", "$NETEASE_ORIGIN/")
                .header("User-Agent", USER_AGENT).header("Cookie", cookie).build()
            NeteasePlaylists.songs(execute(request).first, ids, hasMore)
        }

    /**
     * 获取私人雷达歌单及歌曲
     */
    suspend fun getPrivateRadar(cookie: String): Result<NeteaseRadarResult> =
        withNeteaseResult("未能加载当前账号的私人雷达，请稍后重试") {
            if (cookie.isBlank()) throw NeteaseLoginExpired()
            // 私人雷达必须来自该账号的推荐，不能用固定公开歌单或每日推荐冒充。
            val (recommend, _) = postWeapi("/weapi/v1/discovery/recommend/resource", JSONObject(), cookie)
            if (recommend.optInt("code") != 200) throw IOException()
            val rows = recommend.optJSONArray("recommend") ?: throw IOException()
            val radar = (0 until rows.length()).asSequence().mapNotNull(rows::optJSONObject)
                .firstOrNull { it.optString("name") == "私人雷达" && isNeteaseId(it.optString("id")) }
                ?: return@withNeteaseResult NeteaseRadarResult(description = "当前账号暂无私人雷达")
            val id = radar.optString("id")
            val (detail, _) = postWeapi("/weapi/v6/playlist/detail", JSONObject().put("id", id).put("n", 50).put("s", 0), cookie)
            val playlist = detail.optJSONObject("playlist") ?: throw IOException()
            if (detail.optInt("code") != 200 || playlist.optString("id") != id) throw IOException()
            val tracks = playlist.optJSONArray("tracks") ?: throw IOException()
            val songs = (0 until tracks.length()).mapNotNull { tracks.optJSONObject(it)?.let(::parseSong) }
            NeteaseRadarResult(
                playlistId = id,
                title = playlist.optString("name").ifBlank { "私人雷达" },
                description = playlist.optString("description").ifBlank { radar.optString("copywriter") },
                coverUrl = playlist.optString("coverImgUrl").ifBlank { radar.optString("picUrl") }
                    .replaceFirst("http://", "https://").takeIf { it.startsWith("https://") },
                songs = songs,
            )
        }

    private fun parseSong(songObj: JSONObject): NeteaseSongItem? {
        val id = songObj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val name = songObj.optString("name").ifBlank { "未知歌曲" }

        // 歌手列表
        val arArray = songObj.optJSONArray("ar") ?: songObj.optJSONArray("artists")
        val singers = mutableListOf<String>()
        if (arArray != null) {
            for (i in 0 until arArray.length()) {
                val ar = arArray.optJSONObject(i) ?: continue
                val arName = ar.optString("name").trim()
                if (arName.isNotBlank()) singers.add(arName)
            }
        }
        val singer = if (singers.isNotEmpty()) singers.joinToString(" / ") else "未知歌手"

        // 专辑
        val alObj = songObj.optJSONObject("al") ?: songObj.optJSONObject("album")
        val albumName = alObj?.optString("name").orEmpty()
        val albumId = alObj?.optString("id")
        val coverUrl = alObj?.optString("picUrl")?.replace("http://", "https://")

        // 时长
        val durationMs = songObj.optLong("dt", songObj.optLong("duration", 0L))
        val durationSec = (durationMs / 1000).toInt()

        val reason = songObj.optString("reason").takeIf { it.isNotBlank() }

        return NeteaseSongItem(
            id = id,
            name = name,
            singer = singer,
            albumName = albumName,
            albumId = albumId,
            coverUrl = coverUrl,
            durationSeconds = durationSec,
            reason = reason
        )
    }
}

package com.dd3boh.outertune.source.qq

import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxPage
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

internal const val QQ_ACCOUNT_PAGE_SIZE = 30
private const val QQ_ORIGIN = QqWebLoginProtocol.MUSIC_ORIGIN
private const val QQ_MUSICU = "https://u.y.qq.com/cgi-bin/musicu.fcg"
private const val QQ_API_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

// QQ 官方网页请求使用当前会话派生的 CSRF 参数。
internal fun QqCookie.webCsrf(): Int = key.fold(5381) { value, char -> value * 33 + char.code } and Int.MAX_VALUE

internal fun qqAccountRequest(cookie: QqCookie, userAgent: String = QQ_API_UA): Request.Builder = Request.Builder()
    .header("Cookie", cookie.header).header("Referer", "$QQ_ORIGIN/").header("Origin", QQ_ORIGIN)
    .header("User-Agent", userAgent).header("Accept", "application/json").header("Accept-Language", "zh-CN,zh;q=0.9")

private class QqHttpFailure(val status: Int) : IOException()
private class QqInvalidResponse : IOException()

internal data class QqPlaylistPage(val items: List<LxPlaylistInfo>, val nextOffset: Int?)
internal data class QqPlaylistTracks(val title: String, val songs: LxPage<LxMusicInfo>)

/** 只读已授权账号内容，不使用游客推荐或公开歌单替代。 */
internal object QqAccountApi {
    private val client = OkHttpClient.Builder().callTimeout(18, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()

    suspend fun profile(cookie: QqCookie): Result<QqProfile> = safe(QqProfileFailure.RESPONSE.hint) {
        withTimeoutOrNull(16_000) {
            QqProfileVerification.verify(cookie) { request ->
                try {
                    fetch(request)
                } catch (error: QqLoginExpired) {
                    throw error
                } catch (error: QqHttpFailure) {
                    throw QqProfileVerificationError(QqProfileFailure.REJECTED, error.status)
                } catch (_: QqInvalidResponse) {
                    throw QqProfileVerificationError(QqProfileFailure.RESPONSE)
                } catch (_: InterruptedIOException) {
                    throw QqProfileVerificationError(QqProfileFailure.TIMEOUT)
                } catch (_: IOException) {
                    throw QqProfileVerificationError(QqProfileFailure.NETWORK)
                }
            }
        } ?: throw QqProfileVerificationError(QqProfileFailure.TIMEOUT)
    }

    suspend fun recommendations(session: QqSession): Result<List<LxMusicInfo>> =
        safe("暂时无法加载 QQ 音乐的猜你喜欢，请重试") {
            val data = musicu(session.cookie, "music.radioProxy.MbTrackRadioSvr", "get_radio_track", buildJsonObject {
                put("id", 99)
                put("num", 20)
                put("from", 0)
                put("scene", 0)
                put("song_ids", JsonArray(emptyList()))
            })
            QqAccountResponses.tracks(data, "tracks").distinctBy { it.id }
        }

    suspend fun playlists(session: QqSession, collected: Boolean, offset: Int): Result<QqPlaylistPage> =
        safe("加载 QQ 音乐账号歌单失败，请重试") {
            require(offset in 0..100_000)
            val endpoint = if (collected) "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg"
                else "https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss"
            val url = endpoint.toHttpUrl().newBuilder().apply {
                addQueryParameter("format", "json")
                addQueryParameter("outCharset", "utf-8")
                addQueryParameter("g_tk", session.cookie.webCsrf().toString())
                addQueryParameter("g_tk_new_20200303", session.cookie.webCsrf().toString())
                addQueryParameter("sin", offset.toString())
                if (collected) {
                    addQueryParameter("ct", "20")
                    addQueryParameter("cid", "205360956")
                    addQueryParameter("userid", session.profile.uid)
                    addQueryParameter("reqtype", "3")
                    addQueryParameter("ein", (offset + QQ_ACCOUNT_PAGE_SIZE - 1).toString())
                } else {
                    addQueryParameter("hostuin", session.profile.uid)
                    addQueryParameter("size", (QQ_ACCOUNT_PAGE_SIZE + 1).toString())
                }
            }.build()
            val root = fetch(qqAccountRequest(session.cookie).url(url).get().build())
            val data = QqAccountResponses.data(root)
            QqAccountResponses.playlists(data, collected, offset, session.profile.nickname)
        }

    suspend fun playlistSongs(session: QqSession, playlistId: String, offset: Int): Result<QqPlaylistTracks> =
        safe("加载 QQ 音乐账号歌单歌曲失败，请重试") {
            val id = playlistId.toLongOrNull()?.takeIf { it > 0 } ?: throw IOException()
            require(offset in 0..100_000)
            val data = musicu(session.cookie, "music.srfDissInfo.aiDissInfo", "uniform_get_Dissinfo", buildJsonObject {
                put("disstid", id)
                put("song_begin", offset)
                put("song_num", QQ_ACCOUNT_PAGE_SIZE)
                put("ctx", 1)
                put("userinfo", 1)
                put("tag", 1)
                put("orderlist", 1)
            })
            QqAccountResponses.playlistSongs(data, playlistId, offset)
        }

    private suspend fun musicu(cookie: QqCookie, module: String, method: String, param: JsonObject = buildJsonObject {}): JsonObject {
        val body = buildJsonObject {
            put("comm", buildJsonObject {
                put("ct", 24)
                put("cv", 0)
                put("uin", cookie.uid)
                put("tmeLoginType", cookie.loginType)
                put("g_tk", cookie.webCsrf())
                put("g_tk_new_20200303", cookie.webCsrf())
                put("format", "json")
                put("platform", "yqq.json")
            })
            put("req_0", buildJsonObject {
                put("module", module)
                put("method", method)
                put("param", param)
            })
        }.toString().toRequestBody("application/json; charset=UTF-8".toMediaType())
        val root = fetch(qqAccountRequest(cookie).url(QQ_MUSICU).post(body).build())
        return QqAccountResponses.musicuData(root)
    }

    private suspend fun fetch(request: Request): JsonObject {
        val body = suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) = response.use {
                    if (continuation.isActive) continuation.resumeWith(runCatching {
                        if (it.code == 401) throw QqLoginExpired()
                        if (!it.isSuccessful) throw QqHttpFailure(it.code)
                        val src = it.body.source()
                        if (src.request(4_000_001)) throw QqInvalidResponse()
                        src.readUtf8()
                    })
                }
            })
        }
        return try {
            Json.parseToJsonElement(body) as? JsonObject ?: throw QqInvalidResponse()
        } catch (_: IllegalArgumentException) {
            throw QqInvalidResponse()
        }
    }

    private suspend fun <T> safe(message: String, block: suspend () -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: QqLoginExpired) {
            Result.failure(e)
        } catch (e: QqProfileVerificationError) {
            Result.failure(e)
        } catch (_: Exception) {
            Result.failure(IOException(message))
        }
    }
}

internal object QqAccountResponses {
    fun musicuData(root: JsonObject): JsonObject {
        checkCode(root)
        return data(root.obj("req_0") ?: invalid())
    }

    fun data(root: JsonObject): JsonObject {
        checkCode(root)
        return root.obj("data") ?: invalid()
    }

    private fun checkCode(root: JsonObject) {
        when (root.text("code")) {
            "0" -> Unit
            "1000" -> throw QqLoginExpired()
            else -> invalid()
        }
    }

    fun playlists(data: JsonObject, collected: Boolean, offset: Int, nickname: String): QqPlaylistPage {
        val rows = data[if (collected) "cdlist" else "disslist"] as? JsonArray ?: invalid()
        val total = data.text(if (collected) "totaldiss" else "totoal", "total").toLongOrNull()
        if (rows.isEmpty() && total != null && offset < total) invalid()
        val consumed = rows.size.coerceAtMost(QQ_ACCOUNT_PAGE_SIZE)
        val items = rows.take(consumed).mapNotNull { entry ->
            val row = entry as? JsonObject ?: invalid()
            val id = row.text("dissid", "tid").takeIf { (it.toLongOrNull() ?: 0) > 0 } ?: return@mapNotNull null
            val creator = row.obj("creator")?.text("name", "nick").orEmpty().ifBlank {
                row.text("nickname").ifBlank { if (collected) "" else nickname }
            }
            LxPlaylistInfo(
                id = id, name = row.text("dissname", "diss_name", "title", "name").ifBlank { "未命名歌单" },
                source = LxSearchSource.QQ, creator = creator,
                songCount = row.text("songnum", "song_cnt", "song_num").toIntOrNull()?.takeIf { it >= 0 },
                thumbnailUrl = httpsCover(row.text("imgurl", "logo", "diss_cover", "pic")),
            )
        }
        val next = offset + consumed
        val more = total?.let { next < it } ?: if (collected) rows.size >= QQ_ACCOUNT_PAGE_SIZE else rows.size > QQ_ACCOUNT_PAGE_SIZE
        return QqPlaylistPage(items.distinctBy { it.id }, next.takeIf { consumed > 0 && more })
    }

    fun tracks(data: JsonObject, field: String): List<LxMusicInfo> {
        val rows = data[field] as? JsonArray ?: invalid()
        val songs = rows.mapNotNull { entry ->
            val row = entry as? JsonObject ?: invalid()
            LxSearchClient.parseQqMusicInfo(row.obj("track") ?: row)?.takeIf { it.name.isNotBlank() }
        }
        if (songs.size != rows.size) invalid()
        return songs
    }

    fun playlistSongs(data: JsonObject, playlistId: String, offset: Int): QqPlaylistTracks {
        if ("code" in data) checkCode(data)
        val info = data.obj("dirinfo")
        val reportedId = info?.text("id", "disstid", "tid")?.takeIf { (it.toLongOrNull() ?: 0) > 0 }
        if (reportedId != null && reportedId != playlistId) invalid()
        val songs = tracks(data, "songlist")
        val total = data.text("total_song_num").toLongOrNull() ?: info?.text("songnum")?.toLongOrNull()
        val more = when (data.text("hasmore")) {
            "true", "1" -> true
            "false", "0" -> false
            else -> total?.let { offset + songs.size < it } ?: (songs.size >= QQ_ACCOUNT_PAGE_SIZE)
        }
        if (songs.isEmpty() && more) invalid()
        return QqPlaylistTracks(info?.text("title", "dissname").orEmpty(), LxPage(songs, more))
    }

    private fun JsonObject.obj(key: String) = this[key] as? JsonObject
    private fun JsonObject.text(vararg keys: String) = keys.firstNotNullOfOrNull {
        (this[it] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
    }.orEmpty()

    private fun httpsCover(url: String) = when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("http://") -> "https://${url.removePrefix("http://")}"
        url.startsWith("https://") -> url
        else -> null
    }

    private fun invalid(): Nothing = throw IOException()
}

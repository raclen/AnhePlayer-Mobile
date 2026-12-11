package com.dd3boh.outertune.source.qishui

import com.dd3boh.outertune.source.lx.LxPage
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.qishuiSearchTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 汽水车机开放平台账号接口。
 *
 * 扫码授权得到的 ticket-guard 凭据只能访问 /api/luna/v1/platform；这里只做
 * 账号资料、创建/收藏歌单与歌单歌曲的只读请求。播放仍交给洛雪脚本。
 */
internal object QishuiCarApi {
    private const val OPEN_HOST = "https://open.qishui.com"
    private const val DOUYIN_HOST = "https://open.douyin.com"
    private const val CLIENT_HOST = "https://open-client.douyin.com"
    private const val PREFIX = "/api/luna/v1/platform"
    private const val GET = "GET"
    private const val POST = "POST"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val FORM_MEDIA = "application/x-www-form-urlencoded; charset=utf-8".toMediaType()
    // 歌单详情接口要求回传 owner_id；列表加载时记住，详情页直接复用。
    private val playlistOwners = mutableMapOf<String, String>()
    private val client = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    // ---------- 二维码授权 ----------

    suspend fun createQr(): Result<QishuiQrTicket> = safe("获取汽水登录二维码失败，请稍后重试") {
        val url = QishuiCarProtocol.oauthUrl(DOUYIN_HOST, "/oauth/get_qrcode/", QishuiCarProtocol.qrParams())
        val root = checkedCarJson(GET, url, baseHeaders())
        val data = root.carObj("data")
            ?: throw QishuiProtocolException("汽水登录服务返回了无法识别的数据，请稍后重试")
        val token = data.carText("token")
        if (token.isBlank()) throw QishuiProtocolException("汽水登录服务未返回二维码，请稍后重试")
        // 二维码内是抖音授权深链；官方车机客户端同样原样展示这条内容。
        val scanUrl = data.carText("qrcode_index_url").takeIf { it.isNotBlank() }
            ?: throw QishuiProtocolException("汽水登录服务未返回二维码地址，请稍后重试")
        val qrcode = data.carText("qrcode").takeIf { it.isNotBlank() }
        QishuiQrTicket(token, scanUrl, qrcode, System.currentTimeMillis() + 300_000)
    }

    suspend fun checkQr(ticket: QishuiQrTicket): Result<QishuiQrCheck> =
        safe("查询汽水扫码状态失败，请稍后重试") {
            val data = checkQrData(ticket)
            when (data.carText("status").lowercase()) {
                "new", "waiting" -> QishuiQrCheck(QishuiQrStatus.WAITING, "等待抖音扫码")
                "scanned" -> QishuiQrCheck(QishuiQrStatus.SCANNED, "已扫码，请在手机上确认授权")
                "refused" -> QishuiQrCheck(QishuiQrStatus.EXPIRED, "已在手机端拒绝授权")
                "expired" -> QishuiQrCheck(QishuiQrStatus.EXPIRED, "二维码已失效，请重新生成")
                "confirmed" -> {
                    // 授权码只随本次确认响应下发，交给调用方单独兑换凭据，避免阻塞轮询超时。
                    val authCode = data.carText("code").ifBlank { data.carText("auth_code") }
                    if (authCode.isBlank()) {
                        QishuiQrCheck(QishuiQrStatus.FAILED, "授权码缺失，请重新扫码")
                    } else {
                        QishuiQrCheck(QishuiQrStatus.CONFIRMED, "已授权，正在获取登录凭据", authCode = authCode)
                    }
                }
                else -> QishuiQrCheck(QishuiQrStatus.WAITING, "等待抖音扫码")
            }
        }

    /** 用 confirmed 时下发的授权码换取 ticket-guard 凭据与账号资料。 */
    suspend fun completeQrLogin(authCode: String): Result<QishuiLoginCredentials> =
        safe("汽水授权登录失败，请稍后重试") {
            val baseCredential = exchangeCredential(authCode)
            val profile = QishuiAccountResponses.profileFromCar(fetchProfile(baseCredential))
            QishuiLoginCredentials(baseCredential.copy(userId = profile.uid), profile)
        }

    private suspend fun checkQrData(ticket: QishuiQrTicket): JsonObject {
        val params = QishuiCarProtocol.qrParams() + mapOf(
            "token" to ticket.token,
            "timestamp" to System.currentTimeMillis().toString(),
        )
        val url = QishuiCarProtocol.oauthUrl(DOUYIN_HOST, "/oauth/check_qrcode/", params)
        val root = checkedCarJson(GET, url, baseHeaders())
        return root.carObj("data")
            ?: throw QishuiProtocolException("汽水扫码服务返回了无法识别的数据，请稍后重试")
    }

    private suspend fun exchangeCredential(authCode: String): QishuiCredential.Car {
        val deviceId = QishuiDeviceIdentity.carDeviceId()
        val accessUrl = QishuiCarProtocol.url(
            OPEN_HOST,
            "$PREFIX/access/code/get/",
            QishuiCarProtocol.commonParams(deviceId) + mapOf("auth_code" to authCode),
        )
        val accessRoot = checkedCarJson(GET, accessUrl, baseHeaders())
        // 上游可能把 access_code 放在 data 里，也可能再嵌一层 data。
        val access = (accessRoot.carObj("data") ?: accessRoot).let { outer -> outer.carObj("data") ?: outer }
        val accessCode = access.carText("access_code")
        if (accessCode.isBlank()) throw QishuiProtocolException("汽水未返回访问凭据，请重新扫码")
        val openId = access.carText("open_id").ifBlank { access.carText("open_uid") }
        val guard = QishuiCarProtocol.createGuard()
        val ticketUrl = QishuiCarProtocol.oauthUrl(
            CLIENT_HOST,
            "/passport/open/get_access_ticket/",
            mapOf("aid" to "1128", "client_key" to QishuiCarProtocol.CLIENT_KEY, "device_platform" to "android"),
        )
        val form = listOf("access_code" to accessCode, "open_id" to openId)
            .joinToString("&") { (name, value) -> "${encode(name)}=${encode(value)}" }
        val response = execute(
            POST,
            ticketUrl,
            baseHeaders() + mapOf(
                "bd-ticket-guard-version" to "1",
                "bd-ticket-guard-client-csr" to guard.csr,
            ),
            form.toRequestBody(FORM_MEDIA),
        )
        if (response.status !in 200..299) {
            throw QishuiProtocolException("汽水凭据兑换失败（HTTP ${response.status}），请稍后重试")
        }
        val guardHeader = response.headers["bd-ticket-guard-server-data"]
        if (guardHeader.isNullOrBlank()) throw QishuiProtocolException("汽水未返回安全凭据，请重新扫码")
        val guardData = QishuiCarProtocol.readGuard(guardHeader)
        return QishuiCredential.Car(
            ticket = guardData.ticket,
            guardKey = java.util.Base64.getEncoder().encodeToString(guard.guardKey),
            guardCert = guardData.cert,
            guardTsSign = guardData.tsSign,
            accessCode = accessCode,
            openId = openId,
            deviceId = deviceId,
            expiresAt = QishuiCarProtocol.credentialExpiry(access.carText("expires_time")),
        )
    }

    // ---------- 账号资料与歌单 ----------

    suspend fun profile(credential: QishuiCredential.Car): Result<QishuiProfile> =
        safe("读取汽水账号资料失败，请稍后重试") {
            QishuiAccountResponses.profileFromCar(fetchProfile(credential))
        }

    private suspend fun fetchProfile(credential: QishuiCredential.Car): JsonObject {
        val data = accountCall(credential, "/me/info/", buildJsonObject { })
        return data.carObj("my_info") ?: data
    }

    suspend fun playlists(credential: QishuiCredential.Car): Result<QishuiPlaylistPage> =
        safe("加载汽水账号歌单失败，请稍后重试") {
            val rows = mutableListOf<JsonObject>()
            var cursor = ""
            var pages = 0
            while (pages < 20) {
                pages++
                val data = accountCall(
                    credential,
                    "/me/playlist/",
                    buildJsonObject {
                        put("count", 100)
                        put("cursor", cursor)
                    },
                )
                val page = (data.carArray("playlists") ?: data.carArray("playlist_list")).orEmpty()
                rows += page.mapNotNull { entry ->
                    val item = entry as? JsonObject ?: return@mapNotNull null
                    val playlist = item.carObj("playlist") ?: item
                    rememberOwner(playlist)
                    playlist
                }
                val next = data.carText("next_cursor")
                if (data.carText("has_more") != "true" || next.isBlank() || next == cursor) break
                cursor = next
            }
            QishuiPlaylistPage(rows.mapNotNull { QishuiAccountResponses.carPlaylist(it) })
        }

    suspend fun collectedPlaylists(credential: QishuiCredential.Car): Result<QishuiPlaylistPage> =
        safe("加载汽水账号收藏失败，请稍后重试") {
            val rows = mutableListOf<JsonObject>()
            var cursor = ""
            var pages = 0
            while (pages < 20) {
                pages++
                val data = accountCall(
                    credential,
                    "/me/collection/mixed/",
                    buildJsonObject {
                        put("count", 100)
                        put("cursor", cursor)
                        put("item_types", JsonArray(listOf(JsonPrimitive("playlist"))))
                    },
                )
                val page = data.carArray("mixed_collections").orEmpty()
                rows += page.mapNotNull { entry ->
                    val item = entry as? JsonObject ?: return@mapNotNull null
                    val playlist = item.carObj("playlist") ?: item.carObj("entity")?.carObj("playlist")
                        ?: return@mapNotNull null
                    rememberOwner(playlist)
                    playlist
                }
                val next = data.carText("next_cursor")
                if (data.carText("has_more") != "true" || next.isBlank() || next == cursor) break
                cursor = next
            }
            QishuiPlaylistPage(rows.mapNotNull { QishuiAccountResponses.carPlaylist(it) })
        }

    suspend fun playlistTracks(
        credential: QishuiCredential.Car,
        playlistId: String,
        cursor: String?,
    ): Result<QishuiPlaylistTracks> = safe("加载汽水账号歌单歌曲失败，请稍后重试") {
        val id = playlistId.takeIf { value -> value.isNotBlank() && value.all(Char::isDigit) }
            ?: throw QishuiProtocolException("歌单参数无效")
        val data = accountCall(
            credential,
            "/playlist/detail/",
            buildJsonObject {
                put("playlist_id", id)
                put("owner_id", playlistOwners[id].orEmpty())
                put("count", 100)
                put("cursor", cursor.orEmpty())
                put("type", JsonNull)
            },
        )
        val rows = data.carArray("media_entities") ?: data.carArray("media_list")
            ?: throw QishuiProtocolException("汽水歌单歌曲列表格式异常，请稍后重试")
        val songs = rows.mapNotNull { entry ->
            val item = entry as? JsonObject ?: return@mapNotNull null
            val track = item.carObj("track_entity")
                ?: item.carObj("entity")?.carObj("media")?.carObj("track_entity")
                ?: item.carObj("entity")?.carObj("track_entity")
                ?: item.carObj("entity")?.carObj("track")
                ?: item.carObj("track")
                ?: item.takeIf { it["base_info"] is JsonObject }
                ?: return@mapNotNull null
            runCatching { qishuiSearchTrack(track) }.getOrNull()
        }
        val playlist = data.carObj("playlist")?.carObj("base_info")
        val nextCursor = data.carText("next_cursor").takeIf { it.isNotBlank() }
        val hasMore = data.carText("has_more") == "true" && nextCursor != null
        QishuiPlaylistTracks(
            title = playlist?.carText("title").orEmpty().ifBlank { playlist?.carText("name").orEmpty() },
            songs = LxPage(songs, hasMore),
            nextCursor = nextCursor.takeIf { hasMore },
        )
    }

    // ---------- 请求封装 ----------

    private fun rememberOwner(playlist: JsonObject) {
        val base = playlist.carObj("base_info") ?: playlist
        val id = base.carText("id")
        val owner = playlist.carObj("relation_info")?.carObj("owner")?.carText("id")
            ?: base.carText("owner_id")
        if (id.isNotBlank() && owner.isNotBlank()) playlistOwners[id] = owner
    }

    private suspend fun accountCall(
        credential: QishuiCredential.Car,
        path: String,
        payload: JsonObject,
    ): JsonObject {
        // 账号接口在 open.douyin.com；access/code 与 client/token 在 open.qishui.com。
        val url = QishuiCarProtocol.url(DOUYIN_HOST, "$PREFIX$path", QishuiCarProtocol.commonParams(credential.deviceId))
        val body = buildJsonObject {
            payload.forEach { (key, value) -> put(key, value) }
            put(
                "common_params",
                buildJsonObject {
                    // 车机账号接口在有登录用户时要求带 user_id；授权第一步还没有，允许为空。
                    credential.userId.takeIf { it.isNotBlank() }?.let { put("user_id", it) }
                },
            )
        }.toString()
        val headers = QishuiCarProtocol.guardHeaders(credential, path) + baseHeaders() + mapOf(
            "Content-Type" to "application/json; charset=utf-8",
        )
        val root = checkedCarJson(POST, url, headers, body.toRequestBody(JSON_MEDIA))
        return root.carObj("data") ?: root
    }

    private suspend fun checkedCarJson(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: RequestBody? = null,
    ): JsonObject {
        val response = execute(method, url, headers, body)
        val root = runCatching { lxJson.parseToJsonElement(response.body) as? JsonObject }.getOrNull()
        // 先按上游错误码给出可读提示；access/code/get 的过期错误会带非 2xx 状态。
        val code = root?.carText("err_no")?.toIntOrNull() ?: 0
        if (code != 0) {
            if (code in setOf(28001003, 28001007, 28001008, 10007)) throw QishuiLoginExpired()
            if (code == 28035007) throw QishuiProtocolException("授权码已过期，请重新扫码")
            throw QishuiProtocolException("汽水账号服务暂不可用（错误码 $code），请稍后重试")
        }
        if (response.status !in 200..299) {
            throw QishuiProtocolException("汽水账号服务请求失败（HTTP ${response.status}），请稍后重试")
        }
        if (root == null) throw QishuiProtocolException("汽水账号服务返回了无法识别的数据，请稍后重试")
        val nested = root.carObj("data")?.carText("error_code")?.toIntOrNull() ?: 0
        if (nested != 0) throw QishuiProtocolException("汽水账号服务暂不可用（错误码 $nested），请稍后重试")
        return root
    }

    private fun baseHeaders(): Map<String, String> = mapOf(
        "User-Agent" to QishuiCarProtocol.USER_AGENT,
        "Accept" to "application/json",
    )

    private suspend fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: RequestBody? = null,
    ): QishuiHttpResult = suspendCancellableCoroutine { continuation ->
        val builder = Request.Builder().url(url)
        headers.forEach { (name, value) -> builder.header(name, value) }
        when (method) {
            GET -> builder.get()
            POST -> builder.post(body ?: ByteArray(0).toRequestBody(null))
            else -> throw IllegalArgumentException("unsupported method")
        }
        val call = client.newCall(builder.build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (!continuation.isActive) return
                    try {
                        val source = it.body.source()
                        if (source.request(2_000_000 + 1)) {
                            throw QishuiProtocolException("汽水账号服务返回的数据过大，请稍后重试")
                        }
                        continuation.resume(QishuiHttpResult(it.code, source.readUtf8(), it.headers))
                    } catch (error: CancellationException) {
                        continuation.cancel(error)
                    } catch (error: Exception) {
                        continuation.resumeWithException(error)
                    }
                }
            }
        })
    }

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private suspend fun <T> safe(message: String, block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (error: CancellationException) {
                throw error
            } catch (error: QishuiLoginExpired) {
                Result.failure(error)
            } catch (error: QishuiProtocolException) {
                Result.failure(error)
            } catch (_: Exception) {
                Result.failure(IOException(message))
            }
        }
}

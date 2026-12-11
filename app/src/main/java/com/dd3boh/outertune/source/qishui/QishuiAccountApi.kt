package com.dd3boh.outertune.source.qishui

import com.dd3boh.outertune.source.lx.LxPage
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.source.lx.QishuiSearchClient
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.qishuiCleanText
import com.dd3boh.outertune.source.lx.qishuiLunaTrack
import com.dd3boh.outertune.source.lx.qishuiSearchTrack
import com.dd3boh.outertune.source.lx.qishuiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class QishuiLoginExpired : IOException("汽水账号登录已失效，请重新登录")
internal class QishuiProtocolException(message: String) : IOException(message)

internal data class QishuiHttpResult(val status: Int, val body: String, val headers: Headers) {
    // 响应头可能包含 Set-Cookie，默认 data class toString 不得进入日志。
    override fun toString(): String = "QishuiHttpResult(status=$status, bodyLength=${body.length})"
}

/**
 * 汽水账号登录与只读账号资料。
 *
 * 扫码和短信均走汽水官方 PC passport 入口，用户必须在自己手机上确认；
 * 二维码本地绘制官方扫码落地页，不使用上游已失效的 sdk-next 图片。
 * 账号资料与歌单只读取当前登录账号，登录不会解锁会员音频。
 */
internal object QishuiAccountApi {
    private const val PASSPORT_HOST = "https://api.qishui.com"
    private const val PC_HOST = "https://api.qishui.com"
    private const val LUNA_HOST = "https://beta-luna.douyin.com"
    private const val SCAN_LOGIN_URL = "https://bff-pc.qishui.com/light/invoke/scan_login"
    private const val AID = "386088"
    private const val PC_IID = "27960026095955"
    private const val VERSION_CODE = "30020100"
    private const val PASSPORT_JSSDK_VERSION = "2.4.13"
    private const val MAX_BODY_BYTES = 2_000_000L
    private val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36"
    private val PC_UA = "LunaPC/3.0.0(290101097)"
    private val APP_UA = "Luna/19.1.0 Android"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    // passport 登录与官方 PC 客户端一致，使用同一套毫秒级设备身份。
    private val deviceSeed = System.currentTimeMillis()
    private val deviceId = deviceSeed.toString()
    private val installId = (deviceSeed + 1).toString()
    private val baseClient = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun createQr(): Result<QishuiQrTicket> = safe("获取汽水登录二维码失败，请稍后重试") {
        val jar = QishuiCookieJar()
        val url = passportUrl(
            "/passport/web/get_qrcode/",
            commonParams() + mapOf(
                "next" to PASSPORT_HOST,
                "need_logo" to "false",
                "need_short_url" to "false",
            ),
        )
        val response = execute("GET", url, webHeaders(), null, jar)
        val root = checkedJson(response)
        val data = root.obj("data")
            ?: throw QishuiProtocolException("汽水登录服务返回了无法识别的数据，请稍后重试")
        val errorCode = data.qishuiText("error_code").toIntOrNull() ?: 0
        if (errorCode != 0) throw QishuiProtocolException("获取汽水登录二维码失败（错误码 $errorCode），请稍后重试")
        val token = data.qishuiText("token")
        if (token.isBlank()) throw QishuiProtocolException("汽水登录服务未返回二维码，请稍后重试")
        // 官方 PC 客户端用扫码页 URL 里的 token 绘制二维码，轮询仍用 data.token。
        val scanToken = data.qishuiText("qrcode_index_url").let(::queryToken) ?: token
        val expiresAt = data.qishuiText("expire_time").toLongOrNull()?.times(1000)
            ?.takeIf { it > System.currentTimeMillis() }
            ?: (System.currentTimeMillis() + 180_000)
        QishuiQrTicket(token, buildScanUrl(scanToken), expiresAt, jar)
    }

    suspend fun checkQr(ticket: QishuiQrTicket): Result<QishuiQrCheck> =
        safe("查询汽水扫码状态失败，请稍后重试") {
            val url = passportUrl("/passport/web/check_qrconnect/", commonParams())
            val form = FormBody.Builder()
                .add("need_logo", "false")
                .add("need_short_url", "false")
                .add("is_frontier", "true")
                .add("token", ticket.token)
                .add("is_new_login", "1")
                .add("next", PASSPORT_HOST)
                .build()
            val response = execute("POST", url, webHeaders(), form, ticket.jar)
            val root = checkedJson(response)
            val data = root.obj("data")
                ?: throw QishuiProtocolException("汽水扫码服务返回了无法识别的数据，请稍后重试")
            val decision = decideQrStatus(data)
            // 不论状态文案如何，只要上游已下发完整登录态就按成功处理。
            if (ticket.jar.sessionId() != null && ticket.jar.hasSessionCookie()) {
                return@safe successDecision(ticket, data)
            }
            if (decision.status != QishuiQrStatus.CONFIRMED) return@safe decision
            val redirect = data.qishuiText("redirect_url")
            if (redirect.isNotBlank()) {
                try {
                    followRedirects(redirect, ticket.jar)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // 补跳失败不致命：下一轮轮询仍可能直接下发登录态。
                }
            }
            if (ticket.jar.sessionId() != null && ticket.jar.hasSessionCookie()) {
                successDecision(ticket, data)
            } else {
                decision.copy(status = QishuiQrStatus.CONFIRMED, message = "已确认，正在获取登录状态")
            }
        }

    suspend fun sendSms(mobile: String): Result<QishuiSmsTicket> =
        safe("发送汽水登录验证码失败，请稍后重试") {
            val normalized = normalizeMobile(mobile)
                ?: throw QishuiProtocolException("请输入有效的 11 位手机号")
            val jar = QishuiCookieJar()
            val url = passportUrl("/passport/web/send_code/", commonParams())
            val form = FormBody.Builder()
                .add("mobile", normalized)
                .add("type", "24")
                .build()
            val response = execute("POST", url, webHeaders(), form, jar)
            val root = checkedJson(response)
            val data = root.obj("data") ?: JsonObject(emptyMap())
            val errorCode = data.qishuiText("error_code").toIntOrNull() ?: 0
            if (root.qishuiText("message") != "success" || errorCode != 0) {
                throw QishuiProtocolException(smsErrorMessage(errorCode))
            }
            QishuiSmsTicket(normalized, jar)
        }

    suspend fun loginSms(ticket: QishuiSmsTicket, code: String): Result<QishuiLoginCredentials> =
        safe("汽水手机号登录失败，请稍后重试") {
            val trimmed = code.trim()
            if (!trimmed.matches(Regex("[0-9]{4,8}"))) {
                throw QishuiProtocolException("请输入 4–8 位短信验证码")
            }
            val url = passportUrl("/passport/web/sms_login/", commonParams())
            val form = FormBody.Builder()
                .add("mobile", ticket.mobile)
                .add("code", trimmed)
                .build()
            val response = execute("POST", url, webHeaders(), form, ticket.jar)
            val root = checkedJson(response)
            val data = root.obj("data") ?: JsonObject(emptyMap())
            val errorCode = data.qishuiText("error_code").toIntOrNull() ?: 0
            if (root.qishuiText("message") != "success" || errorCode != 0) {
                throw QishuiProtocolException(smsErrorMessage(errorCode))
            }
            if (ticket.jar.sessionId() == null || !ticket.jar.hasSessionCookie()) {
                val redirect = data.qishuiText("redirect_url")
                if (redirect.isNotBlank()) {
                    try {
                        followRedirects(redirect, ticket.jar)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        // sessionid 未随本响应下发时，补跳失败按未登录处理。
                    }
                }
            }
            val sessionId = ticket.jar.sessionId()
                ?: throw QishuiProtocolException("登录响应缺少 sessionid，请重新登录")
            val cookie = ticket.jar.headerFor(PASSPORT_HOST.toHttpUrl())
            if (!qishuiCookieHasSession(cookie, sessionId)) {
                throw QishuiProtocolException("登录响应缺少 sessionid，请重新登录")
            }
            QishuiLoginCredentials(cookie, sessionId, parseUserInfo(data["user_info"]))
        }

    suspend fun profile(cookie: String): Result<QishuiProfile> =
        safe("读取汽水账号资料失败，请稍后重试") {
            val url = "$PC_HOST/luna/pc/me?aid=$AID"
            val response = execute("GET", url, pcHeaders(cookie), null, null)
            val root = checkedJson(response)
            checkAccountStatus(root)
            parseProfile(root)
        }

    suspend fun playlists(cookie: String): Result<QishuiPlaylistPage> =
        safe("加载汽水账号歌单失败，请稍后重试") {
            val url = "$PC_HOST/luna/pc/me/playlist?aid=$AID&iid=$PC_IID&version_code=$VERSION_CODE"
            val response = execute("GET", url, pcHeaders(cookie), null, null)
            val root = checkedJson(response)
            checkAccountStatus(root)
            parsePlaylists(root)
        }

    suspend fun collectedPlaylists(cookie: String): Result<QishuiPlaylistPage> =
        safe("加载汽水账号收藏失败，请稍后重试") {
            val url = "$PC_HOST/luna/pc/me/collection/mixed?aid=$AID"
            val response = execute("GET", url, pcHeaders(cookie), null, null)
            val root = checkedJson(response)
            checkAccountStatus(root)
            parseCollectedPlaylists(root)
        }

    suspend fun playlistTracks(
        session: QishuiSession,
        playlistId: String,
        cursor: String?,
    ): Result<QishuiPlaylistTracks> = safe("加载汽水账号歌单歌曲失败，请稍后重试") {
        val id = playlistId.takeIf { value -> value.isNotBlank() && value.all(Char::isDigit) }
            ?: throw QishuiProtocolException("歌单参数无效")
        val payload = buildJsonObject {
            put("playlist_id", id)
            put("count", 30)
            cursor?.takeIf { it.isNotBlank() }?.let { put("cursor", it) }
        }.toString().toRequestBody(JSON_MEDIA)
        val response = execute("POST", "$LUNA_HOST/luna/playlist/detail", appHeaders(session.cookie), payload, null)
        val root = checkedJson(response)
        checkAccountStatus(root)
        parsePlaylistTracks(root)
    }

    internal fun decideQrStatus(data: JsonObject): QishuiQrCheck {
        val status = data.qishuiText("status").lowercase()
        val errorCode = data.qishuiText("error_code").toIntOrNull() ?: 0
        val accountFlow = data.qishuiText("account_flow").lowercase()
        val description = data.qishuiText("description")
        if (errorCode == 2046 || accountFlow == "verify") {
            return QishuiQrCheck(QishuiQrStatus.SCANNED, "需要二次验证，请打开汽水音乐 App 完成安全验证")
        }
        if (errorCode == 7) return QishuiQrCheck(QishuiQrStatus.WAITING, "操作过于频繁，正在重试")
        if (status == "3" || status == "confirmed") {
            return QishuiQrCheck(QishuiQrStatus.CONFIRMED, "已确认，正在获取登录状态")
        }
        if (status == "2" || status == "scanned") {
            return QishuiQrCheck(QishuiQrStatus.SCANNED, "已扫码，请在手机上确认")
        }
        if (status in setOf("4", "5", "refused", "expired") || errorCode == 4 ||
            Regex("expire|过期|失效", RegexOption.IGNORE_CASE).containsMatchIn(description)
        ) {
            val refused = status == "refused" || Regex("refus|拒绝", RegexOption.IGNORE_CASE).containsMatchIn(description)
            return QishuiQrCheck(
                QishuiQrStatus.EXPIRED,
                if (refused) "已在手机端拒绝登录" else "二维码已失效，请重新生成",
            )
        }
        if (status in setOf("error", "failed") || (errorCode != 0 && status !in setOf("new", "1", ""))) {
            return QishuiQrCheck(QishuiQrStatus.FAILED, "扫码登录失败，请重新生成二维码")
        }
        return QishuiQrCheck(QishuiQrStatus.WAITING, "等待扫码")
    }

    internal fun buildScanUrl(token: String, computerName: String = "AnhePlayer"): String {
        if (token.isBlank()) throw QishuiProtocolException("二维码地址缺少 token")
        val query = listOf("token" to token, "os" to "Windows", "computer_name" to computerName)
            .joinToString("&") { (key, value) ->
                "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
            }
        // 抖音/客户端把 + 解析成空格，官方实现同样显式替换。
        return "$SCAN_LOGIN_URL?${query.replace("+", "%20")}"
    }

    internal fun normalizeMobile(raw: String): String? {
        val digits = raw.filter(Char::isDigit)
        val local = when {
            digits.length == 13 && digits.startsWith("86") -> digits.drop(2)
            digits.length == 11 -> digits
            else -> return null
        }
        if (!local.matches(Regex("1[0-9]{10}"))) return null
        return "86 $local"
    }

    private fun successDecision(ticket: QishuiQrTicket, data: JsonObject): QishuiQrCheck {
        val sessionId = ticket.jar.sessionId()
            ?: throw QishuiProtocolException("登录响应缺少 sessionid，请重新扫码")
        val cookie = ticket.jar.headerFor(PASSPORT_HOST.toHttpUrl())
        if (!qishuiCookieHasSession(cookie, sessionId)) {
            throw QishuiProtocolException("登录响应缺少 sessionid，请重新扫码")
        }
        return QishuiQrCheck(
            QishuiQrStatus.SUCCESS,
            "登录成功",
            QishuiLoginCredentials(cookie, sessionId, parseUserInfo(data["user_info"])),
        )
    }

    private suspend fun followRedirects(url: String, jar: QishuiCookieJar) {
        var current = url
        repeat(3) {
            val response = execute("GET", current, webHeaders(), null, jar)
            if (response.status !in 300..399) return
            val location = response.headers["Location"] ?: return
            val resolved = current.toHttpUrl().resolve(location) ?: return
            // 登录态 Cookie 只回送到汽水 HTTPS 域名，不跟随外部跳转。
            if (resolved.scheme != "https" || !resolved.host.endsWith("qishui.com")) return
            current = resolved.toString()
        }
    }

    private fun parseProfile(root: JsonObject): QishuiProfile =
        QishuiAccountResponses.profile(root)

    private fun parsePlaylists(root: JsonObject): QishuiPlaylistPage =
        QishuiAccountResponses.playlists(root)

    private fun parseCollectedPlaylists(root: JsonObject): QishuiPlaylistPage =
        QishuiAccountResponses.collectedPlaylists(root)

    private fun parsePlaylistTracks(root: JsonObject): QishuiPlaylistTracks =
        QishuiAccountResponses.playlistTracks(root)

    private fun parseUserInfo(element: JsonElement?): QishuiProfile? {
        val info = element as? JsonObject ?: return null
        val uid = listOf("id", "uid", "user_id", "user_id_str").firstNotNullOfOrNull { key ->
            info.qishuiText(key).takeIf(String::isNotBlank)
        } ?: return null
        val nickname = listOf("nickname", "name", "screen_name").firstNotNullOfOrNull { key ->
            info.qishuiText(key).takeIf(String::isNotBlank)
        }.orEmpty()
        val douyinId = listOf("douyin_id", "unique_id", "short_id").firstNotNullOfOrNull { key ->
            info.qishuiText(key).takeIf(String::isNotBlank)
        }.orEmpty()
        val vip = info["is_vip"]?.qishuiText().let { it == "true" || it == "1" }
        return QishuiProfile(uid, nickname, firstAvatar(info), douyinId, vip)
    }

    private fun firstAvatar(info: JsonObject): String? {
        val direct = listOf("avatar_url", "avatar", "thumb_avatar_url", "medium_avatar_url")
            .firstNotNullOfOrNull { key ->
                info.qishuiText(key).takeIf { it.startsWith("https://") }
            }
        if (direct != null) return direct
        val avatar = (info["avatar_larger"] as? JsonObject)
            ?: (info["avatar_thumb"] as? JsonObject)
            ?: return null
        val urls = (avatar["url_list"] as? JsonArray) ?: (avatar["urls"] as? JsonArray)
        return urls?.firstOrNull()?.qishuiText()?.takeIf { it.startsWith("https://") }
    }

    private fun checkAccountStatus(root: JsonObject) {
        val code = root.qishuiText("status_code").toIntOrNull()
            ?: root.qishuiText("err_no").toIntOrNull()
            ?: 0
        if (code == 1000016) throw QishuiLoginExpired()
        if (code != 0) {
            throw QishuiProtocolException("汽水账号服务暂不可用（状态码 $code），请稍后重试")
        }
    }

    private fun smsErrorMessage(errorCode: Int): String = when (errorCode) {
        1075 -> "账号注销中，请前往抖音完成注销处理"
        2046 -> "需要二次验证，请在汽水音乐 App 完成安全验证后重试"
        7 -> "操作过于频繁，请稍后重试"
        in 1200..1300 -> "验证码或手机号错误，请检查后重试"
        0 -> "汽水登录服务暂不可用，请稍后重试"
        else -> "汽水登录失败（错误码 $errorCode），请稍后重试"
    }

    private fun checkedJson(response: QishuiHttpResult): JsonObject {
        if (response.status == 401 || response.status == 403) throw QishuiLoginExpired()
        if (response.status !in 200..299) {
            throw QishuiProtocolException("汽水账号服务请求失败（HTTP ${response.status}），请稍后重试")
        }
        return try {
            lxJson.parseToJsonElement(response.body) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: throw QishuiProtocolException("汽水账号服务返回了无法识别的数据，请稍后重试")
    }

    private fun commonParams(): Map<String, String> = linkedMapOf(
        "passport_jssdk_version" to PASSPORT_JSSDK_VERSION,
        "passport_jssdk_type" to "normal",
        "is_from_ttaccountsdk" to "1",
        "aid" to AID,
        "language" to "zh",
        "is_new_login" to "1",
        "device_id" to deviceId,
        "install_id" to installId,
        "did" to deviceId,
        "iid" to installId,
        "device_platform" to "PC",
        "version_code" to VERSION_CODE,
    )

    private fun passportUrl(path: String, params: Map<String, String>): String {
        val builder = "$PASSPORT_HOST$path".toHttpUrl().newBuilder()
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build().toString()
    }

    private fun queryToken(url: String): String? = try {
        url.toHttpUrl().queryParameter("token")?.takeIf { it.isNotBlank() }
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun webHeaders(cookie: String? = null): Map<String, String> = buildMap {
        put("User-Agent", WEB_UA)
        cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
    }

    private fun pcHeaders(cookie: String): Map<String, String> = buildMap {
        put("User-Agent", PC_UA)
        put("Content-Type", "application/json; charset=utf-8")
        put("Cookie", cookie)
    }

    private fun appHeaders(cookie: String): Map<String, String> = buildMap {
        put("User-Agent", APP_UA)
        put("Content-Type", "application/json; charset=utf-8")
        put("Cookie", cookie)
    }

    private suspend fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: RequestBody?,
        jar: QishuiCookieJar?,
    ): QishuiHttpResult = suspendCancellableCoroutine { continuation ->
        val builder = Request.Builder().url(url)
        headers.forEach { (name, value) -> builder.header(name, value) }
        when (method.uppercase()) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: ByteArray(0).toRequestBody(null))
            else -> throw IllegalArgumentException("不支持的请求方法")
        }
        val client = if (jar == null) baseClient else baseClient.newBuilder().cookieJar(jar).build()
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
                        if (source.request(MAX_BODY_BYTES + 1)) {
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
                // 底层异常可能包含请求 URL 或 Header，不传到界面或日志。
                Result.failure(IOException(message))
            }
        }
}

internal object QishuiAccountResponses {
    fun profile(root: JsonObject): QishuiProfile {
        val data = root.obj("data") ?: root
        val nested = data.obj("data")
        val info = data.obj("my_info")
            ?: data.obj("user")
            ?: nested?.obj("my_info")
            ?: nested?.obj("user")
            ?: nested
            ?: data
        val uid = listOf("id", "uid", "user_id", "user_id_str").firstNotNullOfOrNull { key ->
            info.qishuiText(key).takeIf(String::isNotBlank)
        } ?: throw QishuiProtocolException("汽水账号资料缺少用户 ID")
        val nickname = listOf("nickname", "name", "screen_name").firstNotNullOfOrNull { key ->
            info.qishuiText(key).takeIf(String::isNotBlank)
        }.orEmpty()
        val douyinId = listOf("douyin_id", "unique_id", "short_id").firstNotNullOfOrNull { key ->
            info.qishuiText(key).takeIf(String::isNotBlank)
        }.orEmpty()
        val vip = info["is_vip"]?.qishuiText().let { it == "true" || it == "1" }
        return QishuiProfile(uid, nickname, firstAvatar(info), douyinId, vip)
    }

    fun playlists(root: JsonObject): QishuiPlaylistPage {
        val data = root.obj("data") ?: root
        val rows = data["playlists"] as? JsonArray
            ?: throw QishuiProtocolException("汽水账号歌单列表格式异常，请稍后重试")
        val items = rows.mapNotNull { entry -> mapPlaylist(entry as? JsonObject) }
        if (rows.isNotEmpty() && items.isEmpty()) {
            throw QishuiProtocolException("汽水账号歌单列表格式异常，请稍后重试")
        }
        return QishuiPlaylistPage(items.distinctBy { it.id }, data.qishuiText("total_num").toIntOrNull())
    }

    fun collectedPlaylists(root: JsonObject): QishuiPlaylistPage {
        val data = root.obj("data") ?: root
        val rows = data["mixed_collections"] as? JsonArray
            ?: throw QishuiProtocolException("汽水账号收藏列表格式异常，请稍后重试")
        val items = rows.mapNotNull { entry ->
            val item = entry as? JsonObject ?: return@mapNotNull null
            mapPlaylist(item.obj("playlist") ?: item.obj("entity")?.obj("playlist"))
        }.distinctBy { it.id }
        return QishuiPlaylistPage(items, data.qishuiText("total_num").toIntOrNull())
    }

    fun playlistTracks(root: JsonObject): QishuiPlaylistTracks {
        val data = root.obj("data") ?: root
        val rows = data["media_resources"] as? JsonArray
            ?: throw QishuiProtocolException("汽水歌单歌曲列表格式异常，请稍后重试")
        val songs = rows.mapNotNull { entry ->
            val resource = entry as? JsonObject ?: return@mapNotNull null
            val entity = resource.obj("entity")
            val track = entity?.obj("track_wrapper")?.obj("track")
                ?: entity?.obj("track")
                ?: return@mapNotNull null
            if (track["base_info"] is JsonObject) {
                try {
                    qishuiSearchTrack(track)
                } catch (_: IllegalStateException) {
                    null
                }
            } else {
                qishuiLunaTrack(track)
            }
        }
        val nextCursor = data.qishuiText("next_cursor").takeIf { it.isNotBlank() }
        val reportedMore = when (val value = data["has_more"]) {
            is JsonPrimitive -> value.booleanOrNull
                ?: (value.content == "1" || value.content.equals("true", ignoreCase = true))
            else -> nextCursor != null
        }
        val hasMore = reportedMore && nextCursor != null
        if (songs.isEmpty() && hasMore) {
            throw QishuiProtocolException("汽水歌单歌曲列表格式异常，请稍后重试")
        }
        val playlist = data.obj("playlist")
        return QishuiPlaylistTracks(
            title = playlist?.qishuiText("title")?.takeIf(String::isNotBlank)
                ?: playlist?.qishuiText("name").orEmpty(),
            songs = LxPage(songs, hasMore),
            nextCursor = nextCursor.takeIf { hasMore },
        )
    }

    private fun mapPlaylist(entry: JsonObject?): LxPlaylistInfo? {
        val playlist = entry?.obj("playlist") ?: entry ?: return null
        val id = listOf("id", "playlist_id").firstNotNullOfOrNull { key ->
            playlist.qishuiText(key).takeIf { it.isNotBlank() && it != "0" }
        } ?: return null
        val name = listOf("title", "name").firstNotNullOfOrNull { key ->
            qishuiCleanText(playlist.qishuiText(key)).takeIf(String::isNotBlank)
        } ?: return null
        val cover = QishuiSearchClient.coverUrl(
            playlist["url_cover"] ?: playlist["cover"] ?: playlist["cover_url"],
        )
        val count = listOf("count_tracks", "track_count", "song_count", "resource_cnt").firstNotNullOfOrNull { key ->
            playlist.qishuiText(key).toIntOrNull()?.takeIf { it >= 0 }
        }
        val creator = playlist.obj("owner")?.let { owner ->
            listOf("nickname", "name").firstNotNullOfOrNull { key ->
                owner.qishuiText(key).takeIf(String::isNotBlank)
            }
        }.orEmpty()
        return LxPlaylistInfo(
            id = id,
            name = name,
            source = LxSearchSource.QISHUI,
            creator = creator,
            songCount = count,
            thumbnailUrl = cover,
        )
    }

    private fun firstAvatar(info: JsonObject): String? {
        val direct = listOf("avatar_url", "avatar", "thumb_avatar_url", "medium_avatar_url")
            .firstNotNullOfOrNull { key ->
                info.qishuiText(key).takeIf { it.startsWith("https://") }
            }
        if (direct != null) return direct
        val avatar = (info["avatar_larger"] as? JsonObject)
            ?: (info["avatar_thumb"] as? JsonObject)
            ?: return null
        val urls = (avatar["url_list"] as? JsonArray) ?: (avatar["urls"] as? JsonArray)
        return urls?.firstOrNull()?.qishuiText()?.takeIf { it.startsWith("https://") }
    }
}

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

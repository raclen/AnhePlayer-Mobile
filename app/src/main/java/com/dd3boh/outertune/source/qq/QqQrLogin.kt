package com.dd3boh.outertune.source.qq

import com.dd3boh.outertune.source.lx.lxJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class QqQrProtocolException(message: String) : IOException(message)

internal enum class QqQrKind { QQ, WECHAT }

internal sealed interface QqQrStatus {
    data object Waiting : QqQrStatus
    data object Scanned : QqQrStatus
    data class Success(val cookie: String) : QqQrStatus {
        override fun toString(): String = "QqQrStatus.Success"
    }
    data object Expired : QqQrStatus
    data class Failed(val message: String) : QqQrStatus
}

internal class QqQrTicket internal constructor(
    val kind: QqQrKind,
    val identifier: String,
    val imageBytes: ByteArray,
    internal val jar: QqLoginCookieJar,
) {
    override fun toString(): String = "QqQrTicket(kind=$kind)"
}

internal data class QqHttpResult(val status: Int, val bytes: ByteArray, val headers: Headers) {
    override fun toString(): String = "QqHttpResult(status=$status, bytes=${bytes.size})"
}

internal data class QqLoginData(val uin: String, val musickey: String) {
    override fun toString(): String = "QqLoginData"
}

internal class QqLoginCookieJar : CookieJar {
    private val cookies = LinkedHashMap<String, Cookie>()

    private fun key(cookie: Cookie): String = "${cookie.domain}|${cookie.path}|${cookie.name}"

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val now = System.currentTimeMillis()
        for (cookie in cookies) {
            val stored = key(cookie)
            if (cookie.expiresAt <= now) this.cookies.remove(stored) else this.cookies[stored] = cookie
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        cookies.values.filter { cookie -> cookie.matches(url) }

    @Synchronized
    fun value(name: String): String? = active().lastOrNull { it.name == name }?.value

    @Synchronized
    fun values(): Map<String, String> = active().associate { it.name to it.value }

    private fun active(): List<Cookie> {
        val now = System.currentTimeMillis()
        return cookies.values.filter { it.expiresAt > now }
    }

    override fun toString(): String = "QqLoginCookieJar"
}

/**
 * QQ 音乐原生扫码登录。
 *
 * QQ 扫码：ptqrshow 出码 → ptqrlogin 轮询 → check_sig 拿 p_skey →
 * graph.qq.com OAuth authorize 换 code → QQConnectLogin.LoginServer/QQLogin 换 musickey。
 * 微信扫码：open.weixin.qq.com qrconnect 出码 → l/qrconnect 轮询 →
 * music.login.LoginServer/Login(code,strAppid) 换 musickey。
 * 只保存最终账号 Cookie；二维码图片与登录中间凭据只存在于内存。
 */
internal object QqQrLoginApi {
    private const val QQ_LOGIN_JUMP = "https://graph.qq.com/oauth2.0/login_jump"
    private const val QQ_APPID = "716027609"
    private const val QQ_DAID = "383"
    private const val QQ_MUSIC_AID = "100497308"
    private const val WX_APPID = "wx48db31d50e334801"
    private const val WX_REDIRECT = "https://y.qq.com/portal/wx_redirect.html?login_type=2&surl=https://y.qq.com/"
    private const val WX_HREF = "https://y.qq.com/mediastyle/music_v17/src/css/popup_wechat.css#wechat_redirect"
    private const val MAX_BODY_BYTES = 2_000_000L
    private const val QQ_UA = "Mozilla/5.0 (compatible; MSIE 9.0; Windows NT 6.1; WOW64; Trident/5.0)"
    private const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Safari/537.36"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val QQ_CALLBACK = Regex("ptuiCB\\('(\\d+)','[^']*','([^']*)'")

    private val baseClient = OkHttpClient.Builder()
        .callTimeout(25, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun create(kind: QqQrKind): Result<QqQrTicket> =
        safe("生成 QQ 登录二维码失败，请检查网络后重试") {
            when (kind) {
                QqQrKind.QQ -> createQqQr()
                QqQrKind.WECHAT -> createWeChatQr()
            }
        }

    suspend fun check(ticket: QqQrTicket): Result<QqQrStatus> =
        safe("查询 QQ 登录状态失败，请检查网络后重试") {
            when (ticket.kind) {
                QqQrKind.QQ -> checkQq(ticket)
                QqQrKind.WECHAT -> checkWeChat(ticket)
            }
        }

    private suspend fun createQqQr(): QqQrTicket {
        val jar = QqLoginCookieJar()
        val url = "https://ssl.ptlogin2.qq.com/ptqrshow?" + encodeQuery(
            linkedMapOf(
                "appid" to QQ_APPID,
                "e" to "2",
                "l" to "M",
                "s" to "3",
                "d" to "72",
                "v" to "4",
                "t" to Math.random().toString(),
                "daid" to QQ_DAID,
                "pt_3rd_aid" to QQ_MUSIC_AID,
                "u1" to QQ_LOGIN_JUMP,
            ),
        )
        val result = execute("GET", url, mapOf("User-Agent" to QQ_UA), null, jar)
        if (result.status != 200 || result.bytes.isEmpty()) {
            throw QqQrProtocolException("获取 QQ 登录二维码失败，请稍后重试")
        }
        val qrsig = jar.value("qrsig")
            ?: throw QqQrProtocolException("QQ 登录服务未返回二维码标识，请稍后重试")
        return QqQrTicket(QqQrKind.QQ, qrsig, result.bytes, jar)
    }

    private suspend fun checkQq(ticket: QqQrTicket): QqQrStatus {
        val url = "https://ssl.ptlogin2.qq.com/ptqrlogin?" + encodeQuery(
            linkedMapOf(
                "u1" to QQ_LOGIN_JUMP,
                "ptqrtoken" to qqHash33(ticket.identifier).toString(),
                "ptredirect" to "0",
                "h" to "1",
                "t" to "1",
                "g" to "1",
                "from_ui" to "1",
                "ptlang" to "2052",
                "action" to "0-0-${System.currentTimeMillis()}",
                "js_ver" to "23111510",
                "js_type" to "1",
                "pt_uistyle" to "40",
                "aid" to QQ_APPID,
                "daid" to QQ_DAID,
                "pt_3rd_aid" to QQ_MUSIC_AID,
                "o1vId" to UUID.randomUUID().toString(),
            ),
        )
        val result = execute(
            "GET",
            url,
            mapOf("User-Agent" to QQ_UA, "Referer" to "https://xui.ptlogin2.qq.com/"),
            null,
            ticket.jar,
        )
        return handleQqPollResult(result) { url -> completeQqLogin(url, ticket.jar) }
    }

    internal suspend fun handleQqPollResult(
        result: QqHttpResult,
        onAuthorized: suspend (String) -> QqQrStatus,
    ): QqQrStatus {
        if (result.status != 200) {
            val reason = if (result.status == 403) "QQ 拒绝了本次扫码请求" else "无法查询 QQ 扫码状态"
            return QqQrStatus.Failed("$reason。请改用「微信扫码」或「网页登录」。")
        }
        val text = String(result.bytes, Charsets.ISO_8859_1)
        val match = QQ_CALLBACK.find(text)
            ?: return QqQrStatus.Failed("QQ 登录状态格式异常，请重新生成二维码")
        return when (match.groupValues[1]) {
            "66" -> QqQrStatus.Waiting
            "67" -> QqQrStatus.Scanned
            "65" -> QqQrStatus.Expired
            "0" -> {
                val checkSigUrl = match.groupValues[2].replace("&amp;", "&")
                if (!checkSigUrl.startsWith("https://")) {
                    QqQrStatus.Failed("QQ 授权地址无效，请改用网页登录")
                } else {
                    onAuthorized(checkSigUrl)
                }
            }
            else -> QqQrStatus.Failed("QQ 未完成本次扫码授权，请重新扫码或改用网页登录")
        }
    }

    private suspend fun completeQqLogin(checkSigUrl: String, jar: QqLoginCookieJar): QqQrStatus {
        val checkSig = execute(
            "GET",
            checkSigUrl,
            mapOf("User-Agent" to QQ_UA, "Referer" to "https://ssl.ptlogin2.qq.com/"),
            null,
            jar,
            followRedirects = true,
        )
        if (checkSig.status !in 200..399) {
            return QqQrStatus.Failed("QQ 登录检查失败，请重新扫码或改用网页登录")
        }
        val pSkey = jar.value("p_skey")
            ?: return QqQrStatus.Failed("QQ 授权失败（缺少登录票据），请改用网页登录")
        val gtk = qqHash33(pSkey)
        val form = FormBody.Builder()
            .add("response_type", "code")
            .add("client_id", QQ_MUSIC_AID)
            .add("redirect_uri", "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/")
            .add("scope", "get_user_info,get_app_friends")
            .add("state", "state")
            .add("switch", "")
            .add("from_ptlogin", "1")
            .add("src", "1")
            .add("update_auth", "1")
            .add("openapi", "1010_1030")
            .add("g_tk", gtk.toString())
            .add("auth_time", System.currentTimeMillis().toString())
            .add("ui", UUID.randomUUID().toString())
            .build()
        val authorize = execute(
            "POST",
            "https://graph.qq.com/oauth2.0/authorize",
            mapOf(
                "User-Agent" to QQ_UA,
                "Referer" to "https://graph.qq.com/oauth2.0/authorize",
                "Origin" to "https://graph.qq.com",
            ),
            form,
            jar,
        )
        if (authorize.status !in 200..399) {
            return QqQrStatus.Failed("QQ 授权失败，请重新扫码或改用网页登录")
        }
        val authorizeText = String(authorize.bytes, Charsets.UTF_8)
        val location = authorize.headers["Location"].orEmpty()
        val code = extractQuery(location, "code") ?: extractQuery(authorizeText, "code")
        val openId = extractQuery(location, "openid") ?: extractQuery(authorizeText, "openid")
        val accessToken = extractQuery(location, "access_token") ?: extractQuery(authorizeText, "access_token")

        val data = code?.let { qqLoginByCode(it, gtk, jar) }
            ?: if (!openId.isNullOrBlank() && !accessToken.isNullOrBlank()) {
                qqLoginByToken(openId, accessToken, jar)
            } else {
                null
            }
            ?: return QqQrStatus.Failed("QQ 授权成功，但换取登录凭证失败，请改用网页登录")
        return QqQrStatus.Success(buildQqCookie(QqQrKind.QQ, data.uin, data.musickey))
    }

    private suspend fun qqLoginByCode(code: String, gtk: Int, jar: QqLoginCookieJar): QqLoginData? {
        val body = buildJsonObject {
            put("comm", buildJsonObject {
                put("g_tk", gtk)
                put("platform", "yqq")
                put("ct", 24)
                put("cv", 0)
            })
            put("req", buildJsonObject {
                put("module", "QQConnectLogin.LoginServer")
                put("method", "QQLogin")
                put("param", buildJsonObject { put("code", code) })
            })
        }.toString().toRequestBody(JSON_MEDIA)
        return parseLoginData(
            execute(
                "POST",
                "https://u.y.qq.com/cgi-bin/musicu.fcg",
                mapOf("User-Agent" to QQ_UA, "Referer" to "https://y.qq.com/", "Origin" to "https://y.qq.com"),
                body,
                jar,
            ),
            "req",
            jar,
        )
    }

    private suspend fun qqLoginByToken(openId: String, accessToken: String, jar: QqLoginCookieJar): QqLoginData? {
        val body = buildJsonObject {
            put("comm", buildJsonObject {
                put("cv", 13020508)
                put("v", 13020508)
                put("ct", 11)
                put("tmeAppID", "qqmusic")
                put("format", "json")
                put("inCharset", "utf-8")
                put("outCharset", "utf-8")
                put("uid", 0)
                put("tmeLoginType", 2)
            })
            put("music.login.LoginServer.Login", buildJsonObject {
                put("module", "music.login.LoginServer")
                put("method", "Login")
                put("param", buildJsonObject {
                    put("openid", openId)
                    put("access_token", accessToken)
                    put("loginMode", 2)
                })
            })
        }.toString().toRequestBody(JSON_MEDIA)
        return parseLoginData(
            execute(
                "POST",
                "https://u.y.qq.com/cgi-bin/musicu.fcg",
                mapOf("User-Agent" to QQ_UA, "Referer" to "https://y.qq.com/", "Origin" to "https://y.qq.com"),
                body,
                jar,
            ),
            "music.login.LoginServer.Login",
            jar,
        )
    }

    private suspend fun createWeChatQr(): QqQrTicket {
        val jar = QqLoginCookieJar()
        val url = "https://open.weixin.qq.com/connect/qrconnect?" + encodeQuery(
            linkedMapOf(
                "appid" to WX_APPID,
                "redirect_uri" to WX_REDIRECT,
                "response_type" to "code",
                "scope" to "snsapi_login",
                "state" to "STATE",
                "href" to WX_HREF,
            ),
        )
        val page = execute("GET", url, mapOf("User-Agent" to WEB_UA), null, jar)
        if (page.status != 200) {
            throw QqQrProtocolException("获取微信登录二维码失败，请稍后重试")
        }
        val uuid = Regex("uuid=(.+?)\"").find(String(page.bytes, Charsets.UTF_8))?.groupValues?.get(1)
            ?: throw QqQrProtocolException("微信登录页未返回二维码，请稍后重试")
        val qr = execute(
            "GET",
            "https://open.weixin.qq.com/connect/qrcode/$uuid",
            mapOf("User-Agent" to WEB_UA, "Referer" to "https://open.weixin.qq.com/connect/qrconnect"),
            null,
            jar,
        )
        if (qr.status != 200 || qr.bytes.isEmpty()) {
            throw QqQrProtocolException("获取微信登录二维码图片失败，请稍后重试")
        }
        return QqQrTicket(QqQrKind.WECHAT, uuid, qr.bytes, jar)
    }

    private suspend fun checkWeChat(ticket: QqQrTicket): QqQrStatus {
        val url = "https://lp.open.weixin.qq.com/connect/l/qrconnect?" +
            "uuid=${URLEncoder.encode(ticket.identifier, "UTF-8")}&_=${System.currentTimeMillis()}"
        val result = execute(
            "GET",
            url,
            mapOf("User-Agent" to WEB_UA, "Referer" to "https://open.weixin.qq.com/"),
            null,
            ticket.jar,
        )
        if (result.status != 200) return QqQrStatus.Failed("查询微信扫码状态失败，请稍后重试")
        val text = String(result.bytes, Charsets.UTF_8)
        val errcode = Regex("window\\.wx_errcode=(\\d+);").find(text)?.groupValues?.get(1).orEmpty()
        val wxCode = Regex("window\\.wx_code='([^']*)';").find(text)?.groupValues?.get(1).orEmpty()
        return when (errcode) {
            "408" -> QqQrStatus.Waiting
            "404" -> QqQrStatus.Scanned
            "405" -> {
                if (wxCode.isBlank()) {
                    QqQrStatus.Failed("微信授权未返回 code，请重新扫码")
                } else {
                    val data = qqLoginByWeChatCode(wxCode, ticket.jar)
                    if (data == null) {
                        QqQrStatus.Failed("微信授权成功，但换取 QQ 音乐凭证失败，请改用网页登录")
                    } else {
                        QqQrStatus.Success(buildQqCookie(QqQrKind.WECHAT, data.uin, data.musickey))
                    }
                }
            }
            "403", "402" -> QqQrStatus.Expired
            else -> QqQrStatus.Waiting
        }
    }

    private suspend fun qqLoginByWeChatCode(wxCode: String, jar: QqLoginCookieJar): QqLoginData? {
        val body = buildJsonObject {
            put("comm", buildJsonObject {
                put("cv", 13020508)
                put("v", 13020508)
                put("ct", 11)
                put("tmeAppID", "qqmusic")
                put("format", "json")
                put("inCharset", "utf-8")
                put("outCharset", "utf-8")
                put("uid", 0)
                put("tmeLoginType", "1")
            })
            put("music.login.LoginServer.Login", buildJsonObject {
                put("module", "music.login.LoginServer")
                put("method", "Login")
                put("param", buildJsonObject {
                    put("code", wxCode)
                    put("strAppid", WX_APPID)
                })
            })
        }.toString().toRequestBody(JSON_MEDIA)
        return parseLoginData(
            execute(
                "POST",
                "https://u.y.qq.com/cgi-bin/musicu.fcg",
                mapOf("User-Agent" to WEB_UA, "Referer" to "https://y.qq.com/", "Origin" to "https://y.qq.com"),
                body,
                jar,
            ),
            "music.login.LoginServer.Login",
            jar,
        )
    }

    private fun parseLoginData(result: QqHttpResult, nodeName: String, jar: QqLoginCookieJar): QqLoginData? {
        if (result.status !in 200..299) return null
        val root = try {
            lxJson.parseToJsonElement(String(result.bytes, Charsets.UTF_8)) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        val node = root[nodeName] as? JsonObject ?: return null
        val data = node["data"] as? JsonObject ?: return null
        val musickey = data.text("musickey").ifBlank { data.text("music_key") }
            .ifBlank { jar.value("qm_keyst").orEmpty() }
            .ifBlank { jar.value("qqmusic_key").orEmpty() }
        if (musickey.isBlank()) return null
        val uinRaw = data.text("str_musicid")
            .ifBlank { data.text("musicid") }
            .ifBlank { data.text("uin") }
            .ifBlank { jar.value("uin").orEmpty() }
        val uin = qqUid(uinRaw) ?: return null
        return QqLoginData(uin, musickey)
    }

    internal fun buildQqCookie(kind: QqQrKind, uin: String, musickey: String): String {
        val pairs = linkedMapOf(
            "uin" to uin,
            "qqmusic_key" to musickey,
            "qm_keyst" to musickey,
            "tmeLoginType" to if (kind == QqQrKind.QQ) "2" else "1",
            "login_type" to if (kind == QqQrKind.WECHAT) "2" else "1",
        )
        if (kind == QqQrKind.QQ) pairs["qqmusic_uin"] = uin else pairs["wxuin"] = uin
        return pairs.entries.joinToString("; ") { (name, value) -> "$name=$value" }
    }

    internal fun qqHash33(value: String): Int {
        var hash = 0
        for (char in value) {
            hash = (hash shl 5) + hash + char.code
        }
        return hash and 0x7FFFFFFF
    }

    private fun encodeQuery(params: Map<String, String>): String = params.entries.joinToString("&") { (key, value) ->
        "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
    }

    private fun extractQuery(text: String, name: String): String? = Regex("[?&#]$name=([^&\"'<>\\s]+)")
        .find(text)?.groupValues?.get(1)
        ?.let { value -> runCatching { URLDecoder.decode(value, "UTF-8") }.getOrElse { value } }

    private fun JsonObject.text(name: String): String =
        (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private suspend fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: RequestBody?,
        jar: QqLoginCookieJar,
        followRedirects: Boolean = false,
    ): QqHttpResult = suspendCancellableCoroutine { continuation ->
        val builder = Request.Builder().url(url)
        headers.forEach { (name, value) -> builder.header(name, value) }
        when (method.uppercase()) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: ByteArray(0).toRequestBody(null))
            else -> throw IllegalArgumentException("不支持的请求方法")
        }
        val client = baseClient.newBuilder()
            .cookieJar(jar)
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
            .build()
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
                            throw QqQrProtocolException("QQ 登录服务返回的数据过大，请稍后重试")
                        }
                        continuation.resume(QqHttpResult(it.code, source.readByteArray(), it.headers))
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
            } catch (error: QqQrProtocolException) {
                Result.failure(error)
            } catch (_: Exception) {
                Result.failure(IOException(message))
            }
        }
}

package com.dd3boh.outertune.source.qishui

import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxPage
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import kotlinx.serialization.Serializable

internal data class QishuiProfile(
    val uid: String,
    val nickname: String,
    val avatarUrl: String? = null,
    val douyinId: String = "",
    val isVip: Boolean = false,
)

/**
 * 汽水账号凭据。
 *
 * 扫码使用汽水车机开放平台（抖音 OAuth + ticket-guard）；手机号登录仍走汽水 PC passport。
 * 两种凭据的账号数据入口不同，调用方按类型分派。
 */
internal sealed class QishuiCredential {
    abstract val expiresAt: Long?

    data class Car(
        val ticket: String,
        val guardKey: String,
        val guardCert: String,
        val guardTsSign: String,
        val accessCode: String,
        val openId: String,
        val deviceId: String,
        override val expiresAt: Long,
        // 车机账号接口的 common_params 需要 user_id；登录拿到资料后补齐。
        val userId: String = "",
    ) : QishuiCredential() {
        override fun toString(): String = "QishuiCredential.Car(expiresAt=$expiresAt)"
    }

    class Passport(
        val cookie: String,
        val sessionId: String,
    ) : QishuiCredential() {
        override val expiresAt: Long? = null
        override fun toString(): String = "QishuiCredential.Passport"
    }
}

/** 加密持久化用的扁平结构；字段为空表示不适用于当前类型。 */
@Serializable
internal data class QishuiStoredCredential(
    val kind: String,
    val ticket: String = "",
    val guardKey: String = "",
    val guardCert: String = "",
    val guardTsSign: String = "",
    val accessCode: String = "",
    val openId: String = "",
    val deviceId: String = "",
    val expiresAt: Long = 0,
    val userId: String = "",
    val cookie: String = "",
    val sessionId: String = "",
)

internal fun QishuiCredential.toStored(): QishuiStoredCredential = when (this) {
    is QishuiCredential.Car -> QishuiStoredCredential(
        kind = "car",
        ticket = ticket,
        guardKey = guardKey,
        guardCert = guardCert,
        guardTsSign = guardTsSign,
        accessCode = accessCode,
        openId = openId,
        deviceId = deviceId,
        expiresAt = expiresAt,
        userId = userId,
    )
    is QishuiCredential.Passport -> QishuiStoredCredential(
        kind = "passport",
        cookie = cookie,
        sessionId = sessionId,
    )
}

internal fun QishuiStoredCredential.toCredential(): QishuiCredential? = when (kind) {
    "car" -> QishuiCredential.Car(ticket, guardKey, guardCert, guardTsSign, accessCode, openId, deviceId, expiresAt, userId)
        .takeIf { ticket.isNotBlank() && guardKey.isNotBlank() && guardCert.isNotBlank() && guardTsSign.isNotBlank() && deviceId.isNotBlank() }
    "passport" -> QishuiCredential.Passport(cookie, sessionId).takeIf { qishuiCookieHasSession(cookie, sessionId) }
    else -> null
}

internal class QishuiSession(
    val credential: QishuiCredential,
    val profile: QishuiProfile,
    val scopeId: String,
) {
    // 只在产生这些歌单的账号会话里保留详情参数，不进入路由、历史或播放数据。
    private val carPlaylists = mutableMapOf<String, QishuiCarPlaylist>()

    @Synchronized
    fun rememberCarPlaylists(playlists: List<QishuiCarPlaylist>) {
        playlists.forEach { carPlaylists[it.item.id] = it }
    }

    @Synchronized
    fun carPlaylist(id: String): QishuiCarPlaylist? = carPlaylists[id]

    // 避免未来改成 data class 或调试打印时带出凭据。
    override fun toString(): String = "QishuiSession(scopeId=$scopeId)"
}

internal class QishuiQrTicket internal constructor(
    val token: String,
    val scanUrl: String,
    // 上游下发的官方二维码 PNG（base64，无前缀）；车机 OpenSDK 直接展示这张图。
    val qrcodeBase64: String?,
    val expiresAt: Long,
) {
    override fun toString(): String = "QishuiQrTicket(expiresAt=$expiresAt)"
}

internal class QishuiSmsTicket internal constructor(
    val mobile: String,
    internal val jar: QishuiCookieJar,
    internal val msToken: String,
    internal val portraitId: String,
) {
    override fun toString(): String = "QishuiSmsTicket"
}

internal data class QishuiLoginCredentials(
    val credential: QishuiCredential,
    val profile: QishuiProfile? = null,
) {
    override fun toString(): String = "QishuiLoginCredentials"
}

internal enum class QishuiQrStatus {
    WAITING,
    SCANNED,
    CONFIRMED,
    SUCCESS,
    EXPIRED,
    FAILED,
}

internal data class QishuiQrCheck(
    val status: QishuiQrStatus,
    val message: String,
    val credentials: QishuiLoginCredentials? = null,
    // 服务端 error_code=7 只是临时限流，调用方需延长下一次轮询间隔而不是判失败。
    val throttled: Boolean = false,
    // 车机协议在 confirmed 时下发的授权码；由调用方单独兑换凭据，避免阻塞状态轮询。
    val authCode: String? = null,
) {
    override fun toString(): String = "QishuiQrCheck(status=$status, message=$message)"
}

internal data class QishuiPlaylistPage(
    val items: List<LxPlaylistInfo>,
    val total: Int? = null,
)

internal class QishuiCarPlaylist(
    val item: LxPlaylistInfo,
    val ownerId: String?,
    val isPrivate: Boolean?,
    val type: Int?,
) {
    /** 明确公开的普通歌单可匿名读目录；私密、可见性未知与「我喜欢」需带本人 user_id。 */
    val isExplicitlyPublic: Boolean get() = isPrivate == false && type != 1
}

internal data class QishuiPlaylistTracks(
    val title: String,
    val songs: LxPage<LxMusicInfo>,
    val nextCursor: String? = null,
)

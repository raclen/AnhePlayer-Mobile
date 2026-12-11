package com.dd3boh.outertune.source.qishui

import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxPage
import com.dd3boh.outertune.source.lx.LxPlaylistInfo

internal data class QishuiProfile(
    val uid: String,
    val nickname: String,
    val avatarUrl: String? = null,
    val douyinId: String = "",
    val isVip: Boolean = false,
)

internal class QishuiSession(
    val cookie: String,
    val profile: QishuiProfile,
    val scopeId: String,
) {
    // 避免未来改成 data class 或调试打印时带出 Cookie。
    override fun toString(): String = "QishuiSession(scopeId=$scopeId)"
}

internal class QishuiQrTicket internal constructor(
    val token: String,
    val scanUrl: String,
    val expiresAt: Long,
    internal val jar: QishuiCookieJar,
    // check_qrconnect 必须原样回传 get_qrcode 下发的 is_frontier，写死会被判成异常会话。
    internal val isFrontier: Boolean,
    internal val msToken: String,
    internal val portraitId: String,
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
    val cookie: String,
    val sessionId: String,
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
) {
    override fun toString(): String = "QishuiQrCheck(status=$status, message=$message)"
}

internal data class QishuiPlaylistPage(
    val items: List<LxPlaylistInfo>,
    val total: Int? = null,
)

internal data class QishuiPlaylistTracks(
    val title: String,
    val songs: LxPage<LxMusicInfo>,
    val nextCursor: String? = null,
)

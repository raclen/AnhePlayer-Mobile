package com.dd3boh.outertune.models

import com.dd3boh.outertune.source.SourceCapabilities

/** 只包含当前曲目的脱敏播放路径，不保存地址、凭据或上游响应。 */
data class PlaybackPathState(
    val mediaId: String? = null,
    val originalPlatform: PlaybackPlatform = PlaybackPlatform.UNKNOWN,
    val currentPlatform: PlaybackPlatform? = null,
    val steps: List<PlaybackPathStep> = emptyList(),
    val defaultSourceSaved: Boolean? = null,
)

data class PlaybackPathStep(
    val platform: PlaybackPlatform,
    val status: PlaybackPathStatus,
    val failures: List<PlaybackPathFailure> = emptyList(),
    val sourceId: String? = null,
    val sourceLabel: String? = null,
)

enum class PlaybackPlatform(val displayName: String) {
    KUGOU("酷狗音乐"), NETEASE("网易云音乐"), QQ("QQ 音乐"), KUWO("酷我音乐"),
    QISHUI("汽水音乐"), MIGU("咪咕音乐"), CONCEPT("酷狗概念版"),
    LOCAL("本地音乐"), DOWNLOADED("已下载文件"), MUSIC_SERVER("音乐服务器"), UNKNOWN("未知平台");

    companion object {
        fun fromSource(source: String?, isLocal: Boolean = false): PlaybackPlatform = if (isLocal) LOCAL else when (source) {
            "kg" -> KUGOU
            "wy" -> NETEASE
            "tx" -> QQ
            "kw" -> KUWO
            "qs", "qishui" -> QISHUI
            "mg" -> MIGU
            "kg_concept" -> CONCEPT
            else -> if (SourceCapabilities.isSubsonic(source)) MUSIC_SERVER else UNKNOWN
        }
    }
}

enum class PlaybackPathStatus { SEARCHING, RESOLVING, LOADING, PLAYING, PAUSED, FAILED, NO_MATCH, CANCELLED }
enum class PlaybackPathFailure { INITIALIZE, SEARCH, RESOLVE, MEDIA, STARTUP_TIMEOUT, STALL_TIMEOUT, INCOMPLETE }

package com.dd3boh.outertune.source.subsonic

import com.dd3boh.outertune.models.MediaMetadata
import java.io.IOException

/** 一次成功探测得到的服务器能力；可写回服务器配置。 */
data class SubsonicServerInfo(
    val serverType: String = "",
    val serverVersion: String = "",
    val apiVersion: String = "",
    val openSubsonic: Boolean = false,
    val extensions: Set<String> = emptySet(),
)

/** 专辑条目元数据。 */
data class SubsonicAlbum(
    val id: String,
    val title: String,
    val artist: String = "",
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int = 0,
    val year: Int? = null,
)

/** 艺人条目元数据。 */
data class SubsonicArtist(
    val id: String,
    val name: String,
    val albumCount: Int = 0,
    val coverArt: String? = null,
)

/** 服务端歌单条目元数据。 */
data class SubsonicPlaylist(
    val id: String,
    val name: String,
    val songCount: Int = 0,
    val coverArt: String? = null,
)

/** 搜索返回的歌曲、专辑和艺人。 */
data class SubsonicSearchResult(
    val songs: List<MediaMetadata> = emptyList(),
    val albums: List<SubsonicAlbum> = emptyList(),
    val artists: List<SubsonicArtist> = emptyList(),
)

/** 单行歌词；[startMs] 为 null 表示没有时间戳。 */
data class SubsonicLyricLine(
    val startMs: Long? = null,
    val text: String,
)

/** OpenSubsonic `structuredLyrics` 中的一组歌词。 */
data class SubsonicStructuredLyrics(
    val language: String = "",
    val displayArtist: String = "",
    val displayTitle: String = "",
    val offsetMs: Long = 0,
    val synced: Boolean = false,
    val lines: List<SubsonicLyricLine> = emptyList(),
    val kind: String = "",
)

/**
 * 结构化歌词结果，供需要逐行渲染的调用方使用。
 *
 * [offsetMs] 是整首歌词的统一偏移，不要叠加到每一行 [SubsonicLyricLine.startMs]。
 */
data class SubsonicLyrics(
    val lines: List<SubsonicLyricLine> = emptyList(),
    val synced: Boolean = false,
    val offsetMs: Long = 0,
    val language: String = "",
    val displayArtist: String = "",
    val displayTitle: String = "",
    val plainText: String = "",
    val structuredLyrics: List<SubsonicStructuredLyrics> = emptyList(),
) {
    val isEmpty: Boolean
        get() = lines.isEmpty() && plainText.isBlank() && structuredLyrics.isEmpty()

    /** 转为常见 LRC 文本；纯文本歌词原样返回。 */
    fun toLrc(): String {
        if (lines.isEmpty()) return plainText
        return buildString {
            if (offsetMs != 0L) {
                append("[offset:").append(offsetMs).append("]\n")
            }
            lines.forEach { line ->
                val start = line.startMs
                if (start != null) {
                    val centiseconds = (start.coerceAtLeast(0L) + 5L) / 10L
                    val minutes = centiseconds / 6000L
                    val seconds = (centiseconds / 100L) % 60L
                    val fraction = centiseconds % 100L
                    append('[')
                    append(minutes.toString().padStart(2, '0'))
                    append(':')
                    append(seconds.toString().padStart(2, '0'))
                    append('.')
                    append(fraction.toString().padStart(2, '0'))
                    append("] ")
                }
                append(line.text)
                append('\n')
            }
        }.trimEnd()
    }
}

/**
 * Subsonic 业务错误。HTTP 200 但响应 status=failed 时也会抛出此异常。
 *
 * [serverMessage] 仅保留截断后的服务端说明，不包含请求 URL 或认证参数。
 */
class SubsonicException(
    val code: Int,
    val serverMessage: String = "",
    val helpUrl: String? = null,
) : IOException(buildSubsonicMessage(code, serverMessage)) {
    val isAuthenticationError: Boolean
        get() = code in 40..44
}

private fun buildSubsonicMessage(code: Int, serverMessage: String): String {
    val summary = when (code) {
        0 -> "音乐服务器返回通用错误"
        10 -> "音乐服务器请求缺少必要参数"
        20 -> "音乐服务器要求升级客户端"
        30 -> "音乐服务器协议版本过旧"
        40 -> "音乐服务器用户名或密码错误，或登录尝试暂时被限流"
        41 -> "音乐服务器不支持 Token 认证"
        42 -> "音乐服务器已停用该认证方式"
        43 -> "音乐服务器认证参数发生冲突"
        44 -> "音乐服务器 API Key 无效"
        50 -> "该账号没有权限执行此操作"
        70 -> "音乐服务器上找不到请求的内容"
        else -> "音乐服务器返回错误（$code）"
    }
    val detail = serverMessage.replace(Regex("\\s+"), " ").trim().take(240)
    return if (detail.isEmpty()) summary else "$summary：$detail"
}

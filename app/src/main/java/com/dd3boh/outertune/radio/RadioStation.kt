package com.dd3boh.outertune.radio

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private val stationUuidPattern = Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

internal fun String.isRadioStationUuid(): Boolean = stationUuidPattern.matches(this)

@Immutable
@Serializable
data class RadioStation(
    @SerialName("stationuuid") val stationUuid: String = "",
    val name: String = "",
    val url: String = "",
    @SerialName("url_resolved") val urlResolved: String = "",
    val homepage: String? = null,
    val favicon: String? = null,
    val tags: String? = null,
    val country: String? = null,
    @SerialName("countrycode") val countryCode: String? = null,
    val language: String? = null,
    val codec: String? = null,
    val bitrate: Int = 0,
    val hls: Int = 0,
    val votes: Int = 0,
    @SerialName("clickcount") val clickCount: Int = 0,
    @SerialName("lastcheckok") val lastCheckOk: Int = 1,
    val requiresStreamLookup: Boolean = false,
    val state: String? = null,
) {
    val playUrl: String
        get() = urlResolved.trim().ifBlank { url.trim() }

    // 国内目录与收藏不保存取流地址，进入播放器时按来源 ID 解析。
    val canAttemptPlayback: Boolean
        get() = playUrl.isNotBlank() || (requiresStreamLookup && lastCheckOk == 1 &&
            (DomesticRadioCatalog.isStationId(stationUuid) || stationUuid.isRadioStationUuid()))

    /**
     * 是否 HLS 流。
     * Radio Browser 的 hls 字段为 1 时代表该电台是 HLS；
     * 另外部分接口返回的地址不以 .m3u8 结尾，但路径/查询参数里含有 m3u8。
     */
    val isHlsStream: Boolean
        get() {
            if (hls == 1) return true
            val lower = playUrl.lowercase()
            return lower.contains(".m3u8") || lower.contains("format=m3u8") || lower.contains("type=hls")
        }

    val displayTitle: String
        get() = name.trim().ifBlank { "未命名电台" }

    val displaySubtitle: String
        get() = listOfNotNull(
            country?.trim()?.takeIf { it.isNotBlank() },
            language?.trim()?.takeIf { it.isNotBlank() }
        ).joinToString(" · ").ifBlank { "网络电台" }

    val displayCodecAndBitrate: String
        get() = listOfNotNull(
            codec?.trim()?.takeIf { it.isNotBlank() }?.uppercase(),
            if (bitrate > 0) "${bitrate} kbps" else null
        ).joinToString(" · ").ifBlank { "网络电台" }

    val tagList: List<String>
        get() = tags?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()
}

data class RadioStationPage(
    val stations: List<RadioStation>,
    val nextOffset: Int,
    val hasMore: Boolean,
    val canCache: Boolean = true,
)

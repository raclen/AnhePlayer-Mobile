package com.dd3boh.outertune.ui.screens.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.constants.DEFAULT_DOWNLOAD_QUALITY
import com.dd3boh.outertune.constants.DownloadQualityKey
import com.dd3boh.outertune.constants.KugouPlaybackQualityKey
import com.dd3boh.outertune.constants.LxSourceQualityKey
import com.dd3boh.outertune.source.kugou.KugouPlaybackProtocol
import com.dd3boh.outertune.utils.rememberPreference

private val LxAudioQualities = listOf("128k", "320k", "flac", "flac24bit")

private fun qualityLabel(quality: String): String = when (quality) {
    "128k" -> "标准（128 kbps）"
    "320k" -> "高品质（320 kbps）"
    "flac" -> "无损（FLAC）"
    "flac24bit" -> "Hi-Res（FLAC 24bit）"
    else -> quality
}

/** 复用同一组持久化偏好，避免设置首页与音源页各自保存一份配置。 */
@Composable
fun AudioQualityPreferences(includeKugou: Boolean = true) {
    val (playbackQuality, onPlaybackQualityChange) = rememberPreference(LxSourceQualityKey, "320k")
    val (downloadQuality, onDownloadQualityChange) = rememberPreference(
        DownloadQualityKey,
        DEFAULT_DOWNLOAD_QUALITY,
    )
    SettingsListPreference(
        title = { Text("洛雪播放音质") },
        icon = { Icon(Icons.Rounded.HighQuality, null) },
        selectedValue = playbackQuality,
        values = LxAudioQualities,
        valueText = { qualityLabel(it) },
        onValueSelected = onPlaybackQualityChange,
    )
    if (includeKugou) KugouPlaybackQualityPreference()
    SettingsListPreference(
        title = { Text("下载音质") },
        icon = { Icon(Icons.Rounded.HighQuality, null) },
        selectedValue = downloadQuality.takeIf { it in LxAudioQualities } ?: DEFAULT_DOWNLOAD_QUALITY,
        values = LxAudioQualities,
        valueText = { qualityLabel(it) },
        onValueSelected = onDownloadQualityChange,
    )
    Text(
        buildString {
            append("实际音质取决于歌曲、音源和账号权益。")
            if (includeKugou) append("修改酷狗音质后会从头加载当前酷狗歌曲，已暂停的歌曲不会自动播放。")
            append("下载音质只影响新下载，单曲手选优先。设为 320 kbps 时，原平台缺少该音质会先在其他平台寻找同曲。")
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
fun KugouPlaybackQualityPreference() {
    val (quality, onQualityChange) = rememberPreference(KugouPlaybackQualityKey, KugouPlaybackProtocol.DEFAULT_QUALITY)
    SettingsListPreference(
        title = { Text("酷狗概念版播放音质") },
        icon = { Icon(Icons.Rounded.HighQuality, null) },
        selectedValue = KugouPlaybackProtocol.normalizeQuality(quality),
        values = KugouPlaybackProtocol.supportedQualities,
        valueText = { qualityLabel(it) },
        onValueSelected = onQualityChange,
    )
}

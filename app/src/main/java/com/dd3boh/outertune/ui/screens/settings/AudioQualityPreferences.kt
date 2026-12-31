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
    SettingsListPreference(
        title = { Text("洛雪播放音质") },
        icon = { Icon(Icons.Rounded.HighQuality, null) },
        selectedValue = playbackQuality,
        values = LxAudioQualities,
        valueText = { qualityLabel(it) },
        onValueSelected = onPlaybackQualityChange,
    )
    if (includeKugou) KugouPlaybackQualityPreference()
    Text(
        if (includeKugou) "实际音质取决于歌曲、音源支持和账号权益。修改酷狗音质后，当前歌曲会从头重新加载，暂停状态保持，无需重启。洛雪音质用于后续在线取流，不转换已有缓存或下载；下载音质按单曲选择。"
        else "实际播放音质取决于歌曲、音源支持和账号权益；仅用于后续在线取流，不转换已有缓存或下载。下载音质请在发起下载时按单曲选择。",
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

package com.dd3boh.outertune.ui.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.playback.DownloadQualityOption
import com.dd3boh.outertune.playback.DownloadQualityPlan
import com.dd3boh.outertune.playback.DownloadUtil
import com.dd3boh.outertune.playback.filterDownloadOptionsByScript
import com.dd3boh.outertune.playback.formatDownloadOptionSize
import com.dd3boh.outertune.playback.planDownloadQuality
import com.dd3boh.outertune.playback.useAutomaticDownload
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.ui.theme.AppStyle
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private data class PendingQualityPrompt(
    val originalSong: MediaMetadata,
    val plan: DownloadQualityPlan.Selectable,
)

@Stable
internal class DownloadQualityLauncher(
    private val downloadUtil: DownloadUtil,
    private val onMenuDismiss: () -> Unit,
    private val onBeforeStandardDownload: (MediaMetadata) -> Unit,
) {
    private var prompt by mutableStateOf<PendingQualityPrompt?>(null)

    fun launch(song: MediaMetadata, viaLx: Boolean = false) {
        when (val plan = planDownloadQuality(song, viaLx)) {
            is DownloadQualityPlan.Selectable -> {
                prompt = PendingQualityPrompt(song, plan)
            }
            is DownloadQualityPlan.Unknown -> {
                if (viaLx) {
                    downloadUtil.downloadViaLx(song, selectedQuality = null, qualitySelectionKnown = false)
                } else {
                    onBeforeStandardDownload(song)
                    downloadUtil.download(song, selectedQuality = null, qualitySelectionKnown = false)
                }
                onMenuDismiss()
            }
        }
    }

    @Composable
    fun DialogHost() {
        val current = prompt ?: return
        var ready by remember(current) { mutableStateOf<DownloadQualityPlan.Selectable?>(null) }
        // 先定下真实可选档位再显示弹窗，避免先闪出 128k 选项或手选后又自动入队。
        LaunchedEffect(current) {
            val plan = current.plan
            val preference = downloadUtil.preferredDownloadQuality()
            val declared = LxSourceRuntime.declaredQualitiesForSource(plan.targetSong.source)
            currentCoroutineContext().ensureActive()
            if (prompt !== current) return@LaunchedEffect
            if (plan.useAutomaticDownload(preference, declared)) {
                prompt = null
                onBeforeStandardDownload(current.originalSong)
                downloadUtil.download(current.originalSong, automaticPreference = preference)
                onMenuDismiss()
            } else {
                ready = plan.copy(options = filterDownloadOptionsByScript(plan.options, declared))
            }
        }
        DownloadQualityDialog(
            plan = ready ?: return,
            onSelectQuality = { quality ->
                prompt = null
                if (current.plan.viaLx) {
                    downloadUtil.downloadViaLx(
                        current.originalSong,
                        selectedQuality = quality,
                        qualitySelectionKnown = true,
                    )
                } else {
                    onBeforeStandardDownload(current.originalSong)
                    downloadUtil.download(
                        current.originalSong,
                        selectedQuality = quality,
                        qualitySelectionKnown = true,
                    )
                }
                onMenuDismiss()
            },
            onDismiss = { prompt = null },
        )
    }
}

@Composable
internal fun rememberDownloadQualityLauncher(
    downloadUtil: DownloadUtil,
    onMenuDismiss: () -> Unit,
    onBeforeStandardDownload: (MediaMetadata) -> Unit = {},
): DownloadQualityLauncher {
    val launcher = remember(downloadUtil, onMenuDismiss, onBeforeStandardDownload) {
        DownloadQualityLauncher(
            downloadUtil = downloadUtil,
            onMenuDismiss = onMenuDismiss,
            onBeforeStandardDownload = onBeforeStandardDownload,
        )
    }
    launcher.DialogHost()
    return launcher
}

@Composable
internal fun DownloadQualityDialog(
    plan: DownloadQualityPlan.Selectable,
    onSelectQuality: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    SaltDialogShell(
        onDismiss = onDismiss,
        header = {
            SaltDialogHeader(
                icon = Icons.Rounded.Download,
                title = "选择下载音质",
                subtitle = plan.targetSong.title,
            )
        },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            plan.options.forEach { option ->
                val sizeLabel = formatDownloadOptionSize(context, option.sizeText)
                val subtitle = listOfNotNull(
                    downloadQualityFormatDetail(option.type),
                    sizeLabel,
                ).joinToString(" · ")
                Surface(
                    onClick = { onSelectQuality(option.type) },
                    shape = RoundedCornerShape(12.dp),
                    color = AppStyle.surfaces.cardBackground,
                    border = AppStyle.hairlineBorder,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = downloadQualityOptionTitle(option.type),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AppStyle.surfaces.subText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = AppStyle.surfaces.subText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun downloadQualityOptionTitle(quality: String): String = when (quality) {
    "128k" -> "标准音质"
    "320k" -> "高品质"
    "flac" -> "无损音质"
    "flac24bit" -> "Hi-Res 音质"
    else -> quality
}

private fun downloadQualityFormatDetail(quality: String): String? = when (quality) {
    "128k" -> "128 kbps · MP3"
    "320k" -> "320 kbps · MP3"
    "flac" -> "FLAC"
    "flac24bit" -> "FLAC 24bit"
    else -> null
}

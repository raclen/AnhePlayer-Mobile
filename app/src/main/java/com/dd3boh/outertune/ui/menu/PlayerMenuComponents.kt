package com.dd3boh.outertune.ui.menu

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import com.dd3boh.outertune.R
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.playback.DownloadUtil
import com.dd3boh.outertune.ui.component.CoverImage
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.utils.getDownloadState
import java.time.LocalDateTime
import kotlin.math.roundToInt

@Composable
internal fun PlayerMenuSongCard(
    mediaMetadata: MediaMetadata,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val coverSize = if (compact) 48.dp else 56.dp
    val coverPixels = with(LocalDensity.current) { coverSize.toPx().roundToInt() }
    SaltGroupedCard(modifier = modifier) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(if (compact) 12.dp else 16.dp),
        ) {
            CoverImage(
                model = mediaMetadata.getThumbnailModel(coverPixels, coverPixels),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(coverSize).clip(AppShapes.Small),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)) {
                Text(
                    text = mediaMetadata.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = listOf(
                    mediaMetadata.artists.joinToString { it.name },
                    mediaMetadata.album?.title.orEmpty(),
                ).filter { it.isNotBlank() }.joinToString(" - ")
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlayerMenuAction(
    icon: ImageVector,
    @StringRes title: Int,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    subtitle: String? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
    onClick: () -> Unit,
) = PlayerMenuAction(
    title = stringResource(title),
    modifier = modifier,
    subtitle = subtitle,
    enabled = enabled,
    compact = compact,
    icon = { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (compact) 22.dp else 24.dp)) },
    onClick = onClick,
)

@Composable
internal fun PlayerMenuAction(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    compact: Boolean = false,
    onClick: () -> Unit,
) = PlayerMenuAction(
    title = stringResource(title),
    modifier = modifier,
    subtitle = subtitle,
    compact = compact,
    icon = {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(if (compact) 22.dp else 24.dp),
        )
    },
    onClick = onClick,
)

@Composable
private fun PlayerMenuAction(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val isDismissing = LocalMenuState.current.isDismissing
    Row(
        horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) 48.dp else 56.dp)
            .clickable(enabled = enabled && !isDismissing, onClick = onClick)
            .alpha(if (enabled) 1f else 0.5f)
            .padding(
                horizontal = if (compact) 14.dp else 20.dp,
                vertical = if (compact) 10.dp else 14.dp,
            ),
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun PlayerMenuDownloadAction(
    localDateTime: LocalDateTime?,
    modifier: Modifier = Modifier,
    viaLx: Boolean = false,
    compact: Boolean = false,
    onRemoveDownload: () -> Unit,
    onDownload: () -> Unit,
) {
    // 概念版的显式洛雪下载沿用独立条目与状态，不转成普通账号下载。
    val downloading = if (viaLx) localDateTime == DownloadUtil.STATE_DOWNLOADING
    else getDownloadState(localDateTime) == Download.STATE_DOWNLOADING
    val downloaded = if (viaLx) localDateTime != null && !downloading
    else getDownloadState(localDateTime) == Download.STATE_COMPLETED
    val title = when {
        downloading -> if (viaLx) R.string.kugou_downloading_via_lx else R.string.downloading
        downloaded -> if (viaLx) R.string.kugou_remove_lx_download else R.string.remove_download
        else -> if (viaLx) R.string.kugou_download_via_lx else R.string.action_download
    }
    PlayerMenuAction(
        title = stringResource(title),
        modifier = modifier,
        compact = compact,
        icon = {
            if (downloading) {
                CircularProgressIndicator(modifier = Modifier.size(if (compact) 22.dp else 24.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = if (downloaded) Icons.Rounded.OfflinePin else Icons.Rounded.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(if (compact) 22.dp else 24.dp),
                )
            }
        },
        onClick = if (downloading || downloaded) onRemoveDownload else onDownload,
    )
}

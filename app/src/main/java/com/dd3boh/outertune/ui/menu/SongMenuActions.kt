package com.dd3boh.outertune.ui.menu

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import com.dd3boh.outertune.R
import java.time.LocalDateTime

/** 对象菜单共用操作列表与业务回调，保留旧网格的显式兼容入口。 */
internal class SongMenuActions {
    class Entry(
        val gridContent: LazyGridScope.() -> Unit,
        val playerContent: @Composable (Modifier, Boolean) -> Unit,
    )

    val entries = mutableListOf<Entry>()

    fun playerEntries(compact: Boolean): List<@Composable (Modifier) -> Unit> =
        entries.map { entry -> { modifier -> entry.playerContent(modifier, compact) } }

    /** 仅提供移除已有下载，不恢复集合或多选的批量下载入口。 */
    fun removeDownloadsAction(@Download.State state: Int, onRemoveDownload: () -> Unit): Boolean {
        when (state) {
            Download.STATE_COMPLETED -> action(
                icon = Icons.Rounded.OfflinePin,
                title = R.string.remove_download,
                onClick = onRemoveDownload,
            )
            Download.STATE_QUEUED, Download.STATE_DOWNLOADING -> {
                entries += Entry(
                    gridContent = { RemoveDownloadsGridMenu(state, onRemoveDownload) },
                    playerContent = { modifier, compact ->
                        PlayerMenuAction(
                            title = stringResource(R.string.downloading),
                            modifier = modifier,
                            compact = compact,
                            icon = {
                                CircularProgressIndicator(Modifier.size(if (compact) 22.dp else 24.dp), strokeWidth = 2.dp)
                            },
                            onClick = onRemoveDownload,
                        )
                    },
                )
            }
            else -> return false
        }
        return true
    }

    fun action(
        icon: ImageVector,
        @StringRes title: Int,
        tint: @Composable () -> Color? = { null },
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) {
        entries += Entry(
            gridContent = {
                GridMenuItem(
                    icon = icon,
                    title = title,
                    tint = { tint() ?: LocalContentColor.current },
                    enabled = enabled,
                    onClick = onClick,
                )
            },
            playerContent = { modifier, compact ->
                PlayerMenuAction(
                    icon = icon,
                    title = title,
                    modifier = modifier,
                    tint = tint() ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = enabled,
                    compact = compact,
                    onClick = onClick,
                )
            },
        )
    }

    fun action(
        @DrawableRes icon: Int,
        @StringRes title: Int,
        onClick: () -> Unit,
    ) {
        entries += Entry(
            gridContent = { GridMenuItem(icon = icon, title = title, onClick = onClick) },
            playerContent = { modifier, compact ->
                PlayerMenuAction(icon = icon, title = title, modifier = modifier, compact = compact, onClick = onClick)
            },
        )
    }

    fun downloadAction(
        localDateTime: LocalDateTime?,
        viaLx: Boolean = false,
        onRemoveDownload: () -> Unit,
        onDownload: () -> Unit,
    ) {
        entries += Entry(
            gridContent = {
                if (viaLx) {
                    LxDownloadGridMenu(localDateTime, onRemoveDownload, onDownload)
                } else {
                    DownloadGridMenu(localDateTime, onRemoveDownload, onDownload)
                }
            },
            playerContent = { modifier, compact ->
                PlayerMenuDownloadAction(
                    localDateTime = localDateTime,
                    modifier = modifier,
                    viaLx = viaLx,
                    compact = compact,
                    onRemoveDownload = onRemoveDownload,
                    onDownload = onDownload,
                )
            },
        )
    }
}

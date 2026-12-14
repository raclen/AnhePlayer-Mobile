package com.dd3boh.outertune.ui.menu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.dd3boh.outertune.source.playlist.FavoriteOnlinePlaylist
import com.dd3boh.outertune.ui.screens.online.SaltSoftBadge
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.utils.getThumbnailModel

@Composable
internal fun FavoriteOnlinePlaylistMenu(
    playlist: FavoriteOnlinePlaylist,
    onOpen: () -> Unit,
    onRemoveFavorite: () -> Unit,
    onDismiss: () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val isWideLandscape = configuration.screenWidthDp >= 600 &&
        configuration.screenWidthDp > configuration.screenHeightDp
    val sourceLabel = playlist.source?.displayName ?: "在线"
    val metaText = listOfNotNull(
        playlist.subtitle.takeIf { it.isNotBlank() },
        playlist.songCount?.let { "$it 首" },
    ).joinToString(" · ").ifBlank { "在线歌单" }

    val entries: List<@Composable (Modifier) -> Unit> = listOf(
        { modifier ->
            PlayerMenuAction(
                title = "打开在线歌单",
                modifier = modifier,
                compact = isWideLandscape,
                icon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(if (isWideLandscape) 22.dp else 24.dp),
                    )
                },
                onClick = {
                    onDismiss()
                    onOpen()
                },
            )
        },
        { modifier ->
            PlayerMenuAction(
                title = "取消收藏",
                modifier = modifier,
                compact = isWideLandscape,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.FavoriteBorder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(if (isWideLandscape) 22.dp else 24.dp),
                    )
                },
                onClick = {
                    onDismiss()
                    onRemoveFavorite()
                },
            )
        },
    )

    ActionMenuLayout(
        title = playlist.name,
        isWideLandscape = isWideLandscape,
        actionEntries = entries,
        onDismiss = onDismiss,
        infoContent = {
            item {
                SaltGroupedCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            modifier = Modifier.size(52.dp),
                            shape = AppShapes.Small,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                            border = AppStyle.hairlineBorder,
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp,
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                val cover = playlist.coverUrl
                                if (cover.isNullOrBlank()) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp),
                                    )
                                } else {
                                    val px = with(LocalDensity.current) { 52.dp.roundToPx() }
                                    AsyncImage(
                                        model = getThumbnailModel(cover, px, px),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = playlist.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                SaltSoftBadge(text = sourceLabel)
                                Text(
                                    text = metaText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AppStyle.surfaces.subText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
    )
}

package com.dd3boh.outertune.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxPlaylistClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.ui.component.SwipeToQueueBox
import com.dd3boh.outertune.ui.component.items.ItemThumbnail
import com.dd3boh.outertune.ui.component.items.ListItem
import com.dd3boh.outertune.utils.joinByBullet
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.viewmodels.LxSearchViewState
import com.dd3boh.outertune.viewmodels.OnlineSearchType

@Composable
internal fun SearchPlatformTabBar(
    sources: List<LxSearchSource>,
    selectedSource: LxSearchSource,
    playlistsMode: Boolean,
    onSelectSource: (LxSearchSource) -> Unit,
) {
    val selectedIndex = sources.indexOf(selectedSource).coerceAtLeast(0)
    PrimaryTabRow(
        selectedTabIndex = selectedIndex,
        containerColor = MaterialTheme.colorScheme.surface,
        divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)) },
    ) {
        sources.forEach { source ->
            val selected = source == selectedSource
            val unsupportedPlaylist = playlistsMode && !LxPlaylistClient.supports(source)
            Tab(
                selected = selected,
                onClick = { onSelectSource(source) },
                modifier = Modifier.height(42.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .alpha(if (unsupportedPlaylist && !selected) 0.48f else 1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(sourceAccentColor(source)),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = source.displayName,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SearchTypeStatusBar(
    state: LxSearchViewState,
    onSelectType: (OnlineSearchType) -> Unit,
) {
    val playlistSupported = LxPlaylistClient.supports(state.source)
    val statusText = buildSearchStatusText(state, playlistSupported)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(sourceAccentColor(state.source)),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Row(
                    modifier = Modifier.padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OnlineSearchType.entries.forEach { type ->
                        val selected = state.type == type
                        val muted = type == OnlineSearchType.PLAYLISTS && !playlistSupported && !selected
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                            shadowElevation = if (selected) 1.dp else 0.dp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onSelectType(type) },
                        ) {
                            Text(
                                text = type.displayName,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .alpha(if (muted) 0.5f else 1f)
                                    .padding(horizontal = 11.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    }
}

@Composable
internal fun LocalSourceTag(
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier.padding(end = 4.dp),
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

private fun buildSearchStatusText(state: LxSearchViewState, playlistSupported: Boolean): String {
    val sourceName = state.source.displayName
    if (state.type == OnlineSearchType.PLAYLISTS && !playlistSupported) {
        return "${sourceName}暂不支持歌单搜索"
    }
    val localCount = if (state.type == OnlineSearchType.SONGS) state.localSongs.size else state.localPlaylists.size
    val onlineCount = if (state.type == OnlineSearchType.SONGS) state.items.size else state.playlists.size
    val unit = if (state.type == OnlineSearchType.SONGS) "首歌曲" else "个歌单"
    return when {
        state.isLoading && onlineCount == 0 -> "$sourceName · 正在搜索…"
        state.error != null && onlineCount == 0 -> "$sourceName · 加载失败"
        localCount > 0 && onlineCount > 0 -> "$sourceName · 本地 $localCount + 在线 $onlineCount ${if (state.type == OnlineSearchType.SONGS) "首" else "个"}"
        onlineCount > 0 -> "$sourceName · $onlineCount $unit"
        localCount > 0 -> "$sourceName · 仅命中 $localCount 个本地结果"
        else -> "$sourceName · 暂无匹配"
    }
}

private fun sourceAccentColor(source: LxSearchSource): Color = when (source) {
    LxSearchSource.KUGOU -> Color(0xFF2563EB)
    LxSearchSource.NETEASE -> Color(0xFFDC2626)
    LxSearchSource.QQ -> Color(0xFF16A34A)
    LxSearchSource.KUWO -> Color(0xFFD97706)
    LxSearchSource.QISHUI -> Color(0xFF0891B2)
}

@Composable
internal fun OnlineSongRow(
    item: MediaMetadata,
    activeId: String?,
    isPlaying: Boolean,
    swipeEnabled: Boolean,
    snackbarHostState: SnackbarHostState,
    index: Int? = null,
    onPlay: () -> Unit,
) {
    SwipeToQueueBox(item = item.toMediaItem(), swipeEnabled = swipeEnabled, snackbarHostState = snackbarHostState) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (index != null) {
                val active = activeId == item.id
                Text(
                    text = index.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    },
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .width(36.dp)
                        .padding(end = 8.dp),
                )
            }
            ListItem(
                title = item.title,
                subtitle = joinByBullet(
                    item.artists.joinToString { it.name },
                    item.duration.takeIf { it >= 0 }?.let { makeTimeString(it * 1000L) },
                ),
                thumbnailContent = {
                    ItemThumbnail(
                        thumbnailUrl = item.thumbnailUrl,
                        isActive = activeId == item.id, isPlaying = isPlaying,
                        shape = RoundedCornerShape(ThumbnailCornerRadius),
                        modifier = Modifier.size(ListThumbnailSize),
                    )
                },
                isActive = activeId == item.id,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onPlay),
            )
        }
    }
}

@Composable
internal fun SearchPageFooter(loading: Boolean, hasMore: Boolean, error: String?, onMore: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("正在加载…", style = MaterialTheme.typography.bodySmall)
        } else if (error != null) {
            Text(error, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onMore) { Text("重试") }
        } else if (hasMore) {
            TextButton(onClick = onMore, modifier = Modifier.fillMaxWidth()) { Text("加载更多") }
        }
    }
}

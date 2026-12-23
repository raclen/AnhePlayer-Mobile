package com.dd3boh.outertune.ui.screens.search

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.SearchPlatform
import com.dd3boh.outertune.ui.component.SwipeToQueueBox
import com.dd3boh.outertune.ui.component.items.ItemThumbnail
import com.dd3boh.outertune.ui.component.items.ListItem
import com.dd3boh.outertune.ui.screens.online.SaltZonePillChip
import com.dd3boh.outertune.utils.joinByBullet
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.viewmodels.LxSearchViewState
import com.dd3boh.outertune.viewmodels.OnlineSearchType

@Composable
internal fun SearchPlatformTabBar(
    platforms: List<SearchPlatform>,
    selectedPlatform: SearchPlatform,
    searchType: OnlineSearchType,
    onSelectPlatform: (SearchPlatform) -> Unit,
) {
    val listState = rememberLazyListState()
    val selectedIndex = platforms.indexOfFirst { it.platformId == selectedPlatform.platformId }
    LaunchedEffect(selectedIndex, platforms.size) {
        if (selectedIndex !in platforms.indices) return@LaunchedEffect
        val layoutInfo = listState.layoutInfo
        val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.index == selectedIndex }
        val fullyVisible = itemInfo != null &&
            itemInfo.offset >= layoutInfo.viewportStartOffset &&
            itemInfo.offset + itemInfo.size <= layoutInfo.viewportEndOffset
        if (!fullyVisible) {
            listState.animateScrollToItem(selectedIndex)
        }
    }
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(platforms, key = { it.platformId }) { platform ->
            val unsupported = when (searchType) {
                OnlineSearchType.PLAYLISTS -> !platform.supportsPlaylists
                OnlineSearchType.ARTISTS -> !platform.supportsArtists
                OnlineSearchType.FAVORITES -> !platform.supportsFavorites
                OnlineSearchType.SONGS -> false
            }
            SaltZonePillChip(
                text = if (unsupported) "${platform.displayName} · 不支持${searchType.displayName}" else platform.displayName,
                selected = platform == selectedPlatform,
                onClick = { onSelectPlatform(platform) },
            )
        }
    }
}

@Composable
internal fun SearchTypeStatusBar(
    state: LxSearchViewState,
    onSelectType: (OnlineSearchType) -> Unit,
) {
    val statusText = buildSearchStatusText(state)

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
                        .background(sourceAccentColor(state.platform)),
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
                        // 平台不支持的类型已置灰，直接禁用点击，避免切到不可搜索的空页面。
                        val supported = type.supportedBy(state.platform)
                        val muted = !supported && !selected
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                            shadowElevation = if (selected) 1.dp else 0.dp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(enabled = supported) { onSelectType(type) },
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

private fun OnlineSearchType.supportedBy(platform: SearchPlatform): Boolean = when (this) {
    OnlineSearchType.SONGS -> true
    OnlineSearchType.PLAYLISTS -> platform.supportsPlaylists
    OnlineSearchType.ARTISTS -> platform.supportsArtists
    OnlineSearchType.FAVORITES -> platform.supportsFavorites
}

private fun buildSearchStatusText(state: LxSearchViewState): String {
    val sourceName = state.platform.displayName
    if (!state.type.supportedBy(state.platform)) {
        return "${sourceName}暂不支持${state.type.displayName}搜索"
    }
    val localCount = when (state.type) {
        OnlineSearchType.SONGS -> state.localSongs.size
        OnlineSearchType.PLAYLISTS -> state.localPlaylists.size
        OnlineSearchType.ARTISTS -> state.localArtists.size
        OnlineSearchType.FAVORITES -> 0
    }
    val onlineCount = when (state.type) {
        OnlineSearchType.SONGS, OnlineSearchType.FAVORITES -> state.items.size
        OnlineSearchType.PLAYLISTS -> state.playlists.size
        OnlineSearchType.ARTISTS -> state.artists.size
    }
    val unit = when (state.type) {
        OnlineSearchType.SONGS -> "首歌曲"
        OnlineSearchType.PLAYLISTS -> "个歌单"
        OnlineSearchType.ARTISTS -> "位歌手"
        OnlineSearchType.FAVORITES -> "首收藏歌曲"
    }
    val shortUnit = when (state.type) {
        OnlineSearchType.SONGS, OnlineSearchType.FAVORITES -> "首"
        OnlineSearchType.PLAYLISTS -> "个"
        OnlineSearchType.ARTISTS -> "位"
    }
    return when {
        state.isLoading && onlineCount == 0 -> "$sourceName · 正在搜索…"
        state.error != null && onlineCount == 0 -> "$sourceName · 加载失败"
        localCount > 0 && onlineCount > 0 -> "$sourceName · 本地 $localCount + 在线 $onlineCount $shortUnit"
        onlineCount > 0 -> "$sourceName · $onlineCount $unit"
        localCount > 0 -> "$sourceName · 仅命中 $localCount 个本地结果"
        else -> "$sourceName · 暂无匹配"
    }
}

private fun sourceAccentColor(platform: SearchPlatform): Color = when {
    platform.isMusicServer -> Color(0xFF7C3AED)
    platform == SearchPlatform.KUGOU -> Color(0xFF2563EB)
    platform == SearchPlatform.NETEASE -> Color(0xFFDC2626)
    platform == SearchPlatform.QQ -> Color(0xFF16A34A)
    platform == SearchPlatform.KUWO -> Color(0xFFD97706)
    else -> Color(0xFF0891B2)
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

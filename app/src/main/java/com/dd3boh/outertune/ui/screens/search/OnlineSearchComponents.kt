package com.dd3boh.outertune.ui.screens.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.remember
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
    val visiblePlatforms = remember(platforms, searchType) {
        platforms.filter { searchType.supportedBy(it) }.ifEmpty { platforms }
    }
    val listState = rememberLazyListState()
    val selectedIndex = visiblePlatforms.indexOfFirst { it.platformId == selectedPlatform.platformId }
    LaunchedEffect(selectedIndex, visiblePlatforms.size) {
        if (selectedIndex !in visiblePlatforms.indices) return@LaunchedEffect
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(visiblePlatforms, key = { it.platformId }) { platform ->
            SaltZonePillChip(
                text = platform.displayName,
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
    val visibleTypes = remember(state.platform) {
        OnlineSearchType.entries.filter { it.supportedBy(state.platform) }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            visibleTypes.forEach { type ->
                val selected = state.type == type
                val interactionSource = remember { MutableInteractionSource() }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                        ) { onSelectType(type) }
                        .padding(top = 6.dp),
                ) {
                    Text(
                        text = type.displayName,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(16.dp)
                            .height(2.5.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            ),
                    )
                }
            }
        }
        // 固定 2.dp 占位，加载进度条与静态分割线切换时不引起列表纵向抖动。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (state.isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            }
        }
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

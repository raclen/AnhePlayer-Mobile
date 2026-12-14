package com.dd3boh.outertune.ui.screens.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.AppBarHeight
import com.dd3boh.outertune.ui.component.BatchSelectionTriggerIconButton
import com.dd3boh.outertune.ui.component.LazyVerticalGridScrollbar
import com.dd3boh.outertune.ui.screens.online.MusicZoneEmptyCard
import com.dd3boh.outertune.ui.screens.online.MusicZoneErrorRow
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltSectionTitle
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.viewmodels.OnlinePlaylistState
import com.dd3boh.outertune.viewmodels.OnlinePlaylistViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PublicPlaylistContent(
    viewModel: OnlinePlaylistViewModel,
    state: OnlinePlaylistState,
    scrollBehavior: TopAppBarScrollBehavior,
    columns: Int,
    barHeight: Dp,
    activeId: String?,
    isPlaying: Boolean,
    swipeEnabled: Boolean,
    inSelectMode: Boolean = false,
    selectedSongIds: Set<String> = emptySet(),
    onEnterSelectMode: () -> Unit = {},
    onToggleSong: (String, Boolean) -> Unit = { _, _ -> },
    canFavorite: Boolean = false,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    onPlayAll: () -> Unit,
    onSelectSong: (Int) -> Unit,
) {
    val grid = rememberLazyGridState()
    val pull = rememberPullToRefreshState()
    val loadingAll by viewModel.loadingAll.collectAsState()
    val insets = LocalPlayerAwareWindowInsets.current.asPaddingValues()
    // 公用 insets 包含默认的 64dp 顶栏；矮横屏只替换这一段，保留状态栏、刘海和播放器占位。
    val contentTop = insets.calculateTopPadding() - AppBarHeight + barHeight
    val compact = barHeight < AppBarHeight
    val direction = LocalLayoutDirection.current
    val snackbarHostState = LocalSnackbarHostState.current
    LoadMoreOnScroll(
        grid,
        enabled = state.songs.isNotEmpty() && state.hasMore && !state.loading &&
            !state.refreshing && state.error == null && state.refreshError == null,
        onLoadMore = viewModel::loadMore,
    )

    val bar = scrollBehavior.state
    // 应用顶栏原本只跟随已滚动的距离；列表到顶后，先用剩余拖动展开顶栏，再交给整页刷新。
    val revealBar = remember(bar, grid) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f ||
                    grid.canScrollBackward || bar.heightOffset >= 0f
                ) return Offset.Zero
                val delta = minOf(available.y, -bar.heightOffset)
                bar.heightOffset += delta
                return Offset(0f, delta)
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pullToRefresh(
                state = pull,
                isRefreshing = state.refreshing,
                onRefresh = { if (!grid.canScrollBackward && bar.heightOffset >= 0f) viewModel.refresh() },
            )
            .nestedScroll(revealBar)
            .nestedScroll(scrollBehavior.nestedScrollConnection),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = grid,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = insets.calculateStartPadding(direction),
                end = insets.calculateEndPadding(direction),
                top = contentTop + if (inSelectMode) 52.dp else 0.dp,
                bottom = insets.calculateBottomPadding() + if (inSelectMode) 84.dp else 8.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (columns == 2) 12.dp else 0.dp),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                val resolvedCover = remember(viewModel.coverUrl, state.songs) {
                    viewModel.coverUrl ?: state.songs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                }
                PublicDetailHeader(
                    title = viewModel.title,
                    sourceLabel = viewModel.sourceLabel,
                    subtitle = viewModel.subtitle,
                    description = viewModel.description,
                    coverUrl = resolvedCover,
                    isToplist = viewModel.isToplist,
                    loadedCount = state.songs.size,
                    loadingAll = loadingAll,
                    compact = compact,
                    canFavorite = canFavorite,
                    isFavorite = isFavorite,
                    onToggleFavorite = onToggleFavorite,
                    readDescription = viewModel::expandedToplistDescription,
                    onPlayAll = onPlayAll,
                )
            }
            item(key = "songs_heading", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = if (compact) 4.dp else 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SaltSectionTitle(
                        title = "歌曲列表",
                        modifier = Modifier
                            .semantics { heading() }
                            .padding(start = 0.dp, top = 0.dp, bottom = 0.dp),
                    )
                    if (state.page > 0) {
                        Text(
                            "已加载 ${state.songs.size} 首",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Box(Modifier.weight(1f))
                    }
                    if (!inSelectMode && state.songs.isNotEmpty()) {
                        BatchSelectionTriggerIconButton(onClick = onEnterSelectMode)
                    }
                }
            }
            state.refreshError?.let { error ->
                item(key = "refresh_error", span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    ) {
                        MusicZoneErrorRow("刷新失败：$error", onRetry = viewModel::refresh)
                    }
                }
            }
            itemsIndexed(state.songs, key = { _, song -> "track:${song.id}" }, contentType = { _, _ -> "track" }) { index, song ->
                PublicDetailSongRow(
                    song = song,
                    position = index + 1,
                    isToplist = viewModel.isToplist,
                    activeId = activeId,
                    isPlaying = isPlaying,
                    swipeEnabled = swipeEnabled,
                    snackbarHostState = snackbarHostState,
                    compact = compact,
                    inSelectMode = inSelectMode,
                    isSelected = song.id in selectedSongIds,
                    onSelectedChange = { selected -> onToggleSong(song.id, selected) },
                    onLongClick = {
                        if (!inSelectMode) {
                            onEnterSelectMode()
                            onToggleSong(song.id, true)
                        }
                    },
                ) {
                    onSelectSong(index)
                }
            }
            if (state.songs.isEmpty() && state.page > 0 && state.error == null && !state.refreshing) {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    MusicZoneEmptyCard(
                        message = if (viewModel.isToplist) "排行榜暂无歌曲" else "歌单暂无歌曲",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            if (!state.refreshing && (state.loading || state.error != null || state.hasMore || state.songs.isNotEmpty())) {
                item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.padding(horizontal = 12.dp)) {
                        OnlineDetailFooter(
                            loading = state.loading, hasMore = state.hasMore, error = state.error,
                            page = state.page, loadedCount = state.songs.size, canRetry = state.canRetry,
                            onMore = viewModel::loadMore, showPageSummary = false,
                        )
                    }
                }
            }
        }
        LazyVerticalGridScrollbar(state = grid)

        // 指示层只出现一份，位于顶栏下方且不为列表额外占位。
        val indicator = Modifier.align(Alignment.TopCenter).padding(top = contentTop)
        if (state.refreshing) {
            Surface(
                modifier = indicator.padding(top = 4.dp),
                shape = CircleShape,
                color = AppStyle.surfaces.popupBackground,
                border = AppStyle.hairlineBorder,
                shadowElevation = 4.dp,
                tonalElevation = 0.dp,
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("正在刷新", style = MaterialTheme.typography.labelMedium)
                }
            }
        } else {
            PullToRefreshDefaults.Indicator(state = pull, isRefreshing = false, modifier = indicator)
        }
    }
}

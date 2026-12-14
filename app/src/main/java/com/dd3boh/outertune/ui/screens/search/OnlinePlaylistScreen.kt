package com.dd3boh.outertune.ui.screens.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.AppBarHeight
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.AdaptiveGlassBackdropBox
import com.dd3boh.outertune.ui.component.AdaptiveTopBar
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.screens.Screens
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.OnlinePlaylistState
import com.dd3boh.outertune.viewmodels.OnlinePlaylistViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlinePlaylistScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: OnlinePlaylistViewModel = hiltViewModel(),
) {
    val state = viewModel.state.collectAsState().value
    val displayTitle = state.accountTitle.ifBlank { viewModel.title }
    val playerConnection = LocalPlayerConnection.current ?: return
    val activeMetadata by playerConnection.mediaMetadata.collectAsState()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)
    val snackbarHostState = LocalSnackbarHostState.current
    val play: (Int) -> Unit = { index ->
        if (index in state.songs.indices) playerConnection.playQueue(ListQueue(
            title = "$displayTitle（已加载歌曲）", items = state.songs, startIndex = index,
        ), replace = true)
    }
    val scope = rememberCoroutineScope()
    // 点「播放全部」时才补齐剩余分页，单曲点击仍只播放已加载歌曲。
    val playAll: () -> Unit = {
        scope.launch {
            val outcome = viewModel.loadAllSongs() ?: return@launch
            if (outcome.songs.isEmpty()) {
                snackbarHostState.showSnackbar("当前列表为空，无法播放")
                return@launch
            }
            playerConnection.playQueue(ListQueue(
                title = displayTitle, items = outcome.songs, startIndex = 0,
            ), replace = true)
            outcome.notice?.let { snackbarHostState.showSnackbar(it) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val compact = !viewModel.isAccountPlaylist && landscape && maxHeight < 480.dp
        val barHeight = if (compact) 48.dp else AppBarHeight
        val barTitle = when {
            viewModel.isAccountPlaylist -> displayTitle
            viewModel.isToplist -> "排行榜"
            navController.previousBackStackEntry?.destination?.route == Screens.RecommendSheets.route -> "热门歌单"
            else -> "在线歌单"
        }
        AdaptiveGlassBackdropBox(
            overlay = { screenBackdrop ->
                AdaptiveTopBar(
                    title = barTitle,
                    navController = navController,
                    backdrop = screenBackdrop,
                    barHeight = barHeight,
                    scrollBehavior = scrollBehavior,
                    onBackLongClick = null,
                )
                SnackbarHost(hostState = snackbarHostState, modifier = Modifier.windowInsetsPadding(LocalPlayerAwareWindowInsets.current).align(Alignment.BottomCenter))
            }
        ) {
            if (viewModel.isAccountPlaylist) {
                AccountPlaylistContent(viewModel, state, scrollBehavior, activeMetadata?.id, isPlaying, swipeEnabled, play)
            } else {
                PublicPlaylistContent(
                    viewModel = viewModel,
                    state = state,
                    scrollBehavior = scrollBehavior,
                    columns = if (landscape) 2 else 1,
                    barHeight = barHeight,
                    activeId = activeMetadata?.id,
                    isPlaying = isPlaying,
                    swipeEnabled = swipeEnabled,
                    onPlayAll = playAll,
                    onSelectSong = { index ->
                        if (activeMetadata?.id == state.songs[index].id) playerConnection.player.togglePlayPause()
                        else play(index)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountPlaylistContent(
    viewModel: OnlinePlaylistViewModel,
    state: OnlinePlaylistState,
    scrollBehavior: TopAppBarScrollBehavior,
    activeId: String?,
    isPlaying: Boolean,
    swipeEnabled: Boolean,
    play: (Int) -> Unit,
) {
    val snackbarHostState = LocalSnackbarHostState.current
    val listState = rememberLazyListState()
    LoadMoreOnScroll(
        listState,
        enabled = state.songs.isNotEmpty() && state.hasMore && !state.loading && state.error == null,
        onLoadMore = viewModel::loadMore,
    )

    val headerContent: @Composable (Modifier) -> Unit = { headerModifier ->
        Column(
            headerModifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                viewModel.coverUrl?.let { cover ->
                    AsyncImage(
                        model = cover,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = viewModel.title,
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val metaLine = listOf(viewModel.sourceLabel, viewModel.subtitle)
                        .filter(String::isNotBlank)
                        .joinToString(" · ")
                    if (metaLine.isNotBlank()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "已加载 ${state.songs.size} 首${if (state.hasMore) "，可继续加载" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (viewModel.description.isNotBlank()) {
                Text(
                    text = viewModel.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            SaltPrimaryActionButton(
                onClick = { play(0) },
                enabled = state.songs.isNotEmpty(),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("播放全部")
            }
        }
    }

    val songList: @Composable (PaddingValues, Boolean) -> Unit = { contentPadding, includeHeader ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(state = listState, contentPadding = contentPadding) {
                if (includeHeader) {
                    item(key = "header") { headerContent(Modifier) }
                }
                itemsIndexed(state.songs, key = { index, _ -> index }) { index, song ->
                    OnlineSongRow(song, activeId, isPlaying, swipeEnabled, snackbarHostState, index = index + 1) {
                        play(index)
                    }
                }
                if (state.page > 0 && state.songs.isEmpty() && !state.loading && state.error == null) {
                    item(key = "empty") { Text("歌单暂无歌曲", Modifier.padding(16.dp)) }
                }
                item(key = "footer") {
                    OnlineDetailFooter(
                        loading = state.loading,
                        hasMore = state.hasMore,
                        error = state.error,
                        page = state.page,
                        loadedCount = state.songs.size,
                        canRetry = state.canRetry,
                        onMore = viewModel::loadMore,
                    )
                }
            }
            LazyColumnScrollbar(state = listState)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
        val insetsPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues()
        if (isLandscapeTwoPane()) {
            LandscapeDetailSplit(
                insetsPadding = insetsPadding,
                leftWeight = 0.32f,
                leftContent = {
                    headerContent(Modifier)
                },
                rightContent = { listPadding ->
                    songList(listPadding, false)
                },
            )
        } else {
            songList(insetsPadding, true)
        }
    }
}

@Composable
internal fun OnlineDetailFooter(
    loading: Boolean,
    hasMore: Boolean,
    error: String?,
    page: Int,
    loadedCount: Int,
    canRetry: Boolean,
    onMore: () -> Unit,
    showPageSummary: Boolean = true,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (page > 0 && showPageSummary) {
            Text(
                text = "已加载第 $page 页 · $loadedCount 首",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            loading -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("正在加载…", style = MaterialTheme.typography.bodySmall)
            }
            error != null -> {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (canRetry) OutlinedButton(
                    onClick = onMore,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("重试")
                }
            }
            hasMore -> {
                OutlinedButton(
                    onClick = onMore,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("加载更多")
                }
            }
            page > 0 -> {
                Text(
                    "列表已加载完",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

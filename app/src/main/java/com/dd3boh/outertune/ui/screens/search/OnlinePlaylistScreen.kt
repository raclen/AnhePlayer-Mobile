package com.dd3boh.outertune.ui.screens.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.OnlinePlaylistViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlinePlaylistScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: OnlinePlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val displayTitle = state.accountTitle.ifBlank { viewModel.title }
    val playerConnection = LocalPlayerConnection.current ?: return
    val activeMetadata by playerConnection.mediaMetadata.collectAsState()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)
    val snackbarHostState = LocalSnackbarHostState.current
    val listState = rememberLazyListState()
    LoadMoreOnScroll(
        listState,
        enabled = state.songs.isNotEmpty() && state.hasMore && !state.loading && state.error == null,
        onLoadMore = viewModel::loadMore,
    )
    val play: (Int) -> Unit = { index ->
        if (state.songs.isNotEmpty()) playerConnection.playQueue(ListQueue(
            title = "$displayTitle（已加载歌曲）", items = state.songs, startIndex = index,
        ), replace = true)
    }

    val headerContent: @Composable (Modifier) -> Unit = { headerModifier ->
        Column(headerModifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            viewModel.coverUrl?.let { cover ->
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.widthIn(max = 176.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)),
                )
            }
            Text(viewModel.sourceLabel, style = MaterialTheme.typography.titleMedium)
            if (viewModel.subtitle.isNotBlank()) {
                Text(viewModel.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (viewModel.description.isNotBlank()) {
                Text(viewModel.description, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                "已加载 ${state.songs.size} 首${if (state.hasMore) "，可继续加载" else ""}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { play(0) }, enabled = state.songs.isNotEmpty(), modifier = Modifier.padding(top = 4.dp)) {
                Text("播放已加载歌曲")
            }
        }
    }

    val songList: @Composable (PaddingValues, Boolean) -> Unit = { contentPadding, includeHeader ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(state = listState, contentPadding = contentPadding) {
                if (includeHeader) {
                    item(key = "header") { headerContent(Modifier) }
                }
                itemsIndexed(state.songs, key = { index, song -> if (viewModel.isAccountPlaylist) index else song.id }) { index, song ->
                    OnlineSongRow(song, activeMetadata?.id, isPlaying, swipeEnabled, snackbarHostState, index = index + 1) {
                        if (!viewModel.isAccountPlaylist && activeMetadata?.id == song.id) playerConnection.player.togglePlayPause()
                        else play(index)
                    }
                }
                if (state.page > 0 && state.songs.isEmpty() && !state.loading && state.error == null) {
                    item(key = "empty") { Text(if (viewModel.isToplist) "排行榜暂无歌曲" else "歌单暂无歌曲", Modifier.padding(16.dp)) }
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
        TopAppBar(
            title = { Text(displayTitle, maxLines = 1) },
            navigationIcon = { IconButton(onClick = { navController.navigateUp() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") } },
            windowInsets = TopBarInsets,
            scrollBehavior = scrollBehavior,
        )
        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.windowInsetsPadding(LocalPlayerAwareWindowInsets.current).align(Alignment.BottomCenter))
    }
}

@Composable
private fun OnlineDetailFooter(
    loading: Boolean,
    hasMore: Boolean,
    error: String?,
    page: Int,
    loadedCount: Int,
    canRetry: Boolean,
    onMore: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (page > 0) {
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

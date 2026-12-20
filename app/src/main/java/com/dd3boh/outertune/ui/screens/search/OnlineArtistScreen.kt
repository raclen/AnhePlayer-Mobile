package com.dd3boh.outertune.ui.screens.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.AdaptiveGlassScreen
import com.dd3boh.outertune.ui.component.items.MediaMetadataListItem
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.viewmodels.OnlineArtistViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineArtistScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: OnlineArtistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val playerConnection = LocalPlayerConnection.current ?: return
    val currentMedia by playerConnection.mediaMetadata.collectAsState()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val listState = rememberLazyListState()
    val title = viewModel.artistName.ifBlank { "歌手" }

    LoadMoreOnScroll(
        listState,
        enabled = state.songs.isNotEmpty() && state.hasMore && !state.loading && state.error == null,
        onLoadMore = viewModel::loadMore,
    )

    AdaptiveGlassScreen(
        title = title,
        navController = navController,
        scrollBehavior = scrollBehavior,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = LocalPlayerAwareWindowInsets.current.asPaddingValues().calculateTopPadding(),
                bottom = LocalPlayerAwareWindowInsets.current.asPaddingValues().calculateBottomPadding() + 16.dp,
            ),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                        )
                        val loaded = state.songs.size
                        if (loaded > 0) {
                            Text(
                                text = "已加载 $loaded 首${if (state.hasMore) " · 下滑可加载更多" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    SaltPrimaryActionButton(
                        onClick = {
                            if (state.songs.isNotEmpty()) {
                                playerConnection.playQueue(
                                    ListQueue(title = title, items = state.songs, startIndex = 0),
                                    replace = true,
                                )
                            }
                        },
                        enabled = state.songs.isNotEmpty(),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("播放全部")
                    }
                }
            }
            itemsIndexed(state.songs, key = { index, song -> "${song.id}:$index" }) { index, song ->
                MediaMetadataListItem(
                    mediaMetadata = song,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (currentMedia?.id == song.id) {
                                playerConnection.player.togglePlayPause()
                            } else {
                                playerConnection.playQueue(
                                    ListQueue(title = title, items = state.songs, startIndex = index),
                                    replace = true,
                                )
                            }
                        },
                    isActive = currentMedia?.id == song.id,
                    isPlaying = isPlaying,
                    showLikedIcon = false,
                    preferredSize = 56,
                )
            }
            if (state.songs.isEmpty() && !state.loading && state.error == null) {
                item(key = "empty") {
                    Text(
                        text = "这位歌手暂时没有可播放的歌曲",
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item(key = "footer") {
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    SearchPageFooter(state.loading, state.hasMore, state.error, viewModel::loadMore)
                }
            }
        }
    }
}

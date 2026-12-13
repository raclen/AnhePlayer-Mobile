package com.dd3boh.outertune.ui.screens.kugou

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.viewmodels.KugouCollectionViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KugouCollectionScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: KugouCollectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val playback = rememberKugouPlayback(navController)
    val listState = rememberLazyListState()
    LoadMoreOnScroll(
        listState,
        enabled = state.songs.isNotEmpty() && state.hasMore && !state.loading && !state.loadingAll && state.error == null,
        onLoadMore = viewModel::loadMore,
    )
    CancelOnKugouPageStop(viewModel::cancelLoading)
    val title = state.title.ifBlank { "酷狗合集" }
    val playAll = { viewModel.playAll { songs -> playback(songs, 0, title) } }
    KugouScreenFrame(title, navController, scrollBehavior) {
        val headerBlock: @Composable (Boolean) -> Unit = { compactSplit ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (compactSplit) 8.dp else 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    KugouCover(
                        state.coverUrl,
                        Modifier.size(if (compactSplit) 80.dp else 88.dp),
                        cornerRadius = 12.dp,
                    )
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = title,
                            fontSize = 17.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "酷狗概念版 · 已加载 ${state.songs.size} 首${if (state.hasMore) "+" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (state.description.isNotBlank()) {
                    Text(
                        text = state.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SaltPrimaryActionButton(
                        onClick = playAll,
                        enabled = !state.loadingAll,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                        Text("播放全部")
                    }
                    SaltSecondaryActionButton(
                        onClick = viewModel::refresh,
                        enabled = !state.loading,
                    ) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(17.dp))
                        Text("刷新")
                    }
                }
                if (state.loadingAll) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "正在读取完整合集…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = viewModel::cancelAll) { Text("取消") }
                    }
                }
                state.allError?.let { KugouMessage(it, playAll, isError = true) }
                if (!compactSplit) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }

        val songList: @Composable (PaddingValues, Boolean) -> Unit = { contentPadding, includeHeader ->
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
                if (includeHeader) {
                    item("header") { headerBlock(false) }
                }
                itemsIndexed(state.songs, key = { _, song -> song.id }) { index, song ->
                    KugouSongRow(song, navController, onPlay = {
                        viewModel.cancelAll()
                        playback(state.songs, index, "$title（已加载列表）")
                    }, trackNumber = index + 1)
                }
                if (state.page > 0 && state.songs.isEmpty() && !state.loading) item("empty") { KugouMessage("合集暂无歌曲。") }
                item("footer") { KugouPageFooter(state.loading, state.hasMore, state.error, viewModel::loadMore, page = state.page) }
                if (includeHeader) {
                    item("refresh") {
                        TextButton(onClick = viewModel::refresh, modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) { Text("重新加载合集") }
                    }
                }
            }
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (isLandscapeTwoPane()) {
                LandscapeDetailSplit(
                    insetsPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
                    leftWeight = 0.36f,
                    leftContent = { headerBlock(true) },
                    rightContent = { listPadding -> songList(listPadding, false) },
                )
            } else {
                songList(kugouContentPadding(), true)
            }
        }
    }
}

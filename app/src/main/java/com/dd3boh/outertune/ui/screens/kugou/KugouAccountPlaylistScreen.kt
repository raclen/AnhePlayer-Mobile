package com.dd3boh.outertune.ui.screens.kugou

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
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
import com.dd3boh.outertune.source.kugou.KugouAccountStatus
import com.dd3boh.outertune.source.kugou.KugouConcept
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.viewmodels.KugouAccountPlaylistViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KugouAccountPlaylistScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: KugouAccountPlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val account by KugouConcept.accountState.collectAsState()
    val active = account.status == KugouAccountStatus.SIGNED_IN && viewModel.canPlay()
    val playback = rememberKugouPlayback(navController)
    val listState = rememberLazyListState()
    val title = if (active) state.playlist?.title ?: "我的歌单" else "我的歌单"
    val playAll = { viewModel.playAll { songs -> playback(songs, 0, title, canPlay = viewModel::canPlay) } }
    LoadMoreOnScroll(listState, enabled = active && state.songs.isNotEmpty() && state.pagination.hasMore && !state.loading && !state.loadingAll && state.error == null,
        onLoadMore = viewModel::loadMore)
    CancelOnKugouPageStop { viewModel.cancelLoading(); playback.cancel() }
    KugouScreenFrame(title, navController, scrollBehavior) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (!active) {
                Column(Modifier.fillMaxSize().padding(top = 16.dp)) {
                    if (account.status == KugouAccountStatus.RESTORING && !state.invalidated) KugouMessage("正在恢复酷狗账号…")
                    else {
                        KugouMessage("当前歌单的账号授权已失效，请返回我的歌单重新打开。")
                        TextButton(onClick = { navController.popBackStack() }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("返回歌单列表") }
                    }
                }
            } else {
                val header: @Composable (Boolean) -> Unit = { compact ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            KugouCover(
                                state.playlist?.coverUrl,
                                Modifier.size(if (compact) 80.dp else 88.dp),
                                12.dp,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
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
                                    text = "已加载 ${state.songs.size} 首${if (state.pagination.hasMore) " · 下滑可加载更多" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SaltPrimaryActionButton(
                                onClick = playAll,
                                enabled = !state.loadingAll && !state.loading,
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
                                    "正在读取完整歌单…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                TextButton(onClick = viewModel::cancelAll) { Text("取消") }
                            }
                        }
                        state.allError?.let { KugouMessage(it, playAll, isError = true) }
                        if (state.loading) TextButton(onClick = viewModel::cancelLoading) { Text("取消加载") }
                    }
                }
                val songs: @Composable (PaddingValues, Boolean) -> Unit = { padding, includeHeader ->
                    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
                        if (includeHeader) item("header") { header(false) }
                        // 条目索引是歌单顺序身份，同一首歌重复出现时也不会产生 Compose key 冲突。
                        itemsIndexed(state.songs, key = { index, song -> "$index:${song.id}" }) { index, song ->
                            KugouSongRow(song, navController, onPlay = {
                                viewModel.cancelAll()
                                playback(state.songs, index, "$title（已加载列表）", canPlay = viewModel::canPlay)
                            }, trackNumber = index + 1)
                        }
                        if (state.pagination.page > 0 && state.songs.isEmpty() && !state.loading && state.error == null) item("empty") { KugouMessage("歌单暂无歌曲。") }
                        item("footer") { KugouPageFooter(state.loading, state.pagination.hasMore, state.error, viewModel::retry, state.pagination.page) }
                    }
                }
                if (isLandscapeTwoPane()) LandscapeDetailSplit(
                    insetsPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(), leftWeight = 0.36f,
                    leftContent = { header(true) }, rightContent = { songs(it, false) },
                ) else songs(kugouContentPadding(), true)
            }
        }
    }
}

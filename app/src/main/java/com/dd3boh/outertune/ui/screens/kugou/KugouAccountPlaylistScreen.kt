package com.dd3boh.outertune.ui.screens.kugou

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEachReversed
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.ui.component.AdaptiveTopBarIconButton
import com.dd3boh.outertune.ui.component.BatchSelectionAction
import com.dd3boh.outertune.ui.component.BatchSelectionBottomBar
import com.dd3boh.outertune.ui.component.BatchSelectionTopBar
import com.dd3boh.outertune.ui.component.BatchSelectionTriggerIconButton
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.source.kugou.KugouAccountStatus
import com.dd3boh.outertune.source.kugou.KugouConcept
import com.dd3boh.outertune.ui.screens.online.SaltSoftBadge
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltIconActionButton
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSectionTitle
import com.dd3boh.outertune.ui.theme.SaltSoftHeroCard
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
    val database = LocalDatabase.current
    val state by viewModel.state.collectAsState()
    val account by KugouConcept.accountState.collectAsState()
    val active = account.status == KugouAccountStatus.SIGNED_IN && viewModel.canPlay()
    val playback = rememberKugouPlayback(navController)
    val listState = rememberLazyListState()
    var inSelectMode by rememberSaveable { mutableStateOf(false) }
    val selection = rememberSaveable(
        saver = listSaver<MutableList<String>, String>(
            save = { it.toList() },
            restore = { it.toMutableStateList() }
        )
    ) { mutableStateListOf() }
    val onExitSelectionMode = {
        inSelectMode = false
        selection.clear()
    }
    if (inSelectMode) {
        BackHandler(onBack = onExitSelectionMode)
    }
    var showChoosePlaylistDialog by rememberSaveable { mutableStateOf(false) }

    val distinctSongs = remember(state.songs) { state.songs.distinctBy { it.id } }
    val songsById = remember(distinctSongs) { distinctSongs.associateBy { it.id } }
    val selectedSongs = selection.mapNotNull { songsById[it] }
    LaunchedEffect(songsById, active) {
        selection.fastForEachReversed { songId ->
            if (songsById[songId] == null) selection.remove(songId)
        }
        if ((!active || distinctSongs.isEmpty()) && inSelectMode) inSelectMode = false
    }

    val title = if (active) state.playlist?.title ?: "我的歌单" else "我的歌单"
    val playAll = { viewModel.playAll { songs -> playback(songs, 0, title, canPlay = viewModel::canPlay) } }
    val playShuffled = { viewModel.playAll { songs -> playback(songs.shuffled(), 0, "$title（随机）", canPlay = viewModel::canPlay) } }
    LoadMoreOnScroll(
        listState,
        enabled = active && state.songs.isNotEmpty() && state.pagination.hasMore && !state.loading && !state.loadingAll && state.error == null,
        onLoadMore = viewModel::loadMore,
    )
    CancelOnKugouPageStop { viewModel.cancelLoading(); playback.cancel() }
    KugouScreenFrame(
        title = title,
        navController = navController,
        scrollBehavior = scrollBehavior,
        actions = { isGlass, backdrop ->
            if (active && !inSelectMode && distinctSongs.isNotEmpty()) {
                AdaptiveTopBarIconButton(
                    isGlass = isGlass,
                    backdrop = backdrop,
                    onClick = { inSelectMode = true },
                ) {
                    Icon(Icons.AutoMirrored.Rounded.List, contentDescription = "批量选中")
                }
            }
        },
        overlay = { screenBackdrop ->
            val allSelected = distinctSongs.isNotEmpty() && selection.size >= distinctSongs.size
            BatchSelectionTopBar(
                visible = inSelectMode && active,
                selectedCount = selection.size,
                totalCount = distinctSongs.size,
                onToggleSelectAll = {
                    if (allSelected) {
                        selection.clear()
                    } else {
                        selection.clear()
                        selection.addAll(distinctSongs.map { it.id })
                    }
                },
                onDismiss = onExitSelectionMode,
                backdrop = screenBackdrop,
            )
            val hasSelection = selectedSongs.isNotEmpty()
            BatchSelectionBottomBar(
                visible = inSelectMode && active,
                backdrop = screenBackdrop,
                actions = listOf(
                    BatchSelectionAction(
                        icon = Icons.Rounded.Add,
                        label = "添加到歌单",
                        enabled = hasSelection,
                        onClick = { showChoosePlaylistDialog = true },
                    ),
                    BatchSelectionAction(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        label = "播放选中队列",
                        enabled = hasSelection,
                        onClick = {
                            if (selectedSongs.isNotEmpty()) {
                                viewModel.cancelAll()
                                playback(selectedSongs, 0, "$title（已选）", canPlay = viewModel::canPlay)
                                onExitSelectionMode()
                            }
                        },
                    ),
                ),
            )
            if (showChoosePlaylistDialog) {
                val songIds = selectedSongs.map { it.id }
                if (songIds.isEmpty()) {
                    showChoosePlaylistDialog = false
                } else {
                    AddToPlaylistDialog(
                        navController = navController,
                        songIds = songIds,
                        onPreAdd = {
                            selectedSongs.forEach { song ->
                                database.insert(song)
                            }
                            emptyList()
                        },
                        onDismiss = { showChoosePlaylistDialog = false },
                    )
                }
            }
        },
    ) {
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
                            .padding(horizontal = if (compact) 8.dp else 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SaltSoftHeroCard {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    KugouCover(
                                        state.playlist?.coverUrl,
                                        Modifier
                                            .size(if (compact) 76.dp else 84.dp)
                                            .border(AppStyle.hairlineBorder, RoundedCornerShape(12.dp)),
                                        12.dp,
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        SaltSoftBadge(text = "酷狗歌单")
                                        Text(
                                            text = title,
                                            fontSize = 17.sp,
                                            lineHeight = 22.sp,
                                            fontWeight = FontWeight.Bold,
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
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    SaltPrimaryActionButton(
                                        onClick = playAll,
                                        enabled = !state.loadingAll && !state.loading,
                                        height = 36.dp,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                                        Text("全部播放")
                                    }
                                    SaltIconActionButton(
                                        onClick = playShuffled,
                                        enabled = !state.loadingAll && !state.loading && state.songs.isNotEmpty(),
                                        size = 36.dp,
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, "随机播放", Modifier.size(17.dp))
                                    }
                                    SaltIconActionButton(
                                        onClick = viewModel::refresh,
                                        enabled = !state.loading,
                                        size = 36.dp,
                                    ) {
                                        Icon(Icons.Rounded.Refresh, "刷新", Modifier.size(17.dp))
                                    }
                                }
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
                    val adjustedPadding = PaddingValues(
                        start = padding.calculateLeftPadding(androidx.compose.ui.platform.LocalLayoutDirection.current),
                        end = padding.calculateRightPadding(androidx.compose.ui.platform.LocalLayoutDirection.current),
                        top = padding.calculateTopPadding() + if (inSelectMode) 52.dp else 0.dp,
                        bottom = padding.calculateBottomPadding() + if (inSelectMode) 84.dp else 0.dp,
                    )
                    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = adjustedPadding) {
                        if (includeHeader) item("header") { header(false) }
                        if (state.songs.isNotEmpty()) {
                            item("songs_heading") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                                ) {
                                    SaltSectionTitle(
                                        title = "歌曲列表 (${state.songs.size}${if (state.pagination.hasMore) "+" else ""})",
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (!inSelectMode) {
                                        BatchSelectionTriggerIconButton(onClick = { inSelectMode = true })
                                    }
                                }
                            }
                        }
                        // 条目索引是歌单顺序身份，同一首歌重复出现时也不会产生 Compose key 冲突。
                        itemsIndexed(state.songs, key = { index, song -> "$index:${song.id}" }) { index, song ->
                            KugouSongRow(
                                song = song,
                                navController = navController,
                                onPlay = {
                                    viewModel.cancelAll()
                                    playback(state.songs, index, "$title（已加载列表）", canPlay = viewModel::canPlay)
                                },
                                trackNumber = index + 1,
                                inSelectMode = inSelectMode,
                                isSelected = song.id in selection,
                                onSelectedChange = { selected ->
                                    inSelectMode = true
                                    if (selected) {
                                        if (!selection.contains(song.id)) selection.add(song.id)
                                    } else {
                                        selection.remove(song.id)
                                    }
                                },
                                onLongClick = {
                                    if (!inSelectMode) {
                                        inSelectMode = true
                                        if (!selection.contains(song.id)) selection.add(song.id)
                                    }
                                },
                            )
                        }
                        if (state.pagination.page > 0 && state.songs.isEmpty() && !state.loading && state.error == null) {
                            item("empty") { KugouMessage("歌单暂无歌曲。") }
                        }
                        item("footer") { KugouPageFooter(state.loading, state.pagination.hasMore, state.error, viewModel::retry, state.pagination.page) }
                    }
                }
                if (isLandscapeTwoPane()) LandscapeDetailSplit(
                    insetsPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
                    leftWeight = 0.36f,
                    leftContent = { header(true) },
                    rightContent = { songs(it, false) },
                ) else songs(
                    kugouContentPadding(
                        extraTop = if (inSelectMode) 52.dp else 0.dp,
                        extraBottom = if (inSelectMode) 84.dp else 0.dp,
                    ),
                    true,
                )
            }
        }
    }
}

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
import androidx.compose.foundation.layout.heightIn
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
import com.dd3boh.outertune.ui.screens.online.SaltSoftBadge
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltIconActionButton
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSectionTitle
import com.dd3boh.outertune.ui.theme.SaltSoftHeroCard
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
    val database = LocalDatabase.current
    val state by viewModel.state.collectAsState()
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
    LaunchedEffect(songsById) {
        selection.fastForEachReversed { songId ->
            if (songsById[songId] == null) selection.remove(songId)
        }
        if (distinctSongs.isEmpty() && inSelectMode) inSelectMode = false
    }

    LoadMoreOnScroll(
        listState,
        enabled = state.songs.isNotEmpty() && state.hasMore && !state.loading && !state.loadingAll && state.error == null,
        onLoadMore = viewModel::loadMore,
    )
    CancelOnKugouPageStop { viewModel.cancelLoading() }
    val title = state.title.ifBlank { "酷狗合集" }
    val playAll = { viewModel.playAll { songs -> playback(songs, 0, title) } }
    val playShuffled = { viewModel.playAll { songs -> playback(songs.shuffled(), 0, "$title（随机）") } }
    KugouScreenFrame(
        title = title,
        navController = navController,
        scrollBehavior = scrollBehavior,
        actions = { isGlass, backdrop ->
            if (!inSelectMode && distinctSongs.isNotEmpty()) {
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
                visible = inSelectMode,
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
                visible = inSelectMode,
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
                                playback(selectedSongs, 0, "$title（已选）")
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
        val headerBlock: @Composable (Boolean) -> Unit = { compactSplit ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (compactSplit) 8.dp else 16.dp, vertical = 10.dp),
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
                                state.coverUrl,
                                Modifier
                                    .size(if (compactSplit) 76.dp else 84.dp)
                                    .border(AppStyle.hairlineBorder, RoundedCornerShape(12.dp)),
                                cornerRadius = 12.dp,
                            )
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SaltSoftBadge(text = "酷狗概念版")
                                Text(
                                    text = title,
                                    fontSize = 17.sp,
                                    lineHeight = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "已加载 ${state.songs.size} 首${if (state.hasMore) "+" else ""}",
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
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SaltPrimaryActionButton(
                                onClick = playAll,
                                enabled = !state.loadingAll,
                                height = 36.dp,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                                Text("全部播放")
                            }
                            SaltIconActionButton(
                                onClick = playShuffled,
                                enabled = !state.loadingAll && state.songs.isNotEmpty(),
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
                            "正在读取完整合集…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = viewModel::cancelAll) { Text("取消") }
                    }
                }
                state.allError?.let { KugouMessage(it, playAll, isError = true) }
            }
        }

        val songList: @Composable (PaddingValues, Boolean) -> Unit = { contentPadding, includeHeader ->
            val adjustedPadding = PaddingValues(
                start = contentPadding.calculateLeftPadding(androidx.compose.ui.platform.LocalLayoutDirection.current),
                end = contentPadding.calculateRightPadding(androidx.compose.ui.platform.LocalLayoutDirection.current),
                top = contentPadding.calculateTopPadding() + if (inSelectMode) 52.dp else 0.dp,
                bottom = contentPadding.calculateBottomPadding() + if (inSelectMode) 84.dp else 0.dp,
            )
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = adjustedPadding) {
                if (includeHeader) {
                    item("header") { headerBlock(false) }
                }
                if (state.songs.isNotEmpty()) {
                    item("songs_heading") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        ) {
                            SaltSectionTitle(
                                title = "歌曲列表 (${state.songs.size}${if (state.hasMore) "+" else ""})",
                                modifier = Modifier.weight(1f),
                            )
                            if (!inSelectMode) {
                                BatchSelectionTriggerIconButton(onClick = { inSelectMode = true })
                            }
                        }
                    }
                }
                itemsIndexed(state.songs, key = { _, song -> song.id }) { index, song ->
                    KugouSongRow(
                        song = song,
                        navController = navController,
                        onPlay = {
                            viewModel.cancelAll()
                            playback(state.songs, index, "$title（已加载列表）")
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
                songList(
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

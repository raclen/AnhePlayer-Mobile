package com.dd3boh.outertune.ui.screens.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEachReversed
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.AppBarHeight
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.AdaptiveGlassBackdropBox
import com.dd3boh.outertune.ui.component.AdaptiveTopBar
import com.dd3boh.outertune.ui.component.AdaptiveTopBarIconButton
import com.dd3boh.outertune.ui.component.BatchSelectionAction
import com.dd3boh.outertune.ui.component.BatchSelectionBottomBar
import com.dd3boh.outertune.ui.component.BatchSelectionTopBar
import com.dd3boh.outertune.ui.component.BatchSelectionTriggerIconButton
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.screens.Screens
import com.dd3boh.outertune.ui.screens.online.MusicZoneEmptyCard
import com.dd3boh.outertune.ui.screens.online.MusicZoneErrorRow
import com.dd3boh.outertune.ui.screens.online.SaltSoftBadge
import com.dd3boh.outertune.ui.screens.online.SaltZoneSongRow
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltIconActionButton
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSectionTitle
import com.dd3boh.outertune.ui.theme.SaltSoftHeroCard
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
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val activeMetadata by playerConnection.mediaMetadata.collectAsState()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)
    val snackbarHostState = LocalSnackbarHostState.current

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
    val selectedSongIds = remember(selection.toList()) { selection.toSet() }
    val onToggleSong: (String, Boolean) -> Unit = { songId, selected ->
        inSelectMode = true
        if (selected) {
            if (!selection.contains(songId)) selection.add(songId)
        } else {
            selection.remove(songId)
        }
    }

    LaunchedEffect(songsById) {
        selection.fastForEachReversed { songId ->
            if (songsById[songId] == null) {
                selection.remove(songId)
            }
        }
        if (distinctSongs.isEmpty() && inSelectMode) {
            inSelectMode = false
        }
    }
    val play: (Int) -> Unit = { index ->
        if (index in state.songs.indices) playerConnection.playQueue(
            ListQueue(
                title = "$displayTitle（已加载歌曲）",
                items = state.songs,
                startIndex = index,
            ),
            replace = true,
        )
    }
    val playShuffle: () -> Unit = {
        if (state.songs.isNotEmpty()) playerConnection.playQueue(
            ListQueue(
                title = "$displayTitle（随机）",
                items = state.songs.shuffled(),
                startIndex = 0,
            ),
            replace = true,
        )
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
            playerConnection.playQueue(
                ListQueue(
                    title = displayTitle,
                    items = outcome.songs,
                    startIndex = 0,
                ),
                replace = true,
            )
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
                    actions = { isGlass, backdrop ->
                        if (!inSelectMode && distinctSongs.isNotEmpty()) {
                            AdaptiveTopBarIconButton(
                                isGlass = isGlass,
                                backdrop = backdrop,
                                onClick = { inSelectMode = true },
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.List,
                                    contentDescription = "批量选中",
                                )
                            }
                        }
                    },
                )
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
                                    playerConnection.playQueue(
                                        ListQueue(
                                            title = "$displayTitle（已选）",
                                            items = selectedSongs,
                                        )
                                    )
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
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
                        .align(Alignment.BottomCenter),
                )
            }
        ) {
            if (viewModel.isAccountPlaylist) {
                AccountPlaylistContent(
                    viewModel = viewModel,
                    state = state,
                    displayTitle = displayTitle,
                    scrollBehavior = scrollBehavior,
                    activeId = activeMetadata?.id,
                    isPlaying = isPlaying,
                    swipeEnabled = swipeEnabled,
                    inSelectMode = inSelectMode,
                    selectedSongIds = selectedSongIds,
                    onEnterSelectMode = { inSelectMode = true },
                    onToggleSong = onToggleSong,
                    onSelectSong = { index ->
                        if (activeMetadata?.id == state.songs[index].id) playerConnection.player.togglePlayPause()
                        else play(index)
                    },
                    onPlayAll = { play(0) },
                    onShufflePlay = playShuffle,
                )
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
                    inSelectMode = inSelectMode,
                    selectedSongIds = selectedSongIds,
                    onEnterSelectMode = { inSelectMode = true },
                    onToggleSong = onToggleSong,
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
    displayTitle: String,
    scrollBehavior: TopAppBarScrollBehavior,
    activeId: String?,
    isPlaying: Boolean,
    swipeEnabled: Boolean,
    inSelectMode: Boolean = false,
    selectedSongIds: Set<String> = emptySet(),
    onEnterSelectMode: () -> Unit = {},
    onToggleSong: (String, Boolean) -> Unit = { _, _ -> },
    onSelectSong: (Int) -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
) {
    val snackbarHostState = LocalSnackbarHostState.current
    val listState = rememberLazyListState()
    LoadMoreOnScroll(
        listState,
        enabled = state.songs.isNotEmpty() && state.hasMore && !state.loading && state.error == null,
        onLoadMore = viewModel::loadMore,
    )

    val colors = MaterialTheme.colorScheme
    val fallbackCover = state.songs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
    val resolvedCover = viewModel.coverUrl ?: fallbackCover

    val headerContent: @Composable (Modifier) -> Unit = { headerModifier ->
        SaltSoftHeroCard(modifier = headerModifier) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Surface(
                        modifier = Modifier.size(82.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.primary.copy(alpha = 0.12f),
                        border = AppStyle.hairlineBorder,
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                    ) {
                        if (!resolvedCover.isNullOrBlank()) {
                            AsyncImage(
                                model = resolvedCover,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                colors.primary.copy(alpha = 0.85f),
                                                lerp(colors.primary, Color(0xFF14151D), 0.36f),
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = null,
                                    tint = colors.onPrimary,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (viewModel.sourceLabel.isNotBlank()) {
                            SaltSoftBadge(text = viewModel.sourceLabel)
                        }
                        Text(
                            text = displayTitle,
                            fontSize = 17.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val countSummary = "已加载 ${state.songs.size} 首${if (state.hasMore) " · 下滑可加载更多" else ""}"
                        val metaLine = listOf(viewModel.subtitle, countSummary)
                            .filter(String::isNotBlank)
                            .joinToString(" · ")
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (viewModel.description.isNotBlank()) {
                    Text(
                        text = viewModel.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SaltPrimaryActionButton(
                        onClick = onPlayAll,
                        enabled = state.songs.isNotEmpty(),
                        height = 36.dp,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("全部播放", maxLines = 1)
                    }

                    SaltIconActionButton(
                        onClick = onShufflePlay,
                        enabled = state.songs.isNotEmpty(),
                        size = 36.dp,
                    ) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = "随机播放", modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }

    val songList: @Composable (PaddingValues, Boolean) -> Unit = { contentPadding, includeHeader ->
        val direction = LocalLayoutDirection.current
        val padded = PaddingValues(
            start = contentPadding.calculateStartPadding(direction) + 12.dp,
            end = contentPadding.calculateEndPadding(direction) + 12.dp,
            top = contentPadding.calculateTopPadding() + if (inSelectMode) 52.dp else 8.dp,
            bottom = contentPadding.calculateBottomPadding() + if (inSelectMode) 84.dp else 16.dp,
        )
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                contentPadding = padded,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (includeHeader) {
                    item(key = "header") {
                        headerContent(Modifier.padding(bottom = 6.dp))
                    }
                }
                if (state.songs.isNotEmpty()) {
                    item(key = "songs_heading") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 4.dp),
                        ) {
                            SaltSectionTitle(
                                title = "歌曲列表 (${state.songs.size}${if (state.hasMore) "+" else ""})",
                                modifier = Modifier.weight(1f),
                            )
                            if (!inSelectMode) {
                                BatchSelectionTriggerIconButton(onClick = onEnterSelectMode)
                            }
                        }
                    }
                }
                itemsIndexed(state.songs, key = { index, _ -> index }) { index, song ->
                    val isCurrent = activeId == song.id
                    val artistText = remember(song.artists, song.album) {
                        val artists = song.artists.joinToString(" / ") { it.name }
                        val album = song.album?.title.orEmpty()
                        listOf(artists, album).filter { it.isNotBlank() }.joinToString(" · ")
                    }
                    SaltZoneSongRow(
                        mediaItem = remember(song) { song.toMediaItem() },
                        title = song.title,
                        subtitle = artistText,
                        thumbnailUrl = song.thumbnailUrl,
                        durationSeconds = song.duration,
                        isActive = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        swipeEnabled = swipeEnabled,
                        snackbarHostState = snackbarHostState,
                        index = index + 1,
                        inSelectMode = inSelectMode,
                        isSelected = song.id in selectedSongIds,
                        onSelectedChange = { selected -> onToggleSong(song.id, selected) },
                        onLongClick = {
                            if (!inSelectMode) {
                                onEnterSelectMode()
                                onToggleSong(song.id, true)
                            }
                        },
                        onClick = { onSelectSong(index) },
                    )
                }
                if (state.page > 0 && state.songs.isEmpty() && !state.loading && state.error == null) {
                    item(key = "empty") {
                        MusicZoneEmptyCard("歌单暂无歌曲")
                    }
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
                leftWeight = 0.34f,
                leftContent = {
                    headerContent(Modifier.padding(horizontal = 4.dp))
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
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (page > 0 && showPageSummary) {
            Text(
                text = "已加载第 $page 页 · $loadedCount 首",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        when {
            loading -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    "正在加载…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            error != null -> {
                if (canRetry) {
                    MusicZoneErrorRow(error, onRetry = onMore)
                } else {
                    MusicZoneEmptyCard(error)
                }
            }
            hasMore -> {
                SaltSecondaryActionButton(
                    onClick = onMore,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("加载更多")
                }
            }
            page > 0 && loadedCount > 0 -> {
                Text(
                    "列表已加载完",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

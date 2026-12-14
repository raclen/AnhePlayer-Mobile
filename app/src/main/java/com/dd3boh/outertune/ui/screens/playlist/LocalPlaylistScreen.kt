package com.dd3boh.outertune.ui.screens.playlist

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastSumBy
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AlbumCornerRadius
import com.dd3boh.outertune.constants.AlbumThumbnailSize
import com.dd3boh.outertune.constants.CONTENT_TYPE_HEADER
import com.dd3boh.outertune.constants.CONTENT_TYPE_SONG
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.PlaylistEditLockKey
import com.dd3boh.outertune.constants.PlaylistSongSortDescendingKey
import com.dd3boh.outertune.constants.PlaylistSongSortType
import com.dd3boh.outertune.constants.PlaylistSongSortTypeKey
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.extensions.move
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.AdaptiveGlassBackdropBox
import com.dd3boh.outertune.ui.component.AdaptiveTopBar
import com.dd3boh.outertune.ui.component.AdaptiveTopBarIconButton
import com.dd3boh.outertune.ui.component.AutoResizeText
import com.dd3boh.outertune.ui.component.BatchSelectionAction
import com.dd3boh.outertune.ui.component.BatchSelectionBottomBar
import com.dd3boh.outertune.ui.component.BatchSelectionTopBar
import com.dd3boh.outertune.ui.component.BatchSelectionTriggerIconButton
import com.dd3boh.outertune.ui.component.EmptyPlaceholder
import com.dd3boh.outertune.ui.component.FontSizeRange
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.ScrollToTopManager
import com.dd3boh.outertune.ui.component.SortHeader
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.items.PlaylistThumbnail
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.dialog.TextFieldDialog
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.ui.utils.getNSongsString
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.SongListEntry
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.LocalPlaylistViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.roundToInt

// 与旧版保存的歌曲 ID 区分，同时保留原有的选择状态保存类型。
private val PlaylistSong.selectionKey: String get() = "playlist-entry:${map.id}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalPlaylistScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: LocalPlaylistViewModel = hiltViewModel(),
) {
    Log.v("LocalPlaylistScreen", "P_RC-1")
    val context = LocalContext.current
    val density = LocalDensity.current
    val menuState = LocalMenuState.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val snackbarHostState = LocalSnackbarHostState.current
    val playlistWithSongs by viewModel.playlistWithSongs.collectAsState()

    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
    val mutableSongs = remember { mutableStateListOf<PlaylistSong>() }

    val (sortType, onSortTypeChange) = rememberEnumPreference(PlaylistSongSortTypeKey, PlaylistSongSortType.CUSTOM)
    val (sortDescending, onSortDescendingChange) = rememberPreference(PlaylistSongSortDescendingKey, true)
    var locked by rememberPreference(PlaylistEditLockKey, defaultValue = false)
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)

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

    // search
    var isSearching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue())
    }
    var appliedQuery by rememberSaveable { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(isSearching) {
        if (isSearching) {
            focusRequester.requestFocus()
        }
    }

    val queryText = if (isSearching) query.text else ""
    LaunchedEffect(queryText) {
        if (queryText.isNotEmpty()) delay(300L)
        appliedQuery = queryText
    }

    val allSongs = mutableSongs.toList()
    val filterText = if (queryText.isEmpty()) "" else appliedQuery
    val visibleSongs = remember(allSongs, filterText) {
        if (filterText.isEmpty()) allSongs else allSongs.filter { song ->
            song.song.title.contains(filterText, ignoreCase = true) || song.song.artists.fastAny {
                it.name.contains(filterText, ignoreCase = true)
            }
        }
    }

    if (inSelectMode) {
        BackHandler(onBack = onExitSelectionMode)
    } else if (isSearching) {
        BackHandler {
            isSearching = false
            query = TextFieldValue()
        }
    }

    var showChoosePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var showRemoveSongsDialog by rememberSaveable { mutableStateOf(false) }

    val editable = true

    LaunchedEffect(playlistWithSongs.second) {
        mutableSongs.apply {
            clear()
            addAll(playlistWithSongs.second)
        }
    }

    var showEditDialog by remember {
        mutableStateOf(false)
    }

    if (showEditDialog) {
        playlistWithSongs.first?.playlist?.let { playlistEntity ->
            TextFieldDialog(
                icon = { Icon(imageVector = Icons.Rounded.Edit, contentDescription = null) },
                title = { Text(text = stringResource(R.string.edit_playlist)) },
                onDismiss = { showEditDialog = false },
                initialTextFieldValue = TextFieldValue(playlistEntity.name, TextRange(playlistEntity.name.length)),
                onDone = { name ->
                    database.query {
                        update(playlistEntity.copy(name = name))
                    }

                }
            )
        }
    }

    var showDeletePlaylistDialog by remember {
        mutableStateOf(false)
    }

    if (showDeletePlaylistDialog) {
        DefaultDialog(
            onDismiss = { showDeletePlaylistDialog = false },
            content = {
                Text(
                    text = stringResource(R.string.delete_playlist_confirm, playlistWithSongs.first?.playlist!!.name),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            },
            buttons = {
                TextButton(
                    onClick = {
                        showDeletePlaylistDialog = false
                    }
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }

                TextButton(
                    onClick = {
                        showDeletePlaylistDialog = false
                        database.query {
                            playlistWithSongs.first?.let { delete(it.playlist) }
                        }

                        navController.popBackStack()
                    }
                ) {
                    Text(text = stringResource(android.R.string.ok))
                }
            }
        )
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val isLandscapeSplit = isLandscapeTwoPane() && playlistWithSongs.first?.let { it.songCount > 0 } == true
        val showInlineHeader = !isLandscapeSplit && !isSearching
        val headerItems = if (showInlineHeader) 2 else 1
        val lazyListState = rememberLazyListState()
        var dragInfo by remember {
            mutableStateOf<Pair<Int, Int>?>(null)
        }
        val reorderableState = rememberReorderableLazyListState(
            lazyListState = lazyListState,
        ) { from, to ->
            if (to.index >= headerItems && from.index >= headerItems) {
                val currentDragInfo = dragInfo
                dragInfo = if (currentDragInfo == null) {
                    (from.index - headerItems) to (to.index - headerItems)
                } else {
                    currentDragInfo.first to (to.index - headerItems)
                }

                mutableSongs.move(from.index - headerItems, to.index - headerItems)
            }
        }

        LaunchedEffect(reorderableState.isAnyItemDragging) {
            if (!reorderableState.isAnyItemDragging) {
                dragInfo?.let { (from, to) ->
                    database.transaction {
                        move(viewModel.playlistId, from, to)
                    }
                    dragInfo = null
                }
            }
        }

        val showTopBarTitle by remember {
            derivedStateOf {
                isLandscapeSplit || lazyListState.firstVisibleItemIndex > 0
            }
        }

        val playlistSongsList: @Composable (PaddingValues) -> Unit = { listPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = lazyListState,
                    contentPadding = listPadding,
                    modifier = Modifier.padding(
                        top = if (inSelectMode) 52.dp else 0.dp,
                        bottom = if (inSelectMode) 84.dp else 0.dp,
                    )
                ) {
                    Log.v("LocalPlaylistScreen", "P_RC-2.2")
                    playlistWithSongs.first?.let { playlist ->
                        if (playlist.songCount == 0) {
                            item {
                                EmptyPlaceholder(
                                    icon = Icons.Rounded.MusicNote,
                                    text = stringResource(R.string.playlist_is_empty),
                                    modifier = Modifier.animateItem()
                                )
                            }
                        } else {
                            // playlist header (竖屏内嵌；横屏分栏移至左栏)
                            if (showInlineHeader) {
                                item(
                                    key = "playlist header",
                                    contentType = CONTENT_TYPE_HEADER
                                ) {
                                    LocalPlaylistHeader(
                                        playlist = playlist,
                                        songs = playlistWithSongs.second,
                                        onShowEditDialog = { showEditDialog = true },
                                        snackbarHostState = snackbarHostState,
                                        modifier = Modifier
                                    )
                                }
                            }

                            item(
                                key = "action header",
                                contentType = CONTENT_TYPE_HEADER
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 16.dp)
                                ) {
                                    SortHeader(
                                        sortType = sortType,
                                        sortDescending = sortDescending,
                                        onSortTypeChange = onSortTypeChange,
                                        onSortDescendingChange = onSortDescendingChange,
                                        sortTypeText = { sortType ->
                                            when (sortType) {
                                                PlaylistSongSortType.CUSTOM -> R.string.sort_by_custom
                                                PlaylistSongSortType.NAME -> R.string.sort_by_name
                                                PlaylistSongSortType.ARTIST -> R.string.sort_by_artist
                                                PlaylistSongSortType.ADDED_DATE -> R.string.sort_by_create_date
                                                PlaylistSongSortType.MODIFIED_DATE -> R.string.sort_by_date_modified
                                                PlaylistSongSortType.RELEASE_DATE -> R.string.sort_by_date_released
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )

                                    if (!(inSelectMode || isSearching) && visibleSongs.isNotEmpty()) {
                                        if (editable) {
                                            IconButton(
                                                onClick = { locked = !locked },
                                                modifier = Modifier.padding(horizontal = 6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                                    contentDescription = null
                                                )
                                            }
                                        }
                                        BatchSelectionTriggerIconButton(
                                            onClick = { inSelectMode = true },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // songs
                    val thumbnailSize = (ListThumbnailSize.value * density.density).roundToInt()
                    itemsIndexed(
                        items = visibleSongs,
                        key = { _, song -> song.map.id },
                        contentType = { _, song -> CONTENT_TYPE_SONG },
                    ) { index, song ->
                        ReorderableItem(
                            state = reorderableState,
                            key = song.map.id,
                            enabled = editable
                        ) {
                            SongListItem(
                                song = song.song,
                                thumbnailSize = thumbnailSize,
                                playlistSong = song,
                                playlist = playlistWithSongs.first,
                                navController = navController,
                                snackbarHostState = snackbarHostState,

                                isActive = song.song.id == mediaMetadata?.id,
                                isPlaying = isPlaying,
                                swipeEnabled = swipeEnabled,
                                onSelectedChange = {
                                    inSelectMode = true
                                    if (it) {
                                        selection.add(song.selectionKey)
                                    } else {
                                        selection.remove(song.selectionKey)
                                    }
                                },
                                inSelectMode = inSelectMode,
                                isSelected = selection.contains(song.selectionKey),
                                useCircleSelection = true,

                                onPlay = {
                                    AppLogManager.crashTrail.play(SongListEntry.PLAYLIST, visibleSongs.size, index)
                                    playerConnection.playQueue(
                                        ListQueue(
                                            title = playlistWithSongs.first!!.playlist.name,
                                            items = visibleSongs.map { it.song.toMediaMetadata() },
                                            startIndex = index,
                                            playlistId = playlistWithSongs.first?.playlist?.browseId
                                        )
                                    )
                                },
                                dragHandleModifier = if (sortType == PlaylistSongSortType.CUSTOM && !locked && !isSearching && !inSelectMode && editable) Modifier.draggableHandle() else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background),
                            )
                        }
                    }
                }

                LazyColumnScrollbar(
                    state = lazyListState,
                )
            }
        }

        Log.v("LocalPlaylistScreen", "P_RC-2.1")
        ScrollToTopManager(navController, lazyListState)

        val insetsPadding = LocalPlayerAwareWindowInsets.current.union(WindowInsets.ime).asPaddingValues()
        AdaptiveGlassBackdropBox(
            overlay = { screenBackdrop ->
                AdaptiveTopBar(
                    titleContent = {
                        if (isSearching) {
                            TextField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = {
                                    Text(
                                        text = stringResource(R.string.search),
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.titleLarge,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    disabledIndicatorColor = Color.Transparent,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                            )
                        } else if (showTopBarTitle) {
                            Text(playlistWithSongs.first?.playlist?.name.orEmpty())
                        }
                    },
                    navController = navController,
                    backdrop = screenBackdrop,
                    scrollBehavior = scrollBehavior,
                    onBack = {
                        if (isSearching) {
                            isSearching = false
                            query = TextFieldValue()
                        } else {
                            navController.navigateUp()
                        }
                    },
                    onBackLongClick = if (!isSearching) { { navController.backToMain() } } else null,
                    actions = { isGlass, backdrop ->
                        if (!isSearching) {
                            AdaptiveTopBarIconButton(
                                isGlass = isGlass,
                                backdrop = backdrop,
                                onClick = { isSearching = true },
                            ) {
                                Icon(
                                    Icons.Rounded.Search,
                                    contentDescription = null
                                )
                            }
                        }
                    },
                )

                // 和歌曲列表共用筛选结果；按歌单条目 ID 区分重复歌曲。
                val visibleSongsByKey = remember(visibleSongs) { visibleSongs.associateBy { it.selectionKey } }
                val selectedEntries = selection.mapNotNull { visibleSongsByKey[it] }
                val allSelected = visibleSongs.isNotEmpty() && selection.size >= visibleSongs.size
                BatchSelectionTopBar(
                    visible = inSelectMode,
                    selectedCount = selection.size,
                    totalCount = visibleSongs.size,
                    onToggleSelectAll = {
                        if (allSelected) {
                            selection.clear()
                        } else {
                            selection.clear()
                            selection.addAll(visibleSongsByKey.keys)
                        }
                    },
                    onDismiss = onExitSelectionMode,
                    backdrop = screenBackdrop,
                )

                val hasSelection = selectedEntries.isNotEmpty()
                BatchSelectionBottomBar(
                    visible = inSelectMode,
                    backdrop = screenBackdrop,
                    actions = buildList {
                        if (editable) {
                            add(
                                BatchSelectionAction(
                                    icon = Icons.Outlined.Delete,
                                    label = "移出歌单",
                                    enabled = hasSelection,
                                    onClick = { showRemoveSongsDialog = true },
                                )
                            )
                        }
                        add(
                            BatchSelectionAction(
                                icon = Icons.Rounded.Add,
                                label = "添加到歌单",
                                enabled = hasSelection,
                                onClick = { showChoosePlaylistDialog = true },
                            )
                        )
                        add(
                            BatchSelectionAction(
                                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                label = "播放选中队列",
                                enabled = hasSelection,
                                onClick = {
                                    val items = selectedEntries.map { it.song.toMediaMetadata() }
                                    if (items.isNotEmpty()) {
                                        playerConnection.playQueue(
                                            ListQueue(
                                                title = "选中队列",
                                                items = items,
                                            )
                                        )
                                        onExitSelectionMode()
                                    }
                                },
                            )
                        )
                    },
                )

                if (showChoosePlaylistDialog) {
                    val distinctSongs = selectedEntries.map { it.song }.distinctBy { it.id }
                    if (distinctSongs.isEmpty()) {
                        showChoosePlaylistDialog = false
                    } else {
                        AddToPlaylistDialog(
                            navController = navController,
                            songIds = distinctSongs.map { it.id },
                            onPreAdd = {
                                distinctSongs.forEach { song ->
                                    database.insert(song.toMediaMetadata())
                                }
                                emptyList()
                            },
                            onDismiss = { showChoosePlaylistDialog = false },
                        )
                    }
                }

                if (showRemoveSongsDialog) {
                    if (selectedEntries.isEmpty()) {
                        showRemoveSongsDialog = false
                    } else {
                        DefaultDialog(
                            onDismiss = { showRemoveSongsDialog = false },
                            content = {
                                Text(
                                    text = "确定从当前歌单移出选中的 ${selectedEntries.size} 首歌曲吗？",
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(horizontal = 18.dp),
                                )
                            },
                            buttons = {
                                TextButton(onClick = { showRemoveSongsDialog = false }) {
                                    Text(text = stringResource(android.R.string.cancel))
                                }
                                TextButton(
                                    onClick = {
                                        showRemoveSongsDialog = false
                                        val entriesToRemove = selectedEntries.sortedByDescending { it.map.position }
                                        database.transaction {
                                            entriesToRemove.forEach { entry ->
                                                move(entry.map.playlistId, entry.map.position, Int.MAX_VALUE)
                                                delete(entry.map.copy(position = Int.MAX_VALUE))
                                            }
                                        }
                                        onExitSelectionMode()
                                    },
                                ) {
                                    Text(
                                        text = stringResource(android.R.string.ok),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            },
                        )
                    }
                }
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                )
            }
        ) {
            if (isLandscapeSplit && !isSearching) {
                val playlist = playlistWithSongs.first!!
                LandscapeDetailSplit(
                    insetsPadding = insetsPadding,
                    leftWeight = 0.36f,
                    leftContent = {
                        LocalPlaylistHeader(
                            playlist = playlist,
                            songs = playlistWithSongs.second,
                            onShowEditDialog = { showEditDialog = true },
                            snackbarHostState = snackbarHostState,
                            modifier = Modifier,
                            thumbnailSizeDp = 104.dp,
                        )
                    },
                    rightContent = { listPadding ->
                        playlistSongsList(listPadding)
                    },
                )
            } else {
                playlistSongsList(insetsPadding)
            }
        }
    }
}


@Composable
fun LocalPlaylistHeader(
    playlist: Playlist,
    songs: List<PlaylistSong>,
    onShowEditDialog: () -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier,
    thumbnailSizeDp: Dp = 96.dp,
) {
    Log.v("LocalPlaylistScreen", "P_H_RC-1")
    val playerConnection = LocalPlayerConnection.current ?: return
    val context = LocalContext.current
    val database = LocalDatabase.current

    val playlistLength = remember(songs) {
        songs.fastSumBy { it.song.song.duration }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            PlaylistThumbnail(
                playlist = playlist.playlist,
                thumbnails = playlist.thumbnails,
                size = thumbnailSizeDp,
                shape = RoundedCornerShape(12.dp),
                iconPadding = thumbnailSizeDp / 16,
                iconTint = LocalContentColor.current.copy(alpha = 0.8f),
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = playlist.playlist.name,
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (playlist.downloadCount > 0) {
                        Icon(
                            imageVector = Icons.Rounded.OfflinePin,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    val countText = getNSongsString(songs.size, playlist.downloadCount)
                    val durationText = makeTimeString(playlistLength * 1000L)
                    Text(
                        text = "$countText · $durationText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onShowEditDialog
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.edit_playlist),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SaltPrimaryActionButton(
                onClick = {
                    playerConnection.playQueue(
                        ListQueue(
                            title = playlist.playlist.name,
                            items = songs.map { it.song.toMediaMetadata() }.toList()
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Text("播放全部")
            }

            SaltSecondaryActionButton(
                onClick = {
                    playerConnection.playQueue(
                        ListQueue(
                            title = playlist.playlist.name,
                            items = songs.map { it.song.toMediaMetadata() },
                            startShuffled = true,
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp)
                )
                Text(stringResource(R.string.shuffle))
            }
        }
    }
}

package com.dd3boh.outertune.ui.screens.playlist

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastSumBy
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.exoplayer.offline.Download
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AlbumThumbnailSize
import com.dd3boh.outertune.constants.CONTENT_TYPE_HEADER
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.SongSortDescendingKey
import com.dd3boh.outertune.constants.SongSortType
import com.dd3boh.outertune.constants.SongSortTypeKey
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.extensions.toMediaItem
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
import com.dd3boh.outertune.ui.component.ContentEmptyState
import com.dd3boh.outertune.ui.component.FontSizeRange
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.ScrollToTopManager
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.ui.utils.getNSongsString
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.utils.getDownloadState
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.SongListEntry
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.AutoPlaylistViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class PlaylistType {
    LIKE, DOWNLOAD, OTHER
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, FlowPreview::class)
@Composable
fun AutoPlaylistScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: AutoPlaylistViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val menuState = LocalMenuState.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current ?: return

    val (sortType, onSortTypeChange) = rememberEnumPreference(SongSortTypeKey, SongSortType.CREATE_DATE)
    val (sortDescending, onSortDescendingChange) = rememberPreference(SongSortDescendingKey, true)
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)

    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
    val songs by viewModel.songs.collectAsState()

    // multiselect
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
    var searchQuery by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue())
    }
    val filteredSongs = remember(songs, searchQuery) {
        if (searchQuery.text.isEmpty()) songs
        else songs.filter { song ->
            song.song.title.contains(searchQuery.text, ignoreCase = true) || song.artists.fastAny {
                it.name.contains(searchQuery.text, ignoreCase = true)
            }
        }
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(isSearching) {
        if (isSearching) {
            focusRequester.requestFocus()
        }
    }

    LaunchedEffect(query) {
        snapshotFlow { searchQuery }.debounce { 300L }.collectLatest {
            searchQuery = query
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
    var showBatchRemoveDownloadDialog by rememberSaveable { mutableStateOf(false) }

    val playlistId = viewModel.playlistId
    val playlistType = when (playlistId) {
        "liked" -> PlaylistType.LIKE
        "downloaded" -> PlaylistType.DOWNLOAD
        else -> PlaylistType.OTHER
    }
    val playlist = PlaylistEntity(
        id = playlistId,
        name = when (playlistType) {
            PlaylistType.LIKE -> stringResource(id = R.string.liked_songs)
            PlaylistType.DOWNLOAD -> stringResource(id = R.string.downloaded_songs)
            else -> ""
        },
        browseId = when (playlistType) {
            PlaylistType.LIKE -> "LM"
            else -> null
        },
    )

    val thumbnail by viewModel.thumbnail.collectAsState()
    val mutableSongs = remember { mutableStateListOf<Song>() }

    val snackbarHostState = LocalSnackbarHostState.current
    val lazyListState = rememberLazyListState()

    val playlistLength = remember(songs) {
        songs.fastSumBy { it.song.duration }
    }
    val downloadCount = remember(songs) {
        songs.count { it.song.dateDownload != null }
    }

    val downloadUtil = LocalDownloadUtil.current
    var downloadState by remember {
        mutableIntStateOf(Download.STATE_STOPPED)
    }

    LaunchedEffect(songs) {
        mutableSongs.apply {
            clear()
            addAll(songs)
        }
        val songs = songs.filterNot { it.song.isLocal }
        if (songs.isEmpty()) return@LaunchedEffect
        downloadUtil.downloads.collect { downloads ->
            downloadState = getDownloadState(songs.map { downloads[it.id] })
        }
    }

    var showRemoveDownloadDialog by remember {
        mutableStateOf(false)
    }

    if (showRemoveDownloadDialog) {
        DefaultDialog(
            onDismiss = { showRemoveDownloadDialog = false },
            content = {
                Text(
                    text = stringResource(R.string.remove_download_playlist_confirm, playlist.name),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            },
            buttons = {
                TextButton(
                    onClick = { showRemoveDownloadDialog = false }
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }

                TextButton(
                    onClick = {
                        showRemoveDownloadDialog = false
                        database.transaction {
                            clearPlaylist(playlist.id)
                        }

                        songs.forEach { song ->
                            downloadUtil.delete(song.song.id)
                        }
                    }
                ) {
                    Text(text = stringResource(android.R.string.ok))
                }
            }
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize(),
    ) {
        val isLandscapeSplit = isLandscapeTwoPane() && songs.isNotEmpty() && !isSearching
        val showTopBarTitle by remember {
            derivedStateOf {
                isLandscapeSplit || lazyListState.firstVisibleItemIndex > 0
            }
        }

        val autoHeaderBlock: @Composable (androidx.compose.ui.unit.Dp) -> Unit = { thumbSize ->
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .size(thumbSize)
                            .background(
                                MaterialTheme.colorScheme.surfaceColorAtElevation(6.dp),
                                shape = RoundedCornerShape(12.dp)
                            )
                    ) {
                        Icon(
                            imageVector = thumbnail,
                            contentDescription = null,
                            tint = LocalContentColor.current.copy(alpha = 0.8f),
                            modifier = Modifier
                                .size(thumbSize / 2 + 8.dp)
                                .align(Alignment.Center)
                        )
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = playlist.name,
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
                            if (playlistType == PlaylistType.LIKE && downloadCount > 0) {
                                Icon(
                                    imageVector = Icons.Rounded.OfflinePin,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            val countText = if (playlistType == PlaylistType.LIKE && downloadCount > 0) {
                                getNSongsString(songs.size, downloadCount)
                            } else {
                                getNSongsString(songs.size)
                            }
                            val metaText = if (songs.isNotEmpty()) {
                                "$countText · ${makeTimeString(playlistLength * 1000L)}"
                            } else {
                                countText
                            }
                            Text(
                                text = metaText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (songs.isNotEmpty()) {
                                if (songs.any { com.dd3boh.outertune.source.SourceCapabilities.canDownload(it.song.source, it.song.isLocal) }) when (downloadState) {
                                    Download.STATE_COMPLETED -> {
                                        IconButton(
                                            onClick = {
                                                showRemoveDownloadDialog = true
                                            }
                                        ) {
                                            Icon(
                                                Icons.Rounded.OfflinePin,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }

                                    Download.STATE_DOWNLOADING -> {
                                        IconButton(
                                            onClick = {
                                                songs.forEach { song ->
                                                    downloadUtil.delete(song.song.id)
                                                }
                                            }
                                        ) {
                                            CircularProgressIndicator(
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    else -> Unit
                                }

                                IconButton(
                                    onClick = {
                                        playerConnection.enqueueEnd(
                                            items = songs.map { it.toMediaItem() }
                                        )
                                    }
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (songs.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SaltPrimaryActionButton(
                            onClick = {
                                playerConnection.playQueue(
                                    ListQueue(
                                        title = playlist.name,
                                        items = songs.map { it.toMediaMetadata() },
                                        playlistId = playlist.browseId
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
                                        title = playlist.name,
                                        items = songs.map { it.toMediaMetadata() },
                                        startShuffled = true,
                                        playlistId = playlist.browseId
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Rounded.Shuffle,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(stringResource(R.string.shuffle))
                        }
                    }
                }
            }
        }

        val autoSongsList: @Composable (PaddingValues, Boolean) -> Unit = { listPadding, includeHeader ->
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = lazyListState,
                    contentPadding = listPadding,
                    modifier = Modifier.padding(
                        top = if (inSelectMode) 52.dp else 0.dp,
                        bottom = if (inSelectMode) 84.dp else 0.dp,
                    )
                ) {
                    if (includeHeader) {
                        item {
                            autoHeaderBlock(96.dp)
                        }
                    }

                    if (songs.isNotEmpty()) {
                        stickyHeader(
                            key = "header",
                            contentType = CONTENT_TYPE_HEADER
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Text(
                                    text = pluralStringResource(R.plurals.n_song, songs.size, songs.size),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!inSelectMode && !isSearching) {
                                    BatchSelectionTriggerIconButton(onClick = { inSelectMode = true })
                                }
                            }
                        }
                    } else {
                        item {
                            when (playlistType) {
                                PlaylistType.LIKE -> ContentEmptyState(
                                    icon = Icons.Rounded.Favorite,
                                    title = stringResource(R.string.library_liked_empty),
                                    hint = stringResource(R.string.library_liked_empty_hint),
                                )
                                PlaylistType.DOWNLOAD -> ContentEmptyState(
                                    icon = Icons.Rounded.CloudDownload,
                                    title = stringResource(R.string.library_downloaded_empty),
                                    hint = stringResource(R.string.library_downloaded_empty_hint),
                                )
                                PlaylistType.OTHER -> EmptyPlaceholder(
                                    icon = Icons.Rounded.MusicNote,
                                    text = stringResource(R.string.playlist_is_empty),
                                )
                            }
                        }
                    }

                    val thumbnailSize = (ListThumbnailSize.value * density.density).roundToInt()
                    itemsIndexed(
                        items = if (isSearching) filteredSongs else mutableSongs,
                        key = { _, song -> song.id }
                    ) { index, song ->
                        SongListItem(
                            song = song,
                            navController = navController,
                            snackbarHostState = snackbarHostState,

                            isActive = song.song.id == mediaMetadata?.id,
                            isPlaying = isPlaying,
                            onSelectedChange = {
                                inSelectMode = true
                                if (it) {
                                    selection.add(song.id)
                                } else {
                                    selection.remove(song.id)
                                }
                            },
                            inSelectMode = inSelectMode,
                            isSelected = selection.contains(song.id),
                            useCircleSelection = true,
                            swipeEnabled = swipeEnabled,

                            showLikedIcon = playlistType != PlaylistType.LIKE,
                            showDownloadIcon = playlistType != PlaylistType.DOWNLOAD,

                            thumbnailSize = thumbnailSize,
                            onPlay = {
                                val queueSongs = if (isSearching) filteredSongs else mutableSongs
                                AppLogManager.crashTrail.play(SongListEntry.AUTO_PLAYLIST, queueSongs.size, index)
                                playerConnection.playQueue(
                                    ListQueue(
                                        title = playlist.name,
                                        items = queueSongs.map { it.toMediaMetadata() },
                                        startIndex = index,
                                        playlistId = playlist.browseId
                                    )
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background),
                        )
                    }
                }
                LazyColumnScrollbar(
                    state = lazyListState,
                )
            }
        }

        ScrollToTopManager(navController, lazyListState)
        val insetsPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues()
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
                            Text(playlist.name)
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

                val visibleSongs = if (isSearching) filteredSongs else mutableSongs
                val visibleById by remember(visibleSongs) {
                    derivedStateOf { visibleSongs.associateBy { it.id } }
                }
                val selectedSongs = selection.mapNotNull { visibleById[it] }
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
                            selection.addAll(visibleSongs.map { it.id })
                        }
                    },
                    onDismiss = onExitSelectionMode,
                    backdrop = screenBackdrop,
                )

                val hasSelection = selectedSongs.isNotEmpty()
                BatchSelectionBottomBar(
                    visible = inSelectMode,
                    backdrop = screenBackdrop,
                    actions = buildList {
                        if (playlistType == PlaylistType.DOWNLOAD) {
                            add(
                                BatchSelectionAction(
                                    icon = Icons.Outlined.Delete,
                                    label = "删除",
                                    enabled = hasSelection,
                                    onClick = { showBatchRemoveDownloadDialog = true },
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
                                    val items = selectedSongs.map { it.toMediaMetadata() }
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
                    val songIds = selectedSongs.map { it.id }
                    if (songIds.isEmpty()) {
                        showChoosePlaylistDialog = false
                    } else {
                        AddToPlaylistDialog(
                            navController = navController,
                            songIds = songIds,
                            onPreAdd = {
                                selectedSongs.forEach { song ->
                                    database.insert(song.toMediaMetadata())
                                }
                                emptyList()
                            },
                            onDismiss = { showChoosePlaylistDialog = false },
                        )
                    }
                }

                if (showBatchRemoveDownloadDialog) {
                    if (selectedSongs.isEmpty()) {
                        showBatchRemoveDownloadDialog = false
                    } else {
                        DefaultDialog(
                            onDismiss = { showBatchRemoveDownloadDialog = false },
                            content = {
                                Text(
                                    text = "确定删除选中的 ${selectedSongs.size} 首已下载歌曲的离线文件吗？",
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(horizontal = 18.dp),
                                )
                            },
                            buttons = {
                                TextButton(onClick = { showBatchRemoveDownloadDialog = false }) {
                                    Text(text = stringResource(android.R.string.cancel))
                                }
                                TextButton(
                                    onClick = {
                                        showBatchRemoveDownloadDialog = false
                                        selectedSongs.forEach { song ->
                                            downloadUtil.delete(song.id)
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
                        .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
                        .align(Alignment.BottomCenter)
                )
            }
        ) {
            if (isLandscapeSplit) {
                LandscapeDetailSplit(
                    insetsPadding = insetsPadding,
                    leftWeight = 0.36f,
                    leftContent = {
                        autoHeaderBlock(104.dp)
                    },
                    rightContent = { listPadding ->
                        autoSongsList(listPadding, false)
                    },
                )
            } else {
                autoSongsList(insetsPadding, true)
            }
        }
    }
}

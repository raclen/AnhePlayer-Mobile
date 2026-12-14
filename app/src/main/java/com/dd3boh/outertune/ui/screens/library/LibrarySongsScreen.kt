package com.dd3boh.outertune.ui.screens.library

import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachReversed
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.MainActivity
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.CONTENT_TYPE_HEADER
import com.dd3boh.outertune.constants.CONTENT_TYPE_SONG
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.LocalLibraryEnableKey
import com.dd3boh.outertune.constants.SongFilter
import com.dd3boh.outertune.constants.SongFilterKey
import com.dd3boh.outertune.constants.SongSortDescendingKey
import com.dd3boh.outertune.constants.SongSortType
import com.dd3boh.outertune.constants.SongSortTypeKey
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.ui.theme.LocalLiquidGlassEnabled
import com.dd3boh.outertune.ui.theme.SaltListHeaderCard
import com.dd3boh.outertune.ui.theme.liquidGlassBackdrop
import com.dd3boh.outertune.ui.theme.rememberLiquidGlassBackdropState
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.ContentEmptyState
import com.dd3boh.outertune.ui.component.FloatingFooter
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.LiquidGlassIconButton
import com.dd3boh.outertune.ui.component.LiquidGlassPill
import com.dd3boh.outertune.ui.component.ScrollToTopManager
import com.dd3boh.outertune.ui.component.SelectHeader
import com.dd3boh.outertune.ui.component.SortHeader
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.menu.ActionDropdown
import com.dd3boh.outertune.ui.menu.DropdownItem
import com.dd3boh.outertune.ui.utils.MEDIA_PERMISSION_LEVEL
import com.dd3boh.outertune.ui.utils.adaptiveListColumns
import com.dd3boh.outertune.ui.utils.itemsInGridRows
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.SongListEntry
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.utils.scanners.LocalMediaScanner
import com.dd3boh.outertune.viewmodels.LibrarySongsViewModel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibrarySongsScreen(
    navController: NavController,
    viewModel: LibrarySongsViewModel = hiltViewModel(),
    libraryFilterContent: @Composable (() -> Unit)? = null
) {
    Log.v("LibrarySongsScreen", "S_RC-1")
    val context = LocalContext.current
    val activity = context as? MainActivity
    val density = LocalDensity.current
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val snackbarHostState = LocalSnackbarHostState.current

    var filter by rememberEnumPreference(SongFilterKey, SongFilter.LIBRARY)
    val localLibEnable by rememberPreference(LocalLibraryEnableKey, defaultValue = true)
    val (sortType, onSortTypeChange) = rememberEnumPreference(SongSortTypeKey, SongSortType.CREATE_DATE)
    val (sortDescending, onSortDescendingChange) = rememberPreference(SongSortDescendingKey, true)
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)

    val songs by viewModel.allSongs.collectAsState()
    val scannerState by LocalMediaScanner.scannerState.collectAsState()
    val browsingLocal = filter == SongFilter.LIBRARY || filter == SongFilter.RECENT
    val hasPermission = activity?.hasAudioPermission
        ?: (context.checkSelfPermission(MEDIA_PERMISSION_LEVEL) == PackageManager.PERMISSION_GRANTED)
    val needsPermission = browsingLocal && localLibEnable && !hasPermission
    val checkingMedia = browsingLocal && localLibEnable && hasPermission &&
        (activity?.isCheckingLocalMedia == true || scannerState > 0)
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()

    val lazyListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val screenBackdrop = rememberLiquidGlassBackdropState()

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
    if (inSelectMode) {
        BackHandler(onBack = onExitSelectionMode)
    }

    LaunchedEffect(songs) {
        selection.fastForEachReversed { songId ->
            if (songs?.find { it.id == songId } == null) {
                selection.remove(songId)
            }
        }
    }

    val sortTypeLabelRes: (SongSortType) -> Int = { type ->
        when (type) {
            SongSortType.CREATE_DATE -> if (filter == SongFilter.LIKED) R.string.sort_by_like_date else R.string.sort_by_create_date
            SongSortType.MODIFIED_DATE -> R.string.sort_by_date_modified
            SongSortType.RELEASE_DATE -> R.string.sort_by_date_released
            SongSortType.NAME -> R.string.sort_by_name
            SongSortType.ARTIST -> R.string.sort_by_artist
            SongSortType.PLAY_COUNT -> R.string.sort_by_play_count
        }
    }

    val songDropdownActions = listOfNotNull(
        DropdownItem(
            title = stringResource(R.string.library_filter),
            leadingIcon = { Icon(Icons.Rounded.FilterAlt, null) },
            action = {},
            secondaryDropdown = listOf(
                DropdownItem(
                    title = stringResource(R.string.filter_liked),
                    leadingIcon = null,
                    action = { filter = SongFilter.LIKED }
                ),
                DropdownItem(
                    title = stringResource(R.string.filter_library),
                    leadingIcon = null,
                    action = { filter = SongFilter.LIBRARY }
                ),
                DropdownItem(
                    title = stringResource(R.string.filter_downloaded),
                    leadingIcon = null,
                    action = { filter = SongFilter.DOWNLOADED }
                ),
                DropdownItem(
                    title = stringResource(R.string.filter_recently_played),
                    leadingIcon = null,
                    action = { navController.navigate("history") }
                ),
            )
        ),
        if (songs.isNullOrEmpty()) null else DropdownItem(
            title = stringResource(R.string.queue_all_songs),
            leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
            action = {
                val items = songs.orEmpty().map { it.toMediaMetadata() }
                if (items.isNotEmpty()) {
                    playerConnection.playQueue(
                        ListQueue(
                            title = context.getString(R.string.queue_all_songs),
                            items = items,
                            startShuffled = false,
                        )
                    )
                }
            }
        ),
        if (songs.isNullOrEmpty()) null else DropdownItem(
            title = stringResource(R.string.shuffle),
            leadingIcon = { Icon(Icons.Rounded.Shuffle, null) },
            action = {
                val items = songs.orEmpty().map { it.toMediaMetadata() }
                if (items.isNotEmpty()) {
                    playerConnection.playQueue(
                        ListQueue(
                            title = context.getString(R.string.queue_all_songs),
                            items = items,
                            startShuffled = true,
                        )
                    )
                }
            }
        ),
    )

    val headerContent = @Composable {
        SaltListHeaderCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                if (!songs.isNullOrEmpty()) SortHeader(
                    sortType = sortType,
                    sortDescending = sortDescending,
                    onSortTypeChange = onSortTypeChange,
                    onSortDescendingChange = onSortDescendingChange,
                    sortTypeText = sortTypeLabelRes,
                )

                Spacer(Modifier.weight(1f))

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    songs?.let { songs ->
                        if (songs.isNotEmpty()) {
                            Text(
                                text = pluralStringResource(R.plurals.n_song, songs.size, songs.size),
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        ActionDropdown(actions = songDropdownActions)
                    }
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize(),
    ) {
        val columns = adaptiveListColumns()
        val emptyHeight = (maxHeight * 0.64f).coerceAtMost(360.dp)
        val layoutDirection = LocalLayoutDirection.current
        val baseInsets = LocalPlayerAwareWindowInsets.current.asPaddingValues()
        val showFloatingGlassControls = liquidGlassEnabled && !songs.isNullOrEmpty() && !inSelectMode
        val listContentPadding = PaddingValues(
            start = baseInsets.calculateStartPadding(layoutDirection),
            end = baseInsets.calculateEndPadding(layoutDirection),
            top = baseInsets.calculateTopPadding() + if (showFloatingGlassControls) 52.dp else 0.dp,
            bottom = baseInsets.calculateBottomPadding() + if (inSelectMode) 64.dp else 0.dp,
        )

        ScrollToTopManager(navController, lazyListState)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassBackdrop(screenBackdrop, enabled = liquidGlassEnabled)
                .background(MaterialTheme.colorScheme.background)
        ) {
            LazyColumn(
                state = lazyListState,
                contentPadding = listContentPadding,
                modifier = Modifier.fillMaxSize(),
            ) {
                item(
                    key = "filter",
                    contentType = CONTENT_TYPE_HEADER
                ) {
                    Column(
                        modifier = if (libraryFilterContent != null || (needsPermission && !songs.isNullOrEmpty())) {
                            Modifier.background(MaterialTheme.colorScheme.background)
                        } else {
                            Modifier
                        }
                    ) {
                        if (needsPermission && !songs.isNullOrEmpty()) {
                            TextButton(
                                onClick = { activity?.permissionLauncher?.launch(MEDIA_PERMISSION_LEVEL) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(R.string.missing_media_permission_warning),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        libraryFilterContent?.invoke()
                    }
                }

                if (!liquidGlassEnabled) {
                    item(
                        key = "header",
                        contentType = CONTENT_TYPE_HEADER
                    ) {
                        headerContent()
                    }
                }

                if (songs.isNullOrEmpty()) {
                    item(key = "library_empty") {
                        when {
                            needsPermission -> ContentEmptyState(
                                icon = Icons.Rounded.MusicNote,
                                title = stringResource(R.string.library_audio_permission_missing),
                                hint = stringResource(R.string.library_permission_empty_hint),
                                actionLabel = stringResource(R.string.library_allow_audio_access),
                                onAction = { activity?.permissionLauncher?.launch(MEDIA_PERMISSION_LEVEL) },
                                modifier = Modifier.heightIn(min = emptyHeight),
                            )
                            checkingMedia || songs == null -> Box(
                                Modifier.fillMaxWidth().heightIn(min = emptyHeight),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(Modifier.padding(bottom = 12.dp))
                                    if (checkingMedia) Text(stringResource(R.string.library_scanning))
                                }
                            }
                            else -> {
                                val (title, hint) = when (filter) {
                                    SongFilter.LIKED -> R.string.library_liked_empty to R.string.library_liked_empty_hint
                                    SongFilter.DOWNLOADED -> R.string.library_downloaded_empty to R.string.library_downloaded_empty_hint
                                    else -> R.string.library_empty_title to R.string.library_empty_hint
                                }
                                ContentEmptyState(
                                    icon = Icons.Rounded.MusicNote,
                                    title = stringResource(title),
                                    hint = stringResource(hint),
                                    actionLabel = if (browsingLocal) stringResource(R.string.grp_local_media) else null,
                                    onAction = { navController.navigate("settings/local") },
                                    modifier = Modifier.heightIn(min = emptyHeight),
                                )
                            }
                        }
                    }
                }

                songs?.let { songs ->
                    val thumbnailSize = (ListThumbnailSize.value * density.density).roundToInt()
                    itemsInGridRows(
                        items = songs,
                        columns = columns,
                        key = { _, item -> item.id },
                        contentType = { _, _ -> CONTENT_TYPE_SONG },
                        horizontalSpacing = 10.dp,
                    ) { index, song ->
                        SongListItem(
                            song = song,
                            navController = navController,
                            snackbarHostState = snackbarHostState,

                            isActive = song.song.id == mediaMetadata?.id,
                            isPlaying = isPlaying,
                            inSelectMode = inSelectMode,
                            isSelected = selection.contains(song.id),
                            onSelectedChange = {
                                inSelectMode = true
                                if (it) {
                                    selection.add(song.id)
                                } else {
                                    selection.remove(song.id)
                                }
                            },
                            swipeEnabled = swipeEnabled,

                            thumbnailSize = thumbnailSize,
                            onPlay = {
                                AppLogManager.crashTrail.play(SongListEntry.LIBRARY, songs.size, index)
                                playerConnection.playQueue(
                                    ListQueue(
                                        title = context.getString(R.string.queue_all_songs),
                                        items = songs.map { it.toMediaMetadata() },
                                        startIndex = index
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            LazyColumnScrollbar(
                state = lazyListState,
            )
        }

        // 流光玻璃顶部悬浮胶囊（左侧随机总曲数，右侧排序与筛选/更多菜单）
        AnimatedVisibility(
            visible = showFloatingGlassControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 14.dp, vertical = 4.dp),
        ) {
            val currentSongs = songs.orEmpty()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                LiquidGlassPill(
                    backdrop = screenBackdrop,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            if (currentSongs.isNotEmpty()) {
                                playerConnection.playQueue(
                                    ListQueue(
                                        title = context.getString(R.string.queue_all_songs),
                                        items = currentSongs.map { it.toMediaMetadata() },
                                        startShuffled = true,
                                    )
                                )
                            }
                        },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = stringResource(R.string.shuffle),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${currentSongs.size}",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }

                LiquidGlassPill(backdrop = screenBackdrop) {
                    SortHeader(
                        sortType = sortType,
                        sortDescending = sortDescending,
                        onSortTypeChange = onSortTypeChange,
                        onSortDescendingChange = onSortDescendingChange,
                        sortTypeText = sortTypeLabelRes,
                        compactIconMode = true,
                    )
                    Spacer(Modifier.width(4.dp))
                    ActionDropdown(
                        actions = songDropdownActions,
                        extraContent = {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.List,
                                    contentDescription = stringResource(R.string.library_filter),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                    )
                }
            }
        }

        // 流光玻璃右下角「定位当前播放歌曲」浮标
        val activeSongIndex = remember(songs, mediaMetadata?.id) {
            val activeId = mediaMetadata?.id ?: return@remember -1
            songs?.indexOfFirst { it.song.id == activeId } ?: -1
        }
        AnimatedVisibility(
            visible = showFloatingGlassControls && activeSongIndex >= 0,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            exit = fadeOut() + scaleOut(targetScale = 0.85f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom + WindowInsetsSides.End))
                .padding(end = 16.dp, bottom = 14.dp),
        ) {
            LiquidGlassIconButton(
                onClick = {
                    val headerOffset = 1 // "filter" item
                    val targetRowIndex = if (columns <= 1) activeSongIndex else activeSongIndex / columns
                    coroutineScope.launch {
                        lazyListState.animateScrollToItem(headerOffset + targetRowIndex)
                    }
                },
                backdrop = screenBackdrop,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = "定位到当前播放",
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        FloatingFooter(visible = inSelectMode && songs != null) {
            val s: List<Song> = (songs as Iterable<Song>).toList()
            SelectHeader(
                navController = navController,
                selectedItems = selection.mapNotNull { songId ->
                    s.find { it.id == songId }
                }.map { it.toMediaMetadata() },
                totalItemCount = s.size,
                onSelectAll = {
                    selection.clear()
                    selection.addAll(s.map { it.id })
                },
                onDeselectAll = { selection.clear() },
                menuState = menuState,
                onDismiss = onExitSelectionMode
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
                .align(Alignment.BottomCenter)
        )
    }
}

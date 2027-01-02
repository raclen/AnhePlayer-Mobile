package com.dd3boh.outertune.ui.screens.library

import android.content.pm.PackageManager
import android.util.Log
import android.widget.Toast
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachReversed
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.MainActivity
import com.dd3boh.outertune.ManualLocalRefreshStatus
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
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.BatchSelectionAction
import com.dd3boh.outertune.ui.component.BatchSelectionBottomBar
import com.dd3boh.outertune.ui.component.BatchSelectionTopBar
import com.dd3boh.outertune.ui.component.BatchSelectionTriggerIconButton
import com.dd3boh.outertune.ui.component.ContentEmptyState
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.LiquidGlassIconButton
import com.dd3boh.outertune.ui.component.LiquidGlassPill
import com.dd3boh.outertune.ui.component.ScrollToTopManager
import com.dd3boh.outertune.ui.component.SortHeader
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.LocalLiquidGlassEnabled
import com.dd3boh.outertune.ui.theme.SaltListHeaderCard
import com.dd3boh.outertune.ui.theme.liquidGlassBackdrop
import com.dd3boh.outertune.ui.theme.rememberLiquidGlassBackdropState
import com.dd3boh.outertune.ui.utils.DeleteLocalSongsConfirmDialog
import com.dd3boh.outertune.ui.utils.MEDIA_PERMISSION_LEVEL
import com.dd3boh.outertune.ui.utils.adaptiveListColumns
import com.dd3boh.outertune.ui.utils.itemsInGridRows
import com.dd3boh.outertune.ui.utils.rememberLocalMediaDeleter
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.LocalSongDeleteTarget
import com.dd3boh.outertune.utils.SongListEntry
import com.dd3boh.outertune.utils.hideSongs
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
    scrollBehavior: TopAppBarScrollBehavior? = null,
    viewModel: LibrarySongsViewModel = hiltViewModel(),
    libraryFilterContent: @Composable (() -> Unit)? = null
) {
    Log.v("LibrarySongsScreen", "S_RC-1")
    val context = LocalContext.current
    val activity = context as? MainActivity
    val density = LocalDensity.current
    val database = LocalDatabase.current
    val downloadUtil = LocalDownloadUtil.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val snackbarHostState = LocalSnackbarHostState.current

    val filter by rememberEnumPreference(SongFilterKey, SongFilter.LIBRARY)
    val localLibEnable by rememberPreference(LocalLibraryEnableKey, defaultValue = true)
    val (sortType, onSortTypeChange) = rememberEnumPreference(SongSortTypeKey, SongSortType.CREATE_DATE)
    val (sortDescending, onSortDescendingChange) = rememberPreference(SongSortDescendingKey, true)
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)

    val songs by viewModel.allSongs.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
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
    val pullState = rememberPullToRefreshState()
    val coroutineScope = rememberCoroutineScope()
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val screenBackdrop = rememberLiquidGlassBackdropState()

    LaunchedEffect(viewModel) {
        viewModel.refreshResults.collect { result ->
            when (result.status) {
                ManualLocalRefreshStatus.COMPLETED -> {
                    val message = if (result.scannedLocalMedia) {
                        context.getString(R.string.scanner_auto_end)
                    } else {
                        "下载歌曲刷新完成！"
                    }
                    snackbarHostState.showSnackbar(
                        message = message,
                        withDismissAction = true,
                        duration = SnackbarDuration.Short,
                    )
                }
                ManualLocalRefreshStatus.MISSING_PERMISSION -> {
                    if (activity != null) {
                        activity.permissionLauncher.launch(MEDIA_PERMISSION_LEVEL)
                    } else {
                        snackbarHostState.showSnackbar(
                            message = context.getString(R.string.scanner_missing_storage_perm),
                            withDismissAction = true,
                            duration = SnackbarDuration.Short,
                        )
                    }
                }
                ManualLocalRefreshStatus.FAILED -> {
                    val reason = result.errorMessage?.takeIf { it.isNotBlank() } ?: "未知错误"
                    snackbarHostState.showSnackbar(
                        message = "${context.getString(R.string.scanner_scan_fail)}: $reason",
                        withDismissAction = true,
                        duration = SnackbarDuration.Short,
                    )
                }
            }
        }
    }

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

    var showChoosePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteConfirmDialog by rememberSaveable { mutableStateOf(false) }
    val localDeleter = rememberLocalMediaDeleter { deletedCount ->
        if (deletedCount > 0) {
            onExitSelectionMode()
        }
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
                            BatchSelectionTriggerIconButton(onClick = { inSelectMode = true })
                        }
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
        val showSelectionControls = inSelectMode && songs != null
        val currentSongs = songs.orEmpty()
        val songsById = remember(currentSongs) { currentSongs.associateBy { it.id } }
        val selectedSongs = selection.mapNotNull { songsById[it] }
        val listTopPadding = baseInsets.calculateTopPadding() + if (showFloatingGlassControls || showSelectionControls) 52.dp else 0.dp
        val listContentPadding = PaddingValues(
            start = baseInsets.calculateStartPadding(layoutDirection),
            end = baseInsets.calculateEndPadding(layoutDirection),
            top = listTopPadding,
            bottom = baseInsets.calculateBottomPadding() + if (showSelectionControls) 84.dp else 0.dp,
        )

        ScrollToTopManager(navController, lazyListState)
        val bar = scrollBehavior?.state
        // 列表回到顶部后，若顶栏仍处于收起状态，先把剩余下拉量交给顶栏展开再触发刷新。
        val revealBar = remember(bar, lazyListState) {
            if (bar == null) null else object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || available.y <= 0f ||
                        lazyListState.canScrollBackward || bar.heightOffset >= 0f
                    ) return Offset.Zero
                    val delta = minOf(available.y, -bar.heightOffset)
                    bar.heightOffset += delta
                    return Offset(0f, delta)
                }
            }
        }
        val triggerRefresh = {
            if (needsPermission) {
                if (activity != null) {
                    activity.permissionLauncher.launch(MEDIA_PERMISSION_LEVEL)
                } else {
                    Toast.makeText(context, context.getString(R.string.scanner_missing_storage_perm), Toast.LENGTH_SHORT).show()
                }
            } else {
                viewModel.refreshLocalSongs(includeLocalMedia = browsingLocal)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pullToRefresh(
                    state = pullState,
                    isRefreshing = isRefreshing,
                    enabled = !inSelectMode,
                    onRefresh = {
                        val barExpanded = bar == null || bar.heightOffset >= 0f
                        if (!lazyListState.canScrollBackward && barExpanded) {
                            triggerRefresh()
                        }
                    },
                )
                .then(if (revealBar != null) Modifier.nestedScroll(revealBar) else Modifier)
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

                if (!liquidGlassEnabled && !inSelectMode) {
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
                            checkingMedia || isRefreshing || songs == null -> Box(
                                Modifier.fillMaxWidth().heightIn(min = emptyHeight),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(Modifier.padding(bottom = 12.dp))
                                    if (checkingMedia || isRefreshing) Text(stringResource(R.string.library_scanning))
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
                            showDownloadIcon = filter == SongFilter.LIKED,

                            isActive = song.song.id == mediaMetadata?.id,
                            isPlaying = isPlaying,
                            inSelectMode = inSelectMode,
                            isSelected = selection.contains(song.id),
                            onSelectedChange = {
                                inSelectMode = true
                                if (it) {
                                    if (!selection.contains(song.id)) {
                                        selection.add(song.id)
                                    }
                                } else {
                                    selection.remove(song.id)
                                }
                            },
                            swipeEnabled = swipeEnabled,
                            useCircleSelection = true,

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

        if (!inSelectMode) {
            val indicatorModifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = listTopPadding)
            if (isRefreshing && currentSongs.isNotEmpty()) {
                Surface(
                    modifier = indicatorModifier.padding(top = 4.dp),
                    shape = CircleShape,
                    color = AppStyle.surfaces.popupBackground,
                    border = AppStyle.hairlineBorder,
                    shadowElevation = 4.dp,
                    tonalElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("正在刷新", style = MaterialTheme.typography.labelMedium)
                    }
                }
            } else if (!isRefreshing) {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = false,
                    modifier = indicatorModifier,
                )
            }
        }

        // 流光玻璃顶部悬浮胶囊（左侧随机总曲数，右侧排序与批量选中按钮）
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
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                inSelectMode = true
                            }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.List,
                            contentDescription = "批量选中",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // 批量选中顶部操作栏：全选 | 已选中 X 项 | 退出
        val allSelected = currentSongs.isNotEmpty() && selection.size >= currentSongs.size
        BatchSelectionTopBar(
            visible = showSelectionControls,
            selectedCount = selection.size,
            totalCount = currentSongs.size,
            onToggleSelectAll = {
                if (allSelected) {
                    selection.clear()
                } else {
                    selection.clear()
                    selection.addAll(currentSongs.map { it.id })
                }
            },
            onDismiss = onExitSelectionMode,
            backdrop = screenBackdrop,
        )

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

        // 批量选中底部悬浮操作栏（位于迷你播放器上方）：永久删除 | 隐藏 | 添加到歌单 | 播放选中队列
        val hasSelection = selectedSongs.isNotEmpty()
        BatchSelectionBottomBar(
            visible = showSelectionControls,
            backdrop = screenBackdrop,
            actions = listOf(
                BatchSelectionAction(
                    icon = Icons.Outlined.Delete,
                    label = "永久删除",
                    enabled = hasSelection && !localDeleter.isBusy,
                    onClick = { showDeleteConfirmDialog = true },
                ),
                BatchSelectionAction(
                    icon = Icons.Outlined.VisibilityOff,
                    label = "隐藏",
                    enabled = hasSelection,
                    onClick = {
                        val targets = selectedSongs.toList()
                        if (targets.isNotEmpty()) {
                            coroutineScope.launch {
                                context.hideSongs(targets)
                                onExitSelectionMode()
                                Toast.makeText(
                                    context,
                                    "已隐藏 ${targets.size} 首歌曲，可在「设置 → 本地媒体」恢复",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                ),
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
                            database.insert(song.toMediaMetadata())
                        }
                        emptyList()
                    },
                    onDismiss = { showChoosePlaylistDialog = false },
                )
            }
        }

        if (showDeleteConfirmDialog) {
            val localTargets = selectedSongs.filter { it.song.isLocal }
            val nonLocalSongs = selectedSongs.filterNot { it.song.isLocal }
            when {
                selectedSongs.isEmpty() -> {
                    showDeleteConfirmDialog = false
                }
                localTargets.isNotEmpty() -> {
                    DeleteLocalSongsConfirmDialog(
                        songTitles = localTargets.map { it.song.title },
                        isDeleting = localDeleter.isBusy,
                        onConfirm = {
                            showDeleteConfirmDialog = false
                            if (nonLocalSongs.isNotEmpty()) {
                                database.query {
                                    nonLocalSongs.forEach { song ->
                                        downloadUtil.delete(song.id)
                                        toggleInLibrary(song.id, null)
                                    }
                                }
                            }
                            localDeleter.delete(
                                localTargets.map { song ->
                                    LocalSongDeleteTarget(
                                        songId = song.id,
                                        title = song.song.title,
                                        localPath = song.song.localPath,
                                    )
                                }
                            )
                        },
                        onDismiss = { showDeleteConfirmDialog = false },
                    )
                }
                else -> {
                    DefaultDialog(
                        onDismiss = { showDeleteConfirmDialog = false },
                        content = {
                            Text(
                                text = "确定移除选中的 ${nonLocalSongs.size} 首歌曲吗？",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(horizontal = 18.dp),
                            )
                        },
                        buttons = {
                            TextButton(onClick = { showDeleteConfirmDialog = false }) {
                                Text(text = stringResource(android.R.string.cancel))
                            }
                            TextButton(
                                onClick = {
                                    showDeleteConfirmDialog = false
                                    database.query {
                                        nonLocalSongs.forEach { song ->
                                            downloadUtil.delete(song.id)
                                            toggleInLibrary(song.id, null)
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
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
                .align(Alignment.BottomCenter)
        )
    }
}

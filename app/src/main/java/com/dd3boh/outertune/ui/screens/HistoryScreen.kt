package com.dd3boh.outertune.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastForEachReversed
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.db.entities.EventWithSong
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.AdaptiveGlassBackdropBox
import com.dd3boh.outertune.ui.component.AdaptiveTopBar
import com.dd3boh.outertune.ui.component.AdaptiveTopBarIconButton
import com.dd3boh.outertune.ui.component.BatchSelectionAction
import com.dd3boh.outertune.ui.component.BatchSelectionBottomBar
import com.dd3boh.outertune.ui.component.BatchSelectionTopBar
import com.dd3boh.outertune.ui.component.BatchSelectionTriggerIconButton
import com.dd3boh.outertune.ui.component.ContentEmptyState
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.NavigationTitle
import com.dd3boh.outertune.ui.component.ScrollToTopManager
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.utils.adaptiveListColumns
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.ui.utils.itemsInGridRows
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.DateAgo
import com.dd3boh.outertune.viewmodels.HistoryViewModel
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

const val HISTORY_SEARCH_REQUESTED = "historySearchRequested"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(
    navController: NavController,
    showTopBar: Boolean = true,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val database = LocalDatabase.current
    val density = LocalDensity.current
    val context = LocalContext.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()

    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)

    val snackbarHostState = LocalSnackbarHostState.current

    var isSearching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue())
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val closeSearch = {
        keyboardController?.hide()
        isSearching = false
        query = TextFieldValue()
        searchQuery = ""
    }
    if (isSearching) {
        BackHandler(onBack = closeSearch)
    }

    val backStackEntry = remember(navController) { navController.getBackStackEntry("history") }
    val searchRequested by backStackEntry.savedStateHandle
        .getStateFlow(HISTORY_SEARCH_REQUESTED, false).collectAsState()
    LaunchedEffect(searchRequested) {
        if (searchRequested) {
            isSearching = true
            backStackEntry.savedStateHandle[HISTORY_SEARCH_REQUESTED] = false
        }
    }

    LaunchedEffect(query.text) {
        if (query.text.isNotBlank()) delay(300)
        searchQuery = query.text.trim()
    }

    var inSelectMode by rememberSaveable { mutableStateOf(false) }
    val selection = rememberSaveable(
        saver = listSaver<MutableList<Long>, Long>(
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
    var showDeleteHistoryDialog by rememberSaveable { mutableStateOf(false) }

    fun dateAgoToString(dateAgo: DateAgo): String {
        return when (dateAgo) {
            DateAgo.Today -> context.getString(R.string.today)
            DateAgo.Yesterday -> context.getString(R.string.yesterday)
            DateAgo.ThisWeek -> context.getString(R.string.this_week)
            DateAgo.LastWeek -> context.getString(R.string.last_week)
            is DateAgo.Other -> dateAgo.date.format(DateTimeFormatter.ofPattern("yyyy/MM"))
        }
    }

    val loadedEvents by viewModel.events.collectAsState()
    val eventsMap = loadedEvents.orEmpty()
    val filteredEventsMap = remember(eventsMap, searchQuery) {
        if (searchQuery.isEmpty()) eventsMap
        else eventsMap
            .mapValues { (_, songs) ->
                songs.filter { song ->
                    song.song.title.contains(searchQuery, ignoreCase = true) ||
                            song.song.artists.fastAny { it.name.contains(searchQuery, ignoreCase = true) }
                }
            }
            .filterValues { it.isNotEmpty() }
    }
    val filteredEventIndex: Map<Long, EventWithSong> by remember(filteredEventsMap) {
        derivedStateOf {
            filteredEventsMap.flatMap { it.value }.associateBy { it.event.id }
        }
    }
    LaunchedEffect(loadedEvents, filteredEventsMap) {
        if (loadedEvents == null) return@LaunchedEffect
        selection.fastForEachReversed { eventId ->
            if (filteredEventIndex[eventId] == null) {
                selection.remove(eventId)
            }
        }
    }

    val lazyListState = rememberLazyListState()
    LaunchedEffect(isSearching) {
        if (isSearching) lazyListState.scrollToItem(0)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = adaptiveListColumns()
        val emptyHeight = (maxHeight * 0.66f).coerceAtMost(380.dp)
        ScrollToTopManager(navController, lazyListState)
        AdaptiveGlassBackdropBox(
            overlay = { screenBackdrop ->
                if (showTopBar) {
                    AdaptiveTopBar(
                        title = stringResource(R.string.history),
                        navController = navController,
                        backdrop = screenBackdrop,
                        onBack = {
                            if (isSearching) {
                                closeSearch()
                            } else {
                                navController.navigateUp()
                            }
                        },
                        onBackLongClick = if (!isSearching) { { navController.backToMain() } } else null,
                        actions = { isGlass, backdrop ->
                            if (!isSearching && !inSelectMode) {
                                if (filteredEventIndex.isNotEmpty()) {
                                    AdaptiveTopBarIconButton(
                                        isGlass = isGlass,
                                        backdrop = backdrop,
                                        onClick = { inSelectMode = true },
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.List,
                                            contentDescription = "批量选中"
                                        )
                                    }
                                }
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
                }

                val selectedEvents = selection.mapNotNull { filteredEventIndex[it] }
                val allSelected = filteredEventIndex.isNotEmpty() && selection.size >= filteredEventIndex.size
                BatchSelectionTopBar(
                    visible = inSelectMode && loadedEvents != null,
                    selectedCount = selection.size,
                    totalCount = filteredEventIndex.size,
                    onToggleSelectAll = {
                        if (allSelected) {
                            selection.clear()
                        } else {
                            selection.clear()
                            selection.addAll(filteredEventIndex.keys)
                        }
                    },
                    onDismiss = onExitSelectionMode,
                    backdrop = screenBackdrop,
                )

                val hasSelection = selectedEvents.isNotEmpty()
                BatchSelectionBottomBar(
                    visible = inSelectMode && loadedEvents != null,
                    backdrop = screenBackdrop,
                    actions = listOf(
                        BatchSelectionAction(
                            icon = Icons.Outlined.Delete,
                            label = "删除",
                            enabled = hasSelection,
                            onClick = { showDeleteHistoryDialog = true },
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
                                val items = selectedEvents.map { it.song.toMediaMetadata() }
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
            }
        ) {
        LazyColumn(
            state = lazyListState,
            contentPadding = LocalPlayerAwareWindowInsets.current
                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                .union(WindowInsets.ime)
                .asPaddingValues(),
            modifier = Modifier
                .windowInsetsPadding(
                    LocalPlayerAwareWindowInsets.current
                        .only(WindowInsetsSides.Top)
                )
                .padding(
                    top = if (inSelectMode) 52.dp else 0.dp,
                    bottom = if (inSelectMode) 84.dp else 0.dp,
                )
        ) {
            stickyHeader(
                key = "searchbar"
            ) {
                if (isSearching) {
                    LaunchedEffect(Unit) { focusRequester.requestFocus() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                    ) {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.search_playback_history),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            },
                            trailingIcon = {
                                IconButton(onClick = closeSearch) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.close_history_search),
                                    )
                                }
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() }),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier
                                .widthIn(max = 640.dp)
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    }
                }
                Spacer(Modifier.height(1.dp)) // for Compose ui 1.8
            }

            if (loadedEvents == null) {
                item(key = "history_loading") {
                    Box(Modifier.fillMaxWidth().heightIn(min = emptyHeight), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.history_loading), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else if (filteredEventsMap.isEmpty()) {
                item(key = "history_empty") {
                    val noMatches = eventsMap.isNotEmpty() && searchQuery.isNotEmpty()
                    ContentEmptyState(
                        icon = if (noMatches) Icons.Rounded.Search else Icons.Rounded.History,
                        title = stringResource(if (noMatches) R.string.history_no_search_results else R.string.history_empty),
                        hint = stringResource(if (noMatches) R.string.history_no_search_results_hint else R.string.history_empty_hint),
                        actionLabel = if (noMatches) stringResource(R.string.clear_search_query) else null,
                        onAction = { query = TextFieldValue(); searchQuery = "" },
                        modifier = Modifier.heightIn(min = emptyHeight),
                    )
                }
            }

            if (!isSearching && !inSelectMode && filteredEventIndex.isNotEmpty()) {
                item(key = "history_action_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "共 ${filteredEventIndex.size} 条播放记录",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        BatchSelectionTriggerIconButton(onClick = { inSelectMode = true })
                    }
                }
            }

            filteredEventsMap.forEach { (dateAgo, eventsGroup) ->
                    val headerKey = when (dateAgo) {
                        DateAgo.Today -> "header_today"
                        DateAgo.Yesterday -> "header_yesterday"
                        DateAgo.ThisWeek -> "header_this_week"
                        DateAgo.LastWeek -> "header_last_week"
                        is DateAgo.Other -> "header_${dateAgo.date}"
                    }
                    stickyHeader(key = headerKey) {
                        NavigationTitle(
                            title = dateAgoToString(dateAgo),
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                        )
                    }

                    val thumbnailSize = (ListThumbnailSize.value * density.density).roundToInt()
                    itemsInGridRows(
                        items = eventsGroup,
                        columns = columns,
                        key = { _, event -> event.event.id },
                    ) { index, event ->
                        SongListItem(
                            song = event.song,
                            navController = navController,
                            snackbarHostState = snackbarHostState,

                            isActive = event.song.id == mediaMetadata?.id,
                            isPlaying = isPlaying,
                            inSelectMode = inSelectMode,
                            isSelected = selection.contains(event.event.id),
                            onSelectedChange = {
                                inSelectMode = true
                                if (it) {
                                    selection.add(event.event.id)
                                } else {
                                    selection.remove(event.event.id)
                                }
                            },
                            swipeEnabled = swipeEnabled,
                            usePlayerMenuStyle = true,
                            useCircleSelection = true,

                            thumbnailSize = thumbnailSize,
                            onPlay = {
                                if (event.song.id == mediaMetadata?.id) {
                                    playerConnection.player.togglePlayPause()
                                } else {
                                    playerConnection.playQueue(
                                        ListQueue(
                                            title = "${context.getString(R.string.queue_local_history)}: ${
                                                dateAgoToString(
                                                    dateAgo
                                                )
                                            }",
                                            items = eventsGroup.map { it.song.toMediaMetadata() },
                                            startIndex = index
                                        )
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                // grid cell
                        )
                    }
            }
        }
        LazyColumnScrollbar(
            state = lazyListState,
        )

        val selectedEvents = selection.mapNotNull { filteredEventIndex[it] }
        if (showChoosePlaylistDialog) {
            val selectedSongs = selectedEvents.map { it.song }.distinctBy { it.id }
            if (selectedSongs.isEmpty()) {
                showChoosePlaylistDialog = false
            } else {
                AddToPlaylistDialog(
                    navController = navController,
                    songIds = selectedSongs.map { it.id },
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

        if (showDeleteHistoryDialog) {
            if (selectedEvents.isEmpty()) {
                showDeleteHistoryDialog = false
            } else {
                DefaultDialog(
                    onDismiss = { showDeleteHistoryDialog = false },
                    content = {
                        Text(
                            text = "确定从最近播放移除选中的 ${selectedEvents.size} 条记录吗？",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(horizontal = 18.dp),
                        )
                    },
                    buttons = {
                        TextButton(onClick = { showDeleteHistoryDialog = false }) {
                            Text(text = stringResource(android.R.string.cancel))
                        }
                        TextButton(
                            onClick = {
                                showDeleteHistoryDialog = false
                                val songIdsToDelete = selectedEvents.map { it.song.id }.distinct()
                                database.query {
                                    songIdsToDelete.forEach { deleteEventsBySongId(it) }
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
    }
}

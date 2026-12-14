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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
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
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.SongFilter
import com.dd3boh.outertune.constants.SongFilterKey
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.db.entities.EventWithSong
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.AdaptiveGlassBackdropBox
import com.dd3boh.outertune.ui.component.AdaptiveTopBar
import com.dd3boh.outertune.ui.component.AdaptiveTopBarIconButton
import com.dd3boh.outertune.ui.component.FloatingFooter
import com.dd3boh.outertune.ui.component.ChipsRow
import com.dd3boh.outertune.ui.component.ContentEmptyState
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.NavigationTitle
import com.dd3boh.outertune.ui.component.ScrollToTopManager
import com.dd3boh.outertune.ui.component.SelectHeader
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.utils.adaptiveListColumns
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.ui.utils.itemsInGridRows
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.viewmodels.DateAgo
import com.dd3boh.outertune.viewmodels.HistoryViewModel
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(
    navController: NavController,
    showSongFilters: Boolean = false,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val database = LocalDatabase.current
    val density = LocalDensity.current
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()

    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)
    var songFilter by rememberEnumPreference(SongFilterKey, SongFilter.LIBRARY)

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

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = adaptiveListColumns()
        val emptyHeight = (maxHeight * 0.66f).coerceAtMost(380.dp)
        ScrollToTopManager(navController, lazyListState)
        AdaptiveGlassBackdropBox(
            overlay = { screenBackdrop ->
                if (!showSongFilters) {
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
                }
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
                .padding(bottom = if (inSelectMode) 64.dp else 0.dp)
        ) {
            if (showSongFilters) {
                stickyHeader(key = "song_filter") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.background(MaterialTheme.colorScheme.background),
                    ) {
                        ChipsRow(
                            chips = listOf(
                                SongFilter.LIKED to stringResource(R.string.filter_liked),
                                SongFilter.LIBRARY to stringResource(R.string.filter_library),
                                SongFilter.DOWNLOADED to stringResource(R.string.filter_downloaded),
                                SongFilter.RECENT to stringResource(R.string.filter_recently_played),
                            ),
                            currentValue = SongFilter.RECENT,
                            onValueUpdate = { filter ->
                                if (filter != SongFilter.RECENT) {
                                    songFilter = filter
                                    // 筛选快捷入口固定打开本地音乐，不能把上一页或启动首页当成目标。
                                    navController.navigate(Screens.Songs.route) {
                                        popUpTo("history") { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { if (isSearching) closeSearch() else isSearching = true }) {
                            Icon(
                                imageVector = if (isSearching) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = stringResource(if (isSearching) R.string.close_history_search else R.string.search_playback_history),
                            )
                        }
                    }
                }
            }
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

            filteredEventsMap.forEach { (dateAgo, eventsGroup) ->
                    stickyHeader {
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

        FloatingFooter(
            visible = inSelectMode
        ) {
            SelectHeader(
                navController = navController,
                selectedItems = filteredEventIndex.values.filter { it.event.id in selection }.map { it.song.toMediaMetadata() },
                totalItemCount = filteredEventIndex.size,
                onSelectAll = {
                    selection.clear()
                    selection.addAll(filteredEventIndex.keys)
                },
                onDeselectAll = { selection.clear() },
                menuState = menuState,
                onDismiss = onExitSelectionMode,
                onRemoveFromHistory = {
                    val sel = selection.mapNotNull { eventId ->
                        filteredEventIndex[eventId]?.event
                    }
                    database.query {
                        sel.forEach {
                            delete(it)
                        }
                    }
                },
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
}

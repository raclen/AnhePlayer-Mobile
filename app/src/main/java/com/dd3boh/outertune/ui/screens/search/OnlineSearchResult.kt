package com.dd3boh.outertune.ui.screens.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.source.lx.LxPlaylistClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.ui.component.EmptyPlaceholder
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.items.ItemThumbnail
import com.dd3boh.outertune.ui.component.items.ListItem
import com.dd3boh.outertune.ui.component.items.PlaylistListItem
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.ui.utils.adaptiveListColumns
import com.dd3boh.outertune.ui.utils.itemsInGridRows
import com.dd3boh.outertune.ui.utils.onlinePlaylistRoute
import com.dd3boh.outertune.utils.joinByBullet
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.OnlineSearchType
import com.dd3boh.outertune.viewmodels.OnlineSearchViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun OnlineSearchResult(
    navController: NavController,
    onTypeChange: ((OnlineSearchType) -> Unit)? = null,
    onSourceChange: ((LxSearchSource) -> Unit)? = null,
    viewModel: OnlineSearchViewModel = hiltViewModel(),
) {
    val density = LocalDensity.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val state by viewModel.viewState.collectAsState()
    val activeMetadata by playerConnection.mediaMetadata.collectAsState()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)
    val snackbarHostState = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val sources = LxSearchSource.entries
    val searchingSongs = state.type == OnlineSearchType.SONGS
    val pagerState = rememberPagerState(
        initialPage = sources.indexOf(state.source).coerceAtLeast(0),
        pageCount = { sources.size },
    )
    val currentSource by rememberUpdatedState(state.source)

    // 将 ViewModel 当前平台与类型同步给外层 SearchScreen，避免从歌单返回时被初始路由参数覆盖。
    LaunchedEffect(state.source) {
        onSourceChange?.invoke(state.source)
    }
    LaunchedEffect(state.type) {
        onTypeChange?.invoke(state.type)
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val target = sources.getOrNull(page) ?: return@collect
                if (target != currentSource) {
                    viewModel.selectSource(target)
                }
            }
    }

    LaunchedEffect(state.source) {
        val targetPage = sources.indexOf(state.source).coerceAtLeast(0)
        if (pagerState.currentPage != targetPage && !pagerState.isScrollInProgress) {
            pagerState.animateScrollToPage(targetPage)
        }
    }

    val insets = LocalPlayerAwareWindowInsets.current
    // 搜索页外层已经为输入框处理状态栏安全区，结果区只需保留横向内边距，避免顶部重复留白。
    val topHeaderInsets = insets.only(WindowInsetsSides.Horizontal)
    val listContentPadding = insets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal).asPaddingValues()

    Column(modifier = Modifier.fillMaxSize()) {
        // 方案 B：一级平台 TabBar + 轻状态行内置「歌曲｜歌单」切换，整体吸顶固定。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(topHeaderInsets),
        ) {
            SearchPlatformTabBar(
                sources = sources,
                selectedSource = state.source,
                playlistsMode = !searchingSongs,
                onSelectSource = { source ->
                    viewModel.selectSource(source)
                    val targetPage = sources.indexOf(source)
                    if (targetPage >= 0 && pagerState.currentPage != targetPage) {
                        scope.launch { pagerState.animateScrollToPage(targetPage) }
                    }
                },
            )
            SearchTypeStatusBar(
                state = state,
                onSelectType = viewModel::selectType,
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val pageSource = sources[page]
                if (pageSource != state.source) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    return@HorizontalPager
                }

                val savedScroll = remember(pageSource, state.type) {
                    viewModel.scrollStateFor(pageSource, state.type)
                }
                val listState = key(pageSource, state.type) {
                    rememberLazyListState(
                        initialFirstVisibleItemIndex = savedScroll.index,
                        initialFirstVisibleItemScrollOffset = savedScroll.offset,
                    )
                }
                val playlistSupported = LxPlaylistClient.supports(state.source)
                val hasLocalResults = if (searchingSongs) state.localSongs.isNotEmpty() else state.localPlaylists.isNotEmpty()
                val hasOnlineResults = if (searchingSongs) state.items.isNotEmpty() else state.playlists.isNotEmpty()
                var hasUserScrolled by remember(pageSource, state.type) { mutableStateOf(savedScroll.userScrolled) }
                var previousHasLocalResults by remember(pageSource, state.type) { mutableStateOf(hasLocalResults) }
                val currentHasLocalResults by rememberUpdatedState(hasLocalResults)

                LaunchedEffect(state.source, state.type, hasLocalResults, hasOnlineResults) {
                    if (!hasUserScrolled) {
                        listState.scrollToItem(0)
                    }
                    previousHasLocalResults = hasLocalResults
                }

                LaunchedEffect(listState, pageSource, state.type) {
                    launch {
                        listState.interactionSource.interactions.collect { interaction ->
                            if (interaction is DragInteraction.Start) {
                                hasUserScrolled = true
                                viewModel.markUserScrolled(pageSource, state.type)
                            }
                        }
                    }
                    launch {
                        snapshotFlow {
                            Triple(
                                listState.isScrollInProgress,
                                listState.firstVisibleItemIndex,
                                listState.firstVisibleItemScrollOffset,
                            )
                        }
                            .distinctUntilChanged()
                            .collect { (scrolling, index, offset) ->
                                // 滚动条拖动等非触摸操作也会移动列表；仅在本地结果首次插到顶部时忽略锚点位移。
                                val movedByUser = scrolling ||
                                    offset > 0 ||
                                    (index > 0 && currentHasLocalResults == previousHasLocalResults)
                                if (!hasUserScrolled && movedByUser) {
                                    hasUserScrolled = true
                                    viewModel.markUserScrolled(pageSource, state.type)
                                }
                                if (hasUserScrolled || index > 0 || offset > 0) {
                                    viewModel.updateScrollPosition(pageSource, state.type, index, offset)
                                }
                            }
                    }
                }

                DisposableEffect(listState, pageSource, state.type) {
                    onDispose {
                        if (hasUserScrolled || listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                            viewModel.updateScrollPosition(
                                pageSource,
                                state.type,
                                listState.firstVisibleItemIndex,
                                listState.firstVisibleItemScrollOffset,
                            )
                        }
                    }
                }

                LoadMoreOnScroll(
                    listState,
                    enabled = hasOnlineResults && state.hasMore && !state.isLoading && state.error == null,
                    onLoadMore = viewModel::loadMore,
                )

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val columns = adaptiveListColumns()
                    LazyColumn(state = listState, contentPadding = listContentPadding) {
                        // 本地结果固定置顶，直接用内联标签区分，不再占用独立标题行。
                        if (searchingSongs && state.localSongs.isNotEmpty()) {
                            val thumbnailSize = (ListThumbnailSize.value * density.density).roundToInt()
                            itemsInGridRows(
                                items = state.localSongs,
                                columns = columns,
                                key = { _, song -> "local_${song.id}" },
                            ) { index, song ->
                                SongListItem(
                                    song = song,
                                    navController = navController,
                                    snackbarHostState = snackbarHostState,
                                    isActive = activeMetadata?.id == song.id,
                                    isPlaying = isPlaying,
                                    inSelectMode = false,
                                    isSelected = false,
                                    onSelectedChange = {},
                                    swipeEnabled = swipeEnabled,
                                    showInLibraryIcon = false,
                                    thumbnailSize = thumbnailSize,
                                    trailingBadge = { LocalSourceTag("本地歌曲") },
                                    onPlay = {
                                        playerConnection.playQueue(
                                            ListQueue(
                                                title = "本地搜索：${viewModel.query}",
                                                items = state.localSongs.map { it.toMediaMetadata() },
                                                startIndex = index,
                                            ),
                                        )
                                    },
                                )
                            }
                        } else if (!searchingSongs && state.localPlaylists.isNotEmpty()) {
                            itemsInGridRows(
                                items = state.localPlaylists,
                                columns = columns,
                                key = { _, playlist -> "local_playlist_${playlist.id}" },
                            ) { _, playlist ->
                                PlaylistListItem(
                                    playlist = playlist,
                                    trailingContent = { LocalSourceTag("本地歌单") },
                                    modifier = Modifier.clickable { navController.navigate("local_playlist/${playlist.id}") },
                                )
                            }
                        }

                        if (searchingSongs) {
                            itemsInGridRows(
                                items = state.items,
                                columns = columns,
                                key = { _, item -> item.id },
                            ) { _, item ->
                                OnlineSongRow(item, activeMetadata?.id, isPlaying, swipeEnabled, snackbarHostState) {
                                    if (activeMetadata?.id == item.id) playerConnection.player.togglePlayPause()
                                    else scope.launch {
                                        val playbackItems = viewModel.preparePlaybackQueue(item.id)
                                        playerConnection.playQueue(
                                            ListQueue(
                                                title = "${state.source.displayName}搜索：${viewModel.query}",
                                                items = playbackItems,
                                                startIndex = playbackItems.indexOfFirst { it.id == item.id },
                                            ),
                                            replace = true,
                                        )
                                    }
                                }
                            }
                        } else {
                            itemsInGridRows(
                                items = state.playlists,
                                columns = columns,
                                key = { _, playlist -> "playlist_${playlist.source.sourceId}_${playlist.id}" },
                            ) { _, playlist ->
                                ListItem(
                                    title = playlist.name,
                                    subtitle = joinByBullet(playlist.creator.takeIf { it.isNotBlank() }, playlist.songCount?.let { "$it 首" }),
                                    thumbnailContent = {
                                        ItemThumbnail(
                                            thumbnailUrl = playlist.thumbnailUrl,
                                            isActive = false,
                                            isPlaying = false,
                                            shape = RoundedCornerShape(ThumbnailCornerRadius),
                                            modifier = Modifier.size(ListThumbnailSize),
                                        )
                                    },
                                    modifier = Modifier.clickable { navController.navigate(onlinePlaylistRoute(playlist)) },
                                )
                            }
                        }

                        if (!searchingSongs && !playlistSupported) {
                            item(key = "unsupported") {
                                EmptyPlaceholder(
                                    icon = Icons.Rounded.Search,
                                    text = "${state.source.displayName}暂不支持歌单搜索，请切换其他平台",
                                )
                            }
                        } else {
                            val empty = if (searchingSongs) state.items.isEmpty() && state.localSongs.isEmpty()
                                else state.playlists.isEmpty() && state.localPlaylists.isEmpty()
                            if (!state.isLoading && state.error == null && empty) {
                                item(key = "empty") {
                                    EmptyPlaceholder(
                                        icon = Icons.Rounded.Search,
                                        text = "没有搜索到${state.type.displayName}",
                                    )
                                }
                            }
                            // 空态加载指示器使用独立 key，避免结果插入其上方时 Compose 锚定到 footer 自动滚到底部。
                            item(key = if (empty) "initial_footer" else "footer") {
                                SearchPageFooter(state.isLoading, state.hasMore, state.error, viewModel::loadMore)
                            }
                        }
                    }
                    LazyColumnScrollbar(state = listState)
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .align(Alignment.BottomCenter),
            )
        }
    }
}

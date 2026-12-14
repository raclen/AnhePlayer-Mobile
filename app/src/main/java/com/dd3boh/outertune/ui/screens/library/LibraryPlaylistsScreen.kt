package com.dd3boh.outertune.ui.screens.library

import android.content.pm.PackageManager
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Input
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.MainActivity
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.CONTENT_TYPE_HEADER
import com.dd3boh.outertune.constants.CONTENT_TYPE_PLAYLIST
import com.dd3boh.outertune.constants.GridThumbnailHeight
import com.dd3boh.outertune.constants.LibraryViewType
import com.dd3boh.outertune.constants.LibraryViewTypeKey
import com.dd3boh.outertune.constants.LocalLibraryEnableKey
import com.dd3boh.outertune.constants.PlaylistFilter
import com.dd3boh.outertune.constants.PlaylistFilterKey
import com.dd3boh.outertune.constants.PlaylistSortDescendingKey
import com.dd3boh.outertune.constants.PlaylistSortType
import com.dd3boh.outertune.constants.PlaylistSortTypeKey
import com.dd3boh.outertune.constants.PlaylistViewTypeKey
import com.dd3boh.outertune.constants.ShowLikedAndDownloadedPlaylist
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.ui.component.EmptyPlaceholder
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.LazyVerticalGridScrollbar
import com.dd3boh.outertune.ui.component.LibraryPlaylistGridItem
import com.dd3boh.outertune.ui.component.LibraryPlaylistListItem
import com.dd3boh.outertune.ui.component.LiquidGlassPill
import com.dd3boh.outertune.ui.component.NavigationTitle
import com.dd3boh.outertune.ui.component.ScrollToTopManager
import com.dd3boh.outertune.ui.component.SortHeader
import com.dd3boh.outertune.ui.component.items.AutoPlaylistGridItem
import com.dd3boh.outertune.ui.component.items.AutoPlaylistListItem
import com.dd3boh.outertune.ui.dialog.CreatePlaylistDialog
import com.dd3boh.outertune.ui.dialog.ImportM3uDialog
import com.dd3boh.outertune.ui.dialog.ImportPlaylistDialog
import com.dd3boh.outertune.ui.menu.ActionDropdown
import com.dd3boh.outertune.ui.menu.DropdownItem
import com.dd3boh.outertune.ui.theme.LocalLiquidGlassEnabled
import com.dd3boh.outertune.ui.theme.SaltListHeaderCard
import com.dd3boh.outertune.ui.theme.liquidGlassBackdrop
import com.dd3boh.outertune.ui.theme.rememberLiquidGlassBackdropState
import com.dd3boh.outertune.ui.utils.MEDIA_PERMISSION_LEVEL
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.LibraryPlaylistsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryPlaylistsScreen(
    navController: NavController,
    viewModel: LibraryPlaylistsViewModel = hiltViewModel(),
    libraryFilterContent: @Composable() (() -> Unit)? = null,
) {
    Log.v("LibraryPlaylistsScreen", "LP_RC-1")
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val coroutineScope = rememberCoroutineScope()

    var filter by rememberEnumPreference(PlaylistFilterKey, PlaylistFilter.LIBRARY)
    libraryFilterContent?.let { filter = PlaylistFilter.LIBRARY }
    val localLibEnable by rememberPreference(LocalLibraryEnableKey, defaultValue = true)

    var playlistViewType by rememberEnumPreference(PlaylistViewTypeKey, LibraryViewType.GRID)
    val libraryViewType by rememberEnumPreference(LibraryViewTypeKey, LibraryViewType.GRID)
    val viewType = if (libraryFilterContent != null) libraryViewType else playlistViewType

    val (sortType, onSortTypeChange) = rememberEnumPreference(PlaylistSortTypeKey, PlaylistSortType.CREATE_DATE)
    val (sortDescending, onSortDescendingChange) = rememberPreference(PlaylistSortDescendingKey, true)
    val (showLikedAndDownloadedPlaylist) = rememberPreference(ShowLikedAndDownloadedPlaylist, true)

    val playlists by viewModel.allPlaylists.collectAsState()

    val likedPlaylist = PlaylistEntity(id = "liked", name = stringResource(id = R.string.liked_songs))
    val downloadedPlaylist = PlaylistEntity(id = "downloaded", name = stringResource(id = R.string.downloaded_songs))

    val lazyListState = rememberLazyListState()
    val lazyGridState = rememberLazyGridState()

    var showImportM3uDialog by rememberSaveable { mutableStateOf(false) }
    var showImportPlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false }
        )
    }

    val permissionContent = @Composable {
        var showStoragePerm by remember {
            mutableStateOf(context.checkSelfPermission(MEDIA_PERMISSION_LEVEL) != PackageManager.PERMISSION_GRANTED)
        }
        Column {
            if (localLibEnable && showStoragePerm) {
                TextButton(
                    onClick = {
                        showStoragePerm =
                            false // allow user to hide error when clicked. This also makes the code a lot nicer too...
                        (context as MainActivity).permissionLauncher.launch(MEDIA_PERMISSION_LEVEL)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.error)
                ) {
                    Text(
                        text = stringResource(R.string.missing_media_permission_warning),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        }
    }

    val sortTypeLabelRes: (PlaylistSortType) -> Int = { type ->
        when (type) {
            PlaylistSortType.CREATE_DATE -> R.string.sort_by_create_date
            PlaylistSortType.NAME -> R.string.sort_by_name
            PlaylistSortType.SONG_COUNT -> R.string.sort_by_song_count
        }
    }

    val playlistDropdownActions = listOf(
        DropdownItem(
            title = stringResource(R.string.library_filter),
            leadingIcon = { Icon(Icons.Rounded.FilterAlt, null) },
            action = {},
            secondaryDropdown = listOf(
                DropdownItem(
                    title = stringResource(R.string.filter_library),
                    leadingIcon = null,
                    action = { filter = PlaylistFilter.LIBRARY }
                ),
                DropdownItem(
                    title = stringResource(R.string.filter_downloaded),
                    leadingIcon = null,
                    action = { filter = PlaylistFilter.DOWNLOADED }
                ),
            )
        ),
        DropdownItem(
            title = stringResource(R.string.create_playlist),
            leadingIcon = { Icon(Icons.Rounded.Add, null) },
            action = { showCreatePlaylistDialog = true }
        ),
        DropdownItem(
            title = stringResource(R.string.import_online_playlist),
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
            action = { showImportPlaylistDialog = true }
        ),
        DropdownItem(
            title = stringResource(R.string.m3u_import_playlist),
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Input, null) },
            action = { showImportM3uDialog = true }
        ),
    )

    val headerContent = @Composable {
        SaltListHeaderCard {
            FlowRow(
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                SortHeader(
                    sortType = sortType,
                    sortDescending = sortDescending,
                    onSortTypeChange = onSortTypeChange,
                    onSortDescendingChange = onSortDescendingChange,
                    sortTypeText = sortTypeLabelRes,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    playlists?.let { playlists ->
                        Text(
                            text = if (showLikedAndDownloadedPlaylist) {
                                stringResource(R.string.library_user_playlist_count, playlists.size)
                            } else {
                                pluralStringResource(R.plurals.n_playlist, playlists.size, playlists.size)
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    ActionDropdown(actions = playlistDropdownActions)
                }
            }
        }
    }

    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val showFloatingGlassHeader = liquidGlassEnabled && libraryFilterContent == null
    val screenBackdrop = rememberLiquidGlassBackdropState()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize(),
    ) {
        val wideGrid = maxWidth >= 840.dp
        val layoutDirection = LocalLayoutDirection.current
        val baseInsets = LocalPlayerAwareWindowInsets.current.asPaddingValues()
        val listContentPadding = PaddingValues(
            start = baseInsets.calculateStartPadding(layoutDirection),
            end = baseInsets.calculateEndPadding(layoutDirection),
            top = baseInsets.calculateTopPadding() + if (showFloatingGlassHeader) 52.dp else 0.dp,
            bottom = baseInsets.calculateBottomPadding(),
        )
        ScrollToTopManager(navController, lazyListState)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassBackdrop(screenBackdrop, enabled = showFloatingGlassHeader)
                .background(MaterialTheme.colorScheme.background)
        ) {
            when (viewType) {
                LibraryViewType.LIST -> {
                    LazyColumn(
                        state = lazyListState,
                        contentPadding = listContentPadding,
                    ) {
                        item(
                            key = "filter",
                            contentType = CONTENT_TYPE_HEADER
                        ) {
                            libraryFilterContent?.invoke() ?: permissionContent()
                        }

                        if (!showFloatingGlassHeader) {
                            item(
                                key = "header",
                                contentType = CONTENT_TYPE_HEADER
                            ) {
                                headerContent()
                            }
                        }

                        if (showLikedAndDownloadedPlaylist) {
                            item(
                                key = likedPlaylist.id,
                                contentType = { CONTENT_TYPE_PLAYLIST }
                            ) {
                                AutoPlaylistListItem(
                                    playlist = likedPlaylist,
                                    thumbnail = Icons.Rounded.Favorite,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            navController.navigate("auto_playlist/${likedPlaylist.id}")
                                        }
                                        .animateItem()
                                )
                            }

                            item(
                                key = downloadedPlaylist.id,
                                contentType = { CONTENT_TYPE_PLAYLIST }
                            ) {
                                AutoPlaylistListItem(
                                    playlist = downloadedPlaylist,
                                    thumbnail = Icons.Rounded.CloudDownload,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            navController.navigate("auto_playlist/${downloadedPlaylist.id}")
                                        }
                                        .animateItem()
                                )
                            }
                        }

                        playlists?.let { playlists ->
                            if (playlists.isEmpty() && !showLikedAndDownloadedPlaylist) {
                                item {
                                    EmptyPlaceholder(
                                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                        text = stringResource(R.string.library_playlist_empty),
                                        modifier = Modifier.animateItem()
                                    )
                                }
                            }
                            items(
                                items = playlists,
                                key = { it.id },
                                contentType = { CONTENT_TYPE_PLAYLIST }
                            ) { playlist ->
                                LibraryPlaylistListItem(
                                    navController = navController,
                                    menuState = menuState,
                                    coroutineScope = coroutineScope,
                                    playlist = playlist,
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }
                    LazyColumnScrollbar(
                        state = lazyListState,
                    )
                }

                LibraryViewType.GRID -> {
                    LazyVerticalGrid(
                        state = lazyGridState,
                        columns = GridCells.Adaptive(minSize = if (wideGrid) 196.dp else GridThumbnailHeight + 24.dp),
                        contentPadding = listContentPadding,
                    ) {
                        item(
                            key = "filter",
                            span = { GridItemSpan(maxLineSpan) },
                            contentType = CONTENT_TYPE_HEADER
                        ) {
                            libraryFilterContent?.invoke() ?: permissionContent()
                        }

                        if (!showFloatingGlassHeader) {
                            item(
                                key = "header",
                                span = { GridItemSpan(maxLineSpan) },
                                contentType = CONTENT_TYPE_HEADER
                            ) {
                                headerContent()
                            }
                        }

                    if (showLikedAndDownloadedPlaylist) {
                        if (wideGrid) {
                            item(key = "auto_playlists_heading", span = { GridItemSpan(maxLineSpan) }) {
                                NavigationTitle(title = stringResource(R.string.library_auto_playlists_heading))
                            }
                        }
                        item(
                            key = likedPlaylist.id,
                            contentType = { CONTENT_TYPE_PLAYLIST }
                        ) {
                            AutoPlaylistGridItem(
                                playlist = likedPlaylist,
                                thumbnail = Icons.Rounded.Favorite,
                                fillMaxWidth = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        navController.navigate("auto_playlist/${likedPlaylist.id}")
                                    }
                                    .animateItem()
                            )
                        }

                        item(
                            key = downloadedPlaylist.id,
                            contentType = { CONTENT_TYPE_PLAYLIST }
                        ) {
                            AutoPlaylistGridItem(
                                playlist = downloadedPlaylist,
                                thumbnail = Icons.Rounded.CloudDownload,
                                fillMaxWidth = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        navController.navigate("auto_playlist/${downloadedPlaylist.id}")
                                    }
                                    .animateItem()
                            )
                        }
                    }

                    playlists?.let { playlists ->
                        if (wideGrid && showLikedAndDownloadedPlaylist && playlists.isNotEmpty()) {
                            item(key = "saved_playlists_heading", span = { GridItemSpan(maxLineSpan) }) {
                                NavigationTitle(title = stringResource(R.string.library_saved_playlists_heading))
                            }
                        }
                        if (playlists.isEmpty() && !showLikedAndDownloadedPlaylist) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                EmptyPlaceholder(
                                    icon = R.drawable.queue_music,
                                    text = stringResource(R.string.library_playlist_empty),
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                        items(
                            items = playlists,
                            key = { it.id },
                            contentType = { CONTENT_TYPE_PLAYLIST }
                        ) { playlist ->
                            LibraryPlaylistGridItem(
                                navController = navController,
                                menuState = menuState,
                                coroutineScope = coroutineScope,
                                playlist = playlist,
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                }
                LazyVerticalGridScrollbar(
                    state = lazyGridState,
                )
            }
        }
        }

        // 流光玻璃顶部悬浮胶囊（左侧新建歌单+数量，右侧排序与筛选/导入菜单）
        AnimatedVisibility(
            visible = showFloatingGlassHeader,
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
                        .clickable { showCreatePlaylistDialog = true },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.create_playlist),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${playlists?.size ?: 0}",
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
                        actions = playlistDropdownActions,
                        extraContent = {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = stringResource(R.string.library_filter),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                    )
                }
            }
        }

        /**
         * Dialog
         */

        if (showImportPlaylistDialog) {
            ImportPlaylistDialog(
                onDismiss = { showImportPlaylistDialog = false },
                onPlaylistImported = { playlistId ->
                    navController.navigate("local_playlist/$playlistId")
                }
            )
        }

        if (showImportM3uDialog) {
            ImportM3uDialog(
                navController = navController,
                onDismiss = { showImportM3uDialog = false }
            )
        }


    }
}

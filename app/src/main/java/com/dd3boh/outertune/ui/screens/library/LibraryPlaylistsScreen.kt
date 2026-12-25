package com.dd3boh.outertune.ui.screens.library

import android.content.pm.PackageManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.MainActivity
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.CONTENT_TYPE_HEADER
import com.dd3boh.outertune.constants.CONTENT_TYPE_PLAYLIST
import com.dd3boh.outertune.constants.LocalLibraryEnableKey
import com.dd3boh.outertune.constants.PlaylistSortDescendingKey
import com.dd3boh.outertune.constants.PlaylistSortType
import com.dd3boh.outertune.constants.PlaylistSortTypeKey
import com.dd3boh.outertune.constants.ShowLikedAndDownloadedPlaylist
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.source.playlist.FavoriteOnlinePlaylist
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.ScrollToTopManager
import com.dd3boh.outertune.ui.component.SortHeader
import com.dd3boh.outertune.ui.dialog.CreatePlaylistDialog
import com.dd3boh.outertune.ui.dialog.ImportPlaylistDialog
import com.dd3boh.outertune.ui.menu.FavoriteOnlinePlaylistMenu
import com.dd3boh.outertune.ui.menu.PlaylistMenu
import com.dd3boh.outertune.ui.screens.online.SaltSoftBadge
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSectionTitle
import com.dd3boh.outertune.ui.utils.MEDIA_PERMISSION_LEVEL
import com.dd3boh.outertune.ui.utils.favoriteOnlinePlaylistRoute
import com.dd3boh.outertune.utils.LocalArtworkVersions
import com.dd3boh.outertune.utils.getThumbnailModel
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.LibraryPlaylistsViewModel
import kotlinx.coroutines.launch

/**
 * 一级目录「歌单」页面（SaltUI 风格）：
 * 顶部保留「新建歌单」「导入歌单」主次操作按钮，下方采用与网易云推荐歌单一致的单列卡片布局。
 */
@Composable
fun LibraryPlaylistsScreen(
    navController: NavController,
    viewModel: LibraryPlaylistsViewModel = hiltViewModel(),
    libraryFilterContent: @Composable() (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val snackbarHostState = LocalSnackbarHostState.current
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val localLibEnable by rememberPreference(LocalLibraryEnableKey, defaultValue = true)
    val (sortType, onSortTypeChange) = rememberEnumPreference(PlaylistSortTypeKey, PlaylistSortType.CREATE_DATE)
    val (sortDescending, onSortDescendingChange) = rememberPreference(PlaylistSortDescendingKey, true)
    val (showLikedPlaylist) = rememberPreference(ShowLikedAndDownloadedPlaylist, true)

    val playlists by viewModel.allPlaylists.collectAsState()
    val favoriteOnlinePlaylists by viewModel.favoriteOnlinePlaylists.collectAsState()
    val likedCount by viewModel.likedCount.collectAsState()

    val onRemoveFavoriteOnline: (FavoriteOnlinePlaylist) -> Unit = { item ->
        viewModel.removeFavoriteOnlinePlaylist(item)
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = "已取消收藏「${item.name}」",
                actionLabel = "撤销",
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.restoreFavoriteOnlinePlaylist(item)
            }
        }
    }

    val lazyListState = rememberLazyListState()

    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var showImportPlaylistDialog by rememberSaveable { mutableStateOf(false) }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false }
        )
    }

    if (showImportPlaylistDialog) {
        ImportPlaylistDialog(
            onDismiss = { showImportPlaylistDialog = false },
            onPlaylistImported = { playlistId ->
                navController.navigate("local_playlist/$playlistId")
            }
        )
    }

    val permissionContent = @Composable {
        var showStoragePerm by remember {
            mutableStateOf(context.checkSelfPermission(MEDIA_PERMISSION_LEVEL) != PackageManager.PERMISSION_GRANTED)
        }
        if (localLibEnable && showStoragePerm) {
            TextButton(
                onClick = {
                    showStoragePerm = false
                    (context as? MainActivity)?.permissionLauncher?.launch(MEDIA_PERMISSION_LEVEL)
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

    val sortTypeLabelRes: (PlaylistSortType) -> Int = { type ->
        when (type) {
            PlaylistSortType.CREATE_DATE -> R.string.sort_by_create_date
            PlaylistSortType.NAME -> R.string.sort_by_name
            PlaylistSortType.SONG_COUNT -> R.string.sort_by_song_count
        }
    }

    val systemBottom = WindowInsets.systemBars.only(WindowInsetsSides.Bottom)
    val insets = LocalPlayerAwareWindowInsets.current.exclude(systemBottom).asPaddingValues()
    val direction = LocalLayoutDirection.current
    val contentPadding = PaddingValues(
        start = insets.calculateStartPadding(direction) + 16.dp,
        end = insets.calculateEndPadding(direction) + 16.dp,
        top = insets.calculateTopPadding() + 8.dp,
        bottom = insets.calculateBottomPadding() + 24.dp,
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(systemBottom)
    ) {
        val contentMaxWidth = 960.dp
        ScrollToTopManager(navController, lazyListState)

        LazyColumn(
            state = lazyListState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize()
        ) {
            if (libraryFilterContent != null || localLibEnable) {
                item(
                    key = "filter_or_permission",
                    contentType = CONTENT_TYPE_HEADER
                ) {
                    Box(modifier = Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()) {
                        libraryFilterContent?.invoke() ?: permissionContent()
                    }
                }
            }

            item(
                key = "actions",
                contentType = CONTENT_TYPE_HEADER
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = contentMaxWidth)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SaltPrimaryActionButton(
                        onClick = { showCreatePlaylistDialog = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(text = stringResource(R.string.create_playlist))
                    }

                    SaltSecondaryActionButton(
                        onClick = { showImportPlaylistDialog = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(text = stringResource(R.string.import_online_playlist))
                    }
                }
            }

            item(
                key = "section_header",
                contentType = CONTENT_TYPE_HEADER
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = contentMaxWidth)
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val countText = playlists?.let { " (${it.size})" }.orEmpty()
                    SaltSectionTitle(
                        title = "我的歌单$countText",
                        modifier = Modifier.padding(start = 4.dp, top = 0.dp, bottom = 0.dp),
                    )

                    if (playlists?.isNotEmpty() == true) {
                        SortHeader(
                            sortType = sortType,
                            sortDescending = sortDescending,
                            onSortTypeChange = onSortTypeChange,
                            onSortDescendingChange = onSortDescendingChange,
                            sortTypeText = sortTypeLabelRes,
                            modifier = Modifier.padding(vertical = 0.dp),
                        )
                    }
                }
            }

            if (showLikedPlaylist) {
                item(
                    key = "liked",
                    contentType = { CONTENT_TYPE_PLAYLIST }
                ) {
                    val colors = MaterialTheme.colorScheme
                    val surfaces = AppStyle.surfaces
                    val likedTitle = stringResource(id = R.string.liked_songs)
                    val likedSubtitle = likedCount?.let { count ->
                        "${stringResource(id = R.string.auto_playlist)} · $count 首"
                    } ?: stringResource(id = R.string.auto_playlist)

                    SaltPlaylistCardRow(
                        title = likedTitle,
                        subtitle = likedSubtitle,
                        onClick = { navController.navigate("auto_playlist/liked") },
                        thumbnailBackground = colors.primary.copy(alpha = 0.11f),
                        thumbnailBorder = BorderStroke(Dp.Hairline, surfaces.activeRowBorder),
                        modifier = Modifier
                            .widthIn(max = contentMaxWidth)
                            .animateItem(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            playlists?.let { userPlaylists ->
                if (userPlaylists.isEmpty()) {
                    item(key = "empty_playlists") {
                        SaltGroupedCard(
                            modifier = Modifier
                                .widthIn(max = contentMaxWidth)
                                .animateItem()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 22.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.library_playlist_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(
                        items = userPlaylists,
                        key = { it.id },
                        contentType = { CONTENT_TYPE_PLAYLIST }
                    ) { playlist ->
                        SaltLibraryPlaylistRow(
                            playlist = playlist,
                            onClick = { navController.navigate("local_playlist/${playlist.id}") },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuState.show {
                                    PlaylistMenu(
                                        navController = navController,
                                        playlist = playlist,
                                        coroutineScope = coroutineScope,
                                        onDismiss = menuState::dismiss,
                                    )
                                }
                            },
                            modifier = Modifier
                                .widthIn(max = contentMaxWidth)
                                .animateItem()
                        )
                    }
                }
            }

            if (favoriteOnlinePlaylists.isNotEmpty()) {
                item(
                    key = "online_favorites_header",
                    contentType = CONTENT_TYPE_HEADER,
                ) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = contentMaxWidth)
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SaltSectionTitle(
                            title = "收藏的在线歌单 (${favoriteOnlinePlaylists.size})",
                            modifier = Modifier.padding(start = 4.dp, top = 0.dp, bottom = 0.dp),
                        )
                    }
                }

                items(
                    items = favoriteOnlinePlaylists,
                    key = { "online_fav_${it.key}" },
                    contentType = { CONTENT_TYPE_PLAYLIST },
                ) { item ->
                    SaltFavoriteOnlinePlaylistRow(
                        playlist = item,
                        onClick = { navController.navigate(favoriteOnlinePlaylistRoute(item)) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuState.show {
                                FavoriteOnlinePlaylistMenu(
                                    playlist = item,
                                    onOpen = { navController.navigate(favoriteOnlinePlaylistRoute(item)) },
                                    onRemoveFavorite = { onRemoveFavoriteOnline(item) },
                                    onDismiss = menuState::dismiss,
                                )
                            }
                        },
                        onRemoveClick = { onRemoveFavoriteOnline(item) },
                        modifier = Modifier
                            .widthIn(max = contentMaxWidth)
                            .animateItem(),
                    )
                }
            }
        }

        LazyColumnScrollbar(state = lazyListState)
    }
}

@Composable
private fun SaltLibraryPlaylistRow(
    playlist: Playlist,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val count = if (playlist.songCount == 0 && playlist.playlist.remoteSongCount != null) {
        playlist.playlist.remoteSongCount
    } else {
        playlist.songCount
    }
    val thumbnail = playlist.playlist.thumbnailUrl ?: playlist.thumbnails.firstOrNull()

    SaltPlaylistCardRow(
        title = playlist.playlist.name,
        subtitle = "$count 首",
        onClick = onClick,
        onLongClick = onLongClick,
        thumbnailBackground = colors.primary.copy(alpha = 0.08f),
        thumbnailBorder = AppStyle.hairlineBorder,
        modifier = modifier,
    ) {
        if (thumbnail.isNullOrBlank()) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(24.dp),
            )
        } else {
            val density = LocalDensity.current
            val px = with(density) { 52.dp.roundToPx() }
            AsyncImage(
                model = LocalArtworkVersions.rememberResolvedModel(getThumbnailModel(thumbnail, px, px)),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun SaltFavoriteOnlinePlaylistRow(
    playlist: FavoriteOnlinePlaylist,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRemoveClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val sourceLabel = playlist.source?.displayName ?: "在线"
    val metaText = listOfNotNull(
        playlist.subtitle.takeIf { it.isNotBlank() },
        playlist.songCount?.let { "$it 首" },
    ).joinToString(" · ").ifBlank { "在线歌单" }

    SaltPlaylistCardRow(
        title = playlist.name,
        subtitle = metaText,
        badgeText = sourceLabel,
        onClick = onClick,
        onLongClick = onLongClick,
        thumbnailBackground = colors.primary.copy(alpha = 0.08f),
        thumbnailBorder = AppStyle.hairlineBorder,
        trailingAction = {
            IconButton(
                onClick = onRemoveClick,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = "取消收藏",
                    tint = colors.error,
                    modifier = Modifier.size(19.dp),
                )
            }
        },
        modifier = modifier,
    ) {
        val cover = playlist.coverUrl
        if (cover.isNullOrBlank()) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(24.dp),
            )
        } else {
            val density = LocalDensity.current
            val px = with(density) { 52.dp.roundToPx() }
            AsyncImage(
                model = getThumbnailModel(cover, px, px),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * 统一的 SaltUI 歌单列表卡片行（对齐网易云推荐 MusicZonePlaylistRow 样式）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SaltPlaylistCardRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    thumbnailBackground: Color,
    thumbnailBorder: BorderStroke,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    onLongClick: (() -> Unit)? = null,
    trailingAction: (@Composable () -> Unit)? = null,
    thumbnailContent: @Composable BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = AppStyle.surfaces
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(AppShapes.Medium)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = AppShapes.Medium,
        color = surfaces.cardBackground,
        border = AppStyle.hairlineBorder,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(52.dp),
                shape = AppShapes.Small,
                color = thumbnailBackground,
                border = thumbnailBorder,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                    content = thumbnailContent,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!badgeText.isNullOrBlank()) {
                        SaltSoftBadge(text = badgeText)
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = surfaces.subText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (trailingAction != null) {
                trailingAction()
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

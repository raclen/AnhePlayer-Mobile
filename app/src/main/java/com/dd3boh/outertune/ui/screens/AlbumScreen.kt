package com.dd3boh.outertune.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OfflinePin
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEachIndexed
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.exoplayer.offline.Download
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AlbumThumbnailSize
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.db.entities.Album
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.AsyncImageLocal
import com.dd3boh.outertune.ui.component.AutoResizeText
import com.dd3boh.outertune.ui.component.FloatingFooter
import com.dd3boh.outertune.ui.component.FontSizeRange
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.NavigationTitle
import com.dd3boh.outertune.ui.component.SelectHeader
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.component.shimmer.ButtonPlaceholder
import com.dd3boh.outertune.ui.component.shimmer.ListItemPlaceHolder
import com.dd3boh.outertune.ui.component.shimmer.ShimmerHost
import com.dd3boh.outertune.ui.component.shimmer.TextPlaceholder
import com.dd3boh.outertune.ui.menu.AlbumMenu
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.ui.utils.getNSongsString
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.utils.LocalArtworkPath
import com.dd3boh.outertune.utils.getDownloadState
import com.dd3boh.outertune.utils.joinByBullet
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.AlbumViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AlbumScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: AlbumViewModel = hiltViewModel(),
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val menuState = LocalMenuState.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current ?: return

    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)

    val scope = rememberCoroutineScope()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()

    val albumWithSongs by viewModel.albumWithSongs.collectAsState()
    val state = rememberLazyListState()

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

    val snackbarHostState = LocalSnackbarHostState.current

    val downloadUtil = LocalDownloadUtil.current
    var downloadState by remember {
        mutableIntStateOf(Download.STATE_STOPPED)
    }

    LaunchedEffect(albumWithSongs) {
        if (albumWithSongs?.album?.isLocal != false) return@LaunchedEffect
        val songs = albumWithSongs?.songs?.filterNot { it.song.isLocal }?.map { it.id }
        if (songs.isNullOrEmpty()) return@LaunchedEffect
        downloadUtil.downloads.collect { downloads ->
            downloadState = getDownloadState(songs.map { downloads[it] })
        }
    }

    val albumHeaderBlock: @Composable (com.dd3boh.outertune.db.entities.AlbumWithSongs, androidx.compose.ui.unit.Dp) -> Unit = { albumWithSongsLocal, thumbSize ->
        Column(
            modifier = Modifier.padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                val thumbnailUrl = albumWithSongsLocal.album.thumbnailUrl
                if (thumbnailUrl != null) {
                    val px = (thumbSize.value * density.density).roundToInt()
                    AsyncImage(
                        model = if (thumbnailUrl.startsWith("/storage")) LocalArtworkPath(
                            thumbnailUrl,
                            px,
                            px
                        ) else thumbnailUrl,
                        contentDescription = null,
                        modifier = Modifier
                            .size(thumbSize)
                            .clip(RoundedCornerShape(ThumbnailCornerRadius))
                    )
                } else {
                    AsyncImageLocal(
                        image = { null },
                        placeholderIcon = Icons.Rounded.Album,
                        modifier = Modifier
                            .size(thumbSize)
                            .clip(RoundedCornerShape(ThumbnailCornerRadius))
                    )
                }

                Spacer(Modifier.width(14.dp))

                Column(
                    verticalArrangement = Arrangement.Center,
                ) {
                    AutoResizeText(
                        text = albumWithSongsLocal.album.title,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontSizeRange = FontSizeRange(15.sp, 22.sp)
                    )

                    val annotatedString = buildAnnotatedString {
                        withStyle(
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onBackground
                            ).toSpanStyle()
                        ) {
                            albumWithSongsLocal.artists.fastForEachIndexed { index, artist ->
                                withLink(
                                    LinkAnnotation.Clickable(artist.id) {
                                        navController.navigate("artist/${artist.id}")
                                    }
                                ) { append(artist.name) }
                                if (index != albumWithSongsLocal.artists.lastIndex) {
                                    append(", ")
                                }
                            }
                        }
                    }

                    Text(annotatedString)

                    Text(
                        text = if (albumWithSongsLocal.album.year != null) {
                            joinByBullet(
                                getNSongsString(
                                    albumWithSongsLocal.album.songCount,
                                    albumWithSongsLocal.downloadCount
                                ),
                                albumWithSongsLocal.album.year.toString()
                            )
                        } else {
                            getNSongsString(
                                albumWithSongsLocal.album.songCount,
                                albumWithSongsLocal.downloadCount
                            )
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Normal
                    )

                    Row {
                        IconButton(
                            onClick = {
                                database.query {
                                    update(albumWithSongsLocal.album.toggleLike())
                                }
                            }
                        ) {
                            Icon(
                                painter = painterResource(if (albumWithSongsLocal.album.bookmarkedAt != null) R.drawable.favorite else R.drawable.favorite_border),
                                contentDescription = null,
                                tint = if (albumWithSongsLocal.album.bookmarkedAt != null) MaterialTheme.colorScheme.error else LocalContentColor.current
                            )
                        }

                        if (albumWithSongsLocal.songs.any { com.dd3boh.outertune.source.SourceCapabilities.canDownload(it.song.source, it.song.isLocal) }) {
                            when (downloadState) {
                                Download.STATE_COMPLETED -> {
                                    IconButton(
                                        onClick = {
                                            albumWithSongsLocal.songs.forEach { song ->
                                                downloadUtil.delete(song.id)
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.OfflinePin,
                                            contentDescription = null
                                        )
                                    }
                                }

                                Download.STATE_DOWNLOADING -> {
                                    IconButton(
                                        onClick = {
                                            albumWithSongsLocal.songs.forEach { song ->
                                                downloadUtil.delete(song.id)
                                            }
                                        }
                                    ) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }

                                else -> {
                                    IconButton(
                                        onClick = {
                                            val songs =
                                                albumWithSongsLocal.songs.map { it.toMediaMetadata() }
                                            downloadUtil.download(songs)
                                        }
                                    ) {
                                        Icon(
                                            Icons.Rounded.Download,
                                            contentDescription = null
                                        )
                                    }
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                menuState.show {
                                    AlbumMenu(
                                        originalAlbum = Album(
                                            albumWithSongsLocal.album,
                                            albumWithSongsLocal.downloadCount,
                                            albumWithSongsLocal.artists
                                        ),
                                        navController = navController,
                                        onDismiss = menuState::dismiss,
                                    )
                                }
                            }
                        ) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = null
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = {
                        playerConnection.playQueue(
                            ListQueue(
                                title = albumWithSongsLocal.album.title,
                                items = albumWithSongs?.songs?.mapNotNull { it.toMediaMetadata() }?.toList()
                                    ?: emptyList(),
                                playlistId = albumWithSongsLocal.album.playlistId
                            )
                        )
                    },
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.play),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(
                        text = stringResource(R.string.play)
                    )
                }

                OutlinedButton(
                    onClick = {
                        playerConnection.playQueue(
                            ListQueue(
                                title = albumWithSongsLocal.album.title,
                                items = albumWithSongs?.songs?.mapNotNull { it.toMediaMetadata() }?.toList()
                                    ?: emptyList(),
                                playlistId = albumWithSongsLocal.album.playlistId,
                                startShuffled = true,
                            )
                        )
                    },
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.shuffle_on),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.shuffle))
                }
            }
        }
    }

    val albumSongList: @Composable (PaddingValues, Boolean) -> Unit = { listPadding, includeHeader ->
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = state,
                contentPadding = listPadding,
                modifier = Modifier.padding(bottom = if (inSelectMode) 64.dp else 0.dp)
            ) {
                val albumWithSongsLocal = albumWithSongs
                if (albumWithSongsLocal != null && albumWithSongsLocal.songs.isNotEmpty()) {
                    if (includeHeader) {
                        item {
                            albumHeaderBlock(albumWithSongsLocal, AlbumThumbnailSize)
                        }
                    }

                    val thumbnailSize = (ListThumbnailSize.value * density.density).roundToInt()
                    itemsIndexed(
                        items = albumWithSongs!!.songs,
                        key = { _, song -> song.id }
                    ) { index, song ->
                        SongListItem(
                            song = song,
                            albumIndex = index + 1,

                            navController = navController,
                            snackbarHostState = snackbarHostState,

                            isActive = song.id == mediaMetadata?.id,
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
                                playerConnection.playQueue(
                                    ListQueue(
                                        title = albumWithSongsLocal.album.title,
                                        items = albumWithSongsLocal.songs.map { it.toMediaMetadata() },
                                        startIndex = index,
                                        playlistId = albumWithSongsLocal.album.playlistId
                                    )
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem()
                        )
                    }

                } else {
                    item {
                        ShimmerHost {
                            if (includeHeader) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Spacer(
                                            modifier = Modifier
                                                .size(AlbumThumbnailSize)
                                                .clip(RoundedCornerShape(ThumbnailCornerRadius))
                                                .background(MaterialTheme.colorScheme.onSurface)
                                        )

                                        Spacer(Modifier.width(16.dp))

                                        Column(
                                            verticalArrangement = Arrangement.Center,
                                        ) {
                                            TextPlaceholder()
                                            TextPlaceholder()
                                            TextPlaceholder()
                                        }
                                    }

                                    Spacer(Modifier.padding(8.dp))

                                    Row {
                                        ButtonPlaceholder(Modifier.weight(1f))

                                        Spacer(Modifier.width(12.dp))

                                        ButtonPlaceholder(Modifier.weight(1f))
                                    }
                                }
                            }

                            repeat(6) {
                                ListItemPlaceHolder()
                            }
                        }
                    }
                }
            }
            LazyColumnScrollbar(
                state = state,
            )
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val insetsPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues()
        val albumWithSongsLocal = albumWithSongs
        if (isLandscapeTwoPane() && albumWithSongsLocal != null && albumWithSongsLocal.songs.isNotEmpty()) {
            LandscapeDetailSplit(
                insetsPadding = insetsPadding,
                leftWeight = 0.36f,
                leftContent = {
                    albumHeaderBlock(albumWithSongsLocal, 104.dp)
                },
                rightContent = { listPadding ->
                    albumSongList(listPadding, false)
                },
            )
        } else {
            albumSongList(insetsPadding, true)
        }

        TopAppBar(
            title = { },
            navigationIcon = {
                IconButton(
                    onClick = navController::navigateUp,
                    onLongClick = navController::backToMain
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null
                    )
                }
            },
            windowInsets = TopBarInsets,
            scrollBehavior = scrollBehavior
        )

        FloatingFooter(inSelectMode) {
            if (albumWithSongsLocal != null && albumWithSongsLocal.songs.isNotEmpty()) {
                SelectHeader(
                    navController = navController,
                    selectedItems = selection.mapNotNull { id ->
                        albumWithSongsLocal.songs.find { it.song.id == id }
                    }.map { it.toMediaMetadata() },
                    totalItemCount = albumWithSongsLocal.songs.size,
                    onSelectAll = {
                        selection.clear()
                        selection.addAll(albumWithSongsLocal.songs.map { it.id })
                    },
                    onDeselectAll = { selection.clear() },
                    menuState = menuState,
                    onDismiss = onExitSelectionMode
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

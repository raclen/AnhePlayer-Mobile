package com.dd3boh.outertune.ui.menu

import android.content.Intent
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastSumBy
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.db.entities.Event
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.models.artistDisplayText
import com.dd3boh.outertune.playback.DownloadUtil
import com.dd3boh.outertune.source.kugou.KugouLxDownloadAdapter
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.CoverImage
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.items.ListItem
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.ArtistDialog
import com.dd3boh.outertune.ui.dialog.CoverMenuDialog
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.dialog.DetailsDialog
import com.dd3boh.outertune.ui.dialog.TextFieldDialog
import com.dd3boh.outertune.ui.dialog.rememberDownloadQualityLauncher
import com.dd3boh.outertune.ui.utils.DeleteLocalSongsConfirmDialog
import com.dd3boh.outertune.ui.utils.albumBrowseRoute
import com.dd3boh.outertune.ui.utils.artistBrowseRoute
import com.dd3boh.outertune.ui.utils.rememberLocalMediaDeleter
import com.dd3boh.outertune.utils.LocalSongDeleteTarget
import com.dd3boh.outertune.utils.joinByBullet
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.syncCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SongMenu(
    originalSong: Song,
    playlistSong: PlaylistSong? = null,
    playlist: Playlist? = null,
    event: Event? = null,
    navController: NavController,
    onDismiss: () -> Unit,
    usePlayerMenuStyle: Boolean = true,
    showDeleteDownload: Boolean = false,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val density = LocalDensity.current
    val downloadUtil = LocalDownloadUtil.current
    val clipboardManager = LocalClipboard.current
    val playerConnection = LocalPlayerConnection.current ?: return

    val song = if (usePlayerMenuStyle) {
        database.song(originalSong.id).collectAsState(initial = originalSong).value ?: originalSong
    } else originalSong
    val mediaMetadata = song.toMediaMetadata()
    val browseArtists = mediaMetadata.artists.filter { mediaMetadata.artistBrowseRoute(it) != null }
    val albumRoute = mediaMetadata.albumBrowseRoute()
    val download by LocalDownloadUtil.current.getDownload(originalSong.id).collectAsState(initial = null)
    val lxDownloadId = KugouLxDownloadAdapter.downloadId(mediaMetadata)
    val lxDownload by downloadUtil.getDownload(lxDownloadId.orEmpty()).collectAsState(initial = null)
    val coroutineScope =
        CoroutineScope(syncCoroutine) // rememberCoroutineScope has exception "rememberCoroutineScope left the composition"

    val currentFormatState = database.format(originalSong.id).collectAsState(initial = null)
    val currentFormat = currentFormatState.value

    var showEditDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showChoosePlaylistDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showSelectArtistDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showDetailsDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showCoverDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showDeleteLocalDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showDeleteDownloadDialog by rememberSaveable {
        mutableStateOf(false)
    }

    val localDeleter = rememberLocalMediaDeleter { deletedCount ->
        if (deletedCount > 0) {
            onDismiss()
        }
    }
    val downloadQualityLauncher = rememberDownloadQualityLauncher(
        downloadUtil = downloadUtil,
        onMenuDismiss = onDismiss,
    )

    if (!usePlayerMenuStyle) {
        ListItem(
            title = song.song.title,
            subtitle = joinByBullet(
                song.artistDisplayText(),
                makeTimeString(song.song.duration * 1000L)
            ),
            thumbnailContent = {
                val px = (ListThumbnailSize.value * density.density).roundToInt()
                CoverImage(
                    model = song.song.getThumbnailModel(px, px),
                    contentDescription = null,
                    modifier = Modifier
                        .size(ListThumbnailSize)
                        .clip(RoundedCornerShape(ThumbnailCornerRadius))
                )
            },
            trailingContent = {
                IconButton(
                    onClick = {
                        val s = song.song.toggleLike()
                        database.query {
                            update(s)
                        }
                    }
                ) {
                    Icon(
                        painter = painterResource(if (song.song.liked) R.drawable.favorite else R.drawable.favorite_border),
                        tint = if (song.song.liked) MaterialTheme.colorScheme.error else LocalContentColor.current,
                        contentDescription = null
                    )
                }
            }
        )

        HorizontalDivider(
            thickness = androidx.compose.ui.unit.Dp.Hairline,
            color = com.dd3boh.outertune.ui.theme.AppStyle.surfaces.hairlineColor,
        )
    }

    val canManageCover = song.song.localPath != null
    // 本地操作的数量会随专辑、音乐人以及入口变化；在线菜单沿用自适应列数。
    val localActionCount = if (song.song.isLocal) {
        6 + listOf(browseArtists.isNotEmpty(), albumRoute != null, playlistSong != null, event != null, canManageCover).count { it }
    } else null
    val actions = SongMenuActions().apply {
        action(
            icon = Icons.Rounded.PlayArrow,
            title = R.string.play
        ) {
            playerConnection.playQueue(
                queue = ListQueue(
                    title = song.title,
                    items = listOf(song.toMediaMetadata())
                )
            )
            onDismiss()
        }
        action(
            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
            title = R.string.play_next
        ) {
            onDismiss()
            playerConnection.enqueueNext(song.toMediaItem())
        }
        action(
            icon = Icons.Rounded.Edit,
            title = R.string.edit
        ) {
            showEditDialog = true
        }
        action(
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            title = R.string.add_to_playlist
        ) {
            showChoosePlaylistDialog = true
        }

        if (playlistSong != null) {
            action(
                icon = Icons.Rounded.PlaylistRemove,
                title = R.string.remove_from_playlist
            ) {
                database.transaction {
                    move(playlistSong.map.playlistId, playlistSong.map.position, Int.MAX_VALUE)
                    delete(playlistSong.map.copy(position = Int.MAX_VALUE))
                }

                onDismiss()
            }
        }

        // 下载管理页使用独立的删除入口，避免与原来的“移除下载”重复。
        if (showDeleteDownload) {
            if (!song.song.isLocal) {
                action(
                    icon = Icons.Rounded.Delete,
                    tint = { MaterialTheme.colorScheme.error },
                    title = R.string.delete,
                ) {
                    showDeleteDownloadDialog = true
                }
            }
        } else if (KugouLxDownloadAdapter.isConceptSong(mediaMetadata)) {
            downloadAction(
                localDateTime = lxDownload,
                viaLx = true,
                onDownload = { downloadQualityLauncher.launch(mediaMetadata, viaLx = true) },
                onRemoveDownload = { lxDownloadId?.let(downloadUtil::delete) },
            )
        } else if (com.dd3boh.outertune.source.SourceCapabilities.canDownload(mediaMetadata))
            downloadAction(
                localDateTime = download,
                onDownload = {
                    downloadQualityLauncher.launch(song.toMediaMetadata())
                },
                onRemoveDownload = {
                    if (song.song.localPath != null) {
                        downloadUtil.delete(song)
                    } else {
                        downloadUtil.delete(song.id)
                    }
                }
            )


        if (browseArtists.isNotEmpty()) {
            action(
                icon = R.drawable.artist,
                title = R.string.view_artist
            ) {
                if (browseArtists.size == 1) {
                    mediaMetadata.artistBrowseRoute(browseArtists[0])?.let(navController::navigate)
                    onDismiss()
                } else {
                    showSelectArtistDialog = true
                }
            }
        }
        if (albumRoute != null) {
            action(
                icon = Icons.Rounded.Album,
                title = R.string.view_album
            ) {
                onDismiss()
                navController.navigate(albumRoute)
            }
        }
        action(
            icon = Icons.Rounded.Info,
            title = R.string.details
        ) {
            showDetailsDialog = true
        }
        if (canManageCover) {
            action(
                icon = Icons.Rounded.Image,
                title = R.string.cover_manage
            ) {
                showCoverDialog = true
            }
        }
        if (song.song.isLocal) {
            action(
                icon = Icons.Rounded.Delete,
                tint = { MaterialTheme.colorScheme.error },
                title = R.string.delete,
                enabled = !localDeleter.isBusy
            ) {
                showDeleteLocalDialog = true
            }
        }
        if (!song.song.isLocal) {
            if (song.song.inLibrary == null) {
                action(
                    icon = Icons.Rounded.LibraryAdd,
                    title = R.string.add_to_library
                ) {
                    database.query {
                        update(song.song.toggleLibrary())
                    }
                }
            } else {
                action(
                    icon = Icons.Rounded.LibraryAddCheck,
                    title = R.string.remove_from_library
                ) {
                    database.query {
                        update(song.song.toggleLibrary())
                    }
                }
            }
        }
        if (event != null) {
            action(
                icon = Icons.Rounded.Delete,
                title = R.string.remove_from_history
            ) {
                onDismiss()
                database.query {
                    delete(event)
                }
            }
        }
    }

    if (usePlayerMenuStyle) {
        val configuration = LocalConfiguration.current
        val isWideLandscape = configuration.screenWidthDp >= 600 &&
            configuration.screenWidthDp > configuration.screenHeightDp
        val actionEntries = actions.playerEntries(isWideLandscape)
        PlayerMenuLayout(
            mediaMetadata = mediaMetadata,
            isWideLandscape = isWideLandscape,
            actionEntries = actionEntries,
            onDismiss = onDismiss,
            songContent = {
                item {
                    PlayerMenuSongCard(mediaMetadata, compact = isWideLandscape) {
                        IconButton(
                            onClick = { database.query { update(song.song.toggleLike()) } },
                            enabled = !LocalMenuState.current.isDismissing,
                        ) {
                            Icon(
                                painter = painterResource(if (song.song.liked) R.drawable.favorite else R.drawable.favorite_border),
                                tint = if (song.song.liked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                contentDescription = stringResource(R.string.action_like),
                            )
                        }
                    }
                }
            },
        )
    } else {
        SongActionGrid(localActionCount) {
            actions.entries.forEach { entry -> entry.gridContent(this) }
        }
    }

    /**
     * ---------------------------
     * Dialogs
     * ---------------------------
     */

    if (showEditDialog) {
        TextFieldDialog(
            icon = { Icon(imageVector = Icons.Rounded.Edit, contentDescription = null) },
            title = { Text(text = stringResource(R.string.edit_song)) },
            onDismiss = { showEditDialog = false },
            initialTextFieldValue = TextFieldValue(song.song.title, TextRange(song.song.title.length)),
            onDone = { title ->
                onDismiss()
                database.query {
                    update(song.song.copy(title = title))
                }
            }
        )
    }

    if (showChoosePlaylistDialog) {
        AddToPlaylistDialog(
            navController = navController,
            songIds = listOf(song.id),
            onPreAdd = { listOf(song.id) },
            onDismiss = { showChoosePlaylistDialog = false }
        )
    }

    if (showSelectArtistDialog) {
        ArtistDialog(
            navController = navController,
            mediaMetadata = mediaMetadata,
            onDismiss = {
                showSelectArtistDialog = false
                onDismiss()
            }
        )
    }

    if (showDetailsDialog) {
        DetailsDialog(
            mediaMetadata = song.toMediaMetadata(),
            currentFormat = currentFormat,
            currentPlayCount = song.playCount?.fastSumBy { it.count } ?: 0,
            clipboardManager = clipboardManager,
            setVisibility = { showDetailsDialog = it },
            isDownloaded = !song.song.isLocal && download != DownloadUtil.STATE_DOWNLOADING &&
                (download != null || song.song.dateDownload != null),
        )
    }

    if (showCoverDialog) {
        CoverMenuDialog(
            mediaMetadata = mediaMetadata,
            onDismiss = { showCoverDialog = false },
            onCoverUpdated = { newThumb ->
                playerConnection.updateLocalCover(mediaMetadata.id, newThumb)
            },
        )
    }

    if (showDeleteLocalDialog) {
        DeleteLocalSongsConfirmDialog(
            songTitles = listOf(song.song.title),
            isDeleting = localDeleter.isBusy,
            onConfirm = {
                showDeleteLocalDialog = false
                localDeleter.delete(
                    listOf(
                        LocalSongDeleteTarget(
                            songId = song.id,
                            title = song.song.title,
                            localPath = song.song.localPath,
                        )
                    )
                )
            },
            onDismiss = { showDeleteLocalDialog = false },
        )
    }

    if (showDeleteDownloadDialog) {
        DefaultDialog(
            onDismiss = { showDeleteDownloadDialog = false },
            title = { Text(text = stringResource(R.string.delete)) },
            content = {
                Text(
                    text = stringResource(R.string.delete_download_confirm, song.song.title),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            },
            buttons = {
                TextButton(onClick = { showDeleteDownloadDialog = false }) {
                    Text(text = stringResource(android.R.string.cancel))
                }
                TextButton(
                    onClick = {
                        showDeleteDownloadDialog = false
                        downloadUtil.delete(originalSong.id)
                        onDismiss()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
        )
    }
}

@Composable
private fun SongActionGrid(localActionCount: Int?, content: LazyGridScope.() -> Unit) {
    val bottomInset = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (localActionCount != null && maxWidth >= 600.dp) {
            val maxColumns = ((maxWidth - 16.dp) / 120.dp).toInt()
            GridCells.Fixed(minOf(maxColumns, (localActionCount + 1) / 2))
        } else GridCells.Adaptive(120.dp)
        GridMenu(
            columns = columns,
            contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 8.dp + bottomInset),
            content = content,
        )
    }
}

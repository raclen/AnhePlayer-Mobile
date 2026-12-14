package com.dd3boh.outertune.ui.menu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreTime
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastSumBy
import androidx.media3.common.PlaybackParameters
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AudioFadeDurationMsKey
import com.dd3boh.outertune.constants.AudioFadeEnabledKey
import com.dd3boh.outertune.constants.LyricFontSizeKey
import com.dd3boh.outertune.constants.ShowLyricsKey
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.playback.AudioFadeMath
import com.dd3boh.outertune.playback.DownloadUtil
import com.dd3boh.outertune.source.kugou.KugouLxDownloadAdapter
import com.dd3boh.outertune.ui.component.BigSeekBar
import com.dd3boh.outertune.ui.component.BottomSheetState
import com.dd3boh.outertune.ui.component.LyricsFontSizeControlBar
import com.dd3boh.outertune.ui.component.showLyricsMenu
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.AddToQueueDialog
import com.dd3boh.outertune.ui.dialog.ArtistDialog
import com.dd3boh.outertune.ui.dialog.AudioFadeDialog
import com.dd3boh.outertune.ui.dialog.CoverMenuDialog
import com.dd3boh.outertune.ui.dialog.DetailsDialog
import com.dd3boh.outertune.ui.dialog.PlaybackPathDialog
import com.dd3boh.outertune.ui.dialog.StandardDialogProperties
import com.dd3boh.outertune.ui.dialog.audioFadeSummary
import com.dd3boh.outertune.ui.dialog.standardDialogModifier
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.ui.utils.DEFAULT_LYRIC_FONT_SIZE
import com.dd3boh.outertune.ui.utils.DeleteLocalSongsConfirmDialog
import com.dd3boh.outertune.ui.utils.MAX_LYRIC_FONT_SIZE
import com.dd3boh.outertune.ui.utils.MIN_LYRIC_FONT_SIZE
import com.dd3boh.outertune.ui.utils.albumBrowseRoute
import com.dd3boh.outertune.ui.utils.artistBrowseRoute
import com.dd3boh.outertune.ui.utils.rememberLocalMediaDeleter
import com.dd3boh.outertune.utils.LocalSongDeleteTarget
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.utils.rememberPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerMenu(
    mediaMetadata: MediaMetadata?,
    navController: NavController,
    playerBottomSheetState: BottomSheetState,
    onDismiss: () -> Unit,
) {
    mediaMetadata ?: return
    val browseArtists = mediaMetadata.artists.filter { mediaMetadata.artistBrowseRoute(it) != null }
    val albumRoute = mediaMetadata.albumBrowseRoute()
    val context = LocalContext.current
    val database = LocalDatabase.current
    val downloadUtil = LocalDownloadUtil.current
    val menuState = LocalMenuState.current
    val clipboardManager = LocalClipboard.current

    var showLyrics by rememberPreference(ShowLyricsKey, defaultValue = false)
    val audioFadeEnabled by rememberPreference(AudioFadeEnabledKey, defaultValue = AudioFadeMath.DEFAULT_ENABLED)
    val audioFadeDurationMs by rememberPreference(AudioFadeDurationMsKey, defaultValue = AudioFadeMath.DEFAULT_DURATION_MS)
    var lyricsFontSize by rememberPreference(LyricFontSizeKey, DEFAULT_LYRIC_FONT_SIZE)
    val clampedFontSize = lyricsFontSize.coerceIn(MIN_LYRIC_FONT_SIZE, MAX_LYRIC_FONT_SIZE)

    val playerConnection = LocalPlayerConnection.current ?: return
    val playbackPath by playerConnection.playbackPath.collectAsState()
    val isPlaying by playerConnection.isActuallyPlaying.collectAsState()
    val nativePlaybackState by playerConnection.playbackState.collectAsState()
    var showPlaybackPathDialog by rememberSaveable(mediaMetadata.id) { mutableStateOf(false) }
    val playerVolume = playerConnection.service.playerVolume.collectAsState()
    val queueBoard by playerConnection.queueBoard.collectAsState()
    val currentFormatState = database.format(mediaMetadata.id).collectAsState(initial = null)
    val currentFormat = currentFormatState.value
    val librarySong by database.song(mediaMetadata.id).collectAsState(initial = null)
    val coroutineScope = rememberCoroutineScope()

    val download by LocalDownloadUtil.current.getDownload(mediaMetadata.id).collectAsState(initial = null)
    val lxDownloadId = KugouLxDownloadAdapter.downloadId(mediaMetadata)
    val lxDownload by downloadUtil.getDownload(lxDownloadId.orEmpty()).collectAsState(initial = null)

    var showChooseQueueDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showChoosePlaylistDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showSelectArtistDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showCoverDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showDeleteLocalDialog by rememberSaveable {
        mutableStateOf(false)
    }

    val localDeleter = rememberLocalMediaDeleter { deletedCount ->
        if (deletedCount > 0) {
            onDismiss()
        }
    }


    var showPitchTempoDialog by rememberSaveable {
        mutableStateOf(false)
    }

    if (showPitchTempoDialog) {
        PitchTempoDialog(
            onDismiss = { showPitchTempoDialog = false }
        )
    }

    var showLyricFontSizeDialog by rememberSaveable {
        mutableStateOf(false)
    }

    if (showLyricFontSizeDialog) {
        LyricFontSizeDialog(
            fontSize = clampedFontSize,
            onFontSizeChange = { lyricsFontSize = it },
            onReset = { lyricsFontSize = DEFAULT_LYRIC_FONT_SIZE },
            onDismiss = { showLyricFontSizeDialog = false },
        )
    }

    var showAudioFadeDialog by rememberSaveable {
        mutableStateOf(false)
    }

    if (showAudioFadeDialog) {
        AudioFadeDialog(
            onDismiss = { showAudioFadeDialog = false },
        )
    }

    val sleepTimerEnabled = remember(
        playerConnection.service.sleepTimer.triggerTime,
        playerConnection.service.sleepTimer.pauseWhenSongEnd
    ) {
        playerConnection.service.sleepTimer.isActive
    }

    var sleepTimerTimeLeft by remember {
        mutableLongStateOf(0L)
    }

    LaunchedEffect(sleepTimerEnabled) {
        if (sleepTimerEnabled) {
            while (isActive) {
                val newSleepTimerTimeLeft = if (playerConnection.service.sleepTimer.pauseWhenSongEnd) {
                    playerConnection.player.duration - playerConnection.player.currentPosition
                } else {
                    playerConnection.service.sleepTimer.triggerTime - System.currentTimeMillis()
                }
                delay(1000L)

                withContext(Dispatchers.Main) {
                    sleepTimerTimeLeft = newSleepTimerTimeLeft
                }
            }
        }
    }

    var showSleepTimerDialog by remember {
        mutableStateOf(false)
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(onDismiss = { showSleepTimerDialog = false })
    }

    var showDetailsDialog by rememberSaveable {
        mutableStateOf(false)
    }

    if (showDetailsDialog) {
        DetailsDialog(
            mediaMetadata = mediaMetadata,
            currentFormat = currentFormat,
            currentPlayCount = librarySong?.playCount?.fastSumBy { it.count } ?: 0,
            clipboardManager = clipboardManager,
            setVisibility = { showDetailsDialog = it },
            isDownloaded = !mediaMetadata.isLocal && download != DownloadUtil.STATE_DOWNLOADING &&
                (download != null || librarySong?.song?.dateDownload != null),
            downloadedPath = librarySong?.song?.localPath ?: mediaMetadata.localPath,
        )
    }

    if (showPlaybackPathDialog) {
        PlaybackPathDialog(
            state = playbackPath,
            mediaId = mediaMetadata.id,
            isPlaying = isPlaying,
            playbackState = nativePlaybackState,
            onDismiss = { showPlaybackPathDialog = false },
        )
    }

    val configuration = LocalConfiguration.current
    val isWideLandscape = configuration.screenWidthDp >= 600 &&
        configuration.screenWidthDp > configuration.screenHeightDp

    val actionEntries = buildList<@Composable (Modifier) -> Unit> {
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                title = R.string.add_to_playlist,
                modifier = itemModifier,
                compact = isWideLandscape,
            ) {
                showChoosePlaylistDialog = true
            }
        }
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                title = R.string.add_to_queue,
                modifier = itemModifier,
                compact = isWideLandscape,
            ) {
                showChooseQueueDialog = true
            }
        }
        if (KugouLxDownloadAdapter.isConceptSong(mediaMetadata)) {
            add { itemModifier ->
                PlayerMenuDownloadAction(
                    localDateTime = lxDownload,
                    modifier = itemModifier,
                    viaLx = true,
                    compact = isWideLandscape,
                    onDownload = { downloadUtil.downloadViaLx(mediaMetadata) },
                    onRemoveDownload = { lxDownloadId?.let(downloadUtil::delete) },
                )
            }
        } else if (com.dd3boh.outertune.source.SourceCapabilities.canDownload(mediaMetadata)) {
            add { itemModifier ->
                PlayerMenuDownloadAction(
                    localDateTime = download,
                    modifier = itemModifier,
                    compact = isWideLandscape,
                    onDownload = {
                        database.transaction { insert(mediaMetadata) }
                        downloadUtil.download(mediaMetadata)
                    },
                    onRemoveDownload = { downloadUtil.delete(mediaMetadata.id) },
                )
            }
        }
        if (librarySong?.song?.inLibrary != null && !librarySong!!.song.isLocal) {
            add { itemModifier ->
                PlayerMenuAction(
                    icon = Icons.Rounded.LibraryAddCheck,
                    title = R.string.remove_from_library,
                    modifier = itemModifier,
                    compact = isWideLandscape,
                ) {
                    database.query { toggleInLibrary(mediaMetadata.id, null) }
                }
            }
        } else if (!mediaMetadata.isLocal) {
            add { itemModifier ->
                PlayerMenuAction(
                    icon = Icons.Rounded.LibraryAdd,
                    title = R.string.add_to_library,
                    modifier = itemModifier,
                    compact = isWideLandscape,
                ) {
                    database.transaction {
                        insert(mediaMetadata)
                        toggleInLibrary(mediaMetadata.id, LocalDateTime.now())
                    }
                }
            }
        }
        if (browseArtists.isNotEmpty()) {
            add { itemModifier ->
                PlayerMenuAction(
                    icon = R.drawable.artist,
                    title = R.string.view_artist,
                    modifier = itemModifier,
                    subtitle = browseArtists.joinToString { it.name },
                    compact = isWideLandscape,
                ) {
                    if (browseArtists.size == 1) {
                        mediaMetadata.artistBrowseRoute(browseArtists[0])?.let(navController::navigate)
                        playerBottomSheetState.collapseSoft()
                        onDismiss()
                    } else {
                        showSelectArtistDialog = true
                    }
                }
            }
        }
        if (albumRoute != null) {
            add { itemModifier ->
                PlayerMenuAction(
                    icon = R.drawable.album,
                    title = R.string.view_album,
                    modifier = itemModifier,
                    subtitle = mediaMetadata.album?.title,
                    compact = isWideLandscape,
                ) {
                    navController.navigate(albumRoute)
                    playerBottomSheetState.collapseSoft()
                    onDismiss()
                }
            }
        }
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.Rounded.Lyrics,
                title = R.string.toggle_lyrics,
                modifier = itemModifier,
                compact = isWideLandscape,
            ) {
                onDismiss()
                showLyrics = !showLyrics
            }
        }
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.Rounded.Search,
                title = R.string.search_lyrics,
                modifier = itemModifier,
                compact = isWideLandscape,
            ) {
                // 直接复用歌词菜单的搜索与匹配链，封面页也能手动关联歌词。
                menuState.showLyricsMenu(playerConnection, mediaMetadata, openSearch = true)
            }
        }
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.Rounded.FormatSize,
                title = R.string.lyrics_font_size,
                subtitle = "${clampedFontSize}sp",
                modifier = itemModifier,
                compact = isWideLandscape,
            ) {
                showLyricFontSizeDialog = true
            }
        }
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.Rounded.Info,
                title = R.string.details,
                modifier = itemModifier,
                compact = isWideLandscape,
            ) {
                showDetailsDialog = true
            }
        }
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.Rounded.Route,
                title = R.string.playback_path,
                modifier = itemModifier,
                compact = isWideLandscape,
            ) {
                showPlaybackPathDialog = true
            }
        }
        if (mediaMetadata.localPath != null) {
            add { itemModifier ->
                PlayerMenuAction(
                    icon = Icons.Rounded.Image,
                    title = R.string.cover_manage,
                    modifier = itemModifier,
                    compact = isWideLandscape,
                ) {
                    showCoverDialog = true
                }
            }
        }
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.Rounded.Bedtime,
                title = R.string.sleep_timer,
                modifier = itemModifier,
                subtitle = if (sleepTimerEnabled) makeTimeString(sleepTimerTimeLeft.coerceAtLeast(0L)) else null,
                tint = if (sleepTimerEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                compact = isWideLandscape,
            ) {
                if (sleepTimerEnabled) playerConnection.service.sleepTimer.clear()
                else showSleepTimerDialog = true
            }
        }
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.Rounded.Equalizer,
                title = R.string.sound_effects,
                modifier = itemModifier,
                compact = isWideLandscape,
            ) {
                onDismiss()
                playerBottomSheetState.collapseSoft()
                navController.navigate("settings/equalizer")
            }
        }
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.Rounded.Waves,
                title = R.string.audio_fade_title,
                subtitle = audioFadeSummary(audioFadeEnabled, audioFadeDurationMs),
                modifier = itemModifier,
                compact = isWideLandscape,
            ) {
                showAudioFadeDialog = true
            }
        }
        add { itemModifier ->
            PlayerMenuAction(
                icon = Icons.Rounded.Tune,
                title = R.string.advanced,
                modifier = itemModifier,
                compact = isWideLandscape,
            ) {
                showPitchTempoDialog = true
            }
        }
        if (mediaMetadata.isLocal) {
            add { itemModifier ->
                PlayerMenuAction(
                    icon = Icons.Rounded.Delete,
                    tint = MaterialTheme.colorScheme.error,
                    title = R.string.delete,
                    modifier = itemModifier,
                    enabled = !localDeleter.isBusy,
                    compact = isWideLandscape,
                ) {
                    showDeleteLocalDialog = true
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 16.dp, bottom = if (isWideLandscape) 10.dp else 20.dp),
        ) {
            Text(
                text = mediaMetadata.title,
                style = if (isWideLandscape) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(50),
                color = AppStyle.surfaces.cardBackground,
                border = AppStyle.hairlineBorder,
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(if (isWideLandscape) 40.dp else 44.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.dismiss))
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (isWideLandscape) 10.dp else 12.dp),
        ) {
            if (isWideLandscape) {
                // 横屏车机 / 平板将歌曲信息与音量条并排，减少纵向占用。
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        PlayerMenuSongCard(
                            mediaMetadata = mediaMetadata,
                            modifier = Modifier.weight(1.15f),
                            compact = true,
                        )
                        SaltGroupedCard(modifier = Modifier.weight(0.85f)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = stringResource(R.string.volume),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                BigSeekBar(
                                    progressProvider = playerVolume::value,
                                    onProgressChange = { playerConnection.service.playerVolume.value = it },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            } else {
                item { PlayerMenuSongCard(mediaMetadata) }
                item {
                    SaltGroupedCard {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = stringResource(R.string.volume),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                            )
                            BigSeekBar(
                                progressProvider = playerVolume::value,
                                onProgressChange = { playerConnection.service.playerVolume.value = it },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            item {
                SaltGroupedCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = if (isWideLandscape) 4.dp else 6.dp)) {
                        if (isWideLandscape) {
                            actionEntries.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    pair.forEach { entry ->
                                        entry(Modifier.weight(1f))
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            actionEntries.forEach { entry ->
                                entry(Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * ---------------------------
     * Dialogs
     * ---------------------------
     */

    if (showChooseQueueDialog) {
        AddToQueueDialog(
            onAdd = { queueName ->
                val q = queueBoard.addQueue(
                    queueName,
                    listOf(mediaMetadata),
                    forceInsert = true,
                    delta = false
                )
                q?.let {
                    queueBoard.setCurrQueue(it)
                }
            },
            onDismiss = {
                showChooseQueueDialog = false
                onDismiss() // here we dismiss since we switch to the queue anyways
            }
        )
    }

    if (showChoosePlaylistDialog) {
        AddToPlaylistDialog(
            navController = navController,
            songIds = listOf(mediaMetadata.id),
            onPreAdd = { playlist ->
                database.transaction {
                    insert(mediaMetadata)
                }

                listOf(mediaMetadata.id)
            },
            onDismiss = {
                showChoosePlaylistDialog = false
            }
        )
    }

    if (showSelectArtistDialog) {
        ArtistDialog(
            navController = navController,
            mediaMetadata = mediaMetadata,
            onDismiss = {
                playerBottomSheetState.collapseSoft()
                showSelectArtistDialog = false
                onDismiss()
            }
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
            songTitles = listOf(mediaMetadata.title),
            isDeleting = localDeleter.isBusy,
            onConfirm = {
                showDeleteLocalDialog = false
                localDeleter.delete(
                    listOf(
                        LocalSongDeleteTarget(
                            songId = mediaMetadata.id,
                            title = mediaMetadata.title,
                            localPath = librarySong?.song?.localPath ?: mediaMetadata.localPath,
                        )
                    )
                )
            },
            onDismiss = { showDeleteLocalDialog = false },
        )
    }

}

@Composable
private fun LyricFontSizeDialog(
    fontSize: Int,
    onFontSizeChange: (Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        modifier = Modifier.standardDialogModifier(),
        properties = StandardDialogProperties,
        shape = AppShapes.Large,
        containerColor = AppStyle.surfaces.sheetBackground,
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lyrics_font_size)) },
        dismissButton = {
            TextButton(onClick = onReset) {
                Text(stringResource(R.string.reset))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
        text = {
            LyricsFontSizeControlBar(
                fontSize = fontSize,
                onFontSizeChange = onFontSizeChange,
                accentColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onSurface,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
        }
    )
}

@Composable
fun PitchTempoDialog(
    onDismiss: () -> Unit,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    var tempo by remember {
        mutableFloatStateOf(playerConnection.player.playbackParameters.speed)
    }
    var transposeValue by remember {
        mutableIntStateOf(round(12 * log2(playerConnection.player.playbackParameters.pitch)).toInt())
    }
    val updatePlaybackParameters = {
        playerConnection.player.playbackParameters = PlaybackParameters(tempo, 2f.pow(transposeValue.toFloat() / 12))
    }

    AlertDialog(
        modifier = Modifier.standardDialogModifier(),
        properties = StandardDialogProperties,
        shape = AppShapes.Large,
        containerColor = AppStyle.surfaces.sheetBackground,
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        dismissButton = {
            TextButton(
                onClick = {
                    tempo = 1f
                    transposeValue = 0
                    updatePlaybackParameters()
                }
            ) {
                Text(stringResource(R.string.reset))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        text = {
            Column {
                ValueAdjuster(
                    icon = Icons.Rounded.SlowMotionVideo,
                    currentValue = tempo,
                    values = (0..35).map { round((0.25f + it * 0.05f) * 100) / 100 },
                    onValueUpdate = {
                        tempo = it
                        updatePlaybackParameters()
                    },
                    valueText = { "x$it" },
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                ValueAdjuster(
                    icon = Icons.Rounded.Tune,
                    currentValue = transposeValue,
                    values = (-12..12).toList(),
                    onValueUpdate = {
                        transposeValue = it
                        updatePlaybackParameters()
                    },
                    valueText = { "${if (it > 0) "+" else ""}$it" }
                )
            }
        }
    )
}

@Composable
fun <T> ValueAdjuster(
    icon: ImageVector,
    currentValue: T,
    values: List<T>,
    onValueUpdate: (T) -> Unit,
    valueText: (T) -> String,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(28.dp)
        )

        IconButton(
            enabled = currentValue != values.first(),
            onClick = {
                onValueUpdate(values[values.indexOf(currentValue) - 1])
            }
        ) {
            Icon(
                imageVector = Icons.Rounded.RemoveCircleOutline,
                contentDescription = null
            )
        }

        Text(
            text = valueText(currentValue),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 64.dp)
        )

        IconButton(
            enabled = currentValue != values.last(),
            onClick = {
                onValueUpdate(values[values.indexOf(currentValue) + 1])
            }
        ) {
            Icon(
                imageVector = Icons.Rounded.AddCircleOutline,
                contentDescription = null
            )
        }
    }
}

data class TimeChip(
    val duration: Float,
    val composable: @Composable () -> Unit
) : Comparable<TimeChip> {
    override fun compareTo(other: TimeChip): Int {
        return duration.compareTo(other.duration)
    }
}

/** 睡眠定时器设置弹窗，播放菜单与播放页工具栏共用。 */
@Composable
fun SleepTimerDialog(
    onDismiss: () -> Unit,
) {
    val playerConnection = LocalPlayerConnection.current ?: return

    var sleepTimerValue by remember {
        mutableFloatStateOf(30f)
    }

    AlertDialog(
        modifier = Modifier
            .standardDialogModifier()
            .fillMaxWidth(),
        properties = StandardDialogProperties,
        shape = AppShapes.Large,
        containerColor = AppStyle.surfaces.sheetBackground,
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        icon = { Icon(imageVector = Icons.Rounded.Timer, contentDescription = null) },
        title = { Text(stringResource(R.string.sleep_timer)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    playerConnection.service.sleepTimer.start(sleepTimerValue.roundToInt())
                }
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss
            ) {
                Text(stringResource(android.R.string.cancel))
            }
        },
        text = {
            val focusRequester = remember {
                FocusRequester()
            }

            var showDialog by remember {
                mutableStateOf(false)
            }

            LaunchedEffect(showDialog) {
                if (showDialog) {
                    delay(300)
                    focusRequester.requestFocus()
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val pluralString = pluralStringResource(
                    R.plurals.minute,
                    sleepTimerValue.roundToInt(),
                    sleepTimerValue.roundToInt()
                )

                val endTime = System.currentTimeMillis() + (sleepTimerValue.roundToInt() * 60 * 1000).toLong()
                val calendarNow = Calendar.getInstance()
                val calendarEnd = Calendar.getInstance().apply { timeInMillis = endTime }

                // show date if it will span to next day
                val endTimeString =
                    if (calendarNow.get(Calendar.DAY_OF_YEAR) == calendarEnd.get(Calendar.DAY_OF_YEAR) &&
                        calendarNow.get(Calendar.YEAR) == calendarEnd.get(Calendar.YEAR)
                    ) {
                        SimpleDateFormat.getTimeInstance(SimpleDateFormat.SHORT, Locale.getDefault())
                            .format(Date(endTime))
                    } else {
                        SimpleDateFormat.getDateTimeInstance(
                            SimpleDateFormat.SHORT,
                            SimpleDateFormat.SHORT,
                            Locale.getDefault()
                        ).format(Date(endTime))
                    }

                Text(
                    text = "$pluralString\n$endTimeString",
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 8.dp)
                        .clip(shape = RoundedCornerShape(8.dp))
                        .clickable {
                            showDialog = true
                        }
                )

                // manual input
                if (showDialog) {
                    val initialText = TextFieldValue(
                        text = sleepTimerValue.roundToInt().toString(),
                        selection = TextRange(0, sleepTimerValue.roundToInt().toString().length),
                    )

                    val (textFieldValue, onTextFieldValueChange) = remember {
                        mutableStateOf(initialText)
                    }

                    TextField(
                        value = textFieldValue,
                        onValueChange = onTextFieldValueChange,
                        placeholder = { pluralString },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.MoreTime, null) },
                        colors = OutlinedTextFieldDefaults.colors(),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Done,
                            keyboardType = KeyboardType.Number
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                val text = textFieldValue.text.toFloatOrNull()
                                if (text != null) {
                                    sleepTimerValue = textFieldValue.text.toFloatOrNull() ?: sleepTimerValue
                                }
                            }
                        ),
                        modifier = Modifier
                            .focusRequester(focusRequester)
                    )
                }
                Slider(
                    value = sleepTimerValue,
                    onValueChange = { sleepTimerValue = it },
                    valueRange = 1f..120f,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                FlowRow(
                    horizontalArrangement = Arrangement.Center,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Preset time options
                    val timeIntervals = listOf(15L, 30L, 45L, 60L)

                    // Create time chips for all intervals
                    val timeChips = timeIntervals.map { interval ->
                        val (timeString, duration) = getNextInterval(interval)
                        TimeChip(
                            duration = duration,
                            composable = {
                                OutlinedButton(
                                    onClick = { sleepTimerValue = duration },
                                    modifier = Modifier.height(40.dp)
                                ) {
                                    Text(timeString)
                                }
                            }
                        )
                    }.sortedBy { it.duration } + remember {
                        TimeChip(
                            duration = Float.MAX_VALUE,
                            composable = {
                                OutlinedButton(
                                    onClick = {
                                        onDismiss()
                                        playerConnection.service.sleepTimer.start(-1)
                                    },
                                    modifier = Modifier.height(40.dp)
                                ) {
                                    Text(stringResource(R.string.end_of_song))
                                }
                            }
                        )
                    }

                    timeChips.forEach { timeChip ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                        ) {
                            timeChip.composable()
                        }
                    }
                }
            }
        }
    )
}

fun getNextInterval(targetMin: Long): Pair<String, Float> {
    require(targetMin in 1..60) { "Interval must be between 1 and 60 minutes" }

    val now = LocalDateTime.now()
    val intervalMinutes = targetMin - now.minute

    val targetTime: LocalDateTime = if (intervalMinutes > 0) {
        // Within this hour
        now.plusMinutes(intervalMinutes)
    } else if (intervalMinutes < 0) {
        // Next hour
        now.plusHours(1).plusMinutes(targetMin - now.minute)
//        now.plusMinutes((60 - now.minute) + targetMin)        // other way to calculate targetTime
    } else {
        // Equal to 0
        now.plusHours(1)
    }

    // Format the time
    val timeString = SimpleDateFormat.getTimeInstance(SimpleDateFormat.SHORT, Locale.getDefault())
        .format(Date(targetTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()))

    // Calculate minutes between now and target
    val minutesBetween = ChronoUnit.MINUTES.between(now, targetTime).toFloat()

    return Pair(timeString, minutesBetween)
}

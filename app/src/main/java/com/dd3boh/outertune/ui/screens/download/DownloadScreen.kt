package com.dd3boh.outertune.ui.screens.download

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachReversed
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.SongSortType
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.BatchSelectionAction
import com.dd3boh.outertune.ui.component.BatchSelectionBottomBar
import com.dd3boh.outertune.ui.component.BatchSelectionTopBar
import com.dd3boh.outertune.ui.component.BatchSelectionTriggerIconButton
import com.dd3boh.outertune.ui.component.ContentEmptyState
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.theme.LocalLiquidGlassEnabled
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.theme.liquidGlassBackdrop
import com.dd3boh.outertune.ui.theme.rememberLiquidGlassBackdropState
import com.dd3boh.outertune.ui.utils.adaptiveListColumns
import com.dd3boh.outertune.ui.utils.itemsInGridRows
import com.dd3boh.outertune.utils.rememberPreference
import kotlin.math.roundToInt

/**
 * 本地下载管理页面
 *
 * 展示已下载到本地的音乐列表，支持离线播放、随机播放与跳转至存储设置。
 */
@Composable
fun DownloadScreen(
    navController: NavController,
) {
    val database = LocalDatabase.current
    val downloadUtil = LocalDownloadUtil.current
    val playerConnection = LocalPlayerConnection.current
    val snackbarHostState = LocalSnackbarHostState.current
    val density = LocalDensity.current
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val screenBackdrop = rememberLiquidGlassBackdropState()

    val songs: List<Song> by remember(database) {
        database.downloadSongs(SongSortType.CREATE_DATE, true)
    }.collectAsState(initial = emptyList())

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
    var showRemoveDownloadDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(songs) {
        selection.fastForEachReversed { songId ->
            if (songs.none { it.id == songId }) {
                selection.remove(songId)
            }
        }
        if (songs.isEmpty() && inSelectMode) {
            inSelectMode = false
        }
    }

    val songsById = remember(songs) { songs.associateBy { it.id } }
    val selectedSongs = selection.mapNotNull { songsById[it] }

    val mediaMetadata by playerConnection?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) }
    val isPlaying = playerConnection?.isPlaying?.collectAsState()?.value == true

    val insets = LocalPlayerAwareWindowInsets.current.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val contentPadding = PaddingValues(
        start = insets.calculateStartPadding(direction) + 16.dp,
        end = insets.calculateEndPadding(direction) + 16.dp,
        top = insets.calculateTopPadding() + if (inSelectMode) 56.dp else 8.dp,
        bottom = insets.calculateBottomPadding() + if (inSelectMode) 84.dp else 24.dp,
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = adaptiveListColumns()
        val emptyHeight = (maxHeight * 0.5f).coerceAtMost(320.dp)
        val thumbnailSize = (ListThumbnailSize.value * density.density).roundToInt()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassBackdrop(screenBackdrop, enabled = liquidGlassEnabled)
                .background(MaterialTheme.colorScheme.background)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item("stats_card") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        DownloadOverviewCard(
                            downloadCount = songs.size,
                            onManageStorage = { navController.navigate("settings/storage") },
                            modifier = Modifier.widthIn(max = 840.dp),
                        )
                    }
                }

                if (songs.isNotEmpty()) {
                    item("action_buttons") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SaltPrimaryActionButton(
                                onClick = {
                                    playerConnection?.playQueue(
                                        ListQueue(
                                            title = "已下载歌曲",
                                            items = songs.map { it.toMediaMetadata() },
                                            startShuffled = false,
                                        )
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("播放全部")
                            }

                            SaltSecondaryActionButton(
                                onClick = {
                                    playerConnection?.playQueue(
                                        ListQueue(
                                            title = "已下载歌曲",
                                            items = songs.map { it.toMediaMetadata() },
                                            startShuffled = true,
                                        )
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(17.dp))
                                Text(stringResource(R.string.shuffle))
                            }
                        }
                    }

                    item("list_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = pluralStringResource(R.plurals.n_song, songs.size, songs.size),
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            if (!inSelectMode) {
                                BatchSelectionTriggerIconButton(onClick = { inSelectMode = true })
                            }
                        }
                    }

                    itemsInGridRows(
                        items = songs,
                        columns = columns,
                        key = { _, song -> song.id }
                    ) { index, song ->
                        SongListItem(
                            song = song,
                            navController = navController,
                            snackbarHostState = snackbarHostState,
                            isActive = song.song.id == mediaMetadata?.id,
                            isPlaying = isPlaying,
                            inSelectMode = inSelectMode,
                            isSelected = selection.contains(song.id),
                            onSelectedChange = { selected ->
                                inSelectMode = true
                                if (selected) {
                                    if (!selection.contains(song.id)) {
                                        selection.add(song.id)
                                    }
                                } else {
                                    selection.remove(song.id)
                                }
                            },
                            swipeEnabled = swipeEnabled,
                            showLikedIcon = true,
                            showDownloadIcon = false,
                            showDeleteDownload = true,
                            usePlayerMenuStyle = true,
                            useCircleSelection = true,
                            thumbnailSize = thumbnailSize,
                            onPlay = {
                                playerConnection?.playQueue(
                                    ListQueue(
                                        title = "已下载歌曲",
                                        items = songs.map { it.toMediaMetadata() },
                                        startIndex = index,
                                    )
                                )
                            }
                        )
                    }
                } else {
                    item("empty") {
                        ContentEmptyState(
                            icon = Icons.Rounded.Download,
                            title = stringResource(R.string.library_downloaded_empty),
                            hint = stringResource(R.string.library_downloaded_empty_hint),
                            modifier = Modifier.heightIn(min = emptyHeight),
                        )
                    }
                }
            }
        }

        val allSelected = songs.isNotEmpty() && selection.size >= songs.size
        BatchSelectionTopBar(
            visible = inSelectMode,
            selectedCount = selection.size,
            totalCount = songs.size,
            onToggleSelectAll = {
                if (allSelected) {
                    selection.clear()
                } else {
                    selection.clear()
                    selection.addAll(songs.map { it.id })
                }
            },
            onDismiss = onExitSelectionMode,
            backdrop = screenBackdrop,
        )

        val hasSelection = selectedSongs.isNotEmpty()
        BatchSelectionBottomBar(
            visible = inSelectMode,
            backdrop = screenBackdrop,
            actions = listOf(
                BatchSelectionAction(
                    icon = Icons.Outlined.Delete,
                    label = "删除",
                    enabled = hasSelection,
                    onClick = { showRemoveDownloadDialog = true },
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
                            playerConnection?.playQueue(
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

        if (showRemoveDownloadDialog) {
            if (selectedSongs.isEmpty()) {
                showRemoveDownloadDialog = false
            } else {
                DefaultDialog(
                    onDismiss = { showRemoveDownloadDialog = false },
                    content = {
                        Text(
                            text = "确定删除选中的 ${selectedSongs.size} 首已下载歌曲的离线文件吗？",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(horizontal = 18.dp),
                        )
                    },
                    buttons = {
                        TextButton(onClick = { showRemoveDownloadDialog = false }) {
                            Text(text = stringResource(android.R.string.cancel))
                        }
                        TextButton(
                            onClick = {
                                showRemoveDownloadDialog = false
                                selectedSongs.forEach { song ->
                                    downloadUtil.delete(song.id)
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
}

@Composable
private fun DownloadOverviewCard(
    downloadCount: Int,
    onManageStorage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SaltGroupedCard(
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "离线下载管理",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (downloadCount > 0) "已下载 $downloadCount 首离线歌曲" else "支持无网离线播放已下载歌曲",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedButton(
                onClick = onManageStorage,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("储存设置", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

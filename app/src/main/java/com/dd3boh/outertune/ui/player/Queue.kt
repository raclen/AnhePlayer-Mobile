/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 O⁠ute⁠rTu⁠ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.player

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Timeline
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.CONTENT_TYPE_SONG
import com.dd3boh.outertune.constants.DEFAULT_PLAYER_BACKGROUND
import com.dd3boh.outertune.constants.DarkMode
import com.dd3boh.outertune.constants.DarkModeKey
import com.dd3boh.outertune.constants.ListItemHeight
import com.dd3boh.outertune.constants.LockQueueKey
import com.dd3boh.outertune.constants.PlayerBackgroundStyle
import com.dd3boh.outertune.constants.PlayerBackgroundStyleKey
import com.dd3boh.outertune.extensions.metadata
import com.dd3boh.outertune.extensions.move
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.artistDisplayText
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.playback.PlayerConnection
import com.dd3boh.outertune.ui.component.BottomSheet
import com.dd3boh.outertune.ui.component.BottomSheetState
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.AddToQueueDialog
import com.dd3boh.outertune.ui.dialog.QueueHistoryDialog
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.ui.menu.PlayerMenu
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.utils.fadingEdge
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.LocalArtworkVersions
import com.dd3boh.outertune.utils.QueueOpenEntry
import com.dd3boh.outertune.utils.QueueRowKind
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.IdentityHashMap

internal data class QueueSongRow(val key: String, val song: MediaMetadata, val windowIndex: Int = -1)

internal class QueueWindowRows {
    private var keys = emptyMap<Any, String>()
    private var nextKey = 0L

    fun update(windows: List<Timeline.Window>): List<QueueSongRow> {
        // 同一首歌多次入队也有不同的窗口 UID；Compose 需要可保存的 key，且拖动或删除相邻行不应改变它。
        val updatedKeys = HashMap<Any, String>(windows.size)
        val rows = windows.mapIndexedNotNull { index, window ->
            val song = window.mediaItem.metadata ?: return@mapIndexedNotNull null
            val key = keys[window.uid] ?: "${QueueRowKind.WINDOW.prefix}${nextKey++}"
            updatedKeys[window.uid] = key
            QueueSongRow(key, song, index)
        }
        keys = updatedKeys
        return rows
    }
}

/** 为尚未加载进播放器的持久化队列条目生成稳定 key，重复歌曲按各自条目区分。 */
internal class QueueSnapshotRows {
    private var queueId: Long? = null
    private val keys = IdentityHashMap<MediaMetadata, String>()
    private var nextKey = 0L

    fun update(queueId: Long, songs: List<MediaMetadata>): List<QueueSongRow> {
        if (this.queueId != queueId) {
            this.queueId = queueId
            keys.clear()
            nextKey = 0L
        }
        return songs.map { song ->
            val key = keys[song] ?: "${QueueRowKind.SNAPSHOT.prefix}${queueId}:${nextKey++}"
                .also { keys[song] = it }
            QueueSongRow(key, song)
        }
    }
}

internal fun BottomSheetState.openPlaybackQueue(entry: QueueOpenEntry, connection: PlayerConnection?) {
    // 在展开之前记录，即使第一次测量列表就失败，也能区分点击和已完成渲染。
    AppLogManager.crashTrail.openQueue(
        entry,
        connection?.queueWindows?.value?.size,
        connection?.currentWindowIndex?.value,
        connection?.queueBoard?.value?.masterQueues?.size,
    )
    expandSoft()
}

internal fun MediaMetadata.queueSubtitle(): String {
    val artistText = artistDisplayText(" / ")
    val albumText = album?.title?.trim().orEmpty()
    return when {
        artistText.isNotEmpty() && albumText.isNotEmpty() -> "$artistText - $albumText"
        artistText.isNotEmpty() -> artistText
        albumText.isNotEmpty() -> albumText
        else -> ""
    }
}

@Composable
private fun ObserveQueueDrag(state: LazyListState, kind: QueueRowKind) {
    LaunchedEffect(state, kind) {
        state.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) AppLogManager.crashTrail.drag(kind, state.firstVisibleItemIndex)
        }
    }
}

@Composable
fun QueueSheet(
    state: BottomSheetState,
    onTerminate: () -> Unit,
    playerBottomSheetState: BottomSheetState,
    navController: NavController,
    modifier: Modifier = Modifier,
) {
    Log.v("QueueSheet", "Q-1")
    val haptic = LocalHapticFeedback.current
    val playerConnection = LocalPlayerConnection.current
    val playerBackground by rememberEnumPreference(PlayerBackgroundStyleKey, defaultValue = DEFAULT_PLAYER_BACKGROUND)
    val darkTheme by rememberEnumPreference(DarkModeKey, defaultValue = DarkMode.AUTO)
    val isSystemInDarkTheme = isSystemInDarkTheme()
    val useDarkTheme = remember(darkTheme, isSystemInDarkTheme) {
        if (darkTheme == DarkMode.AUTO) isSystemInDarkTheme else darkTheme == DarkMode.ON
    }
    val darkSurface = playerBackground != PlayerBackgroundStyle.FOLLOW_THEME

    BottomSheet(
        state = state,
        background = {
            if (darkSurface && playerConnection != null) {
                Box(Modifier.fillMaxSize()) {
                    PlayerBackground(
                        playerConnection = playerConnection,
                        playerBackground = playerBackground,
                        showLyrics = true,
                        useDarkTheme = true,
                        immersive = true,
                    )
                    // 轻量暗色遮罩，保证高饱和或偏亮封面下队列文字依旧清晰可读
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.28f))
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AppStyle.surfaces.sheetBackground)
                )
            }
        },
        modifier = modifier,
        collapsedContent = {
            Log.v("QueueSheet", "Q-2")
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.Top,
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.systemBars
                            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
            ) {
                IconButton(onClick = {
                    state.openPlaybackQueue(QueueOpenEntry.HANDLE, playerConnection)
                    haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                }) {
                    Icon(
                        imageVector = Icons.Rounded.ExpandLess,
                        tint = if (darkSurface) Color.White else MaterialTheme.colorScheme.onSurface,
                        contentDescription = null,
                    )
                }
            }
        },
    ) {
        QueueContent(
            queueState = state,
            onTerminate = onTerminate,
            playerState = playerBottomSheetState,
            navController = navController,
        )
    }
}

@Composable
fun BoxScope.QueueContent(
    queueState: BottomSheetState? = null,
    playerState: BottomSheetState,
    onTerminate: () -> Unit,
    navController: NavController,
) {
    Log.v("QueueContent", "QC-1")
    val haptic = LocalHapticFeedback.current
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val coroutineScope = rememberCoroutineScope()

    val playerBackground by rememberEnumPreference(PlayerBackgroundStyleKey, defaultValue = DEFAULT_PLAYER_BACKGROUND)
    val darkSurface = playerBackground != PlayerBackgroundStyle.FOLLOW_THEME
    val contentColor = if (darkSurface) Color.White else MaterialTheme.colorScheme.onSurface

    val isPlaying by playerConnection.isPlaying.collectAsState()
    val currentWindowIndex by playerConnection.currentWindowIndex.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
    val shuffleModeEnabled by playerConnection.shuffleModeEnabled.collectAsState()
    val repeatMode by playerConnection.repeatMode.collectAsState()
    val queueWindows by playerConnection.queueWindows.collectAsState()
    val qb by playerConnection.queueBoard.collectAsState()

    val fallbackQueue: MultiQueueObject? = if (queueWindows.isEmpty()) qb.getCurrentQueue() else null
    val isSnapshotMode = queueWindows.isEmpty() && fallbackQueue != null
    var lockQueue by rememberPreference(LockQueueKey, defaultValue = false)

    val mutableSongs = remember { mutableStateListOf<QueueSongRow>() }
    val windowRows = remember { QueueWindowRows() }
    val snapshotRows = remember { QueueSnapshotRows() }
    val lazySongsListState = rememberLazyListState()
    var dragInfo by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var dragOriginalRows by remember { mutableStateOf<List<QueueSongRow>?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showQueueHistory by remember { mutableStateOf(false) }
    var showSelectedPlaylist by remember { mutableStateOf(false) }
    var showSelectedQueue by remember { mutableStateOf(false) }
    var selectedRowKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    val currentQueueId = qb.getCurrentQueue()?.id
    val reorderableState = rememberReorderableLazyListState(
        lazyListState = lazySongsListState,
        scrollThresholdPadding = WindowInsets.systemBars.add(
            WindowInsets(top = ListItemHeight, bottom = ListItemHeight)
        ).asPaddingValues(),
    ) { from, to ->
        val fromIndex = mutableSongs.indexOfFirst { it.key == from.key }
        val toIndex = mutableSongs.indexOfFirst { it.key == to.key }
        if (fromIndex !in mutableSongs.indices || toIndex !in mutableSongs.indices) {
            return@rememberReorderableLazyListState
        }
        if (dragInfo == null) dragOriginalRows = mutableSongs.toList()
        val initialIndex = dragInfo?.first ?: fromIndex
        dragInfo = initialIndex to toIndex
        mutableSongs.move(fromIndex, toIndex)
    }
    LaunchedEffect(reorderableState.isAnyItemDragging) {
        if (!reorderableState.isAnyItemDragging) {
            dragInfo?.let { (from, to) ->
                val originalRows = dragOriginalRows
                dragInfo = null
                dragOriginalRows = null
                if (from != to) {
                    if (qb.moveSong(from, to)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (originalRows != null) {
                        mutableSongs.clear()
                        mutableSongs.addAll(originalRows)
                    }
                }
            }
        }
    }

    LaunchedEffect(fallbackQueue?.id, qb.removalRevision) {
        if (fallbackQueue != null && queueWindows.isEmpty()) {
            mutableSongs.apply {
                clear()
                addAll(snapshotRows.update(fallbackQueue.id, fallbackQueue.getCurrentQueueShuffled()))
            }
        }
    }
    LaunchedEffect(currentQueueId) { selectedRowKeys = emptySet() }

    LaunchedEffect(queueWindows) {
        if (fallbackQueue != null) {
            // 快照列表由 removalRevision 单独刷新，普通切歌不重置浏览位置。
            return@LaunchedEffect
        }

        mutableSongs.apply {
            clear()
            addAll(windowRows.update(queueWindows))
        }
        AppLogManager.crashTrail.rows(
            QueueRowKind.WINDOW,
            mutableSongs.size,
            currentWindowIndex,
            queueWindows.size - mutableSongs.size,
        )
    }

    // 每次打开或切换队列只定位一次，等待列表就绪；删除、切歌不抢夺用户当前浏览位置。
    LaunchedEffect(currentQueueId, fallbackQueue?.id) {
        val index = snapshotFlow {
            val target = fallbackQueue?.getQueuePosShuffled() ?: currentWindowIndex
            target.takeIf { it in mutableSongs.indices }
        }.filterNotNull().first()
        lazySongsListState.scrollToItem(index)
    }

    val activeIndex = fallbackQueue?.getQueuePosShuffled() ?: currentWindowIndex
    val activeKey = if (dragInfo != null) {
        dragOriginalRows?.getOrNull(activeIndex)?.key
    } else if (fallbackQueue != null) {
        mutableSongs.getOrNull(activeIndex)?.key
    } else {
        mutableSongs.firstOrNull { it.windowIndex == currentWindowIndex }?.key
    } ?: mutableSongs.getOrNull(activeIndex)?.key
    val activeDisplayIndex = activeKey?.let { key -> mutableSongs.indexOfFirst { it.key == key } }
        ?.takeIf { it in mutableSongs.indices } ?: activeIndex
    val headerSong = mediaMetadata ?: dragOriginalRows?.getOrNull(activeIndex)?.song
        ?: mutableSongs.getOrNull(activeIndex)?.song
    val playMode = PlayMode.from(shuffleModeEnabled, repeatMode)

    fun scrollToActive() {
        if (activeDisplayIndex in mutableSongs.indices) {
            coroutineScope.launch {
                lazySongsListState.animateScrollToItem(activeDisplayIndex)
            }
        }
    }

    fun clearCurrentQueue() {
        qb.getCurrentQueue()?.let(playerConnection.service::clearCurrentQueue)
        mutableSongs.clear()
        selectedRowKeys = emptySet()
    }

    if (showClearConfirm) {
        DefaultDialog(
            onDismiss = { showClearConfirm = false },
            title = { Text(stringResource(R.string.queue_clear_confirm_title)) },
            buttons = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        clearCurrentQueue()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.queue_clear),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
        ) {
            Text(
                text = stringResource(R.string.queue_clear_confirm_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    ObserveQueueDrag(
        state = lazySongsListState,
        kind = if (isSnapshotMode) QueueRowKind.SNAPSHOT else QueueRowKind.WINDOW,
    )

    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
            ) {
                // 顶部轻扫返回提示
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top))
                        .clickable(enabled = queueState != null) {
                            queueState?.collapseSoft()
                        }
                        .padding(top = 10.dp, bottom = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.queue_swipe_down_hint),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = contentColor.copy(alpha = 0.48f),
                        textAlign = TextAlign.Center,
                    )
                }

                // 当前播放歌曲摘要条
                if (headerSong != null) {
                    QueueNowPlayingHeader(
                        song = headerSong,
                        contentColor = contentColor,
                        darkSurface = darkSurface,
                        onClick = ::scrollToActive,
                    )
                }

                // 队列计数 / 标题 / 清除
                QueueHeaderBar(
                    activeIndex = activeDisplayIndex,
                    totalCount = mutableSongs.size,
                    queueTitle = qb.getCurrentQueue()?.title.orEmpty(),
                    playMode = playMode,
                    contentColor = contentColor,
                    onLocateActive = ::scrollToActive,
                    onClearClick = { showClearConfirm = true },
                    onHistoryClick = { showQueueHistory = true },
                    onPlayModeClick = {
                        playMode.next().applyTo(playerConnection)
                        haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                    },
                    isQueueLocked = lockQueue,
                    onQueueLockClick = { lockQueue = !lockQueue },
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )

                if (selectedRowKeys.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(pluralStringResource(R.plurals.n_selected, selectedRowKeys.size, selectedRowKeys.size), modifier = Modifier.weight(1f), maxLines = 1)
                        TextButton(onClick = {
                            selectedRowKeys = if (selectedRowKeys.size == mutableSongs.size) emptySet() else mutableSongs.map { it.key }.toSet()
                        }) { Text(stringResource(if (selectedRowKeys.size == mutableSongs.size) R.string.queue_deselect_all else R.string.queue_select_all), maxLines = 1) }
                    }
                }

                // 极简歌曲列表：仅保留标题、歌手-专辑、当前高亮底框与右侧移除按钮
                if (mutableSongs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.queues_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = contentColor.copy(alpha = 0.56f),
                        )
                    }
                } else {
                    LazyColumn(
                        state = lazySongsListState,
                        contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .then(
                                if (queueState != null) {
                                    Modifier.nestedScroll(queueState.preUpPostDownNestedScrollConnection)
                                } else {
                                    Modifier
                                }
                            )
                            .fadingEdge(top = 10.dp, bottom = 16.dp),
                    ) {
                        items(
                            items = mutableSongs,
                            key = { it.key },
                            contentType = { CONTENT_TYPE_SONG },
                        ) { row ->
                            val isCurrent = row.key == activeKey
                            // 多选状态与排序互斥，避免长按多选时误拖动改变队列顺序。
                            val canReorder = selectedRowKeys.isEmpty() && !lockQueue && if (isSnapshotMode) {
                                fallbackQueue != null && mutableSongs.size == fallbackQueue.getSize()
                            } else {
                                mutableSongs.size == queueWindows.size
                            }
                            ReorderableItem(
                                state = reorderableState,
                                key = row.key,
                                enabled = canReorder,
                            ) {
                                QueueTrackRow(
                                    song = row.song,
                                    isActive = isCurrent,
                                    isSelected = row.key in selectedRowKeys,
                                    darkSurface = darkSurface,
                                    contentColor = contentColor,
                                    onClick = {
                                        if (selectedRowKeys.isNotEmpty()) {
                                            selectedRowKeys = if (row.key in selectedRowKeys) selectedRowKeys - row.key else selectedRowKeys + row.key
                                            return@QueueTrackRow
                                        }
                                        coroutineScope.launch(Dispatchers.Main) {
                                            val index = mutableSongs.indexOfFirst { it.key == row.key }
                                            if (index !in mutableSongs.indices) return@launch
                                            if (index == currentWindowIndex && !isSnapshotMode) {
                                                playerConnection.player.togglePlayPause()
                                            } else {
                                                if (fallbackQueue != null) {
                                                    fallbackQueue.setCurrentQueuePos(index)
                                                    qb.setCurrQueue(fallbackQueue, false)
                                                } else {
                                                    playerConnection.player.seekToDefaultPosition(index)
                                                }
                                                playerConnection.player.prepare()
                                                playerConnection.player.playWhenReady = true
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        selectedRowKeys = selectedRowKeys + row.key
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onRemove = if (selectedRowKeys.isEmpty()) ({
                                        val target = mutableSongs.indexOfFirst { it.key == row.key }
                                        if (target !in mutableSongs.indices) return@QueueTrackRow
                                        val removed = if (fallbackQueue != null) {
                                            qb.removeSong(fallbackQueue, target)
                                        } else {
                                            if (qb.removeCurrentQueueSong(target)) {
                                                playerConnection.player.removeMediaItem(target)
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        if (removed) {
                                            mutableSongs.removeAt(target)
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (mutableSongs.isEmpty()) clearCurrentQueue()
                                        }
                                    }) else null,
                                    dragHandleModifier = if (canReorder) Modifier.draggableHandle() else null,
                                )
                            }
                        }
                    }
                }

                if (selectedRowKeys.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom)).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        TextButton(onClick = { selectedRowKeys = emptySet() }) { Text(stringResource(android.R.string.cancel)) }
                        TextButton(onClick = {
                            val indices = mutableSongs.mapIndexedNotNull { index, row -> index.takeIf { row.key in selectedRowKeys } }.toSet()
                            val removed = if (indices.size == mutableSongs.size) {
                                clearCurrentQueue()
                                true
                            } else if (isSnapshotMode) qb.removeSongs(fallbackQueue!!, indices)
                            else playerConnection.service.removeCurrentQueueSongs(indices)
                            if (removed) {
                                if (isSnapshotMode && indices.size < mutableSongs.size) {
                                    mutableSongs.apply {
                                        clear()
                                        addAll(fallbackQueue!!.getCurrentQueueShuffled().mapIndexed { index, song ->
                                            QueueSongRow("${QueueRowKind.SNAPSHOT.prefix}${fallbackQueue.id}:$index", song)
                                        })
                                    }
                                }
                                selectedRowKeys = emptySet()
                            }
                        }) { Text(stringResource(R.string.queue_remove_selected), color = MaterialTheme.colorScheme.error) }
                        TextButton(onClick = { showSelectedPlaylist = true }) { Text(stringResource(R.string.queue_add_selected_playlist)) }
                        TextButton(onClick = { showSelectedQueue = true }) { Text(stringResource(R.string.queue_add_selected_queue)) }
                    }
                }

            }
        }
    }

    if (showQueueHistory) QueueHistoryDialog(onDismiss = { showQueueHistory = false })
    if (showSelectedPlaylist) {
        val selectedSongs = mutableSongs.filter { it.key in selectedRowKeys }.map { it.song }
        AddToPlaylistDialog(
            navController = navController,
            songIds = selectedSongs.map { it.id },
            onPreAdd = {
                selectedSongs.forEach { song -> playerConnection.database.insert(song) }
                emptyList()
            },
            onDismiss = { showSelectedPlaylist = false; selectedRowKeys = emptySet() },
        )
    }
    if (showSelectedQueue) {
        val selectedSongs = mutableSongs.filter { it.key in selectedRowKeys }.map { it.song }
        AddToQueueDialog(
            onAdd = { title ->
                qb.addQueue(title, selectedSongs, forceInsert = true, delta = false)?.let { queue -> qb.setCurrQueue(queue) }
            },
            onDismiss = { showSelectedQueue = false; selectedRowKeys = emptySet() },
        )
    }
}

@Composable
private fun QueueNowPlayingHeader(
    song: MediaMetadata,
    contentColor: Color,
    darkSurface: Boolean,
    onClick: () -> Unit,
) {
    val subtitle = remember(song) { song.queueSubtitle() }
    val placeholderBg = if (darkSurface) Color.White.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHigh

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(placeholderBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = contentColor.copy(alpha = 0.45f),
                modifier = Modifier.size(20.dp),
            )
            AsyncImage(
                model = LocalArtworkVersions.rememberResolvedModel(song.getThumbnailModel(128, 128)),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = song.title,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = contentColor.copy(alpha = 0.64f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun QueueHeaderBar(
    activeIndex: Int,
    totalCount: Int,
    queueTitle: String,
    playMode: PlayMode,
    contentColor: Color,
    onLocateActive: () -> Unit,
    onClearClick: (() -> Unit)?,
    onHistoryClick: (() -> Unit)? = null,
    onPlayModeClick: () -> Unit,
    isQueueLocked: Boolean,
    onQueueLockClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentDisplay = if (activeIndex in 0 until totalCount) activeIndex + 1 else 0
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$currentDisplay / $totalCount",
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = contentColor.copy(alpha = 0.72f),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = activeIndex in 0 until totalCount, onClick = onLocateActive)
                .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        )

        Text(
            text = queueTitle.takeIf(String::isNotBlank) ?: stringResource(R.string.queue),
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (onHistoryClick != null) {
            IconButton(onClick = onHistoryClick, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.History, contentDescription = stringResource(R.string.queue_history), tint = contentColor)
            }
        }
        IconButton(onClick = onPlayModeClick, modifier = Modifier.size(36.dp)) {
            Icon(
                painter = painterResource(playMode.icon),
                contentDescription = stringResource(playMode.modeLabel),
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
        }
        IconButton(
            onClick = onQueueLockClick,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = if (isQueueLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                contentDescription = stringResource(
                    if (isQueueLocked) R.string.queue_order_locked else R.string.queue_order_unlocked
                ),
                tint = contentColor,
            )
        }
        if (onClearClick != null) {
            Text(
                text = stringResource(R.string.queue_clear),
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                color = contentColor.copy(alpha = if (totalCount > 0) 0.86f else 0.35f),
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = totalCount > 0, onClick = onClearClick)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
internal fun QueueTrackRow(
    song: MediaMetadata,
    isActive: Boolean,
    isSelected: Boolean = false,
    darkSurface: Boolean,
    contentColor: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    dragHandleModifier: Modifier? = null,
    modifier: Modifier = Modifier,
) {
    val subtitle = remember(song) { song.queueSubtitle() }
    val activeBg = if (darkSurface) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.11f)
    }
    val titleColor = when {
        isActive && darkSurface -> contentColor
        isActive -> MaterialTheme.colorScheme.primary
        else -> contentColor.copy(alpha = 0.90f)
    }
    val subtitleColor = contentColor.copy(alpha = if (isActive) 0.72f else 0.56f)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else if (isActive) activeBg else Color.Transparent),
    ) {
        Column(
            // 点击与长按只作用于歌曲文字区域，拖动手柄和移除按钮不参与多选。
            modifier = Modifier
                .weight(1f)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = song.title,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (dragHandleModifier != null) {
            Box(
                modifier = Modifier
                    .padding(start = 2.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .then(dragHandleModifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = stringResource(R.string.queue_reorder_handle),
                    tint = contentColor.copy(alpha = 0.52f),
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        if (onRemove != null) {
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = stringResource(R.string.remove_from_queue),
                    tint = contentColor.copy(alpha = 0.52f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

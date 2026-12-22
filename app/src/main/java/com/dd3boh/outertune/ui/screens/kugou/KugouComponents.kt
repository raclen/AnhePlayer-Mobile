package com.dd3boh.outertune.ui.screens.kugou

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import com.dd3boh.outertune.ui.component.AdaptiveGlassScreen
import com.dd3boh.outertune.ui.component.CircleSelectionIndicator
import com.dd3boh.outertune.ui.theme.LiquidGlassBackdropState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.playback.DownloadUtil
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_SOURCE
import com.dd3boh.outertune.source.kugou.KugouAccountPlaylist
import com.dd3boh.outertune.source.kugou.KugouAccountStatus
import com.dd3boh.outertune.source.kugou.KugouCollection
import com.dd3boh.outertune.source.kugou.KugouConcept
import com.dd3boh.outertune.source.kugou.KugouLxDownloadAdapter
import com.dd3boh.outertune.ui.component.CoverImage
import com.dd3boh.outertune.ui.component.PlayingIndicatorBox
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.rememberDownloadQualityLauncher
import com.dd3boh.outertune.ui.menu.PlayerMenuAction
import com.dd3boh.outertune.ui.menu.PlayerMenuDownloadAction
import com.dd3boh.outertune.ui.menu.PlayerMenuLayout
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun collectionRoute(type: String, id: String) = "kugou/collection/$type/${android.net.Uri.encode(id)}"

@Composable
internal fun kugouContentPadding(
    extraTop: Dp = 0.dp,
    extraBottom: Dp = 0.dp,
): PaddingValues {
    val insets = LocalPlayerAwareWindowInsets.current.asPaddingValues()
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = insets.calculateStartPadding(direction),
        end = insets.calculateEndPadding(direction),
        top = insets.calculateTopPadding() + 8.dp + extraTop,
        bottom = insets.calculateBottomPadding() + 24.dp + extraBottom,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KugouScreenFrame(
    title: String,
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    maxContentWidth: Dp = 1120.dp,
    actions: @Composable RowScope.(isGlass: Boolean, backdrop: LiquidGlassBackdropState?) -> Unit = { _, _ -> },
    overlay: @Composable BoxScope.(backdrop: LiquidGlassBackdropState?) -> Unit = {},
    content: @Composable () -> Unit,
) {
    KugouTheme {
        AdaptiveGlassScreen(
            title = title,
            navController = navController,
            scrollBehavior = scrollBehavior,
            actions = actions,
            overlay = overlay,
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = maxContentWidth).fillMaxWidth()) { content() }
            }
        }
    }
}

@Composable
internal fun CancelOnKugouPageStop(onStop: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val latestOnStop by rememberUpdatedState(onStop)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) latestOnStop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            latestOnStop()
        }
    }
}

@Composable
internal fun KugouSectionTitle(title: String, action: String? = null, subtitle: String? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (action != null) {
            Surface(
                onClick = onAction,
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = action,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun KugouMessage(message: String, retry: (() -> Unit)? = null, isError: Boolean = false) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = AppShapes.Medium,
        color = if (isError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f) else AppStyle.surfaces.cardBackground,
        contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        border = if (isError) BorderStroke(Dp.Hairline, MaterialTheme.colorScheme.error.copy(alpha = 0.28f)) else AppStyle.hairlineBorder,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isError) {
                    Icon(Icons.Rounded.ErrorOutline, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (retry != null) {
                    TextButton(onClick = retry) { Text("重试") }
                }
            }
        }
    }
}

@Composable
internal fun KugouAuthNotice(message: String, onOpenSettings: () -> Unit) {
    Surface(
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        color = AppStyle.surfaces.cardBackground,
        border = BorderStroke(Dp.Hairline, AppStyle.surfaces.activeRowBorder),
        shape = AppShapes.Medium,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            Modifier.padding(start = 14.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onOpenSettings) { Text("前往设置", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
internal fun KugouLoadingStatus(message: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun KugouPageFooter(loading: Boolean, hasMore: Boolean, error: String?, onMore: () -> Unit, page: Int = 0) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        if (page > 0) {
            Text(
                "已加载第 $page 页${if (!hasMore && error == null && !loading) "，列表已加载完" else ""}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        when {
            loading -> KugouLoadingStatus("正在加载…", Modifier.padding(horizontal = 16.dp))
            error != null -> KugouMessage(error, onMore, isError = true)
            hasMore -> SaltSecondaryActionButton(
                onClick = onMore,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text("加载更多") }
        }
    }
}

@Composable
internal fun KugouCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier,
        shape = com.dd3boh.outertune.ui.theme.AppShapes.Medium,
        color = com.dd3boh.outertune.ui.theme.AppStyle.surfaces.cardBackground,
        border = com.dd3boh.outertune.ui.theme.AppStyle.hairlineBorder,
        content = content,
    )
}

@Composable
internal fun KugouSegmentedControl(labels: List<String>, selectedIndex: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = AppStyle.hairlineBorder,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            labels.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Surface(
                    onClick = { onSelect(index) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f).height(38.dp),
                    shape = RoundedCornerShape(11.dp),
                    color = if (selected) AppStyle.surfaces.cardBackground else androidx.compose.ui.graphics.Color.Transparent,
                    border = if (selected) AppStyle.hairlineBorder else null,
                    contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                ) {
                    Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                        Text(label, fontSize = 13.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
internal fun KugouCover(url: Any?, modifier: Modifier = Modifier, cornerRadius: Dp = 8.dp) {
    Box(
        modifier.clip(RoundedCornerShape(cornerRadius)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        CoverImage(model = url, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
internal fun KugouCollectionTile(collection: KugouCollection, navController: NavController, modifier: Modifier = Modifier) {
    KugouCard(modifier) {
        Column(
            Modifier.clickable { navController.navigate(collectionRoute("playlist", collection.id)) },
        ) {
            KugouCover(
                collection.coverUrl,
                Modifier.fillMaxWidth().aspectRatio(1f),
                cornerRadius = 0.dp,
            )
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    collection.title,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                if (collection.description.isNotBlank()) {
                    Text(
                        collection.description,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun KugouCollectionRow(
    collection: KugouCollection,
    type: String,
    navController: NavController,
    preview: Boolean = false,
    compact: Boolean = false,
) {
    val coverSize = when {
        preview -> 96.dp
        compact -> 54.dp
        else -> 68.dp
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { navController.navigate(collectionRoute(type, collection.id)) }
            .heightIn(min = if (compact) 70.dp else 80.dp)
            .padding(horizontal = if (compact) 14.dp else 16.dp, vertical = if (preview) 14.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KugouCover(
            collection.coverUrl,
            Modifier.size(coverSize),
            cornerRadius = if (preview) 12.dp else 10.dp,
        )
        Column(
            Modifier.weight(1f).padding(start = if (compact) 12.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        ) {
            Text(
                collection.title,
                style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                fontWeight = if (compact) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (preview && collection.songs.isNotEmpty()) {
                collection.songs.take(3).forEachIndexed { index, song ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${index + 1}", modifier = Modifier.width(20.dp),
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                            color = if (index == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else if (collection.description.isNotBlank()) {
                Text(
                    collection.description,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!preview) {
            Icon(
                Icons.Rounded.ChevronRight,
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp).size(20.dp),
            )
        }
    }
}

/**
 * 账号歌单列表行，与 [KugouCollectionRow] 的紧凑列表模式保持一致的封面与信息层级。
 */
@Composable
internal fun KugouAccountPlaylistRow(
    playlist: KugouAccountPlaylist,
    accountScope: String,
    navController: NavController,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { navController.navigate(kugouAccountPlaylistRoute(playlist.listId, accountScope)) }
            .heightIn(min = 70.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KugouCover(playlist.coverUrl, Modifier.size(54.dp), cornerRadius = 10.dp)
        Column(
            Modifier.weight(1f).padding(start = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                playlist.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (playlist.isDefault) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                    ) {
                        Text(
                            text = "默认歌单",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                playlist.songCount?.let { count ->
                    Text(
                        text = "$count 首",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Icon(
            Icons.Rounded.ChevronRight,
            null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp).size(20.dp),
        )
    }
}

@Composable
internal fun rememberKugouPlayback(navController: NavController): KugouPlayback {
    val database = LocalDatabase.current
    val player = LocalPlayerConnection.current
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val preparation = remember { KugouPlaybackPreparation() }
    return KugouPlayback(
        cancel = { preparation.job?.cancel() },
        play = { songs, index, title, playlistId, canPlay ->
            preparation.job?.cancel()
            preparation.job = scope.launch {
                try {
                    if (songs.isNotEmpty() && canPlay()) {
                        if (songs.any { it.source == KUGOU_CONCEPT_SOURCE } && KugouConcept.accountState.value.status != KugouAccountStatus.SIGNED_IN) {
                            if (snackbar.showSnackbar("酷狗账号需要登录，请前往设置", actionLabel = "前往设置", withDismissAction = true) == SnackbarResult.ActionPerformed) {
                                navController.navigate("settings/kugou")
                            }
                        } else if (player == null) {
                            snackbar.showSnackbar("播放器尚未连接，请稍后重试")
                        } else {
                            val session = KugouConcept.sessionVersion.value
                            val needsAccount = songs.any { it.source == KUGOU_CONCEPT_SOURCE }
                            withContext(Dispatchers.IO) { songs.forEach { database.insert(it) } }
                            // 频道切换准备期间，用户可能暂停或改播其他内容；落队列前再次核对。
                            if ((!needsAccount || session == KugouConcept.sessionVersion.value) && canPlay()) {
                                player.playQueue(ListQueue(playlistId = playlistId, title = title, items = songs, startIndex = index.coerceIn(songs.indices)))
                            }
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    snackbar.showSnackbar(error.message ?: "播放准备失败，请重试")
                }
            }
        },
        playSingleTrack = { song, canPlay ->
            preparation.job?.cancel()
            preparation.job = scope.launch {
                try {
                    if (canPlay()) {
                        val needsAccount = song.source == KUGOU_CONCEPT_SOURCE
                        if (needsAccount && KugouConcept.accountState.value.status != KugouAccountStatus.SIGNED_IN) {
                            if (snackbar.showSnackbar("酷狗账号需要登录，请前往设置", actionLabel = "前往设置", withDismissAction = true) == SnackbarResult.ActionPerformed) {
                                navController.navigate("settings/kugou")
                            }
                        } else if (player == null) {
                            snackbar.showSnackbar("播放器尚未连接，请稍后重试")
                        } else {
                            val session = KugouConcept.sessionVersion.value
                            withContext(Dispatchers.IO) { database.insert(song) }
                            if ((!needsAccount || session == KugouConcept.sessionVersion.value) && canPlay()) {
                                player.playSingleInCurrentQueue(song)
                            }
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    snackbar.showSnackbar(error.message ?: "播放准备失败，请重试")
                }
            }
        },
    )
}

internal class KugouPlayback(
    val cancel: () -> Unit,
    private val play: (List<MediaMetadata>, Int, String, String?, () -> Boolean) -> Unit,
    private val playSingleTrack: (MediaMetadata, () -> Boolean) -> Unit,
) {
    operator fun invoke(
        songs: List<MediaMetadata>, index: Int, title: String,
        playlistId: String? = null, canPlay: () -> Boolean = { true },
    ) = play(songs, index, title, playlistId, canPlay)

    fun playSingle(song: MediaMetadata, canPlay: () -> Boolean = { true }) = playSingleTrack(song, canPlay)
}

private class KugouPlaybackPreparation(var job: Job? = null)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun KugouSongRow(
    song: MediaMetadata,
    navController: NavController,
    onPlay: () -> Unit,
    sourceLabel: String? = null,
    trackNumber: Int? = null,
    inSelectMode: Boolean = false,
    isSelected: Boolean = false,
    onSelectedChange: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val database = LocalDatabase.current
    val menuState = LocalMenuState.current
    val lxDownloadId = remember(song) { KugouLxDownloadAdapter.downloadId(song) }
    val player = LocalPlayerConnection.current
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val storedSong by remember(song.id, database) { database.song(song.id) }.collectAsState(initial = null)
    val currentMedia by player?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) }
    val isPlayingState = player?.isPlaying?.collectAsState()?.value == true
    val isActive = currentMedia?.id == song.id
    val isPlaying = isActive && isPlayingState
    var showPlaylist by remember(song.id) { mutableStateOf(false) }
    var saving by remember(song.id) { mutableStateOf(false) }
    val liked = storedSong?.song?.liked ?: song.liked

    val saveAndActState = rememberUpdatedState<(suspend () -> Unit) -> Unit>(
        newValue = { action ->
            if (!saving) {
                saving = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { database.insert(song) }
                        action()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        snackbar.showSnackbar(error.message ?: "保存失败，请重试")
                    } finally {
                        saving = false
                    }
                }
            }
        },
    )
    val enqueueState = rememberUpdatedState<(Boolean) -> Unit>(
        newValue = { next ->
            saveAndActState.value {
                if (song.source == KUGOU_CONCEPT_SOURCE && KugouConcept.accountState.value.status != KugouAccountStatus.SIGNED_IN) {
                    if (snackbar.showSnackbar("播放需要酷狗账号授权", "前往设置", withDismissAction = true) == SnackbarResult.ActionPerformed) {
                        navController.navigate("settings/kugou")
                    }
                } else if (player == null) {
                    snackbar.showSnackbar("播放器尚未连接，请稍后重试")
                } else {
                    if (next) player.enqueueNext(song.toMediaItem()) else player.enqueueEnd(song.toMediaItem())
                    snackbar.showSnackbar(if (next) "已设为下一首播放" else "已加入播放队列")
                }
            }
        },
    )
    val savingState = rememberUpdatedState(saving)

    val rowShape = RoundedCornerShape(14.dp)
    val surfaces = AppStyle.surfaces
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(rowShape)
            .then(
                when {
                    inSelectMode && isSelected -> Modifier
                        .background(surfaces.activeRowBackground, rowShape)
                        .border(Dp.Hairline, surfaces.activeRowBorder, rowShape)
                    isActive -> Modifier
                        .background(surfaces.activeRowBackground, rowShape)
                        .border(Dp.Hairline, surfaces.activeRowBorder, rowShape)
                    else -> Modifier
                }
            )
            .combinedClickable(
                onClick = {
                    if (inSelectMode) {
                        onSelectedChange(!isSelected)
                    } else {
                        onPlay()
                    }
                },
                onLongClick = onLongClick,
            )
            .heightIn(min = 64.dp)
            .padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (trackNumber != null) {
            Text(
                text = trackNumber.toString().padStart(2, '0'),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                color = if (isActive) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.width(26.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(AppShapes.Small),
            contentAlignment = Alignment.Center,
        ) {
            KugouCover(song.getThumbnailModel(), Modifier.fillMaxSize(), cornerRadius = 8.dp)
            PlayingIndicatorBox(
                isActive = isActive,
                playWhenReady = isPlaying,
                color = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        color = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f),
                        shape = AppShapes.Small,
                    ),
            )
        }
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    song.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 14.5.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isActive) colors.primary else colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (liked) {
                    Icon(Icons.Rounded.Favorite, "已保存在本地喜欢", tint = colors.primary,
                        modifier = Modifier.padding(start = 6.dp).size(14.dp))
                }
            }
            Text(
                song.artists.joinToString("、") { it.name }.ifBlank { "未知歌手" },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp,
                color = surfaces.subText,
            )
            sourceLabel?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = surfaces.subText)
            }
        }
        if (inSelectMode) {
            CircleSelectionIndicator(
                isSelected = isSelected,
                onToggle = { onSelectedChange(!isSelected) },
                modifier = Modifier.padding(end = 6.dp),
            )
        } else {
            Box {
                IconButton(
                    onClick = {
                        menuState.show(playerMenu = true) {
                            KugouSongMenu(
                                song = song,
                                lxDownloadId = lxDownloadId,
                                onDismiss = menuState::dismiss,
                                saving = savingState,
                                onSaveAndAct = { action -> saveAndActState.value(action) },
                                onEnqueue = { next -> enqueueState.value(next) },
                                onAddToPlaylist = { saveAndActState.value { showPlaylist = true } },
                            )
                        }
                    },
                    enabled = !saving,
                    modifier = Modifier.size(48.dp),
                ) {
                    if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.MoreVert, "${song.title}的操作")
                }
            }
        }
    }
    if (showPlaylist) AddToPlaylistDialog(navController = navController, songIds = listOf(song.id), onDismiss = { showPlaylist = false })
}

@Composable
private fun KugouSongMenu(
    song: MediaMetadata,
    lxDownloadId: String?,
    onDismiss: () -> Unit,
    saving: androidx.compose.runtime.State<Boolean>,
    onSaveAndAct: ((suspend () -> Unit) -> Unit),
    onEnqueue: (Boolean) -> Unit,
    onAddToPlaylist: () -> Unit,
) {
    val database = LocalDatabase.current
    val downloadUtil = LocalDownloadUtil.current
    val storedSong by remember(song.id, database) { database.song(song.id) }.collectAsState(initial = null)
    val lxDownload by remember(lxDownloadId, downloadUtil) {
        downloadUtil.getDownload(lxDownloadId.orEmpty())
    }.collectAsState(initial = null)
    val configuration = LocalConfiguration.current
    val isWideLandscape = configuration.screenWidthDp >= 600 &&
        configuration.screenWidthDp > configuration.screenHeightDp
    val liked = storedSong?.song?.liked ?: song.liked
    val actionIconSize = if (isWideLandscape) 22.dp else 24.dp
    val downloadQualityLauncher = rememberDownloadQualityLauncher(
        downloadUtil = downloadUtil,
        onMenuDismiss = onDismiss,
    )

    val actionEntries: List<@Composable (Modifier) -> Unit> = buildList {
        if (KugouLxDownloadAdapter.isConceptSong(song)) {
            add { modifier ->
                PlayerMenuDownloadAction(
                    localDateTime = lxDownload,
                    modifier = modifier,
                    viaLx = true,
                    compact = isWideLandscape,
                    enabled = !saving.value,
                    onRemoveDownload = {
                        onDismiss()
                        if (!saving.value) lxDownloadId?.let(downloadUtil::delete)
                    },
                    onDownload = {
                        if (!saving.value) downloadQualityLauncher.launch(song, viaLx = true)
                    },
                )
            }
        }
        add { modifier ->
            PlayerMenuAction(
                title = "下一首播放",
                modifier = modifier,
                enabled = !saving.value,
                compact = isWideLandscape,
                icon = { Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(actionIconSize)) },
                onClick = { onDismiss(); onEnqueue(true) },
            )
        }
        add { modifier ->
            PlayerMenuAction(
                title = if (liked) "取消本地喜欢" else "喜欢（保存在本地）",
                modifier = modifier,
                enabled = !saving.value,
                compact = isWideLandscape,
                icon = {
                    Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, contentDescription = null,
                        modifier = Modifier.size(actionIconSize))
                },
                onClick = {
                    onDismiss()
                    onSaveAndAct {
                        withContext(Dispatchers.IO) {
                            val current = database.song(song.id).first()
                            current?.song?.let { database.update(it.toggleLike()) }
                        }
                    }
                },
            )
        }
        add { modifier ->
            PlayerMenuAction(
                title = "加入歌单",
                modifier = modifier,
                enabled = !saving.value,
                compact = isWideLandscape,
                icon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(actionIconSize)) },
                onClick = {
                    onDismiss()
                    onAddToPlaylist()
                },
            )
        }
    }

    PlayerMenuLayout(
        mediaMetadata = song,
        isWideLandscape = isWideLandscape,
        actionEntries = actionEntries,
        onDismiss = onDismiss,
    )
}

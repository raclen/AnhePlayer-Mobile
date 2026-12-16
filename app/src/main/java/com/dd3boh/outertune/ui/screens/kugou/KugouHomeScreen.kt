package com.dd3boh.outertune.ui.screens.kugou

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.Player.STATE_ENDED
import androidx.media3.common.Player.STATE_IDLE
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.kugou.KugouAccountStatus
import com.dd3boh.outertune.source.kugou.KugouRadioMode
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.utils.adaptiveListColumns
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.ui.utils.itemsInGridRows
import com.dd3boh.outertune.viewmodels.KugouHomeViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate

private enum class KugouHomeTab(val label: String) {
    RADIO("红心电台"),
    DAILY("每日推荐"),
    PLAYLISTS("歌单"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KugouHomeScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: KugouHomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val account by viewModel.accountState.collectAsState()
    val myPlaylists by viewModel.myPlaylists.collectAsState()
    val myPlaylistsCurrent = myPlaylists.accountScope == account.accountScope
    val needsLogin = account.status == KugouAccountStatus.SIGNED_OUT || account.status == KugouAccountStatus.EXPIRED
    val playback = rememberKugouPlayback(navController)
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    val data = state.data
    val player = LocalPlayerConnection.current
    val currentSong = player?.mediaMetadata?.collectAsState()?.value
    val isPlaying = player?.isPlaying?.collectAsState()?.value == true
    val queueBoard = player?.queueBoard?.collectAsState()?.value
    val queuePlaylistId = player?.queuePlaylistId?.collectAsState()?.value
    val currentQueue = queueBoard?.getCurrentQueue()
    val activeMode = KugouRadioMode.fromQueue(currentQueue?.playlistId ?: queuePlaylistId, currentQueue?.title, currentSong?.source)
    // 队列可能刚从数据库恢复到 QueueBoard，播放器却还没装载任何媒体项，此时不能视为电台已就绪。
    val playerLoaded = player?.queueWindows?.collectAsState()?.value?.isNotEmpty() == true
    val radioActive = activeMode == state.radioMode && playerLoaded
    val radioSong = if (radioActive) currentSong else data.radioSongs.firstOrNull()
    // 首屏加载期间点击播放时记下意图，加载完成后再真正起播。
    var pendingRadioPlay by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(KugouHomeTab.RADIO) }
    var showNewSongsSheet by rememberSaveable { mutableStateOf(false) }

    val radioListState = rememberLazyListState()
    val dailyListState = rememberLazyListState()
    val playlistsListState = rememberLazyListState()
    val activeListState = when (selectedTab) {
        KugouHomeTab.RADIO -> radioListState
        KugouHomeTab.DAILY -> dailyListState
        KugouHomeTab.PLAYLISTS -> playlistsListState
    }

    // 切换 Tab 时恢复顶栏展开状态，避免把上一页签的折叠偏移带到新页签。
    LaunchedEffect(selectedTab) {
        scrollBehavior.state.heightOffset = 0f
        scrollBehavior.state.contentOffset = 0f
    }

    fun playSection(songs: List<MediaMetadata>, title: String, playlistId: String? = null) {
        if (songs.isNotEmpty()) playback(songs, 0, title, playlistId)
        else scope.launch {
            if (account.status != KugouAccountStatus.SIGNED_IN && (KugouRadioMode.entries.any { it.title == title } || title == "每日推荐")) {
                if (snackbar.showSnackbar("此推荐需要酷狗账号授权", actionLabel = "前往设置", withDismissAction = true) == SnackbarResult.ActionPerformed) {
                    navController.navigate("settings/kugou")
                }
            } else snackbar.showSnackbar("暂无可播放歌曲，请刷新后重试")
        }
    }

    fun toggleRadio() {
        playback.cancel()
        val queue = player?.queueBoard?.value?.getCurrentQueue()
        val mode = KugouRadioMode.fromQueue(queue?.playlistId, queue?.title, player?.mediaMetadata?.value?.source)
        // 队列仅存在于 QueueBoard 时播放器仍是空的，必须先装载队列，否则 play() 无声且无反馈。
        val loaded = player?.player?.mediaItemCount?.let { it > 0 } == true
        if (player != null && mode == state.radioMode && account.status == KugouAccountStatus.SIGNED_IN) {
            if (!loaded) player.queueBoard.value.setCurrQueue(queue, true)
            if (player.player.playWhenReady && player.player.playbackState != STATE_ENDED) player.player.pause()
            else {
                if (player.player.playbackState == STATE_ENDED) player.player.seekToDefaultPosition(0)
                if (player.player.playbackState == STATE_IDLE) player.player.prepare()
                player.player.play()
            }
        } else if (data.radioSongs.isEmpty() && (state.loading || state.radioLoading)) {
            // 首屏推荐仍在请求中：记下播放意图，加载完成后自动开始，避免点击被静默吞掉。
            pendingRadioPlay = true
        } else playSection(data.radioSongs, state.radioMode.title, state.radioMode.playlistId)
    }

    LaunchedEffect(pendingRadioPlay, state.loading, state.radioLoading, data.radioSongs.size) {
        if (pendingRadioPlay && !state.loading && !state.radioLoading) {
            pendingRadioPlay = false
            if (data.radioSongs.isNotEmpty()) playback(data.radioSongs, 0, state.radioMode.title, state.radioMode.playlistId)
        }
    }

    fun radioLoadedCallback(): (List<MediaMetadata>, KugouRadioMode) -> Unit {
        val originalQueue = player?.queueBoard?.value?.getCurrentQueue()
        val originalMode = KugouRadioMode.fromQueue(originalQueue?.playlistId, originalQueue?.title, player?.mediaMetadata?.value?.source)
        val wasPlaying = player?.player?.let { it.playWhenReady && it.playbackState !in listOf(STATE_IDLE, STATE_ENDED) } == true
        return { songs, mode ->
            // 仅续接仍在播放的专区电台；暂停、切到每日推荐或其他音乐后不抢播放。
            val canContinue = {
                val queue = player?.queueBoard?.value?.getCurrentQueue()
                wasPlaying && originalMode != null && queue?.id == originalQueue?.id &&
                    KugouRadioMode.fromQueue(queue?.playlistId, queue?.title, player.mediaMetadata.value?.source) == originalMode &&
                    player.player.playWhenReady && player.player.playbackState !in listOf(STATE_IDLE, STATE_ENDED) &&
                    viewModel.state.value.radioMode == mode && !viewModel.state.value.radioLoading
            }
            if (canContinue()) playback(songs, 0, mode.title, mode.playlistId, canPlay = canContinue)
        }
    }

    fun refreshRadio() = viewModel.refreshRadio(radioLoadedCallback())

    fun selectRadioMode(mode: KugouRadioMode) {
        val continuePlayback = radioLoadedCallback()
        viewModel.selectRadioMode(mode) { songs, loaded ->
            continuePlayback(songs, loaded)
            scope.launch { snackbar.showSnackbar("已切换至「${loaded.title}」", withDismissAction = true) }
        }
    }

    // 主导航的标题栏由 MainActivity 提供，首页只绘制内容。
    KugouTheme {
        val insets = LocalPlayerAwareWindowInsets.current.asPaddingValues()
        val direction = LocalLayoutDirection.current
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            BoxWithConstraints(
                Modifier
                    .widthIn(max = 1120.dp)
                    .fillMaxSize()
                    .padding(
                        start = insets.calculateStartPadding(direction),
                        end = insets.calculateEndPadding(direction),
                    ),
            ) {
                val landscape = isLandscapeTwoPane()
                val songColumns = adaptiveListColumns(minColumnWidth = 340.dp, maxColumns = 2)
                val wideHeader = landscape && maxWidth >= 680.dp

                val searchBarCard: @Composable (Modifier) -> Unit = { mod ->
                    Surface(
                        onClick = { navController.navigate("kugou/search") },
                        modifier = mod,
                        shape = CircleShape,
                        color = AppStyle.surfaces.cardBackground,
                        border = AppStyle.hairlineBorder,
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                    ) {
                        Row(
                            Modifier.heightIn(min = 44.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                "搜索歌曲、歌手、歌单",
                                Modifier.weight(1f).padding(start = 9.dp),
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = insets.calculateTopPadding() + 8.dp),
                ) {
                    // 顶部固定搜索栏与三段式 Tab，在任意滚动位置均可一键切换频道。
                    if (wideHeader) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            searchBarCard(Modifier.weight(1f))
                            Box(Modifier.widthIn(max = 360.dp)) {
                                KugouSegmentedControl(
                                    labels = KugouHomeTab.entries.map { it.label },
                                    selectedIndex = selectedTab.ordinal,
                                    onSelect = { selectedTab = KugouHomeTab.entries[it] },
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            searchBarCard(Modifier.fillMaxWidth())
                            KugouSegmentedControl(
                                labels = KugouHomeTab.entries.map { it.label },
                                selectedIndex = selectedTab.ordinal,
                                onSelect = { selectedTab = KugouHomeTab.entries[it] },
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    LazyColumn(
                        state = activeListState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = insets.calculateBottomPadding() + 24.dp),
                    ) {
                        if (state.loading) {
                            item("loading") {
                                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
                            }
                        }
                        state.error?.let { err ->
                            item("home_error") { KugouMessage(err, viewModel::refresh, isError = true) }
                        }

                        when (selectedTab) {
                            KugouHomeTab.RADIO -> {
                                if (needsLogin) {
                                    item("radio_auth") {
                                        KugouAuthNotice(
                                            message = if (account.status == KugouAccountStatus.EXPIRED) {
                                                "酷狗授权已过期。重新登录可继续使用私人电台和每日推荐。"
                                            } else {
                                                "登录酷狗账号后可使用私人电台和每日推荐。"
                                            },
                                            onOpenSettings = { navController.navigate("settings/kugou") },
                                        )
                                    }
                                } else {
                                    item("radio_hero") {
                                        KugouRadioHero(
                                            song = radioSong,
                                            mode = state.radioMode,
                                            pendingMode = state.pendingRadioMode,
                                            loading = state.loading || state.radioLoading,
                                            isActive = radioActive,
                                            isPlaying = radioActive && isPlaying,
                                            onRefresh = ::refreshRadio,
                                            onPlay = ::toggleRadio,
                                            onSelectMode = ::selectRadioMode,
                                        )
                                        (state.radioError ?: data.errors["radio"] ?: data.errors["radioSongs"])?.let { message ->
                                            KugouMessage(message, {
                                                val failedMode = state.radioErrorMode
                                                if (failedMode != null && failedMode != state.radioMode) {
                                                    viewModel.selectRadioMode(failedMode, radioLoadedCallback())
                                                } else refreshRadio()
                                            }, isError = true)
                                        }
                                        if (data.radioSongs.isEmpty() && !state.loading && !state.radioLoading) {
                                            KugouMessage(
                                                if (account.status == KugouAccountStatus.SIGNED_IN) "暂无个人推荐，请稍后刷新。"
                                                else "登录酷狗账号，开启个人推荐。账号可在设置中管理。"
                                            )
                                        }
                                    }
                                    if (data.radioSongs.isNotEmpty()) {
                                        item("radio_queue_title") {
                                            KugouSectionTitle(
                                                title = "电台待播队列",
                                                action = "换一批",
                                                subtitle = state.radioMode.subtitle,
                                                onAction = ::refreshRadio,
                                            )
                                        }
                                        itemsInGridRows(
                                            items = data.radioSongs,
                                            columns = songColumns,
                                            key = { index, song -> "radio_${index}_${song.id}" },
                                        ) { index, song ->
                                            KugouSongRow(
                                                song = song,
                                                navController = navController,
                                                onPlay = { playback(data.radioSongs, index, state.radioMode.title, state.radioMode.playlistId) },
                                            )
                                        }
                                    }
                                }

                                item("discover_title") {
                                    KugouSectionTitle("更多发现")
                                }
                                item("discover_bento") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        KugouDiscoverBentoCard(
                                            title = "排行榜",
                                            subtitle = "浏览酷狗飙升与热歌榜",
                                            icon = Icons.Rounded.Leaderboard,
                                            onClick = { navController.navigate("kugou/browse/ranks") },
                                            modifier = Modifier.weight(1f),
                                        )
                                        KugouDiscoverBentoCard(
                                            title = "新歌速递",
                                            subtitle = if (data.newSongs.isNotEmpty()) "最新上架 ${data.newSongs.size} 首好声音" else "最新上架的好声音",
                                            icon = Icons.Rounded.AutoAwesome,
                                            onClick = { showNewSongsSheet = true },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }

                            KugouHomeTab.DAILY -> {
                                if (needsLogin) {
                                    item("daily_auth") {
                                        KugouAuthNotice(
                                            message = if (account.status == KugouAccountStatus.EXPIRED) {
                                                "酷狗授权已过期，请重新登录查看每日推荐。"
                                            } else {
                                                "每日推荐需要账号授权，可通过设置管理账号。"
                                            },
                                            onOpenSettings = { navController.navigate("settings/kugou") },
                                        )
                                    }
                                } else {
                                    item("daily_banner") {
                                        KugouDailySummaryBanner(
                                            songCount = data.dailySongs.size,
                                            onPlayAll = { playSection(data.dailySongs, "每日推荐") },
                                        )
                                        (data.errors["daily"] ?: data.errors["dailySongs"])?.let {
                                            KugouMessage(it, viewModel::refresh, isError = true)
                                        }
                                        if (data.dailySongs.isEmpty() && !state.loading) {
                                            KugouMessage("今日暂无推荐，请稍后刷新。")
                                        }
                                    }
                                    itemsInGridRows(
                                        items = data.dailySongs,
                                        columns = songColumns,
                                        key = { index, song -> "daily_${index}_${song.id}" },
                                    ) { index, song ->
                                        KugouSongRow(
                                            song = song,
                                            navController = navController,
                                            onPlay = { playback(data.dailySongs, index, "每日推荐") },
                                        )
                                    }
                                }
                            }

                            KugouHomeTab.PLAYLISTS -> {
                                val createdPlaylists = if (myPlaylistsCurrent) myPlaylists.createdPlaylists else emptyList()
                                val collectedPlaylists = if (myPlaylistsCurrent) myPlaylists.collectedPlaylists else emptyList()
                                item("my_playlists_title") {
                                    KugouSectionTitle("我的歌单", "查看全部", subtitle = "账号创建及默认歌单") {
                                        navController.navigate("kugou/my-playlists")
                                    }
                                    when (account.status) {
                                        KugouAccountStatus.RESTORING -> KugouMessage("正在恢复酷狗账号…")
                                        KugouAccountStatus.SIGNED_OUT, KugouAccountStatus.EXPIRED -> KugouAuthNotice(
                                            if (account.status == KugouAccountStatus.EXPIRED) {
                                                "酷狗授权已过期，请重新登录查看我的歌单。"
                                            } else {
                                                "登录酷狗账号，查看我的歌单。"
                                            },
                                            onOpenSettings = { navController.navigate("settings/kugou") },
                                        )
                                        KugouAccountStatus.SIGNED_IN -> {
                                            if (!myPlaylistsCurrent || myPlaylists.loading) {
                                                KugouLoadingStatus("正在加载我的歌单…", Modifier.padding(horizontal = 16.dp))
                                            }
                                            if (myPlaylistsCurrent) {
                                                myPlaylists.error?.let { KugouMessage(it, viewModel::refreshMyPlaylists, isError = true) }
                                                if (!myPlaylists.loading && myPlaylists.error == null && createdPlaylists.isEmpty()) {
                                                    KugouMessage(if (collectedPlaylists.isEmpty()) "此账号暂无歌单。" else "暂无自建或默认歌单。")
                                                }
                                            }
                                        }
                                    }
                                }
                                if (account.status == KugouAccountStatus.SIGNED_IN && createdPlaylists.isNotEmpty()) {
                                    groupedListItems(
                                        items = createdPlaylists.take(6),
                                        columns = songColumns,
                                        keyPrefix = "my_pl",
                                        itemId = { it.listId },
                                    ) { playlist ->
                                        KugouAccountPlaylistRow(playlist, account.accountScope.orEmpty(), navController)
                                    }
                                }
                                if (account.status == KugouAccountStatus.SIGNED_IN && collectedPlaylists.isNotEmpty()) {
                                    item("collected_playlists_title") {
                                        KugouSectionTitle("收藏歌单", "查看全部", subtitle = "账号收藏的他人歌单") {
                                            navController.navigate("kugou/my-playlists?section=collected")
                                        }
                                    }
                                    groupedListItems(
                                        items = collectedPlaylists.take(6),
                                        columns = songColumns,
                                        keyPrefix = "col_pl",
                                        itemId = { it.listId },
                                    ) { playlist ->
                                        KugouAccountPlaylistRow(playlist, account.accountScope.orEmpty(), navController)
                                    }
                                }

                                item("recommend_playlists_title") {
                                    KugouSectionTitle("推荐歌单", "更多", subtitle = "此刻大家都在收藏") {
                                        navController.navigate("kugou/browse/playlists")
                                    }
                                    val error = data.errors["playlists"]
                                    if (error != null) KugouMessage(error, viewModel::refresh, isError = true)
                                    else if (data.playlists.isEmpty() && !state.loading && state.error == null) {
                                        KugouMessage("暂无推荐歌单，请稍后刷新。")
                                    }
                                }
                                if (data.playlists.isNotEmpty()) {
                                    groupedListItems(
                                        items = data.playlists,
                                        columns = songColumns,
                                        keyPrefix = "rec_pl",
                                        itemId = { it.id },
                                    ) { collection ->
                                        KugouCollectionRow(collection, "playlist", navController, compact = true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewSongsSheet) {
        KugouNewSongsSheet(
            songs = data.newSongs,
            error = data.errors["new"] ?: data.errors["newSongs"],
            loading = state.loading,
            navController = navController,
            onRefresh = viewModel::refresh,
            onPlayAll = { playSection(data.newSongs, "新歌速递") },
            onPlaySong = { index -> playback(data.newSongs, index, "新歌速递") },
            onDismiss = { showNewSongsSheet = false },
        )
    }
}

/**
 * 窄屏将列表收进同一张 SaltGroupedCard 内并用细线分隔；宽屏按列拆为独立列表卡，避免单行过宽。
 */
private fun <T> LazyListScope.groupedListItems(
    items: List<T>,
    columns: Int,
    keyPrefix: String,
    itemId: (T) -> String,
    rowContent: @Composable (T) -> Unit,
) {
    if (columns <= 1) {
        item("${keyPrefix}_group") {
            SaltGroupedCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                items.forEachIndexed { index, item ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 80.dp, end = 14.dp),
                            thickness = Dp.Hairline,
                            color = AppStyle.surfaces.hairlineColor,
                        )
                    }
                    rowContent(item)
                }
            }
        }
    } else {
        itemsInGridRows(
            items = items,
            columns = columns,
            key = { index, item -> "${keyPrefix}_${index}_${itemId(item)}" },
        ) { _, item ->
            SaltGroupedCard(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                rowContent(item)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KugouRadioHero(
    song: MediaMetadata?,
    mode: KugouRadioMode,
    pendingMode: KugouRadioMode?,
    loading: Boolean,
    isActive: Boolean,
    isPlaying: Boolean,
    onRefresh: () -> Unit,
    onPlay: () -> Unit,
    onSelectMode: (KugouRadioMode) -> Unit,
) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val gradient = if (dark) listOf(Color(0xFFB8143C), Color(0xFF7F0D29), Color(0xFF3D0613))
    else listOf(Color(0xFFE6154A), Color(0xFFC5103E), Color(0xFF990B30))
    val shownMode = pendingMode ?: mode
    val status = when {
        loading && pendingMode != null -> "正在切换至${pendingMode.title}…"
        isPlaying -> "正在播放 · 点击暂停"
        isActive -> "电台已暂停 · 点击继续"
        else -> mode.subtitle
    }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .shadow(14.dp, RoundedCornerShape(22.dp), ambientColor = Color(0x33E6154A), spotColor = Color(0x55E6154A))
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(gradient)),
    ) {
        // 两枚半透明光晕对应参考卡片的背景层次，不额外加载图片。
        Box(
            Modifier.align(Alignment.TopEnd).offset(x = 20.dp, y = (-20).dp).size(180.dp)
                .background(Color.White.copy(alpha = 0.08f), CircleShape),
        )
        Box(
            Modifier.align(Alignment.BottomEnd).offset(x = (-40).dp, y = 30.dp).size(120.dp)
                .background(Color.White.copy(alpha = 0.05f), CircleShape),
        )
        val narrow = maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.5f
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 152.dp)
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    KugouRadioMode.entries.forEach { entry ->
                        val selected = entry == shownMode
                        Row(
                            Modifier
                                .height(30.dp)
                                .clip(CircleShape)
                                .background(if (selected) Color.White else Color.White.copy(alpha = 0.18f), CircleShape)
                                .border(0.5.dp, Color.White.copy(alpha = if (selected) 1f else 0.30f), CircleShape)
                                .clickable(enabled = !loading && !selected) { onSelectMode(entry) }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (entry == KugouRadioMode.HEART) {
                                Icon(
                                    Icons.Rounded.Favorite,
                                    null,
                                    Modifier.size(12.dp),
                                    tint = if (selected) Color(0xFFC5103E) else Color.White,
                                )
                            }
                            Text(
                                entry.title,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (selected) Color(0xFFC5103E) else Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .clickable(enabled = !loading, onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loading) CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.Refresh, "刷新${shownMode.title}", Modifier.size(16.dp), tint = Color.White)
                }
            }
            Spacer(Modifier.height(10.dp))
            if (narrow) {
                KugouRadioText(song, mode, status, isPlaying)
                KugouRadioArtwork(
                    song, mode, isPlaying, true, loading, onPlay,
                    Modifier.align(Alignment.End).padding(top = 12.dp),
                )
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) { KugouRadioText(song, mode, status, isPlaying) }
                    // 加载中也允许点击，由 onPlay 给出明确反馈，避免首屏按钮静默无响应。
                    KugouRadioArtwork(song, mode, isPlaying, true, loading, onPlay)
                }
            }
        }
    }
}

@Composable
private fun KugouRadioText(song: MediaMetadata?, mode: KugouRadioMode, status: String, isPlaying: Boolean) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (isPlaying) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf(10.dp, 14.dp, 8.dp).forEach { barHeight ->
                        Box(Modifier.width(2.5.dp).height(barHeight).clip(RoundedCornerShape(2.dp)).background(Color.White))
                    }
                }
            } else {
                Icon(Icons.Rounded.Radio, null, Modifier.size(12.dp), tint = Color.White.copy(alpha = 0.8f))
            }
            Text(
                status,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            song?.title ?: "开启${mode.title}",
            modifier = Modifier.padding(top = 3.dp),
            fontSize = 17.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            song?.artists?.joinToString("、") { it.name }?.ifBlank { "未知歌手" } ?: "点击播放，听见新的喜欢",
            modifier = Modifier.padding(top = 3.dp),
            fontSize = 12.sp,
            color = Color.White.copy(alpha = 0.82f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun KugouRadioArtwork(
    song: MediaMetadata?,
    mode: KugouRadioMode,
    isPlaying: Boolean,
    enabled: Boolean,
    loading: Boolean,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                rotation.animateTo(rotation.value + 360f, animationSpec = tween(16_000, easing = LinearEasing))
                rotation.snapTo(rotation.value % 360f)
            }
        }
    }
    Box(modifier.size(82.dp)) {
        Box(
            Modifier
                .align(Alignment.TopStart)
                .size(78.dp)
                .shadow(6.dp, CircleShape, ambientColor = Color(0x59000000), spotColor = Color(0x59000000))
                .clip(CircleShape)
                .background(Color(0xFF12131F))
                .border(2.dp, Color.White.copy(alpha = 0.3f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            // 播放时唱片缓慢旋转，暂停后保留角度。
            KugouCover(
                song?.getThumbnailModel(),
                Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation.value % 360f },
                cornerRadius = 39.dp,
            )
            Box(
                Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0E0F16))
                    .border(2.dp, Color.White.copy(alpha = 0.4f), CircleShape),
            )
        }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .size(40.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, onClick = onPlay),
            contentAlignment = Alignment.Center,
        ) {
            Surface(Modifier.size(36.dp), shape = CircleShape, color = Color.White, shadowElevation = 6.dp) {
                Box(contentAlignment = Alignment.Center) {
                    if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Color(0xFFE6154A), strokeWidth = 2.dp)
                    else Icon(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (isPlaying) "暂停${mode.title}" else "播放${mode.title}",
                        Modifier.size(20.dp),
                        tint = Color(0xFFE6154A),
                    )
                }
            }
        }
    }
}

@Composable
private fun KugouDailySummaryBanner(
    songCount: Int,
    onPlayAll: () -> Unit,
) {
    val today = remember { LocalDate.now() }
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val badgeGradient = if (dark) listOf(Color(0xFFB8143C), Color(0xFF7F0D29))
    else listOf(Color(0xFFE6154A), Color(0xFFC92569))

    SaltGroupedCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(badgeGradient)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "${today.monthValue}月",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.9f),
                        lineHeight = 11.sp,
                    )
                    Text(
                        "${today.dayOfMonth}",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        lineHeight = 20.sp,
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "今日每日推荐",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (songCount > 0) "每日口味更新 · 共 $songCount 首" else "根据你的口味每天更新",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            SaltPrimaryActionButton(
                onClick = onPlayAll,
                height = 34.dp,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                Text("播放全部", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun KugouDiscoverBentoCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = AppShapes.Medium,
        color = AppStyle.surfaces.cardBackground,
        border = AppStyle.hairlineBorder,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Icon(
                    Icons.Rounded.ChevronRight,
                    null,
                    Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KugouNewSongsSheet(
    songs: List<MediaMetadata>,
    error: String?,
    loading: Boolean,
    navController: NavController,
    onRefresh: () -> Unit,
    onPlayAll: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AppShapes.BottomSheetTop,
        containerColor = AppStyle.surfaces.sheetBackground,
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 580.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("新歌速递", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        if (songs.isNotEmpty()) "最新上架的好声音 · ${songs.size} 首" else "最新上架的好声音",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (songs.isNotEmpty()) {
                    SaltPrimaryActionButton(
                        onClick = {
                            onPlayAll()
                            onDismiss()
                        },
                        height = 34.dp,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                        Text("播放全部", fontSize = 12.sp)
                    }
                }
            }
            when {
                error != null -> KugouMessage(error, onRefresh, isError = true)
                songs.isEmpty() && !loading -> KugouMessage("暂无新歌，请稍后刷新。")
                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                ) {
                    itemsIndexed(songs, key = { index, song -> "new_sheet_${index}_${song.id}" }) { index, song ->
                        KugouSongRow(song, navController, onPlay = { onPlaySong(index) })
                    }
                }
            }
        }
    }
}

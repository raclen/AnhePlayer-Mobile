package com.dd3boh.outertune.ui.screens.online

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.netease.NeteaseSongItem
import com.dd3boh.outertune.ui.dialog.StandardDialogProperties
import com.dd3boh.outertune.ui.dialog.standardDialogModifier
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltIconActionButton
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSectionTitle
import com.dd3boh.outertune.ui.theme.SaltSoftHeroCard
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.ui.utils.accountPlaylistRoute
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.NeteaseRecommendViewModel
import com.dd3boh.outertune.viewmodels.NeteaseTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 网易云音乐推荐专区
 *
 * 采用 SaltUI 方案 B（封面沉浸 · 柔雾唱片头图）：
 * 顶部融合账号微胶囊 + 圆润药丸切换 + 柔雾主题沉浸头图 + Salt 高亮曲目列表。
 */
@Composable
fun NeteaseRecommendScreen(
    navController: NavController,
    viewModel: NeteaseRecommendViewModel = hiltViewModel(),
) {
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val snackbarHostState = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()

    val uiState by viewModel.uiState.collectAsState()
    val profile = uiState.profile
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)

    val currentMediaMetadata by playerConnection?.mediaMetadata?.collectAsState()
        ?: remember { mutableStateOf(null) }
    val isPlaying = playerConnection?.isPlaying?.collectAsState()?.value == true

    var showLogoutConfirm by remember { mutableStateOf(false) }

    val insets = LocalPlayerAwareWindowInsets.current.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val contentPadding = PaddingValues(
        start = insets.calculateStartPadding(direction) + 16.dp,
        end = insets.calculateEndPadding(direction) + 16.dp,
        top = insets.calculateTopPadding() + 8.dp,
        bottom = insets.calculateBottomPadding() + 24.dp,
    )

    // 播放指定歌曲或全部
    fun playSongs(songs: List<NeteaseSongItem>, startIndex: Int, title: String) {
        if (songs.isEmpty()) {
            scope.launch { snackbarHostState.showSnackbar("当前列表为空，无法播放") }
            return
        }
        scope.launch {
            val mediaMetadataList = songs.map { it.toMediaMetadata() }
            withContext(Dispatchers.IO) {
                mediaMetadataList.forEach { database.insert(it) }
            }
            playerConnection?.playQueue(
                ListQueue(
                    playlistId = "netease_${uiState.currentTab.name.lowercase()}",
                    title = title,
                    items = mediaMetadataList,
                    startIndex = startIndex.coerceIn(songs.indices),
                )
            )
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val landscape = isLandscapeTwoPane()

        val (currentSongs, tabTitle, tabDesc, tabCover) = when (uiState.currentTab) {
            NeteaseTab.RADAR -> uiState.radarResult.let { Quadruple(it.songs, it.title, it.description, it.coverUrl) }
            NeteaseTab.DAILY -> Quadruple(
                uiState.dailySongs,
                "每日推荐",
                "早安，为你挑好今日精选好歌",
                uiState.dailySongs.firstOrNull()?.coverUrl,
            )
            NeteaseTab.PLAYLISTS -> Quadruple(emptyList(), "我的歌单", "浏览在网易云创建或收藏的歌单", null)
        }
        val isPlaylists = uiState.currentTab == NeteaseTab.PLAYLISTS
        val login = viewModel::openLoginDialog
        val refresh = viewModel::refreshCurrentTab
        val openPlaylist: (LxPlaylistInfo) -> Unit = {
            uiState.accountScope?.let { accountScope -> navController.navigate(accountPlaylistRoute(it, accountScope)) }
        }
        val tabs: @Composable () -> Unit = {
            SaltZonePillTabs(
                items = NeteaseTab.entries,
                selected = uiState.currentTab,
                label = { it.title },
                onSelect = viewModel::switchTab,
            )
        }
        val accountHeader: @Composable () -> Unit = {
            if (profile != null) {
                SaltZoneAccountPillBar(
                    nickname = profile.nickname.ifBlank { "网易云音乐用户" },
                    avatarUrl = profile.avatarUrl,
                    badgeText = if (profile.isVip) "VIP" else null,
                    onPillClick = {
                        val hint = listOf(profile.accountHint, profile.signature)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        if (hint.isNotBlank()) {
                            scope.launch { snackbarHostState.showSnackbar(hint) }
                        }
                    },
                    onRefresh = refresh,
                    onLogout = { showLogoutConfirm = true },
                    refreshEnabled = !uiState.isLoading,
                )
            } else {
                UnloggedHeroCard(onLoginClick = login)
            }
        }
        val banner: @Composable () -> Unit = {
            NeteaseHeroCard(
                title = tabTitle,
                description = tabDesc,
                coverUrl = tabCover,
                songCount = currentSongs.size,
                playlistCount = uiState.playlists.size,
                tab = uiState.currentTab,
                onPlayAll = { playSongs(currentSongs, 0, tabTitle) },
                onShufflePlay = { playSongs(currentSongs.shuffled(), 0, "$tabTitle (随机)") },
            )
        }
        val list: @Composable (PaddingValues, Boolean) -> Unit = { padding, includeHeader ->
            val listState = key(uiState.currentTab) { rememberLazyListState() }
            LoadMoreOnScroll(
                listState,
                enabled = isPlaylists && uiState.playlists.isNotEmpty() && uiState.playlistNextOffset != null &&
                    !uiState.isLoading && uiState.error == null && uiState.playlistPageError == null,
                onLoadMore = viewModel::loadMorePlaylists,
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (includeHeader) item("account_header") { accountHeader() }
                if (profile == null) {
                    item("unlogged_features") { UnloggedFeaturesList(onLoginClick = login) }
                } else {
                    item("tabs") { tabs() }
                    if (uiState.isLoading) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    uiState.error?.let { message ->
                        item("error") {
                            MusicZoneErrorRow(message, onRetry = refresh)
                        }
                    }
                    if (includeHeader && !isPlaylists) {
                        item("tab_banner") { banner() }
                    }
                    if (isPlaylists) {
                        if (uiState.playlists.isNotEmpty()) {
                            item("playlists_title") {
                                SaltSectionTitle(
                                    title = "创建与收藏的歌单 (${uiState.playlists.size}${if (uiState.playlistNextOffset != null) "+" else ""})",
                                    modifier = Modifier.padding(top = 2.dp, bottom = 0.dp),
                                )
                            }
                        }
                        items(uiState.playlists, key = { it.id }) { playlist ->
                            MusicZonePlaylistRow(playlist) { openPlaylist(playlist) }
                        }
                        if (!uiState.isLoading && uiState.error == null) {
                            val pageError = uiState.playlistPageError
                            if (pageError != null) {
                                item("page_error") {
                                    MusicZoneErrorRow(pageError, onRetry = viewModel::loadMorePlaylists)
                                }
                            } else if (uiState.playlistNextOffset != null) {
                                item("more") {
                                    SaltSecondaryActionButton(
                                        onClick = viewModel::loadMorePlaylists,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("加载更多歌单")
                                    }
                                }
                            } else if (uiState.playlists.isEmpty()) {
                                item("empty_playlists") {
                                    MusicZoneEmptyCard("暂未创建或收藏歌单")
                                }
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = currentSongs,
                            key = { index, song -> "$index:${song.id}" },
                        ) { index, song ->
                            val isCurrent = currentMediaMetadata?.id == "wy_${song.id}"
                            val subText = if (song.albumName.isNotBlank()) {
                                "${song.singer} · ${song.albumName}"
                            } else {
                                song.singer
                            }
                            SaltZoneSongRow(
                                mediaItem = remember(song) { song.toMediaMetadata().toMediaItem() },
                                title = song.name,
                                subtitle = subText,
                                thumbnailUrl = song.coverUrl,
                                durationSeconds = song.durationSeconds,
                                isActive = isCurrent,
                                isPlaying = isCurrent && isPlaying,
                                swipeEnabled = swipeEnabled,
                                snackbarHostState = snackbarHostState,
                                badgeText = song.reason,
                                onClick = {
                                    if (isCurrent) {
                                        playerConnection?.player?.togglePlayPause()
                                    } else {
                                        playSongs(currentSongs, index, tabTitle)
                                    }
                                },
                            )
                        }
                        if (!uiState.isLoading && uiState.error == null && currentSongs.isEmpty()) {
                            item("empty_songs") {
                                MusicZoneEmptyCard("暂无推荐曲目，可点击右上角刷新重试")
                            }
                        }
                    }
                }
            }
        }
        if (landscape) {
            LandscapeDetailSplit(
                insetsPadding = insets,
                leftWeight = if (profile == null) 0.45f else 0.39f,
                leftContent = {
                    Column(
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        accountHeader()
                        if (profile != null) banner()
                    }
                },
                rightContent = { padding -> list(padding, false) },
            )
        } else {
            list(contentPadding, true)
        }

        // 登录弹窗
        if (uiState.isLoginDialogOpen) {
            NeteaseLoginDialog(
                qrState = uiState.qrState,
                onDismiss = { viewModel.closeLoginDialog() },
                onRefreshQr = { viewModel.startQrLogin() },
                onStopQr = viewModel::stopQrLogin,
                onSubmitCookie = viewModel::loginWithCookie,
            )
        }

        // 退出登录二次确认对话框
        if (showLogoutConfirm) {
            AlertDialog(
                modifier = Modifier.standardDialogModifier(),
                properties = StandardDialogProperties,
                shape = AppShapes.Large,
                containerColor = AppStyle.surfaces.sheetBackground,
                tonalElevation = 0.dp,
                onDismissRequest = { showLogoutConfirm = false },
                title = { Text("退出登录") },
                text = { Text("确定要退出当前网易云音乐账号吗？退出后将无法查看账号歌单和专属推荐。") },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.logout()
                            showLogoutConfirm = false
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("退出")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLogoutConfirm = false }) {
                        Text("取消")
                    }
                }
            )
        }
    }
}

/**
 * 未登录时的 SaltUI 柔雾引导卡片（跟随全局主题与动态取色）
 */
@Composable
private fun UnloggedHeroCard(
    onLoginClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    SaltSoftHeroCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Waves,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "网易云音乐专区",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = "仅读取本账号专属推荐与歌单",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = "授权网易云音乐账号后，即可收听私人雷达与每日推荐，浏览创建或收藏的歌单。",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                lineHeight = 20.sp,
            )

            SaltPrimaryActionButton(
                onClick = onLoginClick,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("扫码或网页授权登录")
            }
        }
    }
}

/**
 * 方案 B：柔雾唱片沉浸 Hero 卡片（每日推荐配实时日历封面，私人雷达配专属唱片头图）
 */
@Composable
private fun NeteaseHeroCard(
    title: String,
    description: String,
    coverUrl: String?,
    songCount: Int,
    playlistCount: Int,
    tab: NeteaseTab,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tagIcon = when (tab) {
        NeteaseTab.RADAR -> Icons.Rounded.Radio
        NeteaseTab.DAILY -> Icons.Rounded.CalendarToday
        NeteaseTab.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
    }
    val tagLabel = when (tab) {
        NeteaseTab.RADAR -> if (songCount > 0) "每日品味雷达 · $songCount 首" else "每日品味雷达"
        NeteaseTab.DAILY -> if (songCount > 0) "晨间专属推荐 · $songCount 首" else "晨间专属推荐"
        NeteaseTab.PLAYLISTS -> if (playlistCount > 0) "账号歌单 · $playlistCount 张" else "账号歌单"
    }

    SaltSoftHeroCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (tab) {
                NeteaseTab.DAILY -> SaltHeroCalendarCover(size = 82.dp)
                NeteaseTab.RADAR, NeteaseTab.PLAYLISTS -> {
                    Surface(
                        modifier = Modifier.size(82.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.primary.copy(alpha = 0.12f),
                        border = AppStyle.hairlineBorder,
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                    ) {
                        if (!coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = coverUrl,
                                contentDescription = title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                colors.primary.copy(alpha = 0.85f),
                                                lerp(colors.primary, Color(0xFF14151D), 0.38f),
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = tagIcon,
                                    contentDescription = null,
                                    tint = colors.onPrimary,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = tagIcon,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = tagLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = title,
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (description.isNotBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (tab != NeteaseTab.PLAYLISTS) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SaltPrimaryActionButton(
                            onClick = onPlayAll,
                            enabled = songCount > 0,
                            height = 34.dp,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                            Text("全部播放", maxLines = 1)
                        }

                        SaltIconActionButton(
                            onClick = onShufflePlay,
                            enabled = songCount > 0,
                            size = 34.dp,
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = "随机播放", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * 未登录时的三大特色功能分组列表
 */
@Composable
private fun UnloggedFeaturesList(
    onLoginClick: () -> Unit,
) {
    SaltZoneFeatureListCard(
        title = "登录后解锁",
        features = listOf(
            SaltZoneFeatureItem(
                icon = Icons.Rounded.Radio,
                title = "私人雷达",
                subtitle = "每天为你更新 35 首专属歌曲，发现更合口味的音乐",
            ),
            SaltZoneFeatureItem(
                icon = Icons.Rounded.Whatshot,
                title = "每日推荐",
                subtitle = "每天清晨六点更新，听见新歌与值得收藏的宝藏旋律",
            ),
            SaltZoneFeatureItem(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                title = "我的歌单",
                subtitle = "浏览在网易云音乐创建或收藏的歌单",
            ),
        ),
        onItemClick = onLoginClick,
    )
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)

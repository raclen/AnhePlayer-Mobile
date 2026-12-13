package com.dd3boh.outertune.ui.screens.online

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.dd3boh.outertune.ui.dialog.StandardDialogProperties
import com.dd3boh.outertune.ui.dialog.standardDialogModifier
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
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
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.netease.NeteaseAccountProfile
import com.dd3boh.outertune.source.netease.NeteaseSongItem
import com.dd3boh.outertune.ui.component.CoverImage
import com.dd3boh.outertune.ui.utils.accountPlaylistRoute
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.viewmodels.NeteaseRecommendViewModel
import com.dd3boh.outertune.viewmodels.NeteaseTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 网易云音乐推荐专区
 *
 * 网易云账号登录、私人雷达、每日推荐歌曲与账号歌单。
 */
@Composable
fun NeteaseRecommendScreen(
    navController: NavController,
    viewModel: NeteaseRecommendViewModel = hiltViewModel()
) {
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val snackbarHostState = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()

    val uiState by viewModel.uiState.collectAsState()
    val profile = uiState.profile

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
                    startIndex = startIndex.coerceIn(songs.indices)
                )
            )
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val landscape = isLandscapeTwoPane()

        val (currentSongs, tabTitle, tabDesc, tabCover) = when (uiState.currentTab) {
            NeteaseTab.RADAR -> uiState.radarResult.let { Quadruple(it.songs, it.title, it.description, it.coverUrl) }
            NeteaseTab.DAILY -> Quadruple(
                uiState.dailySongs, "每日推荐", "每天更新，发现专属好歌", uiState.dailySongs.firstOrNull()?.coverUrl,
            )
            NeteaseTab.PLAYLISTS -> Quadruple(emptyList(), "我的歌单", "浏览在网易云创建或收藏的歌单", null)
        }
        val isPlaylists = uiState.currentTab == NeteaseTab.PLAYLISTS
        val login = viewModel::openLoginDialog
        val refresh = viewModel::refreshCurrentTab
        val openPlaylist: (LxPlaylistInfo) -> Unit = {
            uiState.accountScope?.let { scope -> navController.navigate(accountPlaylistRoute(it, scope)) }
        }
        val tabs: @Composable () -> Unit = {
            PrimaryTabRow(
                selectedTabIndex = uiState.currentTab.ordinal,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
            ) {
                NeteaseTab.entries.forEach { tab ->
                    Tab(
                        selected = uiState.currentTab == tab,
                        onClick = { viewModel.switchTab(tab) },
                        text = { Text(tab.title) },
                        icon = {
                            val icon = when (tab) {
                                NeteaseTab.RADAR -> Icons.Rounded.Radio
                                NeteaseTab.DAILY -> Icons.Rounded.Whatshot
                                NeteaseTab.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
                            }
                            Icon(icon, contentDescription = null, Modifier.size(18.dp))
                        },
                    )
                }
            }
        }
        val accountHeader: @Composable () -> Unit = {
            if (profile != null) LoggedInHeader(profile, refresh) { showLogoutConfirm = true }
            else UnloggedHeroCard(onLoginClick = login)
        }
        val banner: @Composable () -> Unit = {
            TabBanner(
                title = tabTitle,
                description = tabDesc,
                coverUrl = tabCover,
                songCount = currentSongs.size,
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
                verticalArrangement = Arrangement.spacedBy(if (landscape) 10.dp else 14.dp),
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
                    if (includeHeader) item("tab_banner") { banner() }
                    if (isPlaylists) {
                        items(uiState.playlists, key = { it.id }) { playlist ->
                            MusicZonePlaylistRow(playlist) { openPlaylist(playlist) }
                        }
                        if (!uiState.isLoading && uiState.error == null) {
                            val pageError = uiState.playlistPageError
                            if (pageError != null) item("page_error") {
                                MusicZoneErrorRow(pageError, onRetry = viewModel::loadMorePlaylists)
                            } else if (uiState.playlistNextOffset != null) item("more") {
                                OutlinedButton(onClick = viewModel::loadMorePlaylists, modifier = Modifier.fillMaxWidth()) {
                                    Text("加载更多歌单")
                                }
                            } else if (uiState.playlists.isEmpty()) item("empty_playlists") {
                                Text("暂未创建或收藏歌单", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        itemsIndexed(currentSongs) { index, song ->
                            val isCurrent = currentMediaMetadata?.id == "wy_${song.id}"
                            NeteaseSongListItem(
                                index = index + 1, song = song, isActive = isCurrent, isPlaying = isCurrent && isPlaying,
                                onClick = { playSongs(currentSongs, index, tabTitle) },
                            )
                        }
                        if (!uiState.isLoading && uiState.error == null && currentSongs.isEmpty()) item("empty_songs") {
                            Text("暂无推荐曲目，可刷新重试", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
 * 已登录时的顶部卡片
 */
@Composable
private fun LoggedInHeader(
    profile: NeteaseAccountProfile,
    onRefresh: () -> Unit,
    onLogoutClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 用户头像
            if (profile.avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = profile.avatarUrl,
                    contentDescription = profile.nickname,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.AccountCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            // 昵称与简介
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = profile.nickname.ifBlank { "网易云音乐用户" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (profile.isVip) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color(0xFFE53935), Color(0xFFFF5252))
                                    ),
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "VIP",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }

                Spacer(Modifier.height(3.dp))

                Text(
                    text = if (profile.signature.isNotBlank()) {
                        "${profile.accountHint} · ${profile.signature}"
                    } else {
                        profile.accountHint
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 刷新与退出登录
            IconButton(onClick = onRefresh) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "刷新",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onLogoutClick) {
                Icon(
                    Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = "退出登录",
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
                )
            }
        }
    }
}

/**
 * 未登录时的唯美引导大卡片
 */
@Composable
private fun UnloggedHeroCard(
    onLoginClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFE53935),
                            Color(0xFFB71C1C)
                        )
                    )
                )
                .padding(22.dp)
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Whatshot,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "网易云音乐专属推荐",
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "解锁专属于你的私人音乐品味",
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                Text(
                    text = "授权网易云音乐账号后，即可收听私人雷达与每日推荐，查看创建或收藏的歌单。",
                    modifier = Modifier.widthIn(max = 360.dp),
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 20.sp
                )

                Spacer(Modifier.height(20.dp))

                Button(
                    onClick = onLoginClick,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFFC62828)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "立即授权登录",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Tab 核心内容横幅与操作按钮
 */
@Composable
private fun TabBanner(
    title: String,
    description: String,
    coverUrl: String?,
    songCount: Int,
    tab: NeteaseTab,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit
) {
    val colors = MaterialTheme.colorScheme

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 封面或专属视觉图标
                Surface(
                    modifier = Modifier.size(64.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.primary.copy(alpha = 0.1f)
                ) {
                    if (!coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = coverUrl,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            val icon = when (tab) {
                                NeteaseTab.RADAR -> Icons.Rounded.Radio
                                NeteaseTab.DAILY -> Icons.Rounded.CalendarToday
                                NeteaseTab.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
                            }
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (songCount > 0) {
                        Box(
                            modifier = Modifier
                                .background(
                                    color = colors.primary.copy(alpha = 0.08f),
                                    shape = CircleShape
                                )
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "精选收录 $songCount 首",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.primary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (description.isNotBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 20.sp,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 歌单目录不建立播放队列，进入单张歌单后再选曲。
            if (tab != NeteaseTab.PLAYLISTS) Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPlayAll,
                    enabled = songCount > 0,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("全部播放")
                }

                FilledTonalButton(
                    onClick = onShufflePlay,
                    enabled = songCount > 0,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("随机播放")
                }
            }
        }
    }
}

/**
 * 网易云单曲列表项
 */
@Composable
private fun NeteaseSongListItem(
    index: Int,
    song: NeteaseSongItem,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else Color.Transparent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 序号
            Text(
                text = index.toString().padStart(2, '0'),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.width(28.dp)
            )

            // 封面
            Surface(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(8.dp)),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                CoverImage(
                    model = song.coverUrl?.takeIf { it.isNotBlank() },
                    contentDescription = song.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(Modifier.width(12.dp))

            // 歌名、歌手与推荐标签
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = song.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(3.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 推荐理由胶囊标签（若有）
                    if (!song.reason.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .background(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(4.dp)
                                )
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = song.reason,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }

                    val subText = if (song.albumName.isNotBlank()) {
                        "${song.singer} · ${song.albumName}"
                    } else {
                        song.singer
                    }
                    Text(
                        text = subText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 时长
            if (song.durationSeconds > 0) {
                val durText = "%02d:%02d".format(song.durationSeconds / 60, song.durationSeconds % 60)
                Text(
                    text = durText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

/**
 * 未登录时的三大特色卡片
 */
@Composable
private fun UnloggedFeaturesList(
    onLoginClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "专区特权功能",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp)
        )

        FeatureGuideItem(
            icon = Icons.Rounded.Radio,
            title = "私人雷达",
            desc = "每天为你更新 35 首专属歌曲，发现更合口味的音乐。",
            tag = "算法定制",
            onClick = onLoginClick
        )

        FeatureGuideItem(
            icon = Icons.Rounded.Whatshot,
            title = "每日推荐",
            desc = "每天清晨六点更新，听见新歌与值得收藏的宝藏旋律。",
            tag = "晨间更新",
            onClick = onLoginClick
        )

        FeatureGuideItem(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            title = "我的歌单",
            desc = "浏览在网易云音乐创建或收藏的歌单。",
            tag = "我的歌单",
            onClick = onLoginClick
        )
    }
}

@Composable
private fun FeatureGuideItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    desc: String,
    tag: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = colors.surfaceContainerLowest
        ),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f)),
        elevation = CardDefaults.cardElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
            draggedElevation = 0.dp,
            disabledElevation = 0.dp
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .background(
                            color = colors.primary.copy(alpha = 0.1f),
                            shape = RoundedCornerShape(14.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(Modifier.width(12.dp))

                // 窄屏或大字体下允许标签换行，避免挤压标题。
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .background(
                                color = colors.primary.copy(alpha = 0.08f),
                                shape = CircleShape
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Icon(
                    Icons.Rounded.Lock,
                    contentDescription = "需登录",
                    tint = colors.outline,
                    modifier = Modifier.size(16.dp)
                )
            }

            Text(
                text = desc,
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = 20.sp,
                color = colors.onSurfaceVariant
            )
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)

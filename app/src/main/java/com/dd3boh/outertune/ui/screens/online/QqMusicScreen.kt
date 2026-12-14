package com.dd3boh.outertune.ui.screens.online

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.source.qq.qqWebLogin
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
import com.dd3boh.outertune.viewmodels.QqMusicTab
import com.dd3boh.outertune.viewmodels.QqMusicViewModel
import com.dd3boh.outertune.viewmodels.QqQrUiState
import kotlinx.coroutines.launch

private enum class QqTopSection(val title: String) {
    RECOMMEND("猜你喜欢"),
    PLAYLISTS("我的歌单"),
}

@Composable
internal fun QqMusicScreen(navController: NavController, viewModel: QqMusicViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val qrState by viewModel.qrState.collectAsState()
    val profile = state.profile
    var loginOpen by remember { mutableStateOf(false) }
    var logoutOpen by remember { mutableStateOf(false) }
    LaunchedEffect(profile) {
        // 原生扫码登录成功后账号流会更新 profile，登录页随之关闭。
        if (profile != null) loginOpen = false
    }
    val connection = LocalPlayerConnection.current
    val currentSong = connection?.mediaMetadata?.collectAsState()?.value
    val isPlaying = connection?.isPlaying?.collectAsState()?.value == true
    val (swipeEnabled) = rememberPreference(SwipeToQueueKey, true)
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val insets = LocalPlayerAwareWindowInsets.current.asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    val padding = PaddingValues(
        start = insets.calculateStartPadding(layoutDirection) + 16.dp,
        end = insets.calculateEndPadding(layoutDirection) + 16.dp,
        top = insets.calculateTopPadding() + 8.dp,
        bottom = insets.calculateBottomPadding() + 24.dp,
    )
    val inRecommendations = state.tab == QqMusicTab.RECOMMEND

    fun play(index: Int) {
        if (state.accountScope == null || index !in state.songs.indices) return
        connection?.playQueue(ListQueue(title = "QQ 音乐 · 猜你喜欢", items = state.songs, startIndex = index), replace = true)
    }

    fun playShuffled() {
        if (state.accountScope == null || state.songs.isEmpty()) return
        connection?.playQueue(ListQueue(title = "QQ 音乐 · 猜你喜欢 (随机)", items = state.songs.shuffled(), startIndex = 0), replace = true)
    }

    val accountHeader: @Composable () -> Unit = {
        if (profile == null) {
            QqUnloggedHeroCard(
                restoring = state.restoring,
                signingOut = state.signingOut,
                onLoginClick = { loginOpen = true },
            )
        } else {
            SaltZoneAccountPillBar(
                nickname = profile.nickname.ifBlank { "QQ 音乐账号" },
                avatarUrl = profile.avatarUrl,
                badgeText = "已登录",
                onPillClick = {
                    scope.launch { snackbar.showSnackbar("仅显示当前 QQ 音乐账号内容") }
                },
                onRefresh = viewModel::refresh,
                onLogout = { logoutOpen = true },
                refreshEnabled = !state.loading && !state.signingOut,
                logoutEnabled = !state.signingOut,
            )
        }
    }

    val recommendHero: @Composable () -> Unit = {
        QqRecommendHeroCard(
            coverUrl = state.songs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
            songCount = state.songs.size,
            onPlayAll = { play(0) },
            onShufflePlay = ::playShuffled,
        )
    }

    val content: @Composable (PaddingValues, Boolean) -> Unit = { listPadding, includeHeader ->
        val listState = key(state.tab) { rememberLazyListState() }
        LoadMoreOnScroll(
            listState,
            enabled = !inRecommendations && state.playlists.isNotEmpty() && state.nextOffset != null && !state.loading && state.error == null,
            onLoadMore = viewModel::loadMore,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = listPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (includeHeader) item("account") { accountHeader() }
            if (profile == null) {
                if (!state.restoring && !state.signingOut) {
                    item("unlogged_features") {
                        SaltZoneFeatureListCard(
                            title = "登录后解锁",
                            features = listOf(
                                SaltZoneFeatureItem(
                                    icon = Icons.Rounded.AutoAwesome,
                                    title = "猜你喜欢",
                                    subtitle = "根据你的 QQ 音乐听歌习惯实时推荐专属歌曲",
                                ),
                                SaltZoneFeatureItem(
                                    icon = Icons.Rounded.LibraryMusic,
                                    title = "创建的歌单",
                                    subtitle = "浏览和播放当前账号自己创建的全部歌单",
                                ),
                                SaltZoneFeatureItem(
                                    icon = Icons.Rounded.FavoriteBorder,
                                    title = "收藏的歌单",
                                    subtitle = "同步你在 QQ 音乐收藏的精选歌单",
                                ),
                            ),
                            onItemClick = { loginOpen = true },
                        )
                    }
                }
            } else {
                item("tabs") {
                    SaltZonePillTabs(
                        items = QqTopSection.entries,
                        selected = if (inRecommendations) QqTopSection.RECOMMEND else QqTopSection.PLAYLISTS,
                        label = { it.title },
                        onSelect = { section ->
                            when (section) {
                                QqTopSection.RECOMMEND -> viewModel.select(QqMusicTab.RECOMMEND)
                                QqTopSection.PLAYLISTS -> if (inRecommendations) viewModel.select(QqMusicTab.CREATED)
                            }
                        },
                    )
                }
                if (!inRecommendations) {
                    item("playlist_filters") {
                        SaltZonePillTabs(
                            items = listOf(QqMusicTab.CREATED, QqMusicTab.COLLECTED),
                            selected = state.tab,
                            label = { it.label },
                            onSelect = viewModel::select,
                        )
                    }
                }
                if (state.loading) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                state.error?.let { error -> item("error") { MusicZoneErrorRow(error, viewModel::retry) } }
                if (inRecommendations) {
                    if (includeHeader) item("recommend_hero") { recommendHero() }
                    itemsIndexed(state.songs, key = { index, song -> "$index:${song.id}" }) { index, song ->
                        val isCurrent = currentSong?.id == song.id
                        val artistText = remember(song.artists, song.album) {
                            val artists = song.artists.joinToString(" / ") { it.name }
                            val album = song.album?.title.orEmpty()
                            listOf(artists, album).filter { it.isNotBlank() }.joinToString(" · ")
                        }
                        SaltZoneSongRow(
                            mediaItem = remember(song) { song.toMediaItem() },
                            title = song.title,
                            subtitle = artistText,
                            thumbnailUrl = song.thumbnailUrl,
                            durationSeconds = song.duration,
                            isActive = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            swipeEnabled = swipeEnabled,
                            snackbarHostState = snackbar,
                            onClick = {
                                if (isCurrent) connection.player.togglePlayPause() else play(index)
                            },
                        )
                    }
                    if (!state.loading && state.error == null && state.songs.isEmpty()) {
                        item("empty_songs") { MusicZoneEmptyCard("当前账号暂无推荐歌曲") }
                    }
                } else {
                    if (state.playlists.isNotEmpty()) {
                        item("playlists_heading") {
                            SaltSectionTitle(
                                title = "${state.tab.label} (${state.playlists.size}${if (state.nextOffset != null) "+" else ""})",
                                modifier = Modifier.padding(top = 2.dp, bottom = 0.dp),
                            )
                        }
                    }
                    items(state.playlists, key = { it.id }) { playlist ->
                        MusicZonePlaylistRow(playlist) {
                            state.accountScope?.let { navController.navigate(accountPlaylistRoute(playlist, it)) }
                        }
                    }
                    if (!state.loading && state.error == null) {
                        if (state.nextOffset != null) {
                            item("more") {
                                SaltSecondaryActionButton(
                                    onClick = viewModel::loadMore,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("加载更多歌单") }
                            }
                        } else if (state.playlists.isEmpty()) {
                            item("empty_playlists") {
                                MusicZoneEmptyCard(
                                    if (state.tab == QqMusicTab.CREATED) "还没有创建歌单" else "还没有收藏歌单"
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (isLandscapeTwoPane() && profile != null) {
            LandscapeDetailSplit(
                insetsPadding = insets,
                leftWeight = 0.38f,
                leftContent = {
                    Column(
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        accountHeader()
                        if (inRecommendations) recommendHero()
                    }
                },
                rightContent = { listPadding -> content(listPadding, false) },
            )
        } else {
            content(padding, true)
        }
        if (loginOpen) {
            QqMusicLogin(
                viewModel = viewModel,
                qrState = qrState,
                onClose = { loginOpen = false },
            )
        }
        if (logoutOpen) {
            AlertDialog(
                modifier = Modifier.standardDialogModifier(),
                properties = StandardDialogProperties,
                shape = AppShapes.Large,
                containerColor = AppStyle.surfaces.sheetBackground,
                tonalElevation = 0.dp,
                onDismissRequest = { logoutOpen = false },
                title = { Text("退出 QQ 音乐") },
                text = { Text("退出后，本机不再显示该账号的专属推荐和歌单。") },
                confirmButton = {
                    Button(
                        onClick = { logoutOpen = false; viewModel.logout() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) { Text("退出") }
                },
                dismissButton = { TextButton(onClick = { logoutOpen = false }) { Text("取消") } },
            )
        }
    }
}

@Composable
private fun QqUnloggedHeroCard(
    restoring: Boolean,
    signingOut: Boolean,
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
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "QQ 音乐专区",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = "仅读取本账号猜你喜欢与个人歌单",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (restoring || signingOut) {
                Text(
                    text = if (restoring) "正在读取账号…" else "正在安全退出…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                Text(
                    text = "使用 QQ 扫码、微信扫码或 QQ 音乐官方网页登录，查看你的猜你喜欢、创建的歌单和收藏的歌单。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    lineHeight = 20.sp,
                )
                SaltPrimaryActionButton(
                    onClick = onLoginClick,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("登录 QQ 音乐")
                }
            }
        }
    }
}

@Composable
private fun QqRecommendHeroCard(
    coverUrl: String?,
    songCount: Int,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    SaltSoftHeroCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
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
                        contentDescription = "猜你喜欢",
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
                                        lerp(colors.primary, Color(0xFF14151D), 0.36f),
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = colors.onPrimary,
                            modifier = Modifier.size(34.dp),
                        )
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
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = if (songCount > 0) "个性精选 · $songCount 首" else "个性精选",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "猜你喜欢",
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = "根据你的 QQ 音乐听歌口味实时推荐",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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

@Composable
private fun QqMusicLogin(
    viewModel: QqMusicViewModel,
    qrState: QqQrUiState,
    onClose: () -> Unit,
) {
    var method by rememberSaveable { mutableStateOf(QqLoginMethod.QQ_QR) }
    var verify by remember { mutableIntStateOf(0) }
    var reload by remember { mutableIntStateOf(0) }
    fun selectMethod(tab: QqLoginMethod) {
        if (method == tab) return
        method = tab
        verify = 0
        reload = 0
    }
    val isWechatScan = method == QqLoginMethod.WECHAT_QR
    val isQqScan = method == QqLoginMethod.QQ_QR
    val webSession = remember(method, reload) { qqWebLogin.forLoginAttempt() }
    var webQrCaptureAllowed by remember(webSession) { mutableStateOf(false) }
    // 原生轮询仅用于微信；QQ 的出码与确认必须在同一官方网页会话中完成。
    DisposableEffect(method) {
        if (isWechatScan) viewModel.startQrLogin() else viewModel.stopQrLogin()
        onDispose { viewModel.stopQrLogin() }
    }
    MusicLoginPage(
        title = "QQ 音乐登录",
        onBack = onClose,
        // 只有确实显示待扫码二维码时允许截图，账号确认、授权和普通网页保持保护。
        securePolicy = if (
            (isQqScan && webQrCaptureAllowed) || (isWechatScan && qrState.qrBitmap != null && !qrState.isSuccess && !qrState.isExpired)
        ) SecureFlagPolicy.SecureOff else SecureFlagPolicy.SecureOn,
        tabs = {
            SingleChoiceSegmentedButtonRow {
                QqLoginMethod.entries.forEachIndexed { index, tab ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index, count = QqLoginMethod.entries.size),
                        onClick = { selectMethod(tab) },
                        selected = method == tab,
                        icon = {},
                    ) { Text(tab.label, maxLines = 1) }
                }
            }
        },
        tabCount = QqLoginMethod.entries.size,
        actions = {
            if (isWechatScan) {
                IconButton(onClick = viewModel::startQrLogin) { Icon(Icons.Rounded.Refresh, "刷新二维码") }
            } else {
                TextButton(onClick = { verify++ }) { Text("验证登录") }
                IconButton(onClick = { reload++ }) {
                    Icon(Icons.Rounded.Refresh, if (isQqScan) "刷新二维码" else "重新加载网页")
                }
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                method.hint,
                Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(Modifier.weight(1f)) {
                if (isWechatScan) {
                    QqNativeQrTab(state = qrState, onRefresh = viewModel::startQrLogin)
                } else {
                    key(webSession) {
                        MusicWebLoginPane(
                            session = webSession,
                            desktopLayout = true,
                            entryAction = qqScanWebEntry.takeIf { isQqScan },
                            onSubmitCookie = { cookie, isCurrent ->
                                val error = viewModel.signIn(cookie, isCurrent)
                                if (error == null) onClose()
                                error
                            },
                            manualCheck = verify,
                            reload = 0,
                            freshSessionOnly = true,
                            onRestartLogin = { reload++ },
                            onQrCaptureAllowed = if (isQqScan) ({ allowed -> webQrCaptureAllowed = allowed }) else null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QqNativeQrTab(state: QqQrUiState, onRefresh: () -> Unit) {
    val qrBitmap = state.qrBitmap
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(250.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .border(AppStyle.hairlineBorder, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                state.isLoading -> CircularProgressIndicator()
                qrBitmap != null -> {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "QQ 音乐微信登录二维码",
                        modifier = Modifier.fillMaxSize().padding(10.dp),
                        filterQuality = FilterQuality.None,
                    )
                    if (state.isExpired || state.isSuccess) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.78f))
                                .clickable(onClick = onRefresh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(36.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    if (state.isSuccess) "登录成功" else "二维码已过期\n点击刷新",
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
                state.error != null -> Text(
                    state.error.orEmpty(),
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                else -> CircularProgressIndicator()
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            state.statusText,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (state.isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        SaltSecondaryActionButton(onClick = onRefresh) {
            Text("刷新二维码")
        }
    }
}

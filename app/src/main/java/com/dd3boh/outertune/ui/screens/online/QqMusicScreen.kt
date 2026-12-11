package com.dd3boh.outertune.ui.screens.online

import android.net.Uri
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.source.qq.QqQrKind
import com.dd3boh.outertune.source.qq.qqWebLogin
import com.dd3boh.outertune.source.account.MusicWebCookieSeed
import com.dd3boh.outertune.ui.screens.search.OnlineSongRow
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.ui.utils.accountPlaylistRoute
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.QqMusicTab
import com.dd3boh.outertune.viewmodels.QqMusicViewModel
import com.dd3boh.outertune.viewmodels.QqQrUiState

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

    val account: @Composable () -> Unit = {
        ElevatedCard(Modifier.fillMaxWidth()) {
            if (profile == null) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("你的 QQ 音乐", style = MaterialTheme.typography.titleLarge)
                    if (state.restoring || state.signingOut) {
                        Text(if (state.restoring) "正在读取账号…" else "正在安全退出…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        Text("使用 QQ 扫码、微信扫码或 QQ 音乐官方网页登录，查看你的猜你喜欢、创建的歌单和收藏的歌单。")
                        Button(onClick = { loginOpen = true }) { Text("登录 QQ 音乐") }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (profile.avatarUrl != null) {
                        AsyncImage(profile.avatarUrl, null, Modifier.size(42.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    } else {
                        Icon(Icons.Rounded.AccountCircle, null, Modifier.size(42.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(profile.nickname.ifBlank { "QQ 音乐账号" }, style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("已登录 · 仅显示本账号内容", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = viewModel::refresh, enabled = !state.loading && !state.signingOut) {
                        Icon(Icons.Rounded.Refresh, "刷新")
                    }
                    IconButton(onClick = { logoutOpen = true }, enabled = !state.signingOut) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, "退出登录")
                    }
                }
            }
        }
    }
    val content: @Composable (PaddingValues, Boolean) -> Unit = { listPadding, showAccount ->
        val listState = key(state.tab) { rememberLazyListState() }
        LoadMoreOnScroll(
            listState,
            enabled = !inRecommendations && state.playlists.isNotEmpty() && state.nextOffset != null && !state.loading && state.error == null,
            onLoadMore = viewModel::loadMore,
        )
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (showAccount) item("account") { account() }
            if (profile != null) {
                item("tabs") {
                    PrimaryTabRow(selectedTabIndex = if (inRecommendations) 0 else 1) {
                        Tab(inRecommendations, onClick = { viewModel.select(QqMusicTab.RECOMMEND) }, text = { Text("猜你喜欢") })
                        Tab(!inRecommendations, onClick = { if (inRecommendations) viewModel.select(QqMusicTab.CREATED) }, text = { Text("我的歌单") })
                    }
                }
                if (!inRecommendations) item("playlist_filters") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(QqMusicTab.CREATED, QqMusicTab.COLLECTED).forEach { tab ->
                            FilterChip(state.tab == tab, onClick = { viewModel.select(tab) }, label = { Text(tab.label) })
                        }
                    }
                }
                if (state.loading) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                state.error?.let { error -> item("error") { MusicZoneErrorRow(error, viewModel::retry) } }
                if (inRecommendations) {
                    if (state.songs.isNotEmpty()) item("play_all") { Button(onClick = { play(0) }) { Text("播放推荐歌曲") } }
                    itemsIndexed(state.songs, key = { _, song -> song.id }) { index, song ->
                        OnlineSongRow(song, currentSong?.id, isPlaying, swipeEnabled, snackbar, index + 1) {
                            if (currentSong?.id == song.id) connection.player.togglePlayPause() else play(index)
                        }
                    }
                    if (!state.loading && state.error == null && state.songs.isEmpty()) item("empty_songs") {
                        Text("当前账号暂无推荐歌曲", Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    items(state.playlists, key = { it.id }) { playlist ->
                        MusicZonePlaylistRow(playlist) {
                            state.accountScope?.let { navController.navigate(accountPlaylistRoute(playlist, it)) }
                        }
                    }
                    if (!state.loading && state.error == null) {
                        if (state.nextOffset != null) item("more") {
                            OutlinedButton(onClick = viewModel::loadMore, modifier = Modifier.fillMaxWidth()) { Text("加载更多歌单") }
                        } else if (state.playlists.isEmpty()) item("empty_playlists") {
                            Text(if (state.tab == QqMusicTab.CREATED) "还没有创建歌单" else "还没有收藏歌单", Modifier.padding(12.dp))
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (isLandscapeTwoPane() && profile != null) {
            LandscapeDetailSplit(insets, leftWeight = 0.38f, leftContent = { account() }, rightContent = { content(it, false) })
        } else {
            content(padding, true)
        }
        if (loginOpen) {
            QqMusicLogin(
                viewModel = viewModel,
                qrState = qrState,
                onClose = { loginOpen = false },
                onSubmit = viewModel::signIn,
            )
        }
        if (logoutOpen) {
            AlertDialog(
                onDismissRequest = { logoutOpen = false },
                title = { Text("退出 QQ 音乐") },
                text = { Text("退出后，本机不再显示该账号的专属推荐和歌单。") },
                confirmButton = { TextButton(onClick = { logoutOpen = false; viewModel.logout() }) { Text("退出") } },
                dismissButton = { TextButton(onClick = { logoutOpen = false }) { Text("取消") } },
            )
        }
    }
}

@Composable
private fun QqMusicLogin(
    viewModel: QqMusicViewModel,
    qrState: QqQrUiState,
    onClose: () -> Unit,
    onSubmit: suspend (String) -> String?,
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
    val qrKind = when (method) {
        QqLoginMethod.QQ_QR -> QqQrKind.QQ
        QqLoginMethod.WECHAT_QR -> QqQrKind.WECHAT
        QqLoginMethod.WEB -> null
    }
    val webContinuation = qrState.webContinuation.takeIf { method == QqLoginMethod.QQ_QR }
    val webAttempt = if (method == QqLoginMethod.WEB) reload else 0
    val webSession = remember(method, webContinuation, webAttempt) { qqWebLogin.forLoginAttempt() }
    // 切换页签或关闭登录页时取消上一个二维码的轮询。
    DisposableEffect(method) {
        if (qrKind != null) viewModel.startQrLogin(qrKind) else viewModel.stopQrLogin()
        onDispose { viewModel.stopQrLogin() }
    }
    MusicLoginPage(
        title = "QQ 音乐登录",
        onBack = onClose,
        // 原生扫码页保留系统截图；网页登录开启保护，避免截到账号信息。
        securePolicy = if (qrKind != null && webContinuation == null) SecureFlagPolicy.SecureOff else SecureFlagPolicy.SecureOn,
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
            if (method == QqLoginMethod.WEB) {
                TextButton(onClick = { verify++ }) { Text("验证登录") }
                IconButton(onClick = { reload++ }) { Icon(Icons.Rounded.Refresh, "重新加载网页") }
            } else {
                if (webContinuation != null) {
                    TextButton(onClick = { verify++ }) { Text("验证登录") }
                }
                IconButton(onClick = { if (webContinuation != null) reload++ else viewModel.refreshQr() }) {
                    Icon(Icons.Rounded.Refresh, "刷新二维码")
                }
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                if (webContinuation != null) "QQ 已确认扫码，请在下方官方页面完成授权；无需重新扫码。" else method.hint,
                Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(Modifier.weight(1f)) {
                if (method == QqLoginMethod.WEB) {
                    key(webSession) {
                        MusicWebLoginPane(
                            session = webSession,
                            desktopLayout = true,
                            onSubmitCookie = { cookie ->
                                val error = onSubmit(cookie)
                                if (error == null) onClose()
                                error
                            },
                            manualCheck = verify,
                            reload = 0,
                            freshSessionOnly = true,
                            onRestartLogin = { reload++ },
                        )
                    }
                } else if (webContinuation != null) {
                    key(webContinuation) {
                        MusicWebLoginPane(
                            session = webSession,
                            desktopLayout = true,
                            initialUrl = webContinuation.url,
                            initialCookies = webContinuation.cookies.map { MusicWebCookieSeed(it.origin, it.header) },
                            freshSessionOnly = true,
                            expectedCallbackState = Uri.parse(webContinuation.url).getQueryParameter("state"),
                            onRestartLogin = viewModel::refreshQr,
                            onSubmitCookie = { cookie ->
                                val error = onSubmit(cookie)
                                if (error == null) onClose()
                                error
                            },
                            manualCheck = verify,
                            reload = reload,
                        )
                    }
                } else {
                    QqNativeQrTab(
                        state = qrState,
                        onRefresh = viewModel::refreshQr,
                        onWebLogin = if (method == QqLoginMethod.QQ_QR) {
                            { selectMethod(QqLoginMethod.WEB) }
                        } else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun QqNativeQrTab(state: QqQrUiState, onRefresh: () -> Unit, onWebLogin: (() -> Unit)?) {
    val qrBitmap = state.qrBitmap
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(250.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                state.isLoading -> CircularProgressIndicator()
                qrBitmap != null -> {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "QQ 音乐登录二维码",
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
        OutlinedButton(onClick = onRefresh) {
            Text("刷新二维码")
        }
        if (onWebLogin != null) {
            TextButton(onClick = onWebLogin) {
                Text("改用网页登录")
            }
        }
    }
}

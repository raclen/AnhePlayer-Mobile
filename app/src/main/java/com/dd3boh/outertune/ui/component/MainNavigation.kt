package com.dd3boh.outertune.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Badge
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.ShowKugouKey
import com.dd3boh.outertune.constants.ShowNeteaseRecommendKey
import com.dd3boh.outertune.constants.ShowQishuiZoneKey
import com.dd3boh.outertune.constants.ShowQqZoneKey
import com.dd3boh.outertune.constants.ShowRadioKey
import com.dd3boh.outertune.constants.StartupPage
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.screens.Screens
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.LocalLiquidGlassEnabled
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.utils.rememberPreference
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val DrawerSpringSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 420f,
)

private val DrawerRowShape = RoundedCornerShape(12.dp)
private val DrawerVersionBadgeShape = RoundedCornerShape(6.dp)

private data class MenuItem(
    val route: String,
    val title: String,
    val icon: ImageVector,
    val isSelected: (String?) -> Boolean,
)

/**
 * SaltUI 推拉式抽屉状态，保持与原 DrawerValue 语义兼容，并持久化抽屉分组折叠状态。
 */
@Stable
class SaltPushDrawerState(
    initialValue: DrawerValue = DrawerValue.Closed,
    initialOnlineExpanded: Boolean = true,
    initialLocalExpanded: Boolean = true,
) {
    private val progressAnim = Animatable(if (initialValue == DrawerValue.Open) 1f else 0f)

    var targetValue: DrawerValue by mutableStateOf(initialValue)
        private set

    var onlineExpanded: Boolean by mutableStateOf(initialOnlineExpanded)
    var localExpanded: Boolean by mutableStateOf(initialLocalExpanded)

    val progress: Float
        get() = progressAnim.value

    val currentValue: DrawerValue
        get() = when {
            progressAnim.value >= 0.999f -> DrawerValue.Open
            progressAnim.value <= 0.001f -> DrawerValue.Closed
            else -> targetValue
        }

    val isOpen: Boolean
        get() = progressAnim.value > 0.001f || targetValue == DrawerValue.Open

    val isClosed: Boolean
        get() = progressAnim.value <= 0.001f && targetValue == DrawerValue.Closed

    suspend fun open() {
        targetValue = DrawerValue.Open
        progressAnim.animateTo(
            targetValue = 1f,
            animationSpec = DrawerSpringSpec,
        )
    }

    suspend fun close() {
        targetValue = DrawerValue.Closed
        progressAnim.animateTo(
            targetValue = 0f,
            animationSpec = DrawerSpringSpec,
        )
    }

    internal suspend fun snapProgress(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        progressAnim.snapTo(clamped)
        targetValue = if (clamped >= 0.5f) DrawerValue.Open else DrawerValue.Closed
    }

    internal suspend fun settle(velocityPxPerSec: Float, drawerWidthPx: Float) {
        val shouldOpen = when {
            velocityPxPerSec > 450f -> true
            velocityPxPerSec < -450f -> false
            else -> progressAnim.value >= 0.42f
        }
        targetValue = if (shouldOpen) DrawerValue.Open else DrawerValue.Closed
        val normalizedVelocity = if (drawerWidthPx > 0f) {
            (velocityPxPerSec / drawerWidthPx).coerceIn(-6f, 6f)
        } else {
            0f
        }
        progressAnim.animateTo(
            targetValue = if (shouldOpen) 1f else 0f,
            animationSpec = DrawerSpringSpec,
            initialVelocity = normalizedVelocity,
        )
    }

    companion object {
        val Saver: Saver<SaltPushDrawerState, Any> = listSaver(
            save = { state ->
                listOf(
                    state.targetValue == DrawerValue.Open,
                    state.onlineExpanded,
                    state.localExpanded,
                )
            },
            restore = { saved ->
                val isOpen = saved.getOrNull(0) == true
                val onlineExpanded = saved.getOrNull(1) ?: true
                val localExpanded = saved.getOrNull(2) ?: true
                SaltPushDrawerState(
                    initialValue = if (isOpen) DrawerValue.Open else DrawerValue.Closed,
                    initialOnlineExpanded = onlineExpanded,
                    initialLocalExpanded = localExpanded,
                )
            },
        )
    }
}

@Composable
fun rememberSaltPushDrawerState(
    initialValue: DrawerValue = DrawerValue.Closed,
): SaltPushDrawerState = rememberSaveable(saver = SaltPushDrawerState.Saver) {
    SaltPushDrawerState(initialValue = initialValue)
}

/**
 * 方案 C「瑞士极简双栏」推拉式抽屉容器：
 * - 抽屉与主内容同步水平平推，中间以 1px 极细垂直分割线无缝衔接，主页面保持 100% 比例不缩放。
 * - 展开时主页面覆极克制微暗遮罩并拦截误触，支持点击右侧主页面、左滑拖拽或系统返回键优雅收起。
 * - 关闭时支持左侧边缘向右拖拽拉出，避免抢占页面纵向滚动或横向列表手势。
 */
@Composable
fun SaltPushNavigationDrawer(
    drawerState: SaltPushDrawerState,
    gesturesEnabled: Boolean = true,
    drawerContent: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val hairlineColor = AppStyle.surfaces.hairlineColor

    BackHandler(enabled = drawerState.isOpen) {
        coroutineScope.launch { drawerState.close() }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        val drawerWidth = remember(maxWidth) {
            (maxWidth * 0.78f).coerceIn(272.dp, 320.dp)
        }
        val drawerWidthPx = with(density) { drawerWidth.toPx() }
        val edgeSwipeWidthPx = with(density) { 44.dp.toPx() }
        val progress = drawerState.progress

        val gestureModifier = Modifier.pointerInput(gesturesEnabled, drawerWidthPx) {
            if (!gesturesEnabled || drawerWidthPx <= 0f) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val startedOpen = drawerState.isOpen
                if (!startedOpen && down.position.x > edgeSwipeWidthPx) {
                    return@awaitEachGesture
                }

                var initialDelta = 0f
                val dragStart = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                    // 关闭态仅接管向右拖拽，展开态可双向跟手拖动（主要向左推回）
                    if (!startedOpen && over <= 0f) {
                        return@awaitHorizontalTouchSlopOrCancellation
                    }
                    if (startedOpen && over >= 0f && drawerState.progress >= 0.999f) {
                        return@awaitHorizontalTouchSlopOrCancellation
                    }
                    change.consume()
                    initialDelta = over
                } ?: return@awaitEachGesture

                val velocityTracker = VelocityTracker()
                velocityTracker.addPosition(dragStart.uptimeMillis, dragStart.position)
                var currentProgress = (drawerState.progress + initialDelta / drawerWidthPx).coerceIn(0f, 1f)
                coroutineScope.launch { drawerState.snapProgress(currentProgress) }

                horizontalDrag(dragStart.id) { change ->
                    val dx = change.positionChange().x
                    if (dx != 0f) {
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        currentProgress = (currentProgress + dx / drawerWidthPx).coerceIn(0f, 1f)
                        coroutineScope.launch { drawerState.snapProgress(currentProgress) }
                    }
                }

                val velocityX = velocityTracker.calculateVelocity().x
                coroutineScope.launch {
                    drawerState.settle(velocityX, drawerWidthPx)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(gestureModifier)
        ) {
            // 主界面内容层：随抽屉进度 100% 原比例无缝向右平推
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset {
                        IntOffset(
                            x = (drawerWidthPx * progress).roundToInt(),
                            y = 0,
                        )
                    }
            ) {
                content()

                // 展开或拖拽时覆盖极克制微暗遮罩并拦截误触，点击右侧任意区域即可推回抽屉
                if (progress > 0.001f) {
                    val maxScrimAlpha = if (isDark) 0.30f else 0.08f
                    val scrimInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = maxScrimAlpha * progress))
                            .clickable(
                                interactionSource = scrimInteraction,
                                indication = null,
                                onClickLabel = "关闭菜单",
                            ) {
                                coroutineScope.launch { drawerState.close() }
                            }
                    )
                }
            }

            // 左侧推拉抽屉本体：仅在展开或拖拽过程中挂载，避免后台无谓重绘与无障碍穿透
            if (progress > 0.001f || drawerState.targetValue == DrawerValue.Open) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(drawerWidth)
                        .offset {
                            IntOffset(
                                x = (-drawerWidthPx * (1f - progress)).roundToInt(),
                                y = 0,
                            )
                        }
                        .background(AppStyle.surfaces.sheetBackground)
                ) {
                    drawerContent()

                    // 方案 C 核心标识：抽屉与主页面交界处的 1px 极细垂直分割线
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(Dp.Hairline)
                            .background(hairlineColor)
                    )
                }
            }
        }
    }
}

/**
 * 主导航左侧推拉抽屉内容（SaltUI 方案 C：精密分组卡片 + 底部防误触双行操作坞）
 *
 * 结构保持原有顺序：
 * - 在线分组（可折叠）：排行榜、热门歌单、各平台专区与电台
 * - 本地分组（可折叠）：本地音乐、下载管理、最近播放
 * - 歌单（独立卡片）
 * - 底部固定操作坞：上排「设置 | 关于（未读红点）」、下排独立「退出应用」
 */
@Composable
fun MainNavigationDrawer(
    currentRoute: String?,
    currentServerId: String? = null,
    serverEntries: List<Pair<String, String>> = emptyList(),
    onNavigate: (String) -> Unit,
    drawerState: SaltPushDrawerState,
    hasUnreadUpdate: Boolean = false,
    onExitApp: () -> Unit = {},
) {
    val (showKugou) = rememberPreference(ShowKugouKey, defaultValue = true)
    val (showNeteaseRecommend) = rememberPreference(ShowNeteaseRecommendKey, defaultValue = true)
    val (showQq) = rememberPreference(ShowQqZoneKey, defaultValue = StartupPage.QQ.visibleByDefault)
    val (showQishui) = rememberPreference(ShowQishuiZoneKey, defaultValue = StartupPage.QISHUI.visibleByDefault)
    val (showRadio) = rememberPreference(ShowRadioKey, defaultValue = true)
    val qqTitle = stringResource(Screens.QqMusic.titleId)
    val qishuiTitle = stringResource(Screens.Qishui.titleId)

    val configuration = LocalConfiguration.current
    val compact = (configuration.screenWidthDp >= 840 || configuration.screenHeightDp < 520) &&
        LocalDensity.current.fontScale <= 1.2f
    val cardSpacing = if (compact) 8.dp else 10.dp

    // 在线项定义
    val onlineItems = remember(showKugou, showNeteaseRecommend, showQq, showQishui, showRadio, qqTitle, qishuiTitle) {
        buildList {
            add(
                MenuItem(
                    route = Screens.Toplist.route,
                    title = "排行榜",
                    icon = Icons.Rounded.Leaderboard,
                    isSelected = { it == Screens.Toplist.route || it == "kugou/browse/ranks" }
                )
            )
            add(
                MenuItem(
                    route = Screens.RecommendSheets.route,
                    title = "热门歌单",
                    icon = Icons.Rounded.Whatshot,
                    isSelected = { it == Screens.RecommendSheets.route || it == "kugou/browse/playlists" }
                )
            )
            if (showNeteaseRecommend) {
                add(
                    MenuItem(
                        route = Screens.NeteaseRecommend.route,
                        title = "网易云推荐",
                        icon = Icons.Rounded.Waves,
                        isSelected = { it == Screens.NeteaseRecommend.route }
                    )
                )
            }
            if (showKugou) {
                add(
                    MenuItem(
                        route = Screens.Kugou.route,
                        title = "酷狗专区",
                        icon = Icons.Rounded.Headphones,
                        isSelected = {
                            it == Screens.Kugou.route ||
                                (it?.startsWith("kugou/") == true && it != "kugou/browse/ranks" && it != "kugou/browse/playlists")
                        }
                    )
                )
            }
            if (showQq) {
                add(MenuItem(Screens.QqMusic.route, qqTitle, Screens.QqMusic.icon) { it == Screens.QqMusic.route })
            }
            if (StartupPage.QISHUI.isVisible(showQishui)) {
                add(MenuItem(Screens.Qishui.route, qishuiTitle, Screens.Qishui.icon) { it == Screens.Qishui.route })
            }
            if (showRadio) {
                add(
                    MenuItem(
                        route = Screens.Radio.route,
                        title = "电台",
                        icon = Icons.Rounded.Radio,
                        isSelected = { it == Screens.Radio.route }
                    )
                )
            }
        }
    }

    // 本地项定义
    val localItems = remember {
        listOf(
            MenuItem(
                route = Screens.Songs.route,
                title = "本地音乐",
                icon = Icons.Rounded.MusicNote,
                isSelected = { it == Screens.Songs.route }
            ),
            MenuItem(
                route = Screens.Download.route,
                title = "下载管理",
                icon = Icons.Rounded.Download,
                isSelected = { it == Screens.Download.route || it == "auto_playlist/downloaded" }
            ),
            MenuItem(
                route = "history",
                title = "最近播放",
                icon = Icons.Rounded.History,
                isSelected = { it == "history" }
            )
        )
    }

    // 当切换到属于分组的路由时自动确保对应分组展开
    LaunchedEffect(currentRoute) {
        if (currentRoute == "music_server/{serverId}" || onlineItems.any { it.isSelected(currentRoute) }) {
            drawerState.onlineExpanded = true
        }
        if (localItems.any { it.isSelected(currentRoute) }) {
            drawerState.localExpanded = true
        }
    }

    val isPlaylistsSelected = currentRoute == Screens.Playlists.route ||
        (currentRoute?.startsWith("local_playlist/") == true)
    val isSettingsSelected = currentRoute == Screens.Settings.route ||
        (currentRoute?.startsWith("settings/") == true && currentRoute != "settings/about")
    val isAboutSelected = currentRoute == "settings/about"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp)
    ) {
        // ── 顶部单行极简品牌栏 ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 4.dp,
                    end = 4.dp,
                    top = if (compact) 10.dp else 18.dp,
                    bottom = if (compact) 10.dp else 14.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.app_logo),
                contentDescription = null,
                modifier = Modifier
                    .size(if (compact) 30.dp else 34.dp)
                    .clip(AppShapes.Small)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = if (compact) 17.sp else 18.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = DrawerVersionBadgeShape,
                color = AppStyle.surfaces.cardBackground,
                border = AppStyle.hairlineBorder,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = AppStyle.surfaces.subText,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }

        // ── 中间可滚动主导航分组卡片 ──
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(cardSpacing),
        ) {
            // 在线分组卡片
            SaltGroupedCard {
                DrawerGroupHeader(
                    title = "在线",
                    expanded = drawerState.onlineExpanded,
                    compact = compact,
                    onToggle = { drawerState.onlineExpanded = !drawerState.onlineExpanded }
                )

                AnimatedVisibility(
                    visible = drawerState.onlineExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        onlineItems.forEach { item ->
                            DrawerNavRow(
                                title = item.title,
                                icon = item.icon,
                                selected = item.isSelected(currentRoute),
                                compact = compact,
                                onClick = { onNavigate(item.route) }
                            )
                        }
                        if (serverEntries.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                            serverEntries.forEach { (serverId, serverName) ->
                                DrawerNavRow(
                                    title = serverName,
                                    icon = Icons.Rounded.Dns,
                                    selected = currentRoute == "music_server/{serverId}" && currentServerId == serverId,
                                    compact = compact,
                                    onClick = { onNavigate("music_server/$serverId") },
                                )
                            }
                        }
                        DrawerNavRow(
                            title = if (serverEntries.isEmpty()) "添加音乐服务器" else "管理音乐服务器",
                            icon = Icons.Rounded.Dns,
                            selected = currentRoute == "settings/subsonic",
                            compact = compact,
                            onClick = { onNavigate("settings/subsonic") },
                        )
                    }
                }
            }

            // 本地分组卡片
            SaltGroupedCard {
                DrawerGroupHeader(
                    title = "本地",
                    expanded = drawerState.localExpanded,
                    compact = compact,
                    onToggle = { drawerState.localExpanded = !drawerState.localExpanded }
                )

                AnimatedVisibility(
                    visible = drawerState.localExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        localItems.forEach { item ->
                            DrawerNavRow(
                                title = item.title,
                                icon = item.icon,
                                selected = item.isSelected(currentRoute),
                                compact = compact,
                                onClick = { onNavigate(item.route) }
                            )
                        }
                    }
                }
            }

            // 歌单独立卡片
            SaltGroupedCard {
                Box(modifier = Modifier.padding(6.dp)) {
                    DrawerNavRow(
                        title = "歌单",
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        selected = isPlaylistsSelected,
                        compact = compact,
                        showTrailingChevron = true,
                        onClick = { onNavigate(Screens.Playlists.route) }
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
        }

        // ── 底部固定双行结构化操作坞 ──
        Spacer(Modifier.height(if (compact) 8.dp else 10.dp))
        SaltGroupedCard(
            modifier = Modifier.padding(bottom = if (compact) 10.dp else 14.dp),
        ) {
            // 上排：设置 | 关于（带未读更新红点）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 44.dp else 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DrawerDockTile(
                    title = "设置",
                    icon = Icons.Rounded.Settings,
                    selected = isSettingsSelected,
                    showBadge = false,
                    onClick = { onNavigate(Screens.Settings.route) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 10.dp)
                        .width(Dp.Hairline)
                        .background(AppStyle.surfaces.hairlineColor)
                )

                DrawerDockTile(
                    title = "关于",
                    icon = Icons.Rounded.Info,
                    selected = isAboutSelected,
                    showBadge = hasUnreadUpdate,
                    badgeDescription = stringResource(R.string.app_update_unread),
                    onClick = { onNavigate("settings/about") },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }

            HorizontalDivider(
                thickness = Dp.Hairline,
                color = AppStyle.surfaces.hairlineColor,
            )

            // 下排：独立「退出应用」防误触警示行
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 42.dp else 46.dp)
                    .clickable(onClick = onExitApp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.exit_app),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 卡片内分组折叠/展开标头
 */
@Composable
private fun DrawerGroupHeader(
    title: String,
    expanded: Boolean,
    compact: Boolean,
    onToggle: () -> Unit,
) {
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        label = "DrawerGroupArrow"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .heightIn(min = if (compact) 36.dp else 40.dp)
            .padding(horizontal = 14.dp, vertical = if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.3.sp,
            ),
            color = MaterialTheme.colorScheme.primary,
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = if (expanded) "收起" else "展开",
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.78f),
            modifier = Modifier
                .size(18.dp)
                .rotate(arrowRotation),
        )
    }
}

/**
 * SaltUI 方案 C 精密导航行：
 * 选中态采用 12.dp 同心圆角主题色半透明填充 + 1px 极细主题描边。
 */
@Composable
private fun DrawerNavRow(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    compact: Boolean,
    showTrailingChevron: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = AppStyle.surfaces

    Surface(
        onClick = onClick,
        shape = DrawerRowShape,
        color = if (selected) surfaces.activeRowBackground else Color.Transparent,
        border = if (selected) BorderStroke(Dp.Hairline, surfaces.activeRowBorder) else null,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (compact) 40.dp else 44.dp)
                .padding(horizontal = 10.dp, vertical = if (compact) 6.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) colors.primary else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showTrailingChevron) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = if (selected) colors.primary.copy(alpha = 0.85f) else colors.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * 底部操作坞双格按钮（设置 / 关于）
 */
@Composable
private fun DrawerDockTile(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    showBadge: Boolean,
    badgeDescription: String = "",
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = AppStyle.surfaces
    val contentTint = if (selected) colors.primary else colors.onSurface

    Row(
        modifier = modifier
            .background(if (selected) surfaces.activeRowBackground else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            if (showBadge) {
                Badge(
                    containerColor = colors.error,
                    modifier = Modifier
                        .offset(x = 3.dp, y = (-2).dp)
                        .size(7.dp)
                        .semantics { contentDescription = badgeDescription }
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = contentTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainNavigationTopBar(
    currentRoute: String?,
    currentServerTitle: String? = null,
    onOpenDrawer: () -> Unit,
    onSearch: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val title = when (currentRoute) {
        Screens.Songs.route -> stringResource(R.string.local_music)
        Screens.Download.route, "download" -> stringResource(R.string.download_manager)
        "history" -> stringResource(R.string.recent_played)
        Screens.Playlists.route -> "歌单"
        Screens.Toplist.route -> stringResource(R.string.toplist)
        Screens.RecommendSheets.route -> stringResource(R.string.recommend_sheets)
        Screens.NeteaseRecommend.route -> stringResource(R.string.netease_recommend)
        Screens.Kugou.route -> stringResource(R.string.kugou_zone)
        Screens.QqMusic.route -> stringResource(R.string.qq_music_zone)
        Screens.Qishui.route -> stringResource(R.string.qishui_music_zone)
        Screens.Settings.route -> stringResource(R.string.settings)
        "music_server/{serverId}" -> currentServerTitle?.takeIf(String::isNotBlank) ?: "音乐服务器"
        "settings/about" -> stringResource(R.string.about)
        else -> return
    }

    val showSearch = currentRoute == Screens.Songs.route || currentRoute == "history" ||
        currentRoute == Screens.Playlists.route || currentRoute == Screens.Kugou.route ||
        currentRoute == Screens.Toplist.route || currentRoute == Screens.RecommendSheets.route ||
        currentRoute == Screens.NeteaseRecommend.route || currentRoute == Screens.Download.route ||
        currentRoute == "download"

    if (LocalLiquidGlassEnabled.current) {
        LiquidGlassTopBar(
            title = title,
            navigationIcon = {
                LiquidGlassIconButton(onClick = onOpenDrawer) {
                    Icon(Icons.Rounded.Menu, contentDescription = "打开菜单")
                }
            },
            actions = {
                if (showSearch) {
                    LiquidGlassIconButton(onClick = onSearch) {
                        Icon(Icons.Rounded.Search, contentDescription = "搜索")
                    }
                }
            },
            windowInsets = TopBarInsets,
            scrollBehavior = scrollBehavior,
        )
        return
    }

    CenterAlignedTopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onOpenDrawer) {
                Icon(Icons.Rounded.Menu, contentDescription = "打开菜单")
            }
        },
        actions = {
            if (showSearch) {
                IconButton(onClick = onSearch) {
                    Icon(Icons.Rounded.Search, contentDescription = "搜索")
                }
            }
        },
        windowInsets = TopBarInsets,
        scrollBehavior = scrollBehavior,
    )
}

package com.dd3boh.outertune.ui.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.dd3boh.outertune.constants.AppBarHeight
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.theme.LiquidGlassBackdropState
import com.dd3boh.outertune.ui.theme.LocalLiquidGlassEnabled
import com.dd3boh.outertune.ui.theme.LocalMainBackdrop
import com.dd3boh.outertune.ui.theme.liquidGlass
import com.dd3boh.outertune.ui.theme.liquidGlassBackdrop
import com.dd3boh.outertune.ui.theme.rememberLiquidGlassBackdropState
import com.dd3boh.outertune.ui.utils.backToMain

/**
 * 流光玻璃圆形悬浮按钮（用于悬浮顶栏的菜单、返回、搜索及右下角定位浮标）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiquidGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    size: Dp = 44.dp,
    backdrop: LiquidGlassBackdropState? = LocalMainBackdrop.current,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val contentColor = MaterialTheme.colorScheme.onSurface
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .liquidGlass(
                backdrop = backdrop,
                shape = CircleShape,
                blurRadius = 20.dp,
                shadowElevation = 8.dp,
            )
            .combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/**
 * 流光玻璃全圆角悬浮胶囊容器（用于歌曲页、歌单页顶部悬浮操作胶囊）。
 */
@Composable
fun LiquidGlassPill(
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
    backdrop: LiquidGlassBackdropState? = LocalMainBackdrop.current,
    content: @Composable RowScope.() -> Unit,
) {
    val contentColor = MaterialTheme.colorScheme.onSurface
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .height(height)
            .liquidGlass(
                backdrop = backdrop,
                shape = RoundedCornerShape(50),
                blurRadius = 20.dp,
                shadowElevation = 8.dp,
            )
            .padding(horizontal = 14.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/**
 * 悬浮流光玻璃顶栏（纯文本标题便捷重载）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiquidGlassTopBar(
    title: String,
    navigationIcon: @Composable () -> Unit,
    windowInsets: WindowInsets,
    modifier: Modifier = Modifier,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    LiquidGlassTopBar(
        titleContent = {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = navigationIcon,
        windowInsets = windowInsets,
        modifier = modifier,
        scrollBehavior = scrollBehavior,
        actions = actions,
    )
}

/**
 * 悬浮流光玻璃顶栏：
 * - 无实心横条背景，仅在顶部铺设极淡的背景色渐隐以确保状态栏与标题可读；
 * - 导航按钮与右侧操作按钮采用独立悬浮圆形玻璃按钮；
 * - 遵守 scrollBehavior 的折叠进度（设置页不滚动则固定，列表页随滚动平滑收起）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiquidGlassTopBar(
    titleContent: @Composable () -> Unit,
    navigationIcon: @Composable () -> Unit,
    windowInsets: WindowInsets,
    modifier: Modifier = Modifier,
    barHeight: Dp = AppBarHeight,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val surface = MaterialTheme.colorScheme.surface
    val isDark = surface.luminance() < 0.5f
    val collapsedFraction = scrollBehavior?.state?.collapsedFraction ?: 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                if (collapsedFraction > 0f) {
                    translationY = -size.height * collapsedFraction
                    alpha = (1f - collapsedFraction * 1.35f).coerceIn(0f, 1f)
                }
            }
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        surface.copy(alpha = if (isDark) 0.72f else 0.78f),
                        surface.copy(alpha = if (isDark) 0.34f else 0.42f),
                        Color.Transparent,
                    )
                )
            )
            .windowInsetsPadding(windowInsets)
            .height(barHeight)
            .padding(horizontal = 14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.CenterStart),
        ) {
            navigationIcon()
            Spacer(Modifier.width(14.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                ProvideTextStyle(
                    MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                ) {
                    titleContent()
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = actions,
            )
        }
    }
}

/**
 * 为独立子页面提供本地背景采样容器：
 * [content] 处于背景录制层中，[overlay] 处于兄弟覆盖层中并接收 [LiquidGlassBackdropState]，
 * 从结构上确保采样者与录制者严格分离，杜绝 GraphicsLayer 自引用死循环。
 */
@Composable
fun AdaptiveGlassBackdropBox(
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.(backdrop: LiquidGlassBackdropState?) -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val screenBackdrop = if (liquidGlassEnabled) rememberLiquidGlassBackdropState() else null
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (screenBackdrop != null) {
                        Modifier
                            .liquidGlassBackdrop(screenBackdrop, enabled = true)
                            .background(MaterialTheme.colorScheme.background)
                    } else {
                        Modifier
                    }
                ),
            content = content,
        )
        overlay(screenBackdrop)
    }
}

/**
 * 随「流光玻璃效果」开关自动切换的页面顶栏按钮。
 */
@Composable
fun AdaptiveTopBarIconButton(
    isGlass: Boolean,
    backdrop: LiquidGlassBackdropState?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (isGlass) {
        LiquidGlassIconButton(
            onClick = onClick,
            onLongClick = onLongClick,
            backdrop = backdrop,
            modifier = modifier,
            content = content,
        )
    } else {
        IconButton(
            onClick = onClick,
            onLongClick = onLongClick ?: {},
            modifier = modifier,
            content = content,
        )
    }
}

/**
 * 随「流光玻璃效果」开关自动切换的顶栏：
 * 开启时渲染 [LiquidGlassTopBar]，关闭时保持原生 Material 3 [TopAppBar]。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdaptiveTopBar(
    titleContent: @Composable () -> Unit,
    navController: NavController,
    backdrop: LiquidGlassBackdropState?,
    modifier: Modifier = Modifier,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    windowInsets: WindowInsets = TopBarInsets,
    barHeight: Dp = TopAppBarDefaults.TopAppBarExpandedHeight,
    navigationIconVector: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack,
    navigationContentDescription: String? = null,
    onBack: (() -> Unit)? = null,
    onBackLongClick: (() -> Unit)? = { navController.backToMain() },
    actions: @Composable RowScope.(isGlass: Boolean, backdrop: LiquidGlassBackdropState?) -> Unit = { _, _ -> },
) {
    val isGlass = LocalLiquidGlassEnabled.current
    val handleBack: () -> Unit = onBack ?: { navController.navigateUp() }

    if (isGlass) {
        LiquidGlassTopBar(
            titleContent = titleContent,
            navigationIcon = {
                LiquidGlassIconButton(
                    onClick = handleBack,
                    onLongClick = onBackLongClick,
                    backdrop = backdrop,
                ) {
                    Icon(
                        imageVector = navigationIconVector,
                        contentDescription = navigationContentDescription,
                    )
                }
            },
            actions = { actions(true, backdrop) },
            windowInsets = windowInsets,
            barHeight = barHeight,
            scrollBehavior = scrollBehavior,
            modifier = modifier,
        )
    } else {
        TopAppBar(
            title = titleContent,
            navigationIcon = {
                IconButton(
                    onClick = handleBack,
                    onLongClick = onBackLongClick ?: {},
                ) {
                    Icon(
                        imageVector = navigationIconVector,
                        contentDescription = navigationContentDescription,
                    )
                }
            },
            actions = { actions(false, null) },
            expandedHeight = barHeight,
            windowInsets = windowInsets,
            scrollBehavior = scrollBehavior,
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdaptiveTopBar(
    title: String,
    navController: NavController,
    backdrop: LiquidGlassBackdropState?,
    modifier: Modifier = Modifier,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    windowInsets: WindowInsets = TopBarInsets,
    barHeight: Dp = TopAppBarDefaults.TopAppBarExpandedHeight,
    onBack: (() -> Unit)? = null,
    onBackLongClick: (() -> Unit)? = { navController.backToMain() },
    actions: @Composable RowScope.(isGlass: Boolean, backdrop: LiquidGlassBackdropState?) -> Unit = { _, _ -> },
) {
    AdaptiveTopBar(
        titleContent = {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navController = navController,
        backdrop = backdrop,
        modifier = modifier,
        scrollBehavior = scrollBehavior,
        windowInsets = windowInsets,
        barHeight = barHeight,
        onBack = onBack,
        onBackLongClick = onBackLongClick,
        actions = actions,
    )
}

/**
 * 带独立背景采样与自适应流光顶栏的页面容器，用于设置子页及普通内容页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdaptiveGlassScreen(
    title: String,
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.(isGlass: Boolean, backdrop: LiquidGlassBackdropState?) -> Unit = { _, _ -> },
    overlay: @Composable BoxScope.(backdrop: LiquidGlassBackdropState?) -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val isGlass = LocalLiquidGlassEnabled.current
    val screenBackdrop = if (isGlass) rememberLiquidGlassBackdropState() else null
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (screenBackdrop != null) {
                        Modifier
                            .liquidGlassBackdrop(screenBackdrop, enabled = true)
                            .background(MaterialTheme.colorScheme.background)
                    } else {
                        Modifier
                    }
                ),
            content = content,
        )
        AdaptiveTopBar(
            title = title,
            navController = navController,
            backdrop = screenBackdrop,
            scrollBehavior = scrollBehavior,
            actions = actions,
        )
        overlay(screenBackdrop)
    }
}

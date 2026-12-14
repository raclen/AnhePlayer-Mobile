package com.dd3boh.outertune.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 对齐 SaltUI 设计语言的统一视觉 Token：
 * 1. 三档圆角：Small (8.dp 封面/小控件)、Medium (16.dp 分组卡片/浮层菜单)、Large (24.dp 弹窗/底部面板)。
 * 2. 克制的表面分层与极细 Dp.Hairline 描边，自动适配浅色、深色、纯黑模式与动态取色。
 */
object AppCornerRadius {
    val Small: Dp = 8.dp
    val Medium: Dp = 16.dp
    val Large: Dp = 24.dp
}

object AppShapes {
    val Small: Shape = RoundedCornerShape(AppCornerRadius.Small)
    val Medium: Shape = RoundedCornerShape(AppCornerRadius.Medium)
    val Large: Shape = RoundedCornerShape(AppCornerRadius.Large)
    val BottomSheetTop: Shape = RoundedCornerShape(
        topStart = AppCornerRadius.Large,
        topEnd = AppCornerRadius.Large,
    )
}

@Immutable
data class AppSurfaceTokens(
    val cardBackground: Color,
    val sheetBackground: Color,
    val popupBackground: Color,
    val hairlineColor: Color,
    val subText: Color,
    val activeRowBackground: Color,
    val activeRowBorder: Color,
    val selectedRowBackground: Color,
)

object AppStyle {
    val surfaces: AppSurfaceTokens
        @Composable
        @ReadOnlyComposable
        get() {
            val colors = MaterialTheme.colorScheme
            val isDark = colors.surface.luminance() < 0.5f
            val isPureBlack = isDark && colors.background == Color.Black
            return AppSurfaceTokens(
                cardBackground = when {
                    isPureBlack -> Color(0xFF141416)
                    isDark -> colors.surfaceContainerLow
                    else -> colors.surfaceContainerLowest
                },
                sheetBackground = when {
                    isPureBlack -> Color(0xFF0E0E10)
                    else -> colors.surfaceContainerLow
                },
                popupBackground = when {
                    isPureBlack -> Color(0xFF1A1A1E)
                    isDark -> colors.surfaceContainerHigh
                    else -> colors.surfaceContainerLowest
                },
                hairlineColor = if (isDark) {
                    Color.White.copy(alpha = 0.09f)
                } else {
                    colors.outlineVariant.copy(alpha = 0.65f)
                },
                subText = colors.onSurfaceVariant,
                activeRowBackground = colors.primary.copy(alpha = if (isDark) 0.16f else 0.10f),
                activeRowBorder = colors.primary.copy(alpha = if (isDark) 0.30f else 0.22f),
                selectedRowBackground = colors.primary.copy(alpha = if (isDark) 0.24f else 0.16f),
            )
        }

    val hairlineBorder: BorderStroke
        @Composable
        @ReadOnlyComposable
        get() = BorderStroke(Dp.Hairline, surfaces.hairlineColor)
}

/**
 * Salt 风格分组卡片容器（对标 SaltUI RoundedColumn / Card）：
 * 统一 16.dp 圆角 + 轻表面底色 + 极细 1px 描边，替代各处投影深浅不一的 ElevatedCard。
 */
@Composable
fun SaltGroupedCard(
    modifier: Modifier = Modifier,
    shape: Shape = AppShapes.Medium,
    containerColor: Color = AppStyle.surfaces.cardBackground,
    border: BorderStroke? = AppStyle.hairlineBorder,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = containerColor,
        border = border,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content,
        )
    }
}

/**
 * 列表顶部排序与统计工具栏容器：
 * 窄屏占满横向安全区，宽屏（车机带鱼屏 / 大屏平板）居中限宽，避免左右控件跨距过大。
 * 开启「流光玻璃效果」时切换为圆润的半透明玻璃高光胶囊样式，避免与其他悬浮玻璃页视觉割裂。
 */
@Composable
fun SaltListHeaderCard(
    modifier: Modifier = Modifier,
    maxWidth: Dp = 960.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (liquidGlassEnabled) {
            Column(
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .fillMaxWidth()
                    .liquidGlass(
                        backdrop = null,
                        shape = RoundedCornerShape(22.dp),
                        shadowElevation = 4.dp,
                        tintAlpha = 0.72f,
                    ),
                content = content,
            )
        } else {
            SaltGroupedCard(
                modifier = Modifier.widthIn(max = maxWidth),
                content = content,
            )
        }
    }
}

/**
 * 克制的分组小标题，参考 SaltUI ItemTitle 的字号与留白节奏。
 */
@Composable
fun SaltSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, top = 12.dp, bottom = 8.dp),
    )
}

/**
 * 紧凑精致的 Salt 风格主操作按钮（替代过胖的默认大胶囊 Button）：
 * 默认 38.dp 高度与 12.dp 圆角，竖屏歌单页中视觉轻盈不显臃肿。
 */
@Composable
fun SaltPrimaryActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 38.dp,
    shape: Shape = RoundedCornerShape(12.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            hoveredElevation = 0.dp,
            focusedElevation = 0.dp,
        ),
        modifier = modifier.height(height),
    ) {
        ProvideTextStyle(
            MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                content = content,
            )
        }
    }
}

/**
 * 与 SaltPrimaryActionButton 配对的次操作按钮（如“随机播放”）：
 * 轻底色 + 1px 细描边，保持统一 38.dp 高度。
 */
@Composable
fun SaltSecondaryActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 38.dp,
    shape: Shape = RoundedCornerShape(12.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = AppStyle.surfaces.cardBackground,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = AppStyle.surfaces.cardBackground.copy(alpha = 0.5f),
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ),
        border = AppStyle.hairlineBorder,
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            hoveredElevation = 0.dp,
            focusedElevation = 0.dp,
        ),
        modifier = modifier.height(height),
    ) {
        ProvideTextStyle(
            MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                content = content,
            )
        }
    }
}

/**
 * 与 [SaltPrimaryActionButton] 配对的方形图标操作按钮（如随机播放、刷新）：
 * 轻表面底色 + 1px 细描边，默认 38.dp 宽高与 12.dp 圆角。
 */
@Composable
fun SaltIconActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 38.dp,
    shape: Shape = RoundedCornerShape(12.dp),
    content: @Composable () -> Unit,
) {
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = if (enabled) AppStyle.surfaces.cardBackground else AppStyle.surfaces.cardBackground.copy(alpha = 0.5f),
        border = AppStyle.hairlineBorder,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                content()
            }
        }
    }
}

/**
 * 方案 B「封面沉浸 · 柔雾唱片」卡片容器：
 * 16.dp 圆角 + 极细主题微光描边 + 右上角径向柔雾光晕，自动适配浅色、深色、纯黑与动态取色。
 */
@Composable
fun SaltSoftHeroCard(
    modifier: Modifier = Modifier,
    shape: Shape = AppShapes.Medium,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = AppStyle.surfaces
    val isDark = colors.surface.luminance() < 0.5f
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = surfaces.cardBackground,
        border = BorderStroke(Dp.Hairline, surfaces.activeRowBorder),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val glowRadius = (size.maxDimension * 0.72f).coerceAtLeast(1f)
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.primary.copy(alpha = if (isDark) 0.18f else 0.14f),
                                colors.primary.copy(alpha = if (isDark) 0.05f else 0.03f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.92f, size.height * 0.12f),
                            radius = glowRadius,
                        )
                    )
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                colors.primary.copy(alpha = if (isDark) 0.05f else 0.04f),
                            )
                        )
                    )
                },
            content = content,
        )
    }
}

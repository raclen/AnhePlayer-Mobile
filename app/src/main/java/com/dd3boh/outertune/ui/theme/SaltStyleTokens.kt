package com.dd3boh.outertune.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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

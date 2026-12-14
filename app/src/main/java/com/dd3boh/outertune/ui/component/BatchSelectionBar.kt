package com.dd3boh.outertune.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.LiquidGlassBackdropState
import com.dd3boh.outertune.ui.theme.LocalLiquidGlassEnabled
import com.dd3boh.outertune.ui.theme.liquidGlass

/**
 * 批量选中底部动作栏中的单个操作项。
 */
data class BatchSelectionAction(
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * 圆形批量选中指示器：未选中为空心圆圈，选中为蓝色实心对勾圆圈。
 */
@Composable
fun CircleSelectionIndicator(
    isSelected: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onToggle),
    ) {
        if (isSelected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "已选中",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .border(
                        width = 1.5.dp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        shape = CircleShape,
                    )
            )
        }
    }
}

/**
 * 列表操作栏右侧「三横杠」批量选中入口按钮。
 */
@Composable
fun BatchSelectionTriggerIconButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.List,
            contentDescription = "批量选中",
        )
    }
}

/**
 * 批量选中顶部悬浮操作栏：左侧「全选 / 取消全选」，中间「已选中 X 项」，右侧关闭「×」。
 */
@Composable
fun BoxScope.BatchSelectionTopBar(
    visible: Boolean,
    selectedCount: Int,
    totalCount: Int,
    onToggleSelectAll: () -> Unit,
    onDismiss: () -> Unit,
    backdrop: LiquidGlassBackdropState?,
    modifier: Modifier = Modifier,
    topInsets: WindowInsets = LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
) {
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val allSelected = totalCount > 0 && selectedCount >= totalCount

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .windowInsetsPadding(topInsets)
            .padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            BatchSelectionPill(
                liquidGlassEnabled = liquidGlassEnabled,
                backdrop = backdrop,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(enabled = totalCount > 0, onClick = onToggleSelectAll),
            ) {
                Text(
                    text = if (allSelected) "取消全选" else "全选",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }

            BatchSelectionPill(
                liquidGlassEnabled = liquidGlassEnabled,
                backdrop = backdrop,
            ) {
                Text(
                    text = "已选中 $selectedCount 项",
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }

            BatchSelectionCloseButton(
                liquidGlassEnabled = liquidGlassEnabled,
                backdrop = backdrop,
                onClick = onDismiss,
            )
        }
    }
}

/**
 * 批量选中底部悬浮操作栏，位于迷你播放器上方，按传入的 2～4 个操作等分排列。
 */
@Composable
fun BoxScope.BatchSelectionBottomBar(
    visible: Boolean,
    actions: List<BatchSelectionAction>,
    backdrop: LiquidGlassBackdropState?,
    modifier: Modifier = Modifier,
    bottomInsets: WindowInsets = LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
) {
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val barShape = RoundedCornerShape(50)

    AnimatedVisibility(
        visible = visible && actions.isNotEmpty(),
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        modifier = modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .windowInsetsPadding(bottomInsets)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        val barContent: @Composable () -> Unit = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                actions.forEach { action ->
                    BatchBottomActionButton(
                        icon = action.icon,
                        label = action.label,
                        enabled = action.enabled,
                        onClick = action.onClick,
                    )
                }
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val widthModifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
            if (liquidGlassEnabled) {
                Box(
                    modifier = widthModifier.liquidGlass(
                        backdrop = backdrop,
                        shape = barShape,
                        blurRadius = 22.dp,
                        shadowElevation = 10.dp,
                    ),
                ) {
                    barContent()
                }
            } else {
                Surface(
                    shape = barShape,
                    color = AppStyle.surfaces.popupBackground,
                    border = AppStyle.hairlineBorder,
                    shadowElevation = 8.dp,
                    modifier = widthModifier,
                ) {
                    barContent()
                }
            }
        }
    }
}

@Composable
private fun BatchSelectionPill(
    liquidGlassEnabled: Boolean,
    backdrop: LiquidGlassBackdropState?,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    if (liquidGlassEnabled) {
        LiquidGlassPill(
            backdrop = backdrop,
            height = 42.dp,
            modifier = modifier,
            content = content,
        )
    } else {
        Surface(
            shape = RoundedCornerShape(50),
            color = AppStyle.surfaces.cardBackground,
            border = AppStyle.hairlineBorder,
            shadowElevation = 4.dp,
            modifier = modifier.height(42.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 14.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun BatchSelectionCloseButton(
    liquidGlassEnabled: Boolean,
    backdrop: LiquidGlassBackdropState?,
    onClick: () -> Unit,
) {
    if (liquidGlassEnabled) {
        LiquidGlassIconButton(
            onClick = onClick,
            size = 42.dp,
            backdrop = backdrop,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "退出批量选中",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    } else {
        Surface(
            shape = CircleShape,
            color = AppStyle.surfaces.cardBackground,
            border = AppStyle.hairlineBorder,
            shadowElevation = 4.dp,
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "退出批量选中",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun RowScope.BatchBottomActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

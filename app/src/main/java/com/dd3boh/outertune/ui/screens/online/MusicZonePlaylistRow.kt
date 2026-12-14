package com.dd3boh.outertune.ui.screens.online

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import coil3.compose.AsyncImage
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.ui.component.CircleSelectionIndicator
import com.dd3boh.outertune.ui.component.SwipeToQueueBox
import com.dd3boh.outertune.ui.component.items.ItemThumbnail
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.ui.theme.SaltIconActionButton
import com.dd3boh.outertune.ui.theme.SaltSectionTitle
import com.dd3boh.outertune.utils.makeTimeString
import java.util.Calendar

internal data class SaltZoneFeatureItem(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
)

/**
 * 方案 B 顶部融合式账号微胶囊栏：
 * 左侧轻胶囊展示头像、昵称与柔和状态标签，右侧配对 36.dp 轻描边刷新/退出按钮。
 */
@Composable
internal fun SaltZoneAccountPillBar(
    nickname: String,
    avatarUrl: String?,
    badgeText: String? = null,
    onPillClick: (() -> Unit)? = null,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    refreshEnabled: Boolean = true,
    logoutEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = AppStyle.surfaces
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            Surface(
                onClick = { onPillClick?.invoke() },
                enabled = onPillClick != null,
                shape = CircleShape,
                color = surfaces.cardBackground,
                border = AppStyle.hairlineBorder,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier.padding(start = 5.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = nickname,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(colors.primaryContainer),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(colors.primary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    Text(
                        text = nickname,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )

                    if (!badgeText.isNullOrBlank()) {
                        SaltSoftBadge(text = badgeText)
                    }
                }
            }
        }

        SaltIconActionButton(
            onClick = onRefresh,
            enabled = refreshEnabled,
            size = 36.dp,
            shape = RoundedCornerShape(11.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = "刷新",
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }

        SaltIconActionButton(
            onClick = onLogout,
            enabled = logoutEnabled,
            size = 36.dp,
            shape = RoundedCornerShape(11.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Logout,
                contentDescription = "退出登录",
                tint = colors.error.copy(alpha = 0.85f),
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

/**
 * Salt 柔和状态胶囊（替代生硬大色块徽章，跟随主题动态强调色）。
 */
@Composable
internal fun SaltSoftBadge(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = colors.primary.copy(alpha = 0.11f),
        border = BorderStroke(Dp.Hairline, AppStyle.surfaces.activeRowBorder),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Text(
            text = text,
            color = colors.primary,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * 方案 B 圆润药丸切换条。
 */
@Composable
internal fun <T> SaltZonePillTabs(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ((T) -> ImageVector?)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            SaltZonePillChip(
                text = label(item),
                selected = item == selected,
                leadingIcon = leadingIcon?.invoke(item),
                onClick = { onSelect(item) },
            )
        }
    }
}

/**
 * 单个 Salt 风格药丸筛选/切换胶囊。
 */
@Composable
internal fun SaltZonePillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = AppStyle.surfaces
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 34.dp),
        shape = CircleShape,
        color = if (selected) colors.primary else surfaces.cardBackground,
        contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        border = if (selected) null else AppStyle.hairlineBorder,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = text,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * 每日推荐专属日历大封面（默认 82.dp，自适应当前主题色）。
 */
@Composable
internal fun SaltHeroCalendarCover(
    modifier: Modifier = Modifier,
    size: Dp = 82.dp,
) {
    val colors = MaterialTheme.colorScheme
    val (monthLabel, dayLabel, weekLabel) = remember {
        val cal = Calendar.getInstance()
        val months = arrayOf(
            "一月", "二月", "三月", "四月", "五月", "六月",
            "七月", "八月", "九月", "十月", "十一月", "十二月"
        )
        val weeks = arrayOf("", "星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六")
        Triple(
            months[cal.get(Calendar.MONTH).coerceIn(0, 11)],
            cal.get(Calendar.DAY_OF_MONTH).toString(),
            weeks[cal.get(Calendar.DAY_OF_WEEK).coerceIn(1, 7)],
        )
    }
    val gradientEnd = lerp(colors.primary, Color(0xFF14151D), 0.28f)
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(colors.primary, gradientEnd))),
        contentAlignment = Alignment.Center,
    ) {
        // 右上角柔光装饰圆
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 18.dp, y = (-18).dp)
                .size(64.dp)
                .background(colors.onPrimary.copy(alpha = 0.14f), CircleShape),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = monthLabel,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onPrimary.copy(alpha = 0.88f),
            )
            Text(
                text = dayLabel,
                fontSize = 30.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                color = colors.onPrimary,
            )
            Text(
                text = weekLabel,
                fontSize = 9.5.sp,
                lineHeight = 11.sp,
                color = colors.onPrimary.copy(alpha = 0.80f),
            )
        }
    }
}

/**
 * 未登录状态下的「登录后解锁」分组功能卡片。
 */
@Composable
internal fun SaltZoneFeatureListCard(
    title: String,
    features: List<SaltZoneFeatureItem>,
    onItemClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        SaltSectionTitle(title = title)
        SaltGroupedCard {
            features.forEachIndexed { index, item ->
                val rowModifier = if (onItemClick != null) {
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onItemClick)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                }
                Row(
                    modifier = rowModifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.primary.copy(alpha = 0.10f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (index < features.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 64.dp, end = 14.dp),
                        thickness = Dp.Hairline,
                        color = AppStyle.surfaces.hairlineColor,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MusicZonePlaylistRow(playlist: LxPlaylistInfo, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val surfaces = AppStyle.surfaces
    val meta = listOfNotNull(playlist.creator.takeIf { it.isNotBlank() }, playlist.songCount?.let { "$it 首" })
        .joinToString(" · ")
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = AppShapes.Medium,
        color = surfaces.cardBackground,
        border = AppStyle.hairlineBorder,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(52.dp),
                shape = AppShapes.Small,
                color = colors.primary.copy(alpha = 0.08f),
                border = AppStyle.hairlineBorder,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                if (playlist.thumbnailUrl.isNullOrBlank()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                } else {
                    AsyncImage(
                        model = playlist.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = surfaces.subText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun MusicZoneErrorRow(message: String, onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppShapes.Medium,
        color = colors.errorContainer.copy(alpha = 0.85f),
        border = BorderStroke(Dp.Hairline, colors.error.copy(alpha = 0.28f)),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = colors.onErrorContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onErrorContainer,
            )
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
internal fun MusicZoneEmptyCard(
    message: String,
    modifier: Modifier = Modifier,
) {
    SaltGroupedCard(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 统一的 SaltUI 在线歌曲行（对齐方案 B）：
 * 14.dp 柔光高亮框 + 48.dp 8dp 圆角封面（含播放中波形指示）+ 可选推荐理由胶囊 + 等宽数字时长 + 右滑加入队列。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SaltZoneSongRow(
    mediaItem: MediaItem,
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    durationSeconds: Int,
    isActive: Boolean,
    isPlaying: Boolean,
    swipeEnabled: Boolean,
    snackbarHostState: SnackbarHostState,
    index: Int? = null,
    badgeText: String? = null,
    inSelectMode: Boolean = false,
    isSelected: Boolean = false,
    onSelectedChange: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = AppStyle.surfaces
    val rowShape = RoundedCornerShape(14.dp)

    Box(modifier = Modifier.fillMaxWidth().clipToBounds()) {
        SwipeToQueueBox(
            item = mediaItem,
            swipeEnabled = swipeEnabled && !inSelectMode,
            snackbarHostState = snackbarHostState,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(rowShape)
                    .then(
                        when {
                            inSelectMode && isSelected -> Modifier
                                .background(surfaces.activeRowBackground, rowShape)
                                .border(Dp.Hairline, surfaces.activeRowBorder, rowShape)
                            isActive -> Modifier
                                .background(surfaces.activeRowBackground, rowShape)
                                .border(Dp.Hairline, surfaces.activeRowBorder, rowShape)
                            else -> Modifier
                        }
                    )
                    .combinedClickable(
                        onClick = {
                            if (inSelectMode) {
                                onSelectedChange(!isSelected)
                            } else {
                                onClick()
                            }
                        },
                        onLongClick = onLongClick,
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                if (index != null) {
                    Text(
                        text = index.toString().padStart(2, '0'),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                        color = if (isActive) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.6f),
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.widthIn(min = if (index >= 100) 28.dp else 22.dp),
                    )
                }

                ItemThumbnail(
                    thumbnailUrl = thumbnailUrl?.takeIf { it.isNotBlank() },
                    isActive = isActive,
                    isPlaying = isPlaying,
                    shape = AppShapes.Small,
                    modifier = Modifier.size(48.dp),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 20.sp),
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isActive) colors.primary else colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (!badgeText.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .background(
                                        color = colors.primary.copy(alpha = 0.11f),
                                        shape = RoundedCornerShape(4.dp),
                                    )
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = badgeText,
                                    color = colors.primary,
                                    fontSize = 10.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = surfaces.subText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (inSelectMode) {
                    CircleSelectionIndicator(
                        isSelected = isSelected,
                        onToggle = { onSelectedChange(!isSelected) },
                    )
                } else if (durationSeconds > 0) {
                    Text(
                        text = makeTimeString(durationSeconds * 1000L),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant.copy(alpha = 0.68f),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

package com.dd3boh.outertune.ui.screens.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.ui.component.CircleSelectionIndicator
import com.dd3boh.outertune.ui.component.SwipeToQueueBox
import com.dd3boh.outertune.ui.component.items.ItemThumbnail
import com.dd3boh.outertune.ui.screens.online.SaltSoftBadge
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSoftHeroCard
import com.dd3boh.outertune.utils.makeTimeString

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PublicDetailHeader(
    title: String,
    sourceLabel: String,
    subtitle: String,
    description: String,
    coverUrl: String?,
    isToplist: Boolean,
    loadedCount: Int,
    loadingAll: Boolean,
    compact: Boolean,
    canFavorite: Boolean = false,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    readDescription: suspend () -> String,
    onPlayAll: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    var showDescription by rememberSaveable(title) { mutableStateOf(false) }
    var expandedText by remember(title, description) { mutableStateOf(description) }
    LaunchedEffect(showDescription, title, description) {
        if (showDescription && expandedText == description) expandedText = readDescription()
    }
    val summary = if (isToplist && subtitle in listOf("每天", "每日")) "每日更新" else subtitle
    val hasDescription = isToplist && description.isNotBlank()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = if (compact) 4.dp else 8.dp),
    ) {
        SaltSoftHeroCard {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .clipToBounds()
                    .drawBehind {
                        // 低对比唱片纹理装饰，随当前主题主色派生
                        repeat(4) { groove ->
                            drawCircle(
                                color = colors.primary.copy(alpha = 0.06f),
                                radius = (88 + groove * 16).dp.toPx(),
                                center = Offset(size.width + 42.dp.toPx(), size.height / 2),
                                style = Stroke(width = 0.7.dp.toPx()),
                            )
                        }
                    },
            ) {
                // 大字体或窄屏将操作移至下一行，避免标题、说明和播放按钮互相挤压。
                val inlinePlay = maxWidth / fontScale >= (if (canFavorite) 370.dp else 330.dp)
                val playButton: @Composable (Modifier) -> Unit = { buttonModifier ->
                    SaltPrimaryActionButton(
                        onClick = onPlayAll,
                        enabled = loadedCount > 0 && !loadingAll,
                        height = 34.dp,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                        modifier = buttonModifier,
                    ) {
                        if (loadingAll) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = colors.onPrimary,
                            )
                            // 上千首的歌单要连续翻很多页，实时数字让用户知道还在推进。
                            Text("加载 $loadedCount 首…", fontSize = 12.5.sp)
                        } else {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                            Text("播放全部", fontSize = 13.sp)
                        }
                    }
                }
                val favoriteButton: @Composable () -> Unit = {
                    Surface(
                        onClick = onToggleFavorite,
                        shape = CircleShape,
                        color = if (isFavorite) {
                            colors.error.copy(alpha = 0.12f)
                        } else {
                            AppStyle.surfaces.cardBackground
                        },
                        border = BorderStroke(
                            Dp.Hairline,
                            if (isFavorite) colors.error.copy(alpha = 0.36f) else AppStyle.surfaces.hairlineColor,
                        ),
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (isFavorite) "取消收藏歌单" else "收藏歌单",
                                tint = if (isFavorite) colors.error else colors.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = if (compact) 10.dp else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        ItemThumbnail(
                            thumbnailUrl = coverUrl,
                            isActive = false,
                            isPlaying = false,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .size(if (compact) 52.dp else 68.dp)
                                .border(AppStyle.hairlineBorder, RoundedCornerShape(12.dp)),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (hasDescription) Modifier.clickable(
                                        role = Role.Button,
                                        onClickLabel = if (showDescription) "收起榜单说明" else "展开榜单说明",
                                        onClick = { showDescription = !showDescription },
                                    ) else Modifier,
                                ),
                            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                        ) {
                            if (sourceLabel.isNotBlank()) {
                                SaltSoftBadge(text = sourceLabel)
                            }
                            Text(
                                text = title,
                                fontSize = if (compact) 15.5.sp else 17.sp,
                                lineHeight = if (compact) 20.sp else 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                if (summary.isNotBlank()) {
                                    Text(
                                        text = summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (hasDescription) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "榜单说明",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.primary,
                                        )
                                        Icon(
                                            imageVector = if (showDescription) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = colors.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (inlinePlay) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                playButton(Modifier)
                                if (canFavorite) favoriteButton()
                            }
                        }
                    }
                    if (!inlinePlay) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            playButton(if (canFavorite) Modifier.weight(1f) else Modifier)
                            if (canFavorite) favoriteButton()
                        }
                    }
                    AnimatedVisibility(visible = showDescription && hasDescription) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HorizontalDivider(thickness = Dp.Hairline, color = AppStyle.surfaces.hairlineColor)
                            Text(
                                text = expandedText,
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 19.sp,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PublicDetailSongRow(
    song: MediaMetadata,
    position: Int,
    isToplist: Boolean,
    activeId: String?,
    isPlaying: Boolean,
    swipeEnabled: Boolean,
    snackbarHostState: SnackbarHostState,
    compact: Boolean,
    inSelectMode: Boolean = false,
    isSelected: Boolean = false,
    onSelectedChange: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onPlay: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = AppStyle.surfaces
    val active = activeId == song.id
    val emphasized = active || (isToplist && position in 1..3)
    val rowShape = RoundedCornerShape(14.dp)

    // 双列的横滑内容必须裁在当前单元格内，不能遮挡旁边的歌曲。
    Box(Modifier.fillMaxWidth().clipToBounds()) {
        SwipeToQueueBox(
            item = song.toMediaItem(),
            swipeEnabled = swipeEnabled && !inSelectMode,
            snackbarHostState = snackbarHostState,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 1.dp)
                    .clip(rowShape)
                    .then(
                        when {
                            inSelectMode && isSelected -> Modifier
                                .background(surfaces.activeRowBackground, rowShape)
                                .border(Dp.Hairline, surfaces.activeRowBorder, rowShape)
                            active -> Modifier
                                .background(surfaces.activeRowBackground, rowShape)
                                .border(Dp.Hairline, surfaces.activeRowBorder, rowShape)
                            else -> Modifier
                        }
                    )
                    .heightIn(min = if (compact) 48.dp else 62.dp)
                    .combinedClickable(
                        onClickLabel = when {
                            inSelectMode -> if (isSelected) "取消选中" else "选中"
                            active -> "播放或暂停"
                            else -> "播放"
                        },
                        onClick = {
                            if (inSelectMode) {
                                onSelectedChange(!isSelected)
                            } else {
                                onPlay()
                            }
                        },
                        onLongClick = onLongClick,
                    )
                    .padding(horizontal = 10.dp, vertical = if (compact) 4.dp else 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = position.toString().padStart(2, '0'),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Normal,
                    color = if (emphasized) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.65f),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.widthIn(min = if (position >= 1000) 40.dp else 24.dp),
                )
                ItemThumbnail(
                    thumbnailUrl = song.thumbnailUrl,
                    isActive = active,
                    isPlaying = isPlaying,
                    shape = AppShapes.Small,
                    modifier = Modifier.size(if (compact) 38.dp else 46.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 20.sp),
                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (active) colors.primary else colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val artist = song.artists.joinToString(" / ") { it.name }
                    if (artist.isNotBlank()) {
                        Text(
                            text = artist,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = surfaces.subText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (inSelectMode) {
                    CircleSelectionIndicator(
                        isSelected = isSelected,
                        onToggle = { onSelectedChange(!isSelected) },
                    )
                } else if (song.duration >= 0) {
                    Text(
                        text = makeTimeString(song.duration * 1000L),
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

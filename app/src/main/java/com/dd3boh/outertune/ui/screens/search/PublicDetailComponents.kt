package com.dd3boh.outertune.ui.screens.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.ui.component.SwipeToQueueBox
import com.dd3boh.outertune.ui.component.items.ItemThumbnail
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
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
    val metadata = listOf(sourceLabel, summary).filter(String::isNotBlank).joinToString(" · ")
    val hasDescription = isToplist && description.isNotBlank()
    val accent = if (isToplist) Color(0xFF24B8D8) else Color(0xFFECA671)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
            .background(Brush.horizontalGradient(listOf(lerp(colors.surface, accent, 0.16f), colors.surface)))
            .drawBehind {
                // 唱片纹理只做低对比的背景装饰，浅色和深色主题均由主题色派生。
                repeat(4) { groove ->
                    drawCircle(
                        color = colors.primary.copy(alpha = 0.07f),
                        radius = (96 + groove * 16).dp.toPx(),
                        center = Offset(size.width + 48.dp.toPx(), size.height / 2),
                        style = Stroke(width = 0.7.dp.toPx()),
                    )
                }
            },
    ) {
        // 大字体或窄屏将操作移至下一行，避免标题、说明和播放按钮互相挤压。
        val inlinePlay = maxWidth / fontScale >= 350.dp
        val playButton: @Composable () -> Unit = {
            SaltPrimaryActionButton(
                onClick = onPlayAll,
                enabled = loadedCount > 0 && !loadingAll,
                height = 34.dp,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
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

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 10.dp),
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
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(if (compact) 48.dp else 56.dp),
                )
                Column(
                    modifier = Modifier.weight(1f).then(
                        if (hasDescription) Modifier.clickable(
                            role = Role.Button,
                            onClickLabel = if (showDescription) "收起榜单说明" else "展开榜单说明",
                            onClick = { showDescription = !showDescription },
                        ) else Modifier,
                    ),
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    Text(
                        title,
                        fontSize = if (compact) 16.sp else 17.sp,
                        lineHeight = if (compact) 21.sp else 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (metadata.isNotBlank()) Text(
                            metadata, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        if (hasDescription) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("榜单说明", style = MaterialTheme.typography.labelSmall, color = colors.primary)
                            Icon(
                                if (showDescription) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                if (inlinePlay) playButton()
            }
            if (!inlinePlay) playButton()
            AnimatedVisibility(visible = showDescription && hasDescription) {
                Text(
                    expandedText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
                )
            }
        }
    }
}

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
    onPlay: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val active = activeId == song.id
    val emphasized = active || (isToplist && position in 1..3)
    // 双列的横滑内容必须裁在当前单元格内，不能遮挡旁边的歌曲。
    Box(Modifier.fillMaxWidth().clipToBounds()) {
        SwipeToQueueBox(
            item = song.toMediaItem(),
            swipeEnabled = swipeEnabled,
            snackbarHostState = snackbarHostState,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (compact) 48.dp else 64.dp)
                    .clickable(onClickLabel = if (active) "播放或暂停" else "播放", onClick = onPlay)
                    .padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = position.toString().padStart(2, '0'),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (emphasized) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.85f),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.widthIn(min = if (position >= 1000) 40.dp else 26.dp),
                )
                ItemThumbnail(
                    thumbnailUrl = song.thumbnailUrl,
                    isActive = active,
                    isPlaying = isPlaying,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.size(if (compact) 38.dp else 44.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        song.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (active) colors.primary else colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val artist = song.artists.joinToString { it.name }
                    if (artist.isNotBlank()) {
                        Text(
                            artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (song.duration >= 0) {
                    Text(
                        makeTimeString(song.duration * 1000L),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

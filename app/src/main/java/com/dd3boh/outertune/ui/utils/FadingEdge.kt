package com.dd3boh.outertune.ui.utils

import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos

fun Modifier.fadingEdge(
    left: Dp? = null,
    top: Dp? = null,
    right: Dp? = null,
    bottom: Dp? = null,
) = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        if (top != null) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Black
                    ),
                    startY = 0f,
                    endY = top.toPx()
                ),
                blendMode = BlendMode.DstIn
            )
        }
        if (bottom != null) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Black,
                        Color.Transparent
                    ),
                    startY = size.height - bottom.toPx(),
                    endY = size.height
                ),
                blendMode = BlendMode.DstIn
            )
        }
        if (left != null) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Black,
                        Color.Transparent
                    ),
                    startX = 0f,
                    endX = left.toPx()
                ),
                blendMode = BlendMode.DstIn
            )
        }
        if (right != null) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Black
                    ),
                    startX = size.width - right.toPx(),
                    endX = size.width
                ),
                blendMode = BlendMode.DstIn
            )
        }
    }

fun Modifier.fadingEdge(
    horizontal: Dp? = null,
    vertical: Dp? = null,
) = fadingEdge(
    left = horizontal,
    right = horizontal,
    top = vertical,
    bottom = vertical
)

/**
 * 参考 SaltUI `Modifier.verticalEdge` 实现：使用 `drawWithCache` 缓存垂直透明遮罩，
 * 并结合余弦缓动消除线性渐变的马赫带硬边，使上下边缘完全透明地融入背景。
 *
 * 必须放置在离屏渲染层（`graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }`）之后。
 */
@Stable
fun Modifier.verticalEdge(
    top: Dp = 0.dp,
    bottom: Dp = 0.dp,
): Modifier = drawWithCache {
    if (size.height <= 0f) {
        return@drawWithCache onDrawWithContent { drawContent() }
    }
    var topPx = top.toPx().coerceAtLeast(0f)
    var bottomPx = bottom.toPx().coerceAtLeast(0f)
    val totalPx = topPx + bottomPx
    if (totalPx <= 0f) {
        return@drawWithCache onDrawWithContent { drawContent() }
    }
    if (totalPx > size.height) {
        val scale = size.height / totalPx
        topPx *= scale
        bottomPx *= scale
    }
    val brush = Brush.verticalGradient(
        colorStops = buildFeatheredVerticalStops(
            topFraction = (topPx / size.height).coerceIn(0f, 1f),
            bottomFraction = (bottomPx / size.height).coerceIn(0f, 1f),
        ),
        startY = 0f,
        endY = size.height,
    )
    onDrawWithContent {
        drawContent()
        drawRect(
            brush = brush,
            blendMode = BlendMode.DstIn,
        )
    }
}

/**
 * 基于比例的垂直羽化遮罩：自带离屏合成层，并在绘制缓存中生成余弦缓动渐变。
 */
@Stable
fun Modifier.featheredVerticalEdges(
    topFraction: Float = 0.22f,
    bottomFraction: Float = 0.36f,
): Modifier {
    val safeTop = topFraction.coerceIn(0f, 0.48f)
    val safeBottom = bottomFraction.coerceIn(0f, 0.48f)
    if (safeTop <= 0f && safeBottom <= 0f) return this

    return graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
    }.drawWithCache {
        if (size.height <= 0f) {
            return@drawWithCache onDrawWithContent { drawContent() }
        }
        val brush = Brush.verticalGradient(
            colorStops = buildFeatheredVerticalStops(
                topFraction = safeTop,
                bottomFraction = safeBottom,
            ),
            startY = 0f,
            endY = size.height,
        )
        onDrawWithContent {
            drawContent()
            drawRect(
                brush = brush,
                blendMode = BlendMode.DstIn,
            )
        }
    }
}

private fun buildFeatheredVerticalStops(
    topFraction: Float,
    bottomFraction: Float,
): Array<Pair<Float, Color>> {
    val safeTop = topFraction.coerceIn(0f, 1f)
    val safeBottom = bottomFraction.coerceIn(0f, 1f - safeTop)
    return buildList {
        if (safeTop > 0f) {
            add(0f to Color.Transparent)
            val steps = 12
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val alpha = (0.5f - 0.5f * cos(PI * t)).toFloat().coerceIn(0f, 1f)
                add((safeTop * t) to Color.Black.copy(alpha = alpha))
            }
        } else {
            add(0f to Color.Black)
        }

        val bottomStart = (1f - safeBottom).coerceAtLeast(safeTop)
        if (safeBottom > 0f) {
            if (bottomStart > safeTop) {
                add(bottomStart to Color.Black)
            }
            val steps = 14
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val alpha = (0.5f + 0.5f * cos(PI * t)).toFloat().coerceIn(0f, 1f)
                add((bottomStart + safeBottom * t) to Color.Black.copy(alpha = alpha))
            }
        } else {
            add(1f to Color.Black)
        }
    }.toTypedArray()
}

/**
 * 右侧渐隐遮罩：单行歌词超出容器宽度时，在右侧平滑淡出而非生硬截断。
 */
fun Modifier.fadeRightEdge(width: Dp): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            val fadePx = width.toPx().coerceAtMost(size.width)
            if (fadePx > 0f) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Black, Color.Transparent),
                        startX = size.width - fadePx,
                        endX = size.width,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
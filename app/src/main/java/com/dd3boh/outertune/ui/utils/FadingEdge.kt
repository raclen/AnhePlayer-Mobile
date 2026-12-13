package com.dd3boh.outertune.ui.utils

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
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
 * 基于余弦缓动的多段垂直羽化遮罩：两端导数为 0，消除线性渐变常见的马赫带硬边，
 * 使封面上下边缘自然融入背景采样色。
 */
fun Modifier.featheredVerticalEdges(
    topFraction: Float = 0.22f,
    bottomFraction: Float = 0.36f,
): Modifier {
    val safeTop = topFraction.coerceIn(0f, 0.48f)
    val safeBottom = bottomFraction.coerceIn(0f, 0.48f)
    val stops = buildList {
        add(0f to Color.Transparent)
        if (safeTop > 0f) {
            val steps = 8
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val alpha = (0.5f - 0.5f * cos(PI * t)).toFloat().coerceIn(0f, 1f)
                add((safeTop * t) to Color.Black.copy(alpha = alpha))
            }
        } else {
            add(0f to Color.Black)
        }
        val bottomStart = 1f - safeBottom
        if (safeBottom > 0f) {
            add(bottomStart to Color.Black)
            val steps = 10
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val alpha = (0.5f + 0.5f * cos(PI * t)).toFloat().coerceIn(0f, 1f)
                add((bottomStart + safeBottom * t) to Color.Black.copy(alpha = alpha))
            }
        } else {
            add(1f to Color.Black)
        }
    }.toTypedArray()

    return graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = stops,
                    startY = 0f,
                    endY = size.height,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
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
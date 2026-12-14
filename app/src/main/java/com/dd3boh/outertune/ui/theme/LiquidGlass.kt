package com.dd3boh.outertune.ui.theme

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** 全局「流光玻璃效果」开关状态（默认开启）。 */
val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }

/** 主内容区实时背景采样源，供悬浮顶栏、悬浮迷你播放器等兄弟覆盖层使用。 */
val LocalMainBackdrop = staticCompositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * 持有可被悬浮层实时采样模糊的背景 GraphicsLayer。
 *
 * 注意：sampler 必须是 recorder 的兄弟或外层节点，严禁把采样者放进被录制的节点树中，
 * 否则会触发 GraphicsLayer 自引用死循环。
 */
@Stable
class LiquidGlassBackdropState(
    val layer: GraphicsLayer,
) {
    var rootOffset: Offset = Offset.Zero
    var size: IntSize = IntSize.Zero
    var hasFrame by mutableStateOf(false)
}

@Composable
fun rememberLiquidGlassBackdropState(): LiquidGlassBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiquidGlassBackdropState(layer) }
}

/**
 * 标记该容器为流光玻璃的背景采样源。
 * 当 [enabled] 为 false 时完全透传，不产生任何录制开销。
 */
fun Modifier.liquidGlassBackdrop(
    state: LiquidGlassBackdropState,
    enabled: Boolean = true,
): Modifier {
    if (!enabled) return this
    return this
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                state.rootOffset = coords.positionInWindow()
                state.size = coords.size
            }
        }
        .drawWithContent {
            if (size.width >= 1f && size.height >= 1f) {
                state.layer.record {
                    this@drawWithContent.drawContent()
                }
                if (!state.hasFrame) {
                    state.hasFrame = true
                }
                drawLayer(state.layer)
            } else {
                drawContent()
            }
        }
}

/**
 * 将普通容器包装为「流光玻璃」质感表面：
 * 1. Android 12+：从 [backdrop] 实时采样底部图像，提升饱和度后施加高斯模糊（MIRROR 边界防暗角）。
 * 2. 低版本设备或无采样源时：优雅降级为高透亮半透明底色。
 * 3. 叠加玻璃高透底色、顶部折射反光以及流光渐变描边。
 */
fun Modifier.liquidGlass(
    backdrop: LiquidGlassBackdropState?,
    shape: Shape = CircleShape,
    blurRadius: Dp = 20.dp,
    shadowElevation: Dp = 8.dp,
    tintAlpha: Float? = null,
    enabled: Boolean = true,
): Modifier {
    if (!enabled) return this
    return composed {
        val density = LocalDensity.current
        val colors = MaterialTheme.colorScheme
        val isDark = colors.surface.luminance() < 0.5f

        val blurPx = with(density) { blurRadius.toPx().coerceAtLeast(1f) }
        val padPx = (blurPx * 1.25f).roundToInt().coerceAtLeast(1)

        val renderEffect = remember(blurPx, isDark) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                createLiquidGlassRenderEffect(
                    blurPx = blurPx,
                    saturation = if (isDark) 1.28f else 1.42f,
                )
            } else {
                null
            }
        }

        val sampleLayer = rememberGraphicsLayer()
        var targetOffset by remember { mutableStateOf(Offset.Zero) }
        var lastRecordedSize by remember { mutableStateOf(IntSize.Zero) }
        var lastDx by remember { mutableStateOf(Float.NaN) }
        var lastDy by remember { mutableStateOf(Float.NaN) }
        var lastEffect by remember { mutableStateOf<RenderEffect?>(null) }

        val resolvedTintAlpha = tintAlpha ?: when {
            backdrop != null && renderEffect != null -> if (isDark) 0.52f else 0.56f
            else -> if (isDark) 0.84f else 0.86f
        }
        val glassTintColor = if (isDark) {
            Color(0xFF1A1B20).copy(alpha = resolvedTintAlpha)
        } else {
            Color.White.copy(alpha = resolvedTintAlpha)
        }

        val shadowColor = if (isDark) {
            Color.Black.copy(alpha = 0.42f)
        } else {
            Color.Black.copy(alpha = 0.14f)
        }

        this
            .then(
                if (shadowElevation > 0.dp) {
                    Modifier.shadow(
                        elevation = shadowElevation,
                        shape = shape,
                        clip = false,
                        ambientColor = shadowColor,
                        spotColor = shadowColor,
                    )
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    val pos = coords.positionInWindow()
                    if (pos != targetOffset) {
                        targetOffset = pos
                    }
                }
            }
            .drawBehind {
                val w = size.width.roundToInt()
                val h = size.height.roundToInt()
                if (w <= 0 || h <= 0) return@drawBehind

                // 1) 实时背景采样模糊层（Android 12+）
                if (backdrop != null && backdrop.hasFrame &&
                    backdrop.size.width > 0 && backdrop.size.height > 0 &&
                    renderEffect != null
                ) {
                    val dx = targetOffset.x - backdrop.rootOffset.x
                    val dy = targetOffset.y - backdrop.rootOffset.y
                    val paddedSize = IntSize(w + padPx * 2, h + padPx * 2)

                    val needsReRecord =
                        lastRecordedSize != paddedSize ||
                            lastDx != dx ||
                            lastDy != dy ||
                            lastEffect !== renderEffect

                    if (needsReRecord) {
                        sampleLayer.renderEffect = renderEffect
                        sampleLayer.clip = true
                        sampleLayer.record(size = paddedSize) {
                            translate(left = padPx - dx, top = padPx - dy) {
                                drawLayer(backdrop.layer)
                            }
                        }
                        lastRecordedSize = paddedSize
                        lastDx = dx
                        lastDy = dy
                        lastEffect = renderEffect
                    }

                    translate(left = -padPx.toFloat(), top = -padPx.toFloat()) {
                        drawLayer(sampleLayer)
                    }
                }

                // 2) 高透玻璃底色 + 顶部微柔光
                drawRect(color = glassTintColor)
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = if (isDark) {
                            listOf(
                                Color.White.copy(alpha = 0.08f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.10f),
                            )
                        } else {
                            listOf(
                                Color.White.copy(alpha = 0.36f),
                                Color.White.copy(alpha = 0.04f),
                                Color.White.copy(alpha = 0.14f),
                            )
                        }
                    )
                )

                // 3) 玻璃外缘流光高光描边
                drawGlassRim(
                    shape = shape,
                    size = size,
                    isDark = isDark,
                    strokeWidth = with(density) { 1.dp.toPx() },
                )
            }
    }
}

private fun DrawScope.drawGlassRim(
    shape: Shape,
    size: Size,
    isDark: Boolean,
    strokeWidth: Float,
) {
    val rimBrush = if (isDark) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.28f),
                Color.White.copy(alpha = 0.07f),
                Color.White.copy(alpha = 0.16f),
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.92f),
                Color.White.copy(alpha = 0.26f),
                Color.White.copy(alpha = 0.65f),
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
    }

    val halfStroke = strokeWidth / 2f
    val outline = shape.createOutline(size, layoutDirection, this)
    when (outline) {
        is Outline.Rectangle -> {
            drawRect(
                brush = rimBrush,
                topLeft = Offset(halfStroke, halfStroke),
                size = Size(
                    (size.width - strokeWidth).coerceAtLeast(0f),
                    (size.height - strokeWidth).coerceAtLeast(0f),
                ),
                style = Stroke(width = strokeWidth),
            )
        }
        is Outline.Rounded -> {
            val rr = outline.roundRect
            drawRoundRect(
                brush = rimBrush,
                topLeft = Offset(halfStroke, halfStroke),
                size = Size(
                    (size.width - strokeWidth).coerceAtLeast(0f),
                    (size.height - strokeWidth).coerceAtLeast(0f),
                ),
                cornerRadius = CornerRadius(
                    (rr.topLeftCornerRadius.x - halfStroke).coerceAtLeast(0f),
                    (rr.topLeftCornerRadius.y - halfStroke).coerceAtLeast(0f),
                ),
                style = Stroke(width = strokeWidth),
            )
        }
        is Outline.Generic -> {
            drawPath(
                path = outline.path,
                brush = rimBrush,
                style = Stroke(width = strokeWidth),
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun createLiquidGlassRenderEffect(
    blurPx: Float,
    saturation: Float,
): RenderEffect {
    val colorMatrix = ColorMatrix().apply { setSaturation(saturation) }
    val saturationEffect = AndroidRenderEffect.createColorFilterEffect(
        ColorMatrixColorFilter(colorMatrix)
    )
    val blurEffect = AndroidRenderEffect.createBlurEffect(
        blurPx,
        blurPx,
        Shader.TileMode.MIRROR,
    )
    return AndroidRenderEffect.createChainEffect(blurEffect, saturationEffect).asComposeRenderEffect()
}

package com.dd3boh.outertune.ui.theme

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.utils.LocalArtworkVersions
import com.dd3boh.outertune.utils.coilCoroutine
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 沉浸式播放页封面视觉采样调色板：分别采样封面顶部、中部与底部边缘色彩，
 * 并在保持原始色相的基础上平衡亮度与饱和度，使封面上下羽化边缘与背景自然融为一体。
 */
@Immutable
data class CoverVisualPalette(
    val topColor: Color,
    val middleColor: Color,
    val bottomColor: Color,
) {
    companion object {
        val Default = CoverVisualPalette(
            topColor = Color(0xFF282A33),
            middleColor = Color(0xFF20222A),
            bottomColor = Color(0xFF17181E),
        )
    }
}

private object CoverVisualPaletteCache {
    private val cache = LruCache<String, CoverVisualPalette>(24)

    fun get(key: String): CoverVisualPalette? = cache.get(key)

    fun put(key: String, palette: CoverVisualPalette) {
        cache.put(key, palette)
    }
}

@Composable
fun rememberCoverVisualPalette(
    mediaMetadata: MediaMetadata?,
    enabled: Boolean,
): State<CoverVisualPalette> {
    val context = LocalContext.current
    val localArtworkVersion = maxOf(
        LocalArtworkVersions.observeVersion(mediaMetadata?.localPath),
        LocalArtworkVersions.observeVersion(mediaMetadata?.thumbnailUrl),
    )
    val cacheKey = remember(mediaMetadata, localArtworkVersion) {
        mediaMetadata?.let {
            "${it.id}|${it.thumbnailUrl.orEmpty()}|${it.localPath.orEmpty()}|$localArtworkVersion"
        }
    }
    val initial = remember(cacheKey, enabled) {
        if (!enabled || cacheKey == null) CoverVisualPalette.Default
        else CoverVisualPaletteCache.get(cacheKey) ?: CoverVisualPalette.Default
    }
    val state = remember { mutableStateOf(initial) }

    LaunchedEffect(cacheKey, enabled) {
        if (!enabled) {
            state.value = CoverVisualPalette.Default
            return@LaunchedEffect
        }
        if (cacheKey == null) {
            state.value = CoverVisualPalette.Default
            return@LaunchedEffect
        }
        CoverVisualPaletteCache.get(cacheKey)?.let { cached ->
            state.value = cached
            return@LaunchedEffect
        }
        val model = mediaMetadata?.getThumbnailModel(128, 128)
        if (model == null) {
            state.value = CoverVisualPalette.Default
            return@LaunchedEffect
        }
        val extracted = withContext(coilCoroutine) {
            val result = context.imageLoader.execute(
                ImageRequest.Builder(context)
                    .data(model)
                    .allowHardware(false)
                    .build()
            )
            result.image?.toBitmap()?.let(::extractCoverVisualPalette)
        }
        val palette = extracted ?: CoverVisualPalette.Default
        CoverVisualPaletteCache.put(cacheKey, palette)
        state.value = palette
    }

    return state
}

fun extractCoverVisualPalette(bitmap: Bitmap): CoverVisualPalette {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return CoverVisualPalette.Default
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    return extractCoverVisualPaletteFromPixels(pixels, width, height)
}

/**
 * 从 ARGB 像素数组中采样封面顶部、底部及中部视觉色彩（纯像素计算，可在 JVM 单测中直接验证）。
 */
internal fun extractCoverVisualPaletteFromPixels(
    pixels: IntArray,
    width: Int,
    height: Int,
): CoverVisualPalette {
    if (width <= 0 || height <= 0 || pixels.size < width * height) {
        return CoverVisualPalette.Default
    }

    // 与封面的 ContentScale.Crop 裁切比例对齐，保证采样区域贴合实际可见上下边缘
    val cropLeft: Int
    val cropRight: Int
    val cropTop: Int
    val cropBottom: Int
    when {
        width > height -> {
            val cropW = height
            cropLeft = (width - cropW) / 2
            cropRight = cropLeft + cropW
            cropTop = 0
            cropBottom = height
        }
        height > (width * 1.12f).roundToInt() -> {
            val cropH = (width * 1.08f).roundToInt().coerceAtMost(height)
            cropLeft = 0
            cropRight = width
            cropTop = (height - cropH) / 2
            cropBottom = cropTop + cropH
        }
        else -> {
            cropLeft = 0
            cropRight = width
            cropTop = 0
            cropBottom = height
        }
    }

    val cw = (cropRight - cropLeft).coerceAtLeast(1)
    val ch = (cropBottom - cropTop).coerceAtLeast(1)
    // 跳过极窄的扫描白边/黑边（约 2.5%），避免边框污染封面主题色
    val marginX = (cw * 0.04f).roundToInt().coerceIn(0, cw / 6)
    val marginY = (ch * 0.025f).roundToInt().coerceIn(0, ch / 8)

    val xStart = (cropLeft + marginX).coerceIn(0, width - 1)
    val xEnd = (cropRight - marginX).coerceIn(xStart + 1, width)

    val topStart = (cropTop + marginY).coerceIn(0, height - 1)
    val topEnd = (cropTop + (ch * 0.22f).roundToInt()).coerceIn(topStart + 1, height)

    val bottomEnd = (cropBottom - marginY).coerceIn(1, height)
    val bottomStart = (cropTop + (ch * 0.76f).roundToInt()).coerceIn(0, bottomEnd - 1)

    val midStart = (cropTop + (ch * 0.36f).roundToInt()).coerceIn(0, height - 1)
    val midEnd = (cropTop + (ch * 0.64f).roundToInt()).coerceIn(midStart + 1, height)

    val rawTop = sampleBandColor(pixels, width, xStart, xEnd, topStart, topEnd, edgeBias = EdgeBias.TOP)
    val rawBottom = sampleBandColor(pixels, width, xStart, xEnd, bottomStart, bottomEnd, edgeBias = EdgeBias.BOTTOM)
    val rawMid = sampleBandColor(pixels, width, xStart, xEnd, midStart, midEnd, edgeBias = EdgeBias.NONE)

    if (rawTop == null && rawBottom == null && rawMid == null) {
        return CoverVisualPalette.Default
    }

    val fallbackColor = rawMid ?: rawTop ?: rawBottom ?: CoverVisualPalette.Default.topColor.toArgb()
    val balancedTop = balanceColorForImmersive(
        argb = rawTop ?: fallbackColor,
        softLightnessKnee = 0.30f,
        maxLightness = 0.36f,
        minLightness = 0.09f,
        maxLuminance = 0.135f,
    )
    val balancedBottom = balanceColorForImmersive(
        argb = rawBottom ?: fallbackColor,
        softLightnessKnee = 0.26f,
        maxLightness = 0.31f,
        minLightness = 0.08f,
        maxLuminance = 0.105f,
    )
    val balancedCenter = balanceColorForImmersive(
        argb = rawMid ?: fallbackColor,
        softLightnessKnee = 0.28f,
        maxLightness = 0.34f,
        minLightness = 0.085f,
        maxLuminance = 0.12f,
    )

    // 中部色彩以顶部与底部平衡色为主、中心氛围色为辅，保证纵向过渡丝滑且无灰暗断层
    val topBottomBridge = blendLinearRgb(balancedTop, balancedBottom, 0.5f)
    val balancedMid = blendLinearRgb(topBottomBridge, balancedCenter, 0.26f)

    return CoverVisualPalette(
        topColor = Color(balancedTop),
        middleColor = Color(balancedMid),
        bottomColor = Color(balancedBottom),
    )
}

private enum class EdgeBias { TOP, BOTTOM, NONE }

private fun sampleBandColor(
    pixels: IntArray,
    stride: Int,
    xStart: Int,
    xEnd: Int,
    yStart: Int,
    yEnd: Int,
    edgeBias: EdgeBias,
): Int? {
    val bandHeight = (yEnd - yStart).coerceAtLeast(1)
    val bandWidth = (xEnd - xStart).coerceAtLeast(1)

    var totalWeight = 0.0
    var sumR2 = 0.0
    var sumG2 = 0.0
    var sumB2 = 0.0

    // 512 个 3-bit 量化桶（8x8x8），兼顾主导氛围色与平均边缘色
    val bucketWeights = DoubleArray(512)
    val bucketR2 = DoubleArray(512)
    val bucketG2 = DoubleArray(512)
    val bucketB2 = DoubleArray(512)

    for (y in yStart until yEnd) {
        val rowProgress = if (bandHeight <= 1) 0.5f else (y - yStart).toFloat() / (bandHeight - 1)
        val rowWeight = when (edgeBias) {
            EdgeBias.TOP -> 1.65f - 0.95f * rowProgress
            EdgeBias.BOTTOM -> 0.70f + 0.95f * rowProgress
            EdgeBias.NONE -> 1.0f
        }
        val rowOffset = y * stride
        for (x in xStart until xEnd) {
            val pixel = pixels[rowOffset + x]
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha < 32) continue

            val colProgress = if (bandWidth <= 1) 0.5f else (x - xStart).toFloat() / (bandWidth - 1)
            val edgeFade = if (colProgress < 0.1f || colProgress > 0.9f) 0.85f else 1.0f
            val w = (rowWeight * edgeFade).toDouble()

            val r = ((pixel ushr 16) and 0xFF) / 255.0
            val g = ((pixel ushr 8) and 0xFF) / 255.0
            val b = (pixel and 0xFF) / 255.0

            val r2 = r * r
            val g2 = g * g
            val b2 = b * b

            totalWeight += w
            sumR2 += r2 * w
            sumG2 += g2 * w
            sumB2 += b2 * w

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val chromaWeight = w * (1.0 + (maxC - minC) * 0.65)
            val bucket = (((pixel ushr 21) and 0x7) shl 6) or
                (((pixel ushr 13) and 0x7) shl 3) or
                ((pixel ushr 5) and 0x7)
            bucketWeights[bucket] += chromaWeight
            bucketR2[bucket] += r2 * chromaWeight
            bucketG2[bucket] += g2 * chromaWeight
            bucketB2[bucket] += b2 * chromaWeight
        }
    }

    if (totalWeight <= 0.0) return null

    val avgR = sqrt((sumR2 / totalWeight).coerceIn(0.0, 1.0)).toFloat()
    val avgG = sqrt((sumG2 / totalWeight).coerceIn(0.0, 1.0)).toFloat()
    val avgB = sqrt((sumB2 / totalWeight).coerceIn(0.0, 1.0)).toFloat()
    val avgArgb = rgbToArgb(avgR, avgG, avgB)

    var bestBucket = -1
    var bestWeight = 0.0
    for (i in bucketWeights.indices) {
        if (bucketWeights[i] > bestWeight) {
            bestWeight = bucketWeights[i]
            bestBucket = i
        }
    }

    if (bestBucket < 0 || bestWeight <= 0.0) return avgArgb

    val domR = sqrt((bucketR2[bestBucket] / bestWeight).coerceIn(0.0, 1.0)).toFloat()
    val domG = sqrt((bucketG2[bestBucket] / bestWeight).coerceIn(0.0, 1.0)).toFloat()
    val domB = sqrt((bucketB2[bestBucket] / bestWeight).coerceIn(0.0, 1.0)).toFloat()
    val domArgb = rgbToArgb(domR, domG, domB)

    // 65% 线性均值保证与封面边缘无缝衔接，35% 主导色保留鲜活氛围感
    return blendLinearRgb(avgArgb, domArgb, 0.35f)
}

/**
 * 在保留色相的前提下，平滑压缩过亮或过饱和颜色，确保白色歌词与状态栏在任意封面上都保持清晰可读。
 */
internal fun balanceColorForImmersive(
    argb: Int,
    softLightnessKnee: Float,
    maxLightness: Float,
    minLightness: Float,
    maxLuminance: Float,
): Int {
    val hsl = FloatArray(3)
    argbToHsl(argb, hsl)

    // 极低饱和度近似灰阶时避免放大压缩噪点
    if (hsl[1] < 0.04f) {
        hsl[1] = 0f
    } else if (hsl[1] > 0.62f) {
        hsl[1] = (0.62f + (hsl[1] - 0.62f) * 0.42f).coerceAtMost(0.76f)
    }

    hsl[2] = if (hsl[2] > softLightnessKnee) {
        (softLightnessKnee + (hsl[2] - softLightnessKnee) * 0.14f).coerceAtMost(maxLightness)
    } else {
        hsl[2].coerceAtLeast(minLightness)
    }

    var balanced = hslToArgb(hsl)
    // 对黄、青、绿等高亮色相额外按相对亮度做柔和下压
    var iterations = 0
    while (relativeLuminance(balanced) > maxLuminance && hsl[2] > minLightness && iterations < 12) {
        hsl[2] = (hsl[2] * 0.88f).coerceAtLeast(minLightness)
        balanced = hslToArgb(hsl)
        iterations++
    }
    return balanced
}

internal fun blendLinearRgb(argbA: Int, argbB: Int, fraction: Float): Int {
    val t = fraction.coerceIn(0f, 1f)
    val inv = 1f - t
    val rA = ((argbA ushr 16) and 0xFF) / 255f
    val gA = ((argbA ushr 8) and 0xFF) / 255f
    val bA = (argbA and 0xFF) / 255f
    val rB = ((argbB ushr 16) and 0xFF) / 255f
    val gB = ((argbB ushr 8) and 0xFF) / 255f
    val bB = (argbB and 0xFF) / 255f

    val r = sqrt((rA * rA * inv + rB * rB * t).coerceIn(0f, 1f))
    val g = sqrt((gA * gA * inv + gB * gB * t).coerceIn(0f, 1f))
    val b = sqrt((bA * bA * inv + bB * bB * t).coerceIn(0f, 1f))
    return rgbToArgb(r, g, b)
}

internal fun relativeLuminance(argb: Int): Float {
    fun linearize(channel: Int): Float {
        val c = channel / 255f
        return if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055) / 1.055), 2.4).toFloat()
    }
    val r = linearize((argb ushr 16) and 0xFF)
    val g = linearize((argb ushr 8) and 0xFF)
    val b = linearize(argb and 0xFF)
    return 0.2126f * r + 0.7152f * g + 0.0722f * b
}

private fun rgbToArgb(r: Float, g: Float, b: Float): Int {
    val ri = (r.coerceIn(0f, 1f) * 255f).roundToInt()
    val gi = (g.coerceIn(0f, 1f) * 255f).roundToInt()
    val bi = (b.coerceIn(0f, 1f) * 255f).roundToInt()
    return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
}

private fun argbToHsl(argb: Int, outHsl: FloatArray) {
    val r = ((argb ushr 16) and 0xFF) / 255f
    val g = ((argb ushr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f

    val max = max(r, max(g, b))
    val min = min(r, min(g, b))
    val d = max - min
    val l = (max + min) * 0.5f

    val h: Float
    val s: Float
    if (d == 0f) {
        h = 0f
        s = 0f
    } else {
        s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
        h = when (max) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f)) / 6f
            g -> ((b - r) / d + 2f) / 6f
            else -> ((r - g) / d + 4f) / 6f
        }
    }
    outHsl[0] = (h * 360f).coerceIn(0f, 360f)
    outHsl[1] = s.coerceIn(0f, 1f)
    outHsl[2] = l.coerceIn(0f, 1f)
}

private fun hslToArgb(hsl: FloatArray): Int {
    val h = ((hsl[0] % 360f) + 360f) % 360f / 360f
    val s = hsl[1].coerceIn(0f, 1f)
    val l = hsl[2].coerceIn(0f, 1f)

    if (s == 0f) return rgbToArgb(l, l, l)

    val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
    val p = 2f * l - q
    fun hue2rgb(tRaw: Float): Float {
        var t = tRaw
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 0.5f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }
    return rgbToArgb(hue2rgb(h + 1f / 3f), hue2rgb(h), hue2rgb(h - 1f / 3f))
}

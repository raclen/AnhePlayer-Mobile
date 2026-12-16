package com.dd3boh.outertune.ui.utils

import com.dd3boh.outertune.constants.UiScaleMode

const val DEFAULT_LYRIC_FONT_SIZE = 22
const val MIN_LYRIC_FONT_SIZE = 14
const val MAX_LYRIC_FONT_SIZE = 44
const val LYRIC_FONT_SIZE_STEP = 2

const val DEFAULT_LYRIC_LINE_SPACING = 8
const val MIN_LYRIC_LINE_SPACING = 2
const val MAX_LYRIC_LINE_SPACING = 24
const val LYRIC_LINE_SPACING_STEP = 2

/**
 * 计算基于当前屏幕逻辑尺寸与用户缩放偏好的 UI 等比缩放倍率。
 *
 * 在 1920x1080 等低密度平板/车机大屏（如 160dpi 下短边 1080dp、240dpi 下短边 720dp）
 * 自动提升界面密度，保证列表与控件字号清晰易读且整体比例舒展；普通手机（短边 < 620dp）保持 1.0f。
 */
fun calculateUiScaleFactor(
    mode: UiScaleMode,
    screenWidthDp: Int,
    screenHeightDp: Int,
    systemFontScale: Float,
): Float {
    val rawScale = when (mode) {
        UiScaleMode.AUTO -> {
            val shortSideDp = minOf(screenWidthDp, screenHeightDp)
            if (shortSideDp < 620) {
                1.0f
            } else {
                (shortSideDp / 600f).coerceIn(1.0f, 1.80f)
            }
        }
        UiScaleMode.STANDARD -> 1.0f
        UiScaleMode.COMFORTABLE -> 1.2f
        UiScaleMode.LARGE -> 1.45f
        UiScaleMode.CAR -> 1.75f
    }
    val fontCompensation = if (mode == UiScaleMode.AUTO && systemFontScale > 1.15f) {
        (1.15f / systemFontScale).coerceIn(0.75f, 1.0f)
    } else {
        1.0f
    }
    return (rawScale * fontCompensation).coerceIn(1.0f, 1.85f)
}

fun UiScaleMode.label(): String = when (this) {
    UiScaleMode.AUTO -> "自动（平板/车机大屏自动放大）"
    UiScaleMode.STANDARD -> "标准 (100%)"
    UiScaleMode.COMFORTABLE -> "舒适 (120%)"
    UiScaleMode.LARGE -> "大屏 (145%)"
    UiScaleMode.CAR -> "车载大字 (175%)"
}

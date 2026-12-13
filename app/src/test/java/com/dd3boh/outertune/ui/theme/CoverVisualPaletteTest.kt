package com.dd3boh.outertune.ui.theme

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverVisualPaletteTest {

    @Test
    fun `invalid pixel input falls back to default palette`() {
        assertEquals(CoverVisualPalette.Default, extractCoverVisualPaletteFromPixels(IntArray(0), 0, 0))
        assertEquals(CoverVisualPalette.Default, extractCoverVisualPaletteFromPixels(IntArray(4), 4, 4))
    }

    @Test
    fun `samples distinct top and bottom edge colors independently`() {
        val width = 40
        val height = 40
        val pixels = IntArray(width * height) { index ->
            val y = index / width
            when {
                y < height / 3 -> 0xFF3E2F5B.toInt() // 顶部偏蓝紫
                y >= height * 2 / 3 -> 0xFF6B2836.toInt() // 底部偏酒红
                else -> 0xFF8C5A4C.toInt()
            }
        }

        val palette = extractCoverVisualPaletteFromPixels(pixels, width, height)
        val topArgb = palette.topColor.toArgb()
        val bottomArgb = palette.bottomColor.toArgb()

        val topBlue = topArgb and 0xFF
        val topRed = (topArgb ushr 16) and 0xFF
        val bottomRed = (bottomArgb ushr 16) and 0xFF
        val bottomBlue = bottomArgb and 0xFF

        assertTrue("顶部应保留蓝色通道高于红色通道", topBlue > topRed)
        assertTrue("底部应保留红色通道高于蓝色通道", bottomRed > bottomBlue)
    }

    @Test
    fun `bright cover edges are balanced for white text contrast`() {
        val width = 32
        val height = 32
        val pixels = IntArray(width * height) { 0xFFFFF49C.toInt() } // 极高亮浅黄

        val palette = extractCoverVisualPaletteFromPixels(pixels, width, height)
        val topLum = relativeLuminance(palette.topColor.toArgb())
        val bottomLum = relativeLuminance(palette.bottomColor.toArgb())

        assertTrue("顶部亮度应控制在安全对比度阈值内: $topLum", topLum <= 0.14f)
        assertTrue("底部亮度应不高于顶部以保持重心稳定: $bottomLum", bottomLum <= topLum + 0.005f)
    }

    @Test
    fun `wide thumbnail uses center crop bounds instead of outer bars`() {
        val width = 80
        val height = 40
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            if (x in 20 until 60) 0xFF234D6E.toInt() else 0xFFFF0000.toInt()
        }

        val palette = extractCoverVisualPaletteFromPixels(pixels, width, height)
        val topArgb = palette.topColor.toArgb()
        val red = (topArgb ushr 16) and 0xFF
        val blue = topArgb and 0xFF

        assertTrue("16:9 封面应采样中央裁切区蓝色而非两侧红边: r=$red, b=$blue", blue > red)
    }
}

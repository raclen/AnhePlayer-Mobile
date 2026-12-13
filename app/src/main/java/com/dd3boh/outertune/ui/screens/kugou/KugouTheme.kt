package com.dd3boh.outertune.ui.screens.kugou

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * 酷狗专区仅覆盖品牌粉色强调色，底层表面色、纯黑模式与边框层级全部继承全局主题，
 * 避免与本地库和设置页产生割裂感。
 */
@Composable
internal fun KugouTheme(content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val dark = base.surface.luminance() < 0.5f
    val colors = base.copy(
        primary = if (dark) Color(0xFFFF7EB6) else Color(0xFFC92569),
        onPrimary = if (dark) Color(0xFF231018) else Color.White,
        primaryContainer = if (dark) Color(0xFF382330) else Color(0xFFFFE3F0),
        onPrimaryContainer = if (dark) Color(0xFFFFD9E9) else Color(0xFF75133F),
    )
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.fillMaxSize()) { content() }
        }
    }
}

/*
 * Copyright (C) 2025 O‌ute‌rTu‌ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BigSeekBar(
    progressProvider: () -> Float,
    onProgressChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    background: Color = MaterialTheme.colorScheme.surfaceTint.copy(alpha = 0.13f),
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val colors = SliderDefaults.colors(activeTrackColor = color, inactiveTrackColor = background)
    // 视觉轨道只有 4dp，仍保留 48dp 触摸区和标准 Slider 的点击、拖动及无障碍操作。
    Slider(
        value = progressProvider().coerceIn(0f, 1f),
        onValueChange = { onProgressChange(it.coerceIn(0f, 1f)) },
        valueRange = 0f..1f,
        colors = colors,
        thumb = {},
        track = { state ->
            PlayerSliderTrack(
                sliderState = state,
                colors = colors,
                trackHeight = 4.dp,
                showThumb = true,
                thumbRadius = 4.dp,
            )
        },
        modifier = modifier.fillMaxWidth().height(48.dp),
    )
}

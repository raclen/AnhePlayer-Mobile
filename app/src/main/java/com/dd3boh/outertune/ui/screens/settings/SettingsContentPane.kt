/*
 * Copyright (C) 2026 AnhePlayer Project
 *
 * SPDX-License-Identifier: GPL-3.0
 */

package com.dd3boh.outertune.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.ui.component.ColumnWithContentPadding
import com.dd3boh.outertune.ui.component.ListPreference
import com.dd3boh.outertune.ui.component.PreferenceEntry

/** 设置页实际内容宽度；16dp 横向留白由 SettingsContentPane 统一提供。 */
val SettingsContentWidth: Dp = 840.dp

private val SettingsHorizontalPadding: Dp = 16.dp

/**
 * 设置与关于共用的居中内容容器。
 *
 * 顶栏仍由各页面全宽绘制；这里只限制滚动内容宽度，保留
 * ColumnWithContentPadding 提供的状态栏、侧边、迷你播放器和系统导航安全区。
 */
@Composable
fun SettingsContentPane(
    modifier: Modifier = Modifier,
    maxWidth: Dp = SettingsContentWidth,
    columnModifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    ColumnWithContentPadding(
        modifier = modifier.fillMaxHeight(),
        columnModifier = Modifier.fillMaxWidth().fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = maxWidth + SettingsHorizontalPadding * 2f)
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = SettingsHorizontalPadding)
                .then(columnModifier),
            horizontalAlignment = horizontalAlignment,
        ) {
            content()
        }
    }
}

@Composable
fun SettingsChevron(modifier: Modifier = Modifier) {
    Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.size(24.dp),
    )
}

/** 带右箭头的设置跳转行；开关行继续使用 SwitchPreference。 */
@Composable
fun SettingsNavPreference(
    title: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    icon: (@Composable () -> Unit)? = null,
    isEnabled: Boolean = true,
) {
    PreferenceEntry(
        modifier = modifier,
        title = title,
        description = description,
        icon = icon,
        trailingContent = { SettingsChevron() },
        onClick = onClick,
        isEnabled = isEnabled,
    )
}

/**
 * 设置页专用的列表选择行。
 *
 * 和共享 ListPreference 的差别只有尾部 chevron，点击、禁用和弹窗行为保持一致。
 */
@Composable
fun <T> SettingsListPreference(
    title: @Composable () -> Unit,
    selectedValue: T,
    values: List<T>,
    valueText: @Composable (T) -> String,
    onValueSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    onDisabled: (T) -> Boolean = { false },
    isEnabled: Boolean = true,
) = ListPreference(
    modifier = modifier,
    title = title,
    icon = icon,
    selectedValue = selectedValue,
    values = values,
    valueText = valueText,
    onValueSelected = onValueSelected,
    onDisabled = onDisabled,
    isEnabled = isEnabled,
    trailingContent = { SettingsChevron() },
)

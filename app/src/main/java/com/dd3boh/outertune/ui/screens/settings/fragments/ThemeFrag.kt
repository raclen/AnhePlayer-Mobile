/*
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.screens.settings.fragments

import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.DEFAULT_CUSTOM_BACKGROUND_OPACITY
import com.dd3boh.outertune.constants.DEFAULT_PLAYER_BACKGROUND
import com.dd3boh.outertune.constants.DarkMode
import com.dd3boh.outertune.constants.DarkModeKey
import com.dd3boh.outertune.constants.DynamicThemeKey
import com.dd3boh.outertune.constants.HighContrastKey
import com.dd3boh.outertune.constants.ImmersivePlayerKey
import com.dd3boh.outertune.constants.LyricFontSizeKey
import com.dd3boh.outertune.constants.MAX_CUSTOM_BACKGROUND_OPACITY
import com.dd3boh.outertune.constants.MIN_CUSTOM_BACKGROUND_OPACITY
import com.dd3boh.outertune.constants.PlayerBackgroundStyle
import com.dd3boh.outertune.constants.PlayerBackgroundStyleKey
import com.dd3boh.outertune.constants.PlayerCustomBackgroundOpacityKey
import com.dd3boh.outertune.constants.PlayerCustomBackgroundPathKey
import com.dd3boh.outertune.constants.PureBlackKey
import com.dd3boh.outertune.ui.component.PreferenceEntry
import com.dd3boh.outertune.ui.component.SwitchPreference
import com.dd3boh.outertune.ui.screens.settings.SettingsListPreference
import com.dd3boh.outertune.ui.utils.DEFAULT_LYRIC_FONT_SIZE
import com.dd3boh.outertune.ui.utils.MAX_LYRIC_FONT_SIZE
import com.dd3boh.outertune.ui.utils.MIN_LYRIC_FONT_SIZE
import com.dd3boh.outertune.ui.utils.rememberSafeDocumentPicker
import com.dd3boh.outertune.utils.CustomPlayerBackgroundStore
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.io.File

@Composable
fun ColumnScope.ThemeAppFrag() {
    val (darkMode, onDarkModeChange) = rememberEnumPreference(DarkModeKey, defaultValue = DarkMode.AUTO)
    val (dynamicTheme, onDynamicThemeChange) = rememberPreference(DynamicThemeKey, defaultValue = true)
    val (highContrastCompat, onHccChange) = rememberPreference(HighContrastKey, defaultValue = false)

    val (pureBlack, onPureBlackChange) = rememberPreference(PureBlackKey, defaultValue = false)

    SwitchPreference(
        title = { Text(stringResource(R.string.enable_dynamic_theme)) },
        icon = { Icon(Icons.Rounded.Palette, null) },
        checked = dynamicTheme,
        onCheckedChange = onDynamicThemeChange
    )
    AnimatedVisibility(!dynamicTheme) {
        SwitchPreference(
            title = { Text(stringResource(R.string.high_contrast)) },
            description = stringResource(R.string.high_contrast_description),
            icon = { Icon(Icons.Rounded.Contrast, null) },
            checked = highContrastCompat,
            onCheckedChange = onHccChange
        )
    }
    SettingsListPreference(
        title = { Text(stringResource(R.string.dark_theme)) },
        icon = { Icon(Icons.Rounded.DarkMode, null) },
        selectedValue = darkMode,
        values = DarkMode.entries,
        onValueSelected = onDarkModeChange,
        valueText = {
            when (it) {
                DarkMode.ON -> stringResource(R.string.dark_theme_on)
                DarkMode.OFF -> stringResource(R.string.dark_theme_off)
                DarkMode.AUTO -> stringResource(R.string.dark_theme_follow_system)
            }
        }
    )
    SwitchPreference(
        title = { Text(stringResource(R.string.pure_black)) },
        icon = { Icon(Icons.Rounded.Contrast, null) },
        checked = pureBlack,
        onCheckedChange = onPureBlackChange
    )
}


@Composable
fun ColumnScope.ThemePlayerFrag() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val (immersivePlayer, onImmersivePlayerChange) = rememberPreference(
        key = ImmersivePlayerKey,
        defaultValue = true
    )
    val (playerBackground, onPlayerBackgroundChange) = rememberEnumPreference(
        key = PlayerBackgroundStyleKey,
        defaultValue = DEFAULT_PLAYER_BACKGROUND
    )
    val availableBackgroundStyles = PlayerBackgroundStyle.entries.filter {
        it != PlayerBackgroundStyle.BLUR || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }

    var customBackgroundPath by rememberPreference(
        key = PlayerCustomBackgroundPathKey,
        defaultValue = ""
    )
    var customBackgroundOpacity by rememberPreference(
        key = PlayerCustomBackgroundOpacityKey,
        defaultValue = DEFAULT_CUSTOM_BACKGROUND_OPACITY,
    )
    var customBackgroundVersion by remember { mutableIntStateOf(0) }
    val hasCustomBackground = remember(customBackgroundPath, customBackgroundVersion) {
        customBackgroundPath.isNotBlank() && File(context.filesDir, customBackgroundPath).isFile
    }
    val customBackgroundPicker = rememberSafeDocumentPicker { uri ->
        if (uri == null) return@rememberSafeDocumentPicker
        coroutineScope.launch {
            CustomPlayerBackgroundStore.save(context, uri)
                .onSuccess { file ->
                    customBackgroundPath = file.name
                    customBackgroundVersion++
                    Toast.makeText(context, "背景图片已更新", Toast.LENGTH_SHORT).show()
                }
                .onFailure { error ->
                    Toast.makeText(
                        context,
                        error.message ?: "背景图片保存失败",
                        Toast.LENGTH_LONG,
                    ).show()
                }
        }
    }

    SwitchPreference(
        title = { Text("沉浸式播放") },
        description = "开启后采用封面边缘视觉采样与羽化融合界面（跟随主题背景除外），关闭后恢复原版布局",
        icon = { Icon(Icons.Rounded.Fullscreen, null) },
        checked = immersivePlayer,
        onCheckedChange = onImmersivePlayerChange
    )

    SettingsListPreference(
        title = { Text(stringResource(R.string.player_background_style)) },
        icon = { Icon(Icons.Rounded.BlurOn, null) },
        selectedValue = playerBackground,
        values = availableBackgroundStyles,
        onValueSelected = onPlayerBackgroundChange,
        valueText = {
            when (it) {
                PlayerBackgroundStyle.FOLLOW_THEME -> stringResource(R.string.player_background_default)
                PlayerBackgroundStyle.GRADIENT -> stringResource(R.string.player_background_gradient)
                PlayerBackgroundStyle.BLUR -> stringResource(R.string.player_background_blur)
                PlayerBackgroundStyle.CUSTOM_IMAGE -> "自定义图片"
            }
        },
    )

    AnimatedVisibility(playerBackground == PlayerBackgroundStyle.CUSTOM_IMAGE) {
        Column {
            PreferenceEntry(
                title = { Text("自定义背景图片") },
                description = if (hasCustomBackground) {
                    "已选择图片，点击可重新上传（自动缩放并压缩到 2 MB 以内）"
                } else {
                    "尚未上传图片，点击从相册选择（自动缩放并压缩到 2 MB 以内）"
                },
                icon = { Icon(Icons.Rounded.Image, null) },
                onClick = { customBackgroundPicker.launch(arrayOf("image/*")) },
            )
            if (hasCustomBackground) {
                // 拖动时只更新本地状态，松手后写入 DataStore，避免每帧写盘
                val opacityDraft = remember(customBackgroundOpacity) {
                    mutableFloatStateOf(
                        customBackgroundOpacity.coerceIn(
                            MIN_CUSTOM_BACKGROUND_OPACITY,
                            MAX_CUSTOM_BACKGROUND_OPACITY,
                        )
                    )
                }
                PreferenceEntry(
                    title = { Text("背景透明度") },
                    description = "${(opacityDraft.floatValue * 100).roundToInt()}%（数值越低越淡，歌词区域保留遮罩）",
                    icon = { Icon(Icons.Rounded.Visibility, null) },
                    content = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                        ) {
                            Text(
                                text = "${(MIN_CUSTOM_BACKGROUND_OPACITY * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                            Slider(
                                value = opacityDraft.floatValue,
                                onValueChange = { opacityDraft.floatValue = it },
                                onValueChangeFinished = { customBackgroundOpacity = opacityDraft.floatValue },
                                valueRange = MIN_CUSTOM_BACKGROUND_OPACITY..MAX_CUSTOM_BACKGROUND_OPACITY,
                                steps = 11,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp)
                            )
                            Text(
                                text = "${(MAX_CUSTOM_BACKGROUND_OPACITY * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    },
                    onClick = {},
                )
                PreferenceEntry(
                    title = { Text("清除自定义背景") },
                    description = "删除已上传的图片，恢复纯色背景",
                    icon = { Icon(Icons.Rounded.Delete, null) },
                    onClick = {
                        CustomPlayerBackgroundStore.delete(context)
                        customBackgroundPath = ""
                        customBackgroundVersion++
                        Toast.makeText(context, "已清除自定义背景", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }

    var lyricFontSize by rememberPreference(LyricFontSizeKey, DEFAULT_LYRIC_FONT_SIZE)
    val clampedFontSize = lyricFontSize.coerceIn(MIN_LYRIC_FONT_SIZE, MAX_LYRIC_FONT_SIZE)
    PreferenceEntry(
        title = { Text("歌词字体大小") },
        description = "${clampedFontSize}sp（播放页歌词界面也可随时调节）",
        icon = { Icon(Icons.Rounded.FormatSize, null) },
        content = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            ) {
                Text(
                    text = "${MIN_LYRIC_FONT_SIZE}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Slider(
                    value = clampedFontSize.toFloat(),
                    onValueChange = { lyricFontSize = it.roundToInt() },
                    valueRange = MIN_LYRIC_FONT_SIZE.toFloat()..MAX_LYRIC_FONT_SIZE.toFloat(),
                    steps = (MAX_LYRIC_FONT_SIZE - MIN_LYRIC_FONT_SIZE) / 2 - 1,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                )
                Text(
                    text = "${MAX_LYRIC_FONT_SIZE}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        },
        onClick = {},
    )
}


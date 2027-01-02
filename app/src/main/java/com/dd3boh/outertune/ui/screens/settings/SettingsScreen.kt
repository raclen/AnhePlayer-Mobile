/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 O﻿ute﻿rTu﻿ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.screens.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.navigation.NavController
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AllowAudioMixingKey
import com.dd3boh.outertune.constants.AutoResumeOnStartupKey
import com.dd3boh.outertune.constants.AudioFadeDurationMsKey
import com.dd3boh.outertune.constants.AudioFadeEnabledKey
import com.dd3boh.outertune.constants.BluetoothLyricsEnabledKey
import com.dd3boh.outertune.constants.BluetoothLyricsModeKey
import com.dd3boh.outertune.constants.BluetoothLyricsOnlyWhenBluetoothConnectedKey
import com.dd3boh.outertune.constants.DEFAULT_LX_AUTO_SWITCH_SOURCE
import com.dd3boh.outertune.constants.LxAutoSwitchSourceKey
import com.dd3boh.outertune.constants.StartupPage
import com.dd3boh.outertune.constants.StartupPageKey
import com.dd3boh.outertune.playback.AudioFadeMath
import com.dd3boh.outertune.playback.BluetoothLyricsMode
import com.dd3boh.outertune.ui.component.PreferenceGroupTitle
import com.dd3boh.outertune.ui.component.SwitchPreference
import com.dd3boh.outertune.ui.dialog.AudioFadeDialog
import com.dd3boh.outertune.ui.dialog.BluetoothLyricsDialog
import com.dd3boh.outertune.ui.dialog.audioFadeSummary
import com.dd3boh.outertune.ui.dialog.bluetoothLyricsSummary
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.rememberPreference
import kotlinx.coroutines.launch

@Composable
private fun StartupPagePreference() {
    val store = LocalContext.current.dataStore
    val scope = rememberCoroutineScope()
    val preferences by store.data.collectAsState(initial = null)
    val settings = preferences ?: return

    SettingsListPreference(
        title = { Text("启动首页") },
        icon = { Icon(Icons.Rounded.Home, null) },
        selectedValue = StartupPage.selected(settings),
        values = StartupPage.available(settings),
        valueText = { it.label },
        onValueSelected = { page -> scope.launch { store.edit { it[StartupPageKey] = page.route } } },
    )
}

/**
 * 设置首页
 *
 * 分组按「内容与下载 → 扩展功能 → 播放与界面 → 诊断与支持」排列，每一项都能直达二级页，
 * 不再出现「音乐库和内容」里再套「本地媒体」「储存」的重复入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    SettingsContentPane(
        modifier = Modifier.fillMaxHeight(),
        columnModifier = Modifier
            .verticalScroll(rememberScrollState())
    ) {
        PreferenceGroupTitle(title = stringResource(R.string.grp_content_and_download))

        SaltGroupedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            SettingsNavPreference(
                title = { Text(stringResource(R.string.lx_source_title)) },
                description = stringResource(R.string.lx_source_description),
                icon = { Icon(Icons.Rounded.MusicNote, null) },
                onClick = { navController.navigate("settings/lx_source") }
            )
            SettingsNavPreference(
                title = { Text("管理音乐服务器") },
                description = "Navidrome、Airsonic 与 Subsonic 曲库",
                icon = { Icon(Icons.Rounded.Dns, null) },
                onClick = { navController.navigate("settings/subsonic") },
            )
            SettingsNavPreference(
                title = { Text("电台设置") },
                description = "电台目录、地区筛选与后台保活",
                icon = { Icon(Icons.Rounded.Radio, null) },
                onClick = { navController.navigate("settings/radio") }
            )
            SettingsNavPreference(
                title = { Text(stringResource(R.string.grp_local_media)) },
                description = stringResource(R.string.grp_local_media_description),
                icon = { Icon(Icons.Rounded.SdCard, null) },
                onClick = { navController.navigate("settings/local") }
            )
            SettingsNavPreference(
                title = { Text(stringResource(R.string.grp_download_storage)) },
                description = stringResource(R.string.grp_download_storage_description),
                icon = { Icon(Icons.Rounded.Download, null) },
                onClick = { navController.navigate("settings/storage") }
            )
            SettingsNavPreference(
                title = { Text("备份与同步") },
                description = "WebDAV 云端备份与多端歌单同步",
                icon = { Icon(Icons.Rounded.CloudSync, null) },
                onClick = { navController.navigate("settings/backup") }
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        PreferenceGroupTitle(title = "播放与下载音质")
        SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
            AudioQualityPreferences()
        }
        Spacer(modifier = Modifier.height(16.dp))

        // 扩展功能是设置首页的独立入口，不归入「内容与下载」。
        SaltGroupedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            SettingsNavPreference(
                title = { Text(stringResource(R.string.extension_settings)) },
                description = stringResource(R.string.extension_settings_summary),
                icon = { Icon(Icons.Rounded.Extension, null) },
                onClick = { navController.navigate("settings/extensions") },
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        PreferenceGroupTitle(title = stringResource(R.string.grp_display_and_behavior))

        SaltGroupedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            StartupPagePreference()
            val (autoResumeOnStartup, onAutoResumeOnStartupChange) = rememberPreference(
                AutoResumeOnStartupKey, defaultValue = false,
            )
            SwitchPreference(
                title = { Text(stringResource(R.string.auto_resume_on_startup)) },
                description = stringResource(R.string.auto_resume_on_startup_desc),
                icon = { Icon(Icons.Rounded.PlayArrow, null) },
                checked = autoResumeOnStartup,
                onCheckedChange = onAutoResumeOnStartupChange,
            )
            val (autoSwitchSource, onAutoSwitchSourceChange) = rememberPreference(
                LxAutoSwitchSourceKey, defaultValue = DEFAULT_LX_AUTO_SWITCH_SOURCE,
            )
            SwitchPreference(
                title = { Text(stringResource(R.string.lx_auto_switch_source_title)) },
                description = stringResource(R.string.lx_auto_switch_source_description),
                icon = { Icon(Icons.Rounded.SwapHoriz, null) },
                checked = autoSwitchSource,
                onCheckedChange = onAutoSwitchSourceChange,
            )
            val (allowAudioMixing, onAudioMixingChange) = rememberPreference(AllowAudioMixingKey, defaultValue = false)
            SwitchPreference(
                title = { Text(stringResource(R.string.allow_audio_mixing_title)) },
                description = stringResource(R.string.allow_audio_mixing_description),
                icon = { Icon(Icons.Rounded.Headphones, null) },
                checked = allowAudioMixing,
                onCheckedChange = onAudioMixingChange,
            )
            val audioFadeEnabled by rememberPreference(AudioFadeEnabledKey, defaultValue = AudioFadeMath.DEFAULT_ENABLED)
            val audioFadeDurationMs by rememberPreference(AudioFadeDurationMsKey, defaultValue = AudioFadeMath.DEFAULT_DURATION_MS)
            var showAudioFadeDialog by rememberSaveable { mutableStateOf(false) }
            if (showAudioFadeDialog) {
                AudioFadeDialog(onDismiss = { showAudioFadeDialog = false })
            }
            SettingsNavPreference(
                title = { Text(stringResource(R.string.audio_fade_title)) },
                description = audioFadeSummary(audioFadeEnabled, audioFadeDurationMs),
                icon = { Icon(Icons.Rounded.Waves, null) },
                onClick = { showAudioFadeDialog = true },
            )
            val bluetoothLyricsEnabled by rememberPreference(BluetoothLyricsEnabledKey, defaultValue = false)
            val bluetoothLyricsMode by rememberPreference(
                BluetoothLyricsModeKey,
                defaultValue = BluetoothLyricsMode.TITLE.name,
            )
            val bluetoothLyricsOnlyBt by rememberPreference(
                BluetoothLyricsOnlyWhenBluetoothConnectedKey,
                defaultValue = true,
            )
            var showBluetoothLyricsDialog by rememberSaveable { mutableStateOf(false) }
            if (showBluetoothLyricsDialog) {
                BluetoothLyricsDialog(onDismiss = { showBluetoothLyricsDialog = false })
            }
            SettingsNavPreference(
                title = { Text(stringResource(R.string.bluetooth_lyrics_title)) },
                description = bluetoothLyricsSummary(
                    enabled = bluetoothLyricsEnabled,
                    modeRaw = bluetoothLyricsMode,
                    onlyWhenBluetoothConnected = bluetoothLyricsOnlyBt,
                ),
                icon = { Icon(Icons.Rounded.BluetoothAudio, null) },
                onClick = { showBluetoothLyricsDialog = true },
            )
            SettingsNavPreference(
                title = { Text(stringResource(R.string.appearance)) },
                icon = { Icon(Icons.Rounded.Palette, null) },
                onClick = { navController.navigate("settings/appearance") }
            )
            SettingsNavPreference(
                title = { Text(stringResource(R.string.sound_effects)) },
                description = stringResource(R.string.equalizer),
                icon = { Icon(Icons.Rounded.GraphicEq, null) },
                onClick = { navController.navigate("settings/equalizer") }
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        PreferenceGroupTitle(title = "诊断与支持")

        SaltGroupedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            val hasCrash = remember { AppLogManager.hasCrashLog() }
            SettingsNavPreference(
                title = { Text("日志与错误排查") },
                description = if (hasCrash) "检测到上次闪退崩溃记录，点击查看与复制" else "查看/复制近期运行日志与设备信息",
                icon = { Icon(Icons.Rounded.BugReport, null) },
                onClick = { navController.navigate("settings/log") }
            )
            SettingsNavPreference(
                title = { Text(stringResource(R.string.about)) },
                description = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                icon = { Icon(Icons.Rounded.Info, null) },
                onClick = { navController.navigate("settings/about") }
            )
        }
        Spacer(modifier = Modifier.height(96.dp))
    }
}

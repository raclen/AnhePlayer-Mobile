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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.navigation.NavController
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AllowAudioMixingKey
import com.dd3boh.outertune.constants.AutoMatchCoversKey
import com.dd3boh.outertune.constants.AutoMatchLyricsKey
import com.dd3boh.outertune.constants.ShowKugouKey
import com.dd3boh.outertune.constants.ShowNeteaseRecommendKey
import com.dd3boh.outertune.constants.ShowRadioKey
import com.dd3boh.outertune.constants.StartupPage
import com.dd3boh.outertune.constants.StartupPageKey
import com.dd3boh.outertune.ui.component.ColumnWithContentPadding
import com.dd3boh.outertune.ui.component.ListPreference
import com.dd3boh.outertune.ui.component.PreferenceEntry
import com.dd3boh.outertune.ui.component.PreferenceGroupTitle
import com.dd3boh.outertune.ui.component.SwitchPreference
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

    ListPreference(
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
 * 分组按「内容与下载 → 播放与界面 → 其他」排列，每一项都能直达二级页，
 * 不再出现「音乐库和内容」里再套「本地媒体」「储存」的重复入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    ColumnWithContentPadding(
        modifier = Modifier.fillMaxHeight(),
        columnModifier = Modifier
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        PreferenceGroupTitle(title = stringResource(R.string.grp_content_and_download))

        ElevatedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            PreferenceEntry(
                title = { Text(stringResource(R.string.lx_source_title)) },
                description = stringResource(R.string.lx_source_description),
                icon = { Icon(Icons.Rounded.MusicNote, null) },
                onClick = { navController.navigate("settings/lx_source") }
            )
            PreferenceEntry(
                title = { Text("酷狗账号") },
                description = "概念版登录、每日自动领取 VIP",
                icon = { Icon(Icons.Rounded.MusicNote, null) },
                onClick = { navController.navigate("settings/kugou") },
            )
            val (showNeteaseRecommend, onShowNeteaseRecommendChange) = rememberPreference(ShowNeteaseRecommendKey, defaultValue = true)
            SwitchPreference(
                title = { Text("显示网易云推荐") },
                description = if (showNeteaseRecommend) "在左侧菜单「在线」中显示网易云推荐（关闭后隐藏）" else "已在左侧菜单中隐藏（开启后在「在线」显示）",
                icon = { Icon(Icons.Rounded.Waves, null) },
                checked = showNeteaseRecommend,
                onCheckedChange = onShowNeteaseRecommendChange,
            )
            val (showKugou, onShowKugouChange) = rememberPreference(ShowKugouKey, defaultValue = true)
            SwitchPreference(
                title = { Text("显示酷狗专区") },
                description = if (showKugou) "在左侧菜单「在线」中显示酷狗专区（关闭后隐藏）" else "已在左侧菜单中隐藏（开启后在「在线」显示）",
                icon = { Icon(Icons.Rounded.Headphones, null) },
                checked = showKugou,
                onCheckedChange = onShowKugouChange,
            )
            val (showRadio, onShowRadioChange) = rememberPreference(ShowRadioKey, defaultValue = true)
            SwitchPreference(
                title = { Text("显示电台") },
                description = if (showRadio) "在左侧菜单「在线」中显示全球网络电台（关闭后隐藏）" else "已在左侧菜单中隐藏（开启后在「在线」显示）",
                icon = { Icon(Icons.Rounded.Radio, null) },
                checked = showRadio,
                onCheckedChange = onShowRadioChange,
            )
            PreferenceEntry(
                title = { Text("电台设置") },
                description = "码率、国家地区与语言筛选",
                icon = { Icon(Icons.Rounded.Radio, null) },
                onClick = { navController.navigate("settings/radio") }
            )
            PreferenceEntry(
                title = { Text(stringResource(R.string.grp_local_media)) },
                description = stringResource(R.string.grp_local_media_description),
                icon = { Icon(Icons.Rounded.SdCard, null) },
                onClick = { navController.navigate("settings/local") }
            )
            PreferenceEntry(
                title = { Text(stringResource(R.string.grp_download_storage)) },
                description = stringResource(R.string.grp_download_storage_description),
                icon = { Icon(Icons.Rounded.Download, null) },
                onClick = { navController.navigate("settings/storage") }
            )
            PreferenceEntry(
                title = { Text("备份与同步") },
                description = "WebDAV 云端备份与多端歌单同步",
                icon = { Icon(Icons.Rounded.CloudSync, null) },
                onClick = { navController.navigate("settings/backup") }
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        PreferenceGroupTitle(title = stringResource(R.string.grp_display_and_behavior))

        ElevatedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            StartupPagePreference()
            val (allowAudioMixing, onAudioMixingChange) = rememberPreference(AllowAudioMixingKey, defaultValue = false)
            SwitchPreference(
                title = { Text(stringResource(R.string.allow_audio_mixing_title)) },
                description = stringResource(R.string.allow_audio_mixing_description),
                icon = { Icon(Icons.Rounded.Headphones, null) },
                checked = allowAudioMixing,
                onCheckedChange = onAudioMixingChange,
            )
            val (autoMatchLyrics, onAutoMatchLyricsChange) = rememberPreference(AutoMatchLyricsKey, defaultValue = true)
            SwitchPreference(
                title = { Text(stringResource(R.string.auto_match_lyrics_title)) },
                description = stringResource(R.string.auto_match_lyrics_description),
                icon = { Icon(Icons.Rounded.Lyrics, null) },
                checked = autoMatchLyrics,
                onCheckedChange = onAutoMatchLyricsChange,
            )
            val (autoMatchCovers, onAutoMatchCoversChange) = rememberPreference(AutoMatchCoversKey, defaultValue = true)
            SwitchPreference(
                title = { Text(stringResource(R.string.auto_match_covers_title)) },
                description = stringResource(R.string.auto_match_covers_description),
                icon = { Icon(Icons.Rounded.Image, null) },
                checked = autoMatchCovers,
                onCheckedChange = onAutoMatchCoversChange,
            )
            PreferenceEntry(
                title = { Text(stringResource(R.string.appearance)) },
                icon = { Icon(Icons.Rounded.Palette, null) },
                onClick = { navController.navigate("settings/appearance") }
            )
            PreferenceEntry(
                title = { Text(stringResource(R.string.sound_effects)) },
                description = stringResource(R.string.equalizer),
                icon = { Icon(Icons.Rounded.GraphicEq, null) },
                onClick = { navController.navigate("settings/equalizer") }
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        PreferenceGroupTitle(title = "诊断与支持")

        ElevatedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            val hasCrash = remember { AppLogManager.hasCrashLog() }
            PreferenceEntry(
                title = { Text("日志与错误排查") },
                description = if (hasCrash) "检测到上次闪退崩溃记录，点击查看与复制" else "查看/复制近期运行日志与设备信息",
                icon = { Icon(Icons.Rounded.BugReport, null) },
                onClick = { navController.navigate("settings/log") }
            )
            PreferenceEntry(
                title = { Text(stringResource(R.string.about)) },
                description = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                icon = { Icon(Icons.Rounded.Info, null) },
                onClick = { navController.navigate("settings/about") }
            )
        }
        Spacer(modifier = Modifier.height(96.dp))
    }
}

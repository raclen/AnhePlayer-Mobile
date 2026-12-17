/*
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.screens.settings

import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import com.dd3boh.outertune.ui.component.AdaptiveGlassScreen
import com.dd3boh.outertune.ui.component.AdaptiveTopBarIconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.MainActivity
import com.dd3boh.outertune.R
import com.dd3boh.outertune.withLocalMediaScanner
import com.dd3boh.outertune.constants.ExcludedScanPathsKey
import com.dd3boh.outertune.constants.ScanPathsKey
import com.dd3boh.outertune.constants.ScannerImpl
import com.dd3boh.outertune.constants.ScannerMatchCriteria
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.artistDisplayText
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.utils.MEDIA_PERMISSION_LEVEL
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.utils.HiddenSongsState
import com.dd3boh.outertune.utils.hiddenSongsFlow
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.utils.scanners.MusicFolderDiscovery
import com.dd3boh.outertune.utils.scanners.MusicFolderInfo
import com.dd3boh.outertune.utils.scanners.stringFromUriList
import com.dd3boh.outertune.utils.scanners.uriListFromString
import com.dd3boh.outertune.utils.unhideAllSongs
import com.dd3boh.outertune.utils.unhideSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 本地媒体 - 音乐文件夹
 *
 * 扫描后列出所有含音乐的文件夹，每个条目右侧有「⋮」菜单，可以直接隐藏 / 取消隐藏该文件夹。
 * 隐藏的文件夹会在后续扫描中被整棵跳过。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalFoldersSettings(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val scanPaths by rememberPreference(ScanPathsKey, defaultValue = "")
    val (hiddenFolders, onHiddenFoldersChange) = rememberPreference(ExcludedScanPathsKey, defaultValue = "")

    val folders by MusicFolderDiscovery.folders.collectAsState()
    val isScanning by MusicFolderDiscovery.isScanning.collectAsState()
    val scannedDirs by MusicFolderDiscovery.scannedDirCount.collectAsState()
    val scannedSongs by MusicFolderDiscovery.scannedSongCount.collectAsState()
    val scanFailed by MusicFolderDiscovery.scanFailed.collectAsState()
    val scanErrorMessage by MusicFolderDiscovery.scanErrorMessage.collectAsState()
    val scope = rememberCoroutineScope()
    val hiddenSongsState by remember(context) { context.hiddenSongsFlow() }.collectAsState(initial = HiddenSongsState())
    var hiddenSongs by remember { mutableStateOf<List<Song>>(emptyList()) }

    LaunchedEffect(hiddenSongsState) {
        hiddenSongs = if (hiddenSongsState.isEmpty) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) {
                database.allLocalDbSongs().filter { hiddenSongsState.isHidden(it) }
            }
        }
    }

    val hiddenKeys = remember(hiddenFolders) {
        uriListFromString(hiddenFolders).map { it.toString() }.toSet()
    }

    fun startScan(excludedStr: String = hiddenFolders) {
        if (context.checkSelfPermission(MEDIA_PERMISSION_LEVEL) != PackageManager.PERMISSION_GRANTED) {
            (context as? MainActivity)?.permissionLauncher?.launch(MEDIA_PERMISSION_LEVEL)
            return
        }
        val included = uriListFromString(scanPaths)
        MusicFolderDiscovery.scanAsync(context, included) { appContext ->
            withLocalMediaScanner(appContext, ScannerImpl.MEDIASTORE) { scanner ->
                scanner.fullMediaStoreSync(
                    database = database,
                    scanPaths = included,
                    excludedScanPaths = uriListFromString(excludedStr),
                    matchCriteria = ScannerMatchCriteria.LEVEL_2,
                    strictFileNames = false,
                    strictFilePaths = false,
                    refreshExisting = false,
                )
            }
        }
    }

    fun setHidden(folderUri: Uri, hide: Boolean) {
        val current = uriListFromString(hiddenFolders).toMutableList()
        val key = folderUri.toString()
        if (hide) {
            if (current.none { it.toString() == key }) current.add(folderUri)
        } else {
            current.removeAll { it.toString() == key }
        }
        val newHiddenStr = stringFromUriList(current)
        onHiddenFoldersChange(newHiddenStr)
        startScan(newHiddenStr)
    }

    // 进入页面就自动扫一次（已有结果则直接展示缓存）
    LaunchedEffect(Unit) {
        if (!MusicFolderDiscovery.isScanning.value && !MusicFolderDiscovery.hasScanned.value) {
            startScan()
        }
    }

    val hiddenCount = folders.count { it.uri.toString() in hiddenKeys }

    AdaptiveGlassScreen(
        title = stringResource(R.string.grp_local_media),
        navController = navController,
        scrollBehavior = scrollBehavior,
        actions = { isGlass, backdrop ->
            if (!isScanning) {
                AdaptiveTopBarIconButton(
                    isGlass = isGlass,
                    backdrop = backdrop,
                    onClick = { startScan() },
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.hidden_folders_rescan))
                }
            }
        },
    ) {
        SettingsContentPane(
            modifier = Modifier.fillMaxHeight(),
        ) {
        // 顶部状态行
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (isScanning) {
                    Text(
                        text = stringResource(R.string.hidden_folders_scanning),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(R.string.hidden_folders_scan_progress, scannedDirs, scannedSongs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                } else {
                    Text(
                        text = if (scanFailed) {
                            scanErrorMessage ?: stringResource(R.string.hidden_folders_scan_failed)
                        } else {
                            stringResource(R.string.hidden_folders_summary, folders.size, hiddenCount)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(R.string.folder_list_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
            if (isScanning) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = { MusicFolderDiscovery.cancel() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }

        if (!isScanning && !scanFailed && folders.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.hidden_folders_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }

        Box(modifier = Modifier.fillMaxHeight()) {
            val lazyListState = rememberLazyListState()
            LazyColumn(state = lazyListState) {
                if (!hiddenSongsState.isEmpty) {
                    item(key = "hidden_songs_header") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = if (hiddenSongs.isNotEmpty()) {
                                    "已隐藏的歌曲（${hiddenSongs.size}）"
                                } else {
                                    "已隐藏的歌曲"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            TextButton(
                                onClick = {
                                    scope.launch { context.unhideAllSongs() }
                                },
                            ) {
                                Text("全部取消隐藏")
                            }
                        }
                    }
                    itemsIndexed(hiddenSongs, key = { _, song -> "hidden_${song.id}" }) { _, song ->
                        SaltGroupedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = song.song.title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                supportingContent = {
                                    val artistText = song.artistDisplayText().ifBlank { null }
                                    val sub = listOfNotNull(artistText, song.song.localPath).joinToString(" · ")
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.secondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 11.sp,
                                        )
                                    }
                                },
                                trailingContent = {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                context.unhideSong(song.id, song.song.localPath)
                                            }
                                        },
                                    ) {
                                        Text("取消隐藏")
                                    }
                                },
                            )
                        }
                    }
                    item(key = "hidden_songs_divider") {
                        Spacer(Modifier.height(12.dp))
                    }
                }
                itemsIndexed(folders) { _, folder ->
                    SaltGroupedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        FolderRow(
                            folder = folder,
                            hidden = folder.uri.toString() in hiddenKeys,
                            onHide = { setHidden(folder.uri, true) },
                            onUnhide = { setHidden(folder.uri, false) },
                        )
                    }
                }
                item {
                    Spacer(Modifier.height(96.dp))
                }
            }
            LazyColumnScrollbar(state = lazyListState)
        }
    }
    }
}

@Composable
private fun FolderRow(
    folder: MusicFolderInfo,
    hidden: Boolean,
    onHide: () -> Unit,
    onUnhide: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val name = folder.path.trimEnd('/').substringAfterLast('/').ifBlank { folder.path }
    val parent = folder.path.trimEnd('/').substringBeforeLast('/', "")

    ListItem(
        headlineContent = {
            Text(
                text = name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (hidden) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        },
        supportingContent = {
            Column {
                if (parent.isNotBlank()) {
                    Text(
                        text = parent,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 11.sp,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (folder.songCount > folder.directSongCount) {
                            stringResource(
                                R.string.hidden_folders_song_count_nested,
                                folder.directSongCount,
                                folder.songCount
                            )
                        } else {
                            pluralStringResource(
                                R.plurals.scanner_n_song_found,
                                folder.songCount,
                                folder.songCount
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        fontSize = 11.sp,
                    )
                    if (hidden) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.folder_list_hidden_badge),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.more_options))
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    shape = AppShapes.Medium,
                    containerColor = AppStyle.surfaces.popupBackground,
                    border = AppStyle.hairlineBorder,
                    tonalElevation = 0.dp,
                ) {
                    if (hidden) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.folder_list_unhide)) },
                            leadingIcon = { Icon(Icons.Rounded.Visibility, null) },
                            onClick = {
                                menuExpanded = false
                                onUnhide()
                            }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.folder_list_hide)) },
                            leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                            onClick = {
                                menuExpanded = false
                                onHide()
                            }
                        )
                    }
                }
            }
        }
    )
}

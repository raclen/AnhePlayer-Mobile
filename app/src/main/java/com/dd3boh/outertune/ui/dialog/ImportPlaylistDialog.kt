package com.dd3boh.outertune.ui.dialog

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.PlaylistFilter
import com.dd3boh.outertune.constants.PlaylistSortType
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.source.playlist.ImportedPlaylist
import com.dd3boh.outertune.source.playlist.LxPlaylistFile
import com.dd3boh.outertune.source.playlist.LxPlaylistFormatException
import com.dd3boh.outertune.source.playlist.PlaylistImporter
import com.dd3boh.outertune.source.playlist.PlaylistPlatform
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSoftHeroCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

private enum class ImportTargetMode {
    NEW, EXISTING
}

@Composable
fun ImportPlaylistDialog(
    onDismiss: () -> Unit,
    onPlaylistImported: (String) -> Unit,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val coroutineScope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    var selectedPlatform by remember { mutableStateOf(PlaylistPlatform.AUTO) }
    var rawInput by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var importedResult by remember { mutableStateOf<ImportedPlaylist?>(null) }
    var fileSheets by remember { mutableStateOf(emptyList<ImportedPlaylist>()) }

    var targetMode by remember { mutableStateOf(ImportTargetMode.NEW) }
    var playlistName by remember { mutableStateOf("") }
    var selectedTargetPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var availablePlaylists by remember { mutableStateOf<List<Playlist>>(emptyList()) }

    fun preview(sheet: ImportedPlaylist) {
        importedResult = sheet
        playlistName = sheet.title
        errorMessage = null
    }

    val openLxFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isLoading = true
        errorMessage = null
        coroutineScope.launch {
            try {
                val sheets = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use(LxPlaylistFile::read)
                        ?: throw java.io.IOException("无法打开所选文件")
                }
                when {
                    sheets.none { it.songs.isNotEmpty() } -> errorMessage = "文件中没有可导入的在线歌曲"
                    sheets.size == 1 -> preview(sheets.single())
                    else -> fileSheets = sheets
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LxPlaylistFormatException) {
                errorMessage = e.message
            } catch (_: Exception) {
                errorMessage = "无法读取洛雪歌单，请确认文件完整且可以访问后重试"
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            database.playlists(PlaylistFilter.LIBRARY, PlaylistSortType.CREATE_DATE, true, 2)
                .first()
                .let { availablePlaylists = it }
        }
    }

    val headerTitle: String
    val headerSubtitle: String
    val headerIcon = when {
        importedResult == null && fileSheets.isNotEmpty() -> {
            headerTitle = "选择洛雪歌单"
            headerSubtitle = "文件中包含 ${fileSheets.size} 个歌单，点击即可预览"
            Icons.Rounded.AudioFile
        }
        importedResult == null -> {
            headerTitle = stringResource(R.string.import_online_playlist)
            headerSubtitle = "通过在线链接或本地文件导入"
            Icons.AutoMirrored.Rounded.QueueMusic
        }
        else -> {
            headerTitle = stringResource(R.string.import_online_playlist)
            headerSubtitle = "确认曲目与导入目标"
            Icons.AutoMirrored.Rounded.QueueMusic
        }
    }

    SaltDialogShell(
        onDismiss = {
            if (!isLoading && !isSaving) onDismiss()
        },
        header = {
            SaltDialogHeader(
                icon = headerIcon,
                title = headerTitle,
                subtitle = headerSubtitle,
            )
        },
        buttons = {
            when {
                importedResult == null && fileSheets.isNotEmpty() -> {
                    SaltSecondaryActionButton(
                        onClick = { fileSheets = emptyList() },
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        Text(stringResource(R.string.import_playlist_prev_step))
                    }
                }
                importedResult == null -> {
                    SaltSecondaryActionButton(
                        onClick = onDismiss,
                        enabled = !isLoading,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    SaltPrimaryActionButton(
                        onClick = {
                            val input = rawInput.trim()
                            if (input.isBlank()) return@SaltPrimaryActionButton
                            isLoading = true
                            errorMessage = null
                            coroutineScope.launch {
                                try {
                                    val result = PlaylistImporter.importPlaylist(input, selectedPlatform)
                                    preview(result)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    errorMessage = e.message ?: "解析歌单失败，请检查链接或网络状态"
                                } finally {
                                    isLoading = false
                                }
                            }
                        },
                        enabled = rawInput.isNotBlank() && !isLoading,
                        contentPadding = PaddingValues(horizontal = 18.dp),
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = LocalContentColor.current,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(stringResource(R.string.import_playlist_parsing))
                        } else {
                            Text(stringResource(R.string.import_playlist_parse))
                        }
                    }
                }
                else -> {
                    SaltSecondaryActionButton(
                        onClick = {
                            importedResult = null
                            errorMessage = null
                        },
                        enabled = !isSaving,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        Text(stringResource(R.string.import_playlist_prev_step))
                    }
                    SaltPrimaryActionButton(
                        onClick = {
                            val result = importedResult ?: return@SaltPrimaryActionButton
                            isSaving = true
                            coroutineScope.launch(Dispatchers.IO) {
                                try {
                                    val create = targetMode == ImportTargetMode.NEW
                                    val target = if (create) PlaylistEntity(
                                        name = playlistName.trim().ifBlank { result.title },
                                        thumbnailUrl = result.coverUrl,
                                        isEditable = true,
                                        isLocal = true,
                                        bookmarkedAt = LocalDateTime.now(),
                                    ) else checkNotNull(selectedTargetPlaylist?.playlist) { "请选择目标歌单" }
                                    var added = 0
                                    database.withTransaction {
                                        if (create) insert(target)
                                        // 查询与追加在同一事务内，避免重复导入或并发追加导致位置冲突。
                                        val existing = if (!create && result.platform == PlaylistPlatform.LX_FILE) {
                                            result.songs.map { it.id }.chunked(500)
                                                .flatMap { playlistDuplicates(target.id, it) }
                                                .toHashSet()
                                        } else emptySet()
                                        var position = nextPlaylistPosition(target.id)
                                        result.songs.forEach { song ->
                                            if (song.id !in existing) {
                                                insert(song)
                                                insert(PlaylistSongMap(songId = song.id, playlistId = target.id, position = position++))
                                                added++
                                            }
                                        }
                                    }

                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(
                                            context,
                                            if (added == 0) "歌单中已有这些歌曲，未重复添加" else context.getString(
                                                R.string.import_playlist_success_toast,
                                                target.name,
                                                added,
                                            ),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        onDismiss()
                                        onPlaylistImported(target.id)
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) {
                                        errorMessage = e.message ?: "保存歌单失败"
                                        isSaving = false
                                    }
                                }
                            }
                        },
                        enabled = !isSaving && (
                            (targetMode == ImportTargetMode.NEW && playlistName.isNotBlank()) ||
                                (targetMode == ImportTargetMode.EXISTING && selectedTargetPlaylist != null)
                            ),
                        contentPadding = PaddingValues(horizontal = 18.dp),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = LocalContentColor.current,
                                modifier = Modifier.size(15.dp),
                            )
                            Text("保存中...")
                        } else {
                            Text(stringResource(R.string.import_playlist_confirm))
                        }
                    }
                }
            }
        },
    ) {
        when {
            importedResult == null && fileSheets.isNotEmpty() -> {
                ImportFileSheetsStep(
                    fileSheets = fileSheets,
                    onSelectSheet = ::preview,
                )
            }
            importedResult == null -> {
                ImportSourceStep(
                    rawInput = rawInput,
                    onRawInputChange = {
                        rawInput = it
                        errorMessage = null
                    },
                    onPasteClick = {
                        clipboardManager.getText()?.text?.let { text ->
                            if (text.isNotBlank()) {
                                rawInput = text
                                errorMessage = null
                            }
                        }
                    },
                    selectedPlatform = selectedPlatform,
                    onPlatformChange = { selectedPlatform = it },
                    // 部分文件提供方将 .lxmc 标为未知类型；按实际文件内容识别。
                    onPickLxFile = { openLxFile.launch(arrayOf("*/*")) },
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                )
            }
            else -> {
                ImportPreviewStep(
                    result = importedResult!!,
                    targetMode = targetMode,
                    onTargetModeChange = { targetMode = it },
                    playlistName = playlistName,
                    onPlaylistNameChange = { playlistName = it },
                    availablePlaylists = availablePlaylists,
                    selectedTargetPlaylist = selectedTargetPlaylist,
                    onSelectTargetPlaylist = { selectedTargetPlaylist = it },
                    errorMessage = errorMessage,
                )
            }
        }
    }
}

@Composable
private fun ImportSourceStep(
    rawInput: String,
    onRawInputChange: (String) -> Unit,
    onPasteClick: () -> Unit,
    selectedPlatform: PlaylistPlatform,
    onPlatformChange: (PlaylistPlatform) -> Unit,
    onPickLxFile: () -> Unit,
    isLoading: Boolean,
    errorMessage: String?,
) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f

    SaltGroupedCard {
        Column(modifier = Modifier.padding(14.dp)) {
            SaltFilledInputField(
                value = rawInput,
                onValueChange = onRawInputChange,
                placeholder = stringResource(R.string.import_playlist_hint),
                enabled = !isLoading,
                singleLine = false,
                minLines = 2,
                maxLines = 4,
                trailingContent = {
                    if (rawInput.isNotEmpty()) {
                        SaltInputClearButton(
                            onClick = { onRawInputChange("") },
                            enabled = !isLoading,
                        )
                    } else {
                        Surface(
                            onClick = onPasteClick,
                            enabled = !isLoading,
                            shape = RoundedCornerShape(8.dp),
                            color = AppStyle.surfaces.cardBackground,
                            border = AppStyle.hairlineBorder,
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = "粘贴",
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "粘贴",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurface,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                },
            )

            Spacer(Modifier.height(14.dp))

            SaltDialogFieldLabel(text = "来源平台")

            Spacer(Modifier.height(8.dp))

            ImportPlatformGrid(
                platforms = PlaylistPlatform.selectablePlatforms,
                selectedPlatform = selectedPlatform,
                enabled = !isLoading,
                onSelect = onPlatformChange,
            )
        }
    }

    Spacer(Modifier.height(10.dp))

    SaltGroupedCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !isLoading, onClick = onPickLxFile)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.primary.copy(alpha = if (isDark) 0.18f else 0.10f),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "从洛雪歌单文件导入",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "支持 .lxmc / .json 格式",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppStyle.surfaces.subText,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = AppStyle.surfaces.subText,
                modifier = Modifier.size(20.dp),
            )
        }
    }

    if (errorMessage != null) {
        Spacer(Modifier.height(10.dp))
        SaltDialogErrorBanner(message = errorMessage)
    }
}

@Composable
private fun ImportPlatformGrid(
    platforms: List<PlaylistPlatform>,
    selectedPlatform: PlaylistPlatform,
    enabled: Boolean,
    onSelect: (PlaylistPlatform) -> Unit,
) {
    // 5 项平台采用 2+3 对称双排，避免尾部单项落单。
    val rows = remember(platforms) {
        if (platforms.size == 5) {
            listOf(platforms.take(2), platforms.drop(2))
        } else {
            platforms.chunked(3)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                rowItems.forEach { platform ->
                    SaltSelectablePill(
                        label = platform.displayName,
                        selected = selectedPlatform == platform,
                        enabled = enabled,
                        onClick = { onSelect(platform) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportFileSheetsStep(
    fileSheets: List<ImportedPlaylist>,
    onSelectSheet: (ImportedPlaylist) -> Unit,
) {
    val listState = rememberLazyListState()
    SaltGroupedCard {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 280.dp),
        ) {
            LazyColumn(state = listState) {
                itemsIndexed(fileSheets) { index, sheet ->
                    val enabled = sheet.songs.isNotEmpty()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = enabled) { onSelectSheet(sheet) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = if (enabled) MaterialTheme.colorScheme.primary else AppStyle.surfaces.subText.copy(alpha = 0.4f),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sheet.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (enabled) MaterialTheme.colorScheme.onSurface else AppStyle.surfaces.subText.copy(alpha = 0.5f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.import_playlist_song_count, sheet.songs.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = AppStyle.surfaces.subText,
                            )
                        }
                        if (enabled) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = AppStyle.surfaces.subText,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (index < fileSheets.lastIndex) {
                        HorizontalDivider(
                            thickness = Dp.Hairline,
                            color = AppStyle.surfaces.hairlineColor,
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                    }
                }
            }
            LazyColumnScrollbar(state = listState)
        }
    }
}

@Composable
private fun ImportPreviewStep(
    result: ImportedPlaylist,
    targetMode: ImportTargetMode,
    onTargetModeChange: (ImportTargetMode) -> Unit,
    playlistName: String,
    onPlaylistNameChange: (String) -> Unit,
    availablePlaylists: List<Playlist>,
    selectedTargetPlaylist: Playlist?,
    onSelectTargetPlaylist: (Playlist) -> Unit,
    errorMessage: String?,
) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f

    SaltSoftHeroCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            if (result.coverUrl != null) {
                AsyncImage(
                    model = result.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.primary.copy(alpha = if (isDark) 0.18f else 0.12f)),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = colors.primary,
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colors.primary.copy(alpha = if (isDark) 0.22f else 0.12f),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Text(
                            text = result.platform.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                    Text(
                        text = "${result.songs.size} 首",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppStyle.surfaces.subText,
                    )
                }
            }
        }
    }

    if (result.skipped > 0) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = "已跳过 ${result.skipped} 条重复、无效或不支持的曲目",
            style = MaterialTheme.typography.bodySmall,
            color = AppStyle.surfaces.subText,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }

    Spacer(Modifier.height(14.dp))

    SaltDialogFieldLabel(text = "导入目标")
    Spacer(Modifier.height(8.dp))

    val trackFill = when {
        isDark && colors.background == Color.Black -> Color(0xFF1B1B20)
        isDark -> colors.surfaceContainerHigh
        else -> colors.surfaceContainerHighest.copy(alpha = 0.45f)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = trackFill,
        border = AppStyle.hairlineBorder,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
        ) {
            SaltSelectablePill(
                label = "新建歌单",
                selected = targetMode == ImportTargetMode.NEW,
                onClick = { onTargetModeChange(ImportTargetMode.NEW) },
                height = 34.dp,
                modifier = Modifier.weight(1f),
            )
            SaltSelectablePill(
                label = "追加到已有",
                selected = targetMode == ImportTargetMode.EXISTING,
                enabled = availablePlaylists.isNotEmpty(),
                onClick = { onTargetModeChange(ImportTargetMode.EXISTING) },
                height = 34.dp,
                modifier = Modifier.weight(1f),
            )
        }
    }

    Spacer(Modifier.height(12.dp))

    if (targetMode == ImportTargetMode.NEW) {
        SaltGroupedCard {
            Column(modifier = Modifier.padding(14.dp)) {
                SaltDialogFieldLabel(text = stringResource(R.string.import_playlist_name_label))
                Spacer(Modifier.height(8.dp))
                SaltFilledInputField(
                    value = playlistName,
                    onValueChange = onPlaylistNameChange,
                    placeholder = "输入歌单名称",
                    singleLine = true,
                    trailingContent = if (playlistName.isNotEmpty()) {
                        { SaltInputClearButton(onClick = { onPlaylistNameChange("") }) }
                    } else null,
                )
            }
        }
    } else {
        ImportTargetPlaylistList(
            playlists = availablePlaylists,
            selectedPlaylist = selectedTargetPlaylist,
            onSelectPlaylist = onSelectTargetPlaylist,
        )
    }

    Spacer(Modifier.height(12.dp))

    ImportSongPreviewCard(result = result)

    if (errorMessage != null) {
        Spacer(Modifier.height(10.dp))
        SaltDialogErrorBanner(message = errorMessage)
    }
}

@Composable
private fun ImportTargetPlaylistList(
    playlists: List<Playlist>,
    selectedPlaylist: Playlist?,
    onSelectPlaylist: (Playlist) -> Unit,
) {
    val listState = rememberLazyListState()
    SaltGroupedCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.import_playlist_select_playlist),
                style = MaterialTheme.typography.labelMedium,
                color = AppStyle.surfaces.subText,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
            HorizontalDivider(thickness = Dp.Hairline, color = AppStyle.surfaces.hairlineColor)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 140.dp),
            ) {
                LazyColumn(state = listState) {
                    itemsIndexed(playlists, key = { _, item -> item.id }) { index, playlist ->
                        val selected = selectedPlaylist?.id == playlist.id
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlaylist(playlist) }
                                .background(
                                    if (selected) AppStyle.surfaces.selectedRowBackground
                                    else Color.Transparent,
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = if (selected) Icons.Rounded.Check else Icons.Rounded.LibraryMusic,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else AppStyle.surfaces.subText,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = playlist.playlist.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${playlist.songCount} 首",
                                style = MaterialTheme.typography.bodySmall,
                                color = AppStyle.surfaces.subText,
                            )
                        }
                        if (index < playlists.lastIndex) {
                            HorizontalDivider(
                                thickness = Dp.Hairline,
                                color = AppStyle.surfaces.hairlineColor,
                                modifier = Modifier.padding(horizontal = 14.dp),
                            )
                        }
                    }
                }
                LazyColumnScrollbar(state = listState)
            }
        }
    }
}

@Composable
private fun ImportSongPreviewCard(result: ImportedPlaylist) {
    val songPreviewListState = rememberLazyListState()
    SaltGroupedCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    text = "包含曲目 (${result.songs.size} 首)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            HorizontalDivider(thickness = Dp.Hairline, color = AppStyle.surfaces.hairlineColor)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 156.dp),
            ) {
                LazyColumn(state = songPreviewListState) {
                    itemsIndexed(result.songs, key = { index, song -> "$index-${song.id}" }) { index, song ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = "${index + 1}",
                                style = MaterialTheme.typography.bodySmall,
                                color = AppStyle.surfaces.subText,
                                modifier = Modifier.width(28.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val artistsText = song.artists.joinToString(" / ") { it.name }
                                if (artistsText.isNotBlank()) {
                                    Text(
                                        text = artistsText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AppStyle.surfaces.subText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (index < result.songs.lastIndex) {
                            HorizontalDivider(
                                thickness = Dp.Hairline,
                                color = AppStyle.surfaces.hairlineColor,
                                modifier = Modifier.padding(horizontal = 14.dp),
                            )
                        }
                    }
                }
                LazyColumnScrollbar(state = songPreviewListState)
            }
        }
    }
}

package com.dd3boh.outertune.ui.dialog

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.imageLoader
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.extensions.isInternetConnected
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.CoverResult
import com.dd3boh.outertune.ui.component.CoverImage
import com.dd3boh.outertune.utils.LocalArtworkHelper
import com.dd3boh.outertune.utils.LocalMediaFileWriter
import com.dd3boh.outertune.utils.LocalSaveOutcome
import com.dd3boh.outertune.utils.OfflineMediaAssetStore
import com.dd3boh.outertune.viewmodels.CoverMenuViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class PendingCoverSaveMode {
    SIDECAR, EMBED
}

@Composable
fun CoverMenuDialog(
    mediaMetadata: MediaMetadata,
    onDismiss: () -> Unit,
    onCoverUpdated: (String) -> Unit,
    viewModel: CoverMenuViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val coroutineScope = rememberCoroutineScope()

    var currentThumbnail by remember(mediaMetadata.id) { mutableStateOf(mediaMetadata.thumbnailUrl) }
    var isWorking by remember { mutableStateOf(false) }
    var showSearchSheet by rememberSaveable { mutableStateOf(false) }
    var showSearchResults by rememberSaveable { mutableStateOf(false) }

    var pendingSaveMode by remember { mutableStateOf<PendingCoverSaveMode?>(null) }
    var pendingMediaWrite by remember { mutableStateOf<LocalSaveOutcome.NeedsMediaWritePermission?>(null) }

    val localPath = mediaMetadata.localPath
    val coverStatusText = remember(localPath, currentThumbnail) {
        when {
            localPath != null && LocalArtworkHelper.hasEmbeddedPicture(localPath) -> "内嵌封面（离线可用）"
            localPath != null && LocalArtworkHelper.findSidecarCoverFile(localPath) != null -> "同目录本地图片（离线可用）"
            OfflineMediaAssetStore.isManagedCoverPath(context, currentThumbnail) -> "已离线保存至应用私有目录"
            currentThumbnail?.startsWith("http") == true -> "在线封面链接（建议保存至本地）"
            else -> "暂无封面"
        }
    }

    fun applyLocalSavedCover(newThumb: String) {
        currentThumbnail = newThumb
        runCatching { context.imageLoader.memoryCache?.clear() }
        database.query { updateThumbnailUrl(mediaMetadata.id, newThumb) }
        onCoverUpdated(newThumb)
    }

    fun handleSaveOutcome(mode: PendingCoverSaveMode, outcome: LocalSaveOutcome, onNeedSaf: (Uri?) -> Unit, onNeedMediaWrite: (LocalSaveOutcome.NeedsMediaWritePermission) -> Unit) {
        when (outcome) {
            is LocalSaveOutcome.Success -> {
                if (mode == PendingCoverSaveMode.EMBED && localPath != null) {
                    applyLocalSavedCover(localPath)
                    Toast.makeText(context, "封面已写入音频标签", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "封面已保存到同目录：${File(outcome.locationDescription).name}", Toast.LENGTH_SHORT).show()
                }
            }
            is LocalSaveOutcome.NeedsDirectoryPermission -> onNeedSaf(outcome.initialUri)
            is LocalSaveOutcome.NeedsMediaWritePermission -> onNeedMediaWrite(outcome)
            is LocalSaveOutcome.Failure -> {
                Toast.makeText(context, outcome.reason, Toast.LENGTH_SHORT).show()
            }
        }
    }

    var safLauncherCallback by remember { mutableStateOf<((Uri?) -> Unit)?>(null) }
    val directoryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(treeUri, flags) }
            safLauncherCallback?.invoke(treeUri)
        } else {
            Toast.makeText(context, "未授权目录写权限，已取消保存", Toast.LENGTH_SHORT).show()
        }
        safLauncherCallback = null
    }

    val mediaWriteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val pending = pendingMediaWrite ?: return@rememberLauncherForActivityResult
        pendingMediaWrite = null
        coroutineScope.launch {
            isWorking = true
            val ok = if (result.resultCode == Activity.RESULT_OK) {
                LocalMediaFileWriter.commitStagedToUri(context, pending.stagedFile, pending.targetUri, localPath)
            } else {
                pending.stagedFile.delete()
                false
            }
            isWorking = false
            if (ok && localPath != null) {
                applyLocalSavedCover(localPath)
                Toast.makeText(context, "封面已写入音频标签", Toast.LENGTH_SHORT).show()
            } else if (result.resultCode != Activity.RESULT_OK) {
                Toast.makeText(context, "未授予文件修改权限", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "写入音频标签失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun triggerSaveCover(mode: PendingCoverSaveMode) {
        if (localPath.isNullOrBlank()) {
            Toast.makeText(context, "仅支持有本地音频路径的歌曲", Toast.LENGTH_SHORT).show()
            return
        }
        pendingSaveMode = mode
        coroutineScope.launch {
            isWorking = true
            val resolved = LocalMediaFileWriter.resolveCoverBytes(
                context = context,
                songId = mediaMetadata.id,
                localPath = localPath,
                thumbnailUrl = currentThumbnail,
            )
            if (resolved == null) {
                isWorking = false
                Toast.makeText(context, "暂无可用封面，请先搜索并选择一张封面", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val (bytes, mimeType) = resolved
            val outcome = when (mode) {
                PendingCoverSaveMode.SIDECAR -> LocalMediaFileWriter.saveCoverSidecar(context, localPath, bytes, mimeType)
                PendingCoverSaveMode.EMBED -> LocalMediaFileWriter.embedCoverIntoAudio(context, localPath, bytes, mimeType)
            }
            isWorking = false
            handleSaveOutcome(
                mode = mode,
                outcome = outcome,
                onNeedSaf = { initialUri ->
                    safLauncherCallback = { granted ->
                        if (granted != null) triggerSaveCover(mode)
                    }
                    Toast.makeText(context, "请授权歌曲所在文件夹写权限", Toast.LENGTH_SHORT).show()
                    directoryPickerLauncher.launch(initialUri)
                },
                onNeedMediaWrite = { req ->
                    pendingMediaWrite = req
                    mediaWriteLauncher.launch(IntentSenderRequest.Builder(req.pendingIntent.intentSender).build())
                },
            )
        }
    }

    val (titleField, onTitleFieldChange) = rememberSaveable(showSearchSheet, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(mediaMetadata.title))
    }
    val (artistField, onArtistFieldChange) = rememberSaveable(showSearchSheet, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(mediaMetadata.artists.joinToString(" / ") { it.name }))
    }

    if (showSearchSheet) {
        DefaultDialog(
            onDismiss = { showSearchSheet = false },
            icon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            title = { Text("搜索在线封面") },
            buttons = {
                TextButton(onClick = { showSearchSheet = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        showSearchSheet = false
                        viewModel.search(titleField.text, artistField.text, mediaMetadata.duration)
                        showSearchResults = true
                    }
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        ) {
            OutlinedTextField(
                value = titleField,
                onValueChange = onTitleFieldChange,
                singleLine = true,
                label = { Text(stringResource(R.string.song_title)) }
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = artistField,
                onValueChange = onArtistFieldChange,
                singleLine = true,
                label = { Text(stringResource(R.string.song_artists)) }
            )
        }
    }

    if (showSearchResults) {
        val results by viewModel.results.collectAsState()
        val isLoading by viewModel.isLoading.collectAsState()

        DefaultDialog(
            onDismiss = {
                viewModel.cancelSearch()
                showSearchResults = false
            },
            title = { Text("选择封面（自动离线保存）") },
            buttons = {
                TextButton(
                    onClick = {
                        viewModel.cancelSearch()
                        showSearchResults = false
                    }
                ) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                items(results) { item: CoverResult ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showSearchResults = false
                                viewModel.cancelSearch()
                                coroutineScope.launch {
                                    isWorking = true
                                    val savedFile = OfflineMediaAssetStore.downloadAndSaveCover(
                                        context = context,
                                        songId = mediaMetadata.id,
                                        localPath = localPath,
                                        coverUrl = item.coverUrl,
                                    )
                                    isWorking = false
                                    val targetThumb = savedFile?.absolutePath ?: item.coverUrl
                                    applyLocalSavedCover(targetThumb)
                                    Toast.makeText(
                                        context,
                                        if (savedFile != null) "已应用并离线保存封面" else "已应用在线封面（离线缓存失败）",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp)
                    ) {
                        CoverImage(
                            model = item.coverUrl,
                            contentDescription = null,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(ThumbnailCornerRadius))
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOf(item.sourceName, item.artist)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (isLoading) {
                    item {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    }
                }
                if (!isLoading && results.isEmpty()) {
                    item {
                        Text(
                            text = if (!context.isInternetConnected()) {
                                context.getString(R.string.error_no_internet)
                            } else {
                                "未找到匹配的封面"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
    }

    DefaultDialog(
        onDismiss = onDismiss,
        icon = { Icon(Icons.Rounded.Image, contentDescription = null) },
        title = { Text(stringResource(R.string.cover_manage)) },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dismiss))
            }
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            CoverImage(
                model = mediaMetadata.copy(thumbnailUrl = currentThumbnail).getThumbnailModel(240, 240),
                contentDescription = null,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(ThumbnailCornerRadius))
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = mediaMetadata.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = coverStatusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))

        if (isWorking) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("正在处理封面...", style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showSearchSheet = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("搜索并应用新封面（自动离线保存）")
                }

                if (!localPath.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = { triggerSaveCover(PendingCoverSaveMode.SIDECAR) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("保存封面到同目录图片（.jpg / .png）")
                    }

                    OutlinedButton(
                        onClick = { triggerSaveCover(PendingCoverSaveMode.EMBED) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("写入音频内嵌封面（替换文件标签）")
                    }
                }
            }
        }
    }
}

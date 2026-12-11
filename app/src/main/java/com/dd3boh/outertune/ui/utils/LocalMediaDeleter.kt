package com.dd3boh.outertune.ui.utils

import android.app.Activity
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.utils.LocalDeleteOutcome
import com.dd3boh.outertune.utils.LocalMediaFileDeleter
import com.dd3boh.outertune.utils.LocalSongDeleteTarget
import com.dd3boh.outertune.utils.OfflineMediaAssetStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class LocalMediaDeleter(
    val isBusy: Boolean,
    val delete: (List<LocalSongDeleteTarget>) -> Unit,
)

/**
 * 协调本地歌曲音频文件删除、系统媒体/目录授权弹窗，以及数据库、播放队列与离线缓存的同步清理。
 * 允许针对同一次删除申请一次目录授权，避免无目录选择器的车机反复弹出授权界面。
 */
@Composable
internal fun rememberLocalMediaDeleter(
    onFinished: (deletedCount: Int) -> Unit,
): LocalMediaDeleter {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val scope = rememberCoroutineScope()

    var working by remember { mutableStateOf(false) }
    var pendingMedia by remember { mutableStateOf<LocalDeleteOutcome.NeedsMediaDeletePermission?>(null) }
    var pendingDirectory by remember { mutableStateOf<LocalDeleteOutcome.NeedsDirectoryPermission?>(null) }

    suspend fun finalizeDeletedTargets(
        deletedTargets: List<LocalSongDeleteTarget>,
        failedCount: Int,
        failureReason: String? = null,
    ) {
        // 文件已经从存储删除后，确保队列、数据库与离线缓存清理不会因菜单/播放器提前退出组合而中断。
        withContext(NonCancellable) {
            if (deletedTargets.isNotEmpty()) {
                val deletedIds = deletedTargets.mapTo(LinkedHashSet()) { it.songId }
                // 先在主线程从播放器和队列移除，防止异步队列持久化回写已删歌曲，再清理数据库与离线资源。
                playerConnection?.removeSongsFromQueues(deletedIds)
                withContext(Dispatchers.IO) {
                    database.deleteLocalSongs(deletedIds)
                    deletedTargets.forEach { target ->
                        OfflineMediaAssetStore.deleteLyrics(context, target.songId, target.localPath)
                        OfflineMediaAssetStore.deleteCover(context, target.songId, target.localPath)
                    }
                }
                notifyLocalLibraryChanged()
            }

            val message = when {
                deletedTargets.isEmpty() -> failureReason ?: "无法删除音频文件，请确认存储已连接且可写"
                failedCount == 0 && deletedTargets.size == 1 -> "已删除“${deletedTargets.first().title}”"
                failedCount == 0 -> "已删除 ${deletedTargets.size} 首本地歌曲"
                else -> {
                    val reasonSuffix = failureReason?.let { "（$it）" }.orEmpty()
                    "已删除 ${deletedTargets.size} 首，$failedCount 首删除失败$reasonSuffix"
                }
            }
            Toast.makeText(
                context,
                message,
                if (failedCount > 0 || deletedTargets.isEmpty()) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
            ).show()
            onFinished(deletedTargets.size)
        }
    }

    lateinit var handleOutcome: suspend (LocalDeleteOutcome, Boolean) -> Unit

    val directoryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val pending = pendingDirectory ?: return@rememberLauncherForActivityResult
        pendingDirectory = null
        working = true
        scope.launch {
            try {
                if (uri != null && context.persistWritableDirectory(uri)) {
                    val retryOutcome = try {
                        LocalMediaFileDeleter.deleteLocalSongs(context, pending.remainingTargets)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Log.w("LocalMediaDeleter", "目录授权后重试删除失败：${error.javaClass.simpleName}")
                        LocalDeleteOutcome.Completed(
                            deletedTargets = emptyList(),
                            failedCount = pending.remainingTargets.size,
                            failureReason = "无法删除音频文件，请确认存储已连接且可写",
                        )
                    }
                    val merged = when (retryOutcome) {
                        is LocalDeleteOutcome.Completed -> retryOutcome.copy(
                            deletedTargets = pending.alreadyDeletedTargets + retryOutcome.deletedTargets,
                        )
                        is LocalDeleteOutcome.NeedsMediaDeletePermission -> retryOutcome.copy(
                            alreadyDeletedTargets = pending.alreadyDeletedTargets + retryOutcome.alreadyDeletedTargets,
                        )
                        is LocalDeleteOutcome.NeedsDirectoryPermission -> retryOutcome.copy(
                            alreadyDeletedTargets = pending.alreadyDeletedTargets + retryOutcome.alreadyDeletedTargets,
                        )
                    }
                    handleOutcome(merged, false)
                } else {
                    finalizeDeletedTargets(
                        deletedTargets = pending.alreadyDeletedTargets,
                        failedCount = pending.remainingTargets.size,
                        failureReason = "未获得目录写权限",
                    )
                }
            } finally {
                working = false
            }
        }
    }

    val mediaDeleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val pending = pendingMedia ?: return@rememberLauncherForActivityResult
        pendingMedia = null
        working = true
        scope.launch {
            try {
                if (result.resultCode != Activity.RESULT_OK) {
                    finalizeDeletedTargets(
                        deletedTargets = pending.alreadyDeletedTargets,
                        failedCount = pending.pendingTargets.size + pending.remainingTargets.size,
                        failureReason = "未获得音频文件的删除权限",
                    )
                } else {
                    val outcome = try {
                        LocalMediaFileDeleter.completeAfterMediaDeletePermission(context, pending)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Log.w("LocalMediaDeleter", "确认媒体删除授权后处理失败：${error.javaClass.simpleName}")
                        LocalDeleteOutcome.Completed(
                            deletedTargets = pending.alreadyDeletedTargets,
                            failedCount = pending.pendingTargets.size + pending.remainingTargets.size,
                            failureReason = "无法删除音频文件，请确认存储已连接且可写",
                        )
                    }
                    handleOutcome(outcome, true)
                }
            } finally {
                working = false
            }
        }
    }

    handleOutcome = { outcome, allowDirectoryRequest ->
        when (outcome) {
            is LocalDeleteOutcome.Completed -> {
                finalizeDeletedTargets(
                    deletedTargets = outcome.deletedTargets,
                    failedCount = outcome.failedCount,
                    failureReason = outcome.failureReason,
                )
            }
            is LocalDeleteOutcome.NeedsMediaDeletePermission -> {
                pendingMedia = outcome
                val launched = mediaDeleteLauncher.tryLaunchStorageAccess(
                    IntentSenderRequest.Builder(outcome.intentSender).build()
                )
                if (!launched) {
                    pendingMedia = null
                    finalizeDeletedTargets(
                        deletedTargets = outcome.alreadyDeletedTargets,
                        failedCount = outcome.pendingTargets.size + outcome.remainingTargets.size,
                        failureReason = "无法打开系统文件删除授权界面",
                    )
                }
            }
            is LocalDeleteOutcome.NeedsDirectoryPermission -> {
                if (!allowDirectoryRequest) {
                    finalizeDeletedTargets(
                        deletedTargets = outcome.alreadyDeletedTargets,
                        failedCount = outcome.remainingTargets.size,
                        failureReason = "无法删除歌曲文件，请确认选中的是歌曲所在文件夹，且存储不是只读",
                    )
                } else {
                    pendingDirectory = outcome
                    if (directoryLauncher.tryLaunchStorageAccess(outcome.initialUri)) {
                        Toast.makeText(context, "请选择并授权歌曲所在文件夹以删除文件", Toast.LENGTH_SHORT).show()
                    } else {
                        pendingDirectory = null
                        finalizeDeletedTargets(
                            deletedTargets = outcome.alreadyDeletedTargets,
                            failedCount = outcome.remainingTargets.size,
                            failureReason = "无法打开系统目录授权界面，无法删除该存储中的文件",
                        )
                    }
                }
            }
        }
    }

    val isBusy = working || pendingMedia != null || pendingDirectory != null
    return LocalMediaDeleter(isBusy = isBusy) { targets ->
        if (isBusy || targets.isEmpty()) return@LocalMediaDeleter
        working = true
        scope.launch {
            try {
                val outcome = try {
                    LocalMediaFileDeleter.deleteLocalSongs(context, targets)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w("LocalMediaDeleter", "删除本地歌曲失败：${error.javaClass.simpleName}")
                    LocalDeleteOutcome.Completed(
                        deletedTargets = emptyList(),
                        failedCount = targets.size,
                        failureReason = "无法删除音频文件，请确认存储已连接且可写",
                    )
                }
                handleOutcome(outcome, true)
            } finally {
                working = false
            }
        }
    }
}

/** 删除本地歌曲前的二次确认弹窗（单曲与多选菜单共用）。 */
@Composable
internal fun DeleteLocalSongsConfirmDialog(
    songTitles: List<String>,
    isDeleting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val confirmText = if (songTitles.size == 1) {
        stringResource(R.string.delete_local_song_confirm, songTitles.first())
    } else {
        stringResource(R.string.delete_local_songs_confirm, songTitles.size)
    }

    DefaultDialog(
        onDismiss = { if (!isDeleting) onDismiss() },
        content = {
            Text(
                text = confirmText,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
        },
        buttons = {
            TextButton(
                enabled = !isDeleting,
                onClick = onDismiss,
            ) {
                Text(text = stringResource(android.R.string.cancel))
            }
            TextButton(
                enabled = !isDeleting,
                onClick = onConfirm,
            ) {
                Text(
                    text = stringResource(R.string.delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
    )
}

package com.dd3boh.outertune.utils

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 待删除的本地歌曲目标信息。 */
data class LocalSongDeleteTarget(
    val songId: String,
    val title: String,
    val localPath: String?,
)

sealed interface LocalDeleteOutcome {
    data class Completed(
        val deletedTargets: List<LocalSongDeleteTarget>,
        val failedCount: Int,
        val failureReason: String? = null,
    ) : LocalDeleteOutcome

    data class NeedsMediaDeletePermission(
        val intentSender: IntentSender,
        val alreadyDeletedTargets: List<LocalSongDeleteTarget>,
        val pendingTargets: List<LocalSongDeleteTarget>,
        val pendingMediaUris: List<Uri>,
        val requiresManualDeleteAfterGrant: Boolean,
        val remainingTargets: List<LocalSongDeleteTarget>,
    ) : LocalDeleteOutcome

    data class NeedsDirectoryPermission(
        val initialUri: Uri?,
        val alreadyDeletedTargets: List<LocalSongDeleteTarget>,
        val remainingTargets: List<LocalSongDeleteTarget>,
    ) : LocalDeleteOutcome
}

/**
 * 本地歌曲音频文件删除器：
 * 优先走已授权 SAF 目录或直接删除，Android 10/11+ 分区存储回退到 MediaStore 删除授权，
 * 未被 MediaStore 索引的外置存储文件回退到 SAF 目录授权。
 */
object LocalMediaFileDeleter {
    private const val TAG = "LocalMediaFileDeleter"

    suspend fun deleteLocalSongs(
        context: Context,
        targets: List<LocalSongDeleteTarget>,
    ): LocalDeleteOutcome = withContext(Dispatchers.IO) {
        if (targets.isEmpty()) {
            return@withContext LocalDeleteOutcome.Completed(emptyList(), failedCount = 0)
        }

        val deletedTargets = ArrayList<LocalSongDeleteTarget>()
        val pendingMediaR = ArrayList<Pair<LocalSongDeleteTarget, Uri>>()
        val recoverableQ = ArrayList<Triple<LocalSongDeleteTarget, Uri, IntentSender>>()
        val needsDirectoryTargets = ArrayList<LocalSongDeleteTarget>()

        for (target in targets) {
            val localPath = target.localPath?.takeIf { it.isNotBlank() }
            if (localPath == null) {
                deletedTargets.add(target)
                continue
            }

            val audioFile = File(localPath)
            val parentDir = audioFile.takeIf(File::isAbsolute)?.parentFile

            // 1. 优先尝试已授权的 SAF 目录树删除（适配 Android 11+ 与外置 U 盘）
            val safDeleted = parentDir?.let { dir ->
                LocalMediaFileWriter.findSafDirectory(context, dir)?.let { docDir ->
                    runCatching {
                        val docFile = docDir.findFile(audioFile.name)
                        docFile != null && docFile.isFile && docFile.delete()
                    }.getOrDefault(false)
                }
            } == true
            if (safDeleted) {
                cleanupMediaStoreRecord(context, localPath, null)
                deletedTargets.add(target)
                continue
            }

            // 2. 尝试直接文件系统删除（Android <= 9 或具备直接写权限的目录）
            if (deleteDirectFileIfRemoved(audioFile)) {
                cleanupMediaStoreRecord(context, localPath, null)
                deletedTargets.add(target)
                continue
            }

            // 3. 查询 MediaStore 音频条目，尝试通过 ContentResolver 删除或发起系统授权
            val mediaUri = LocalMediaFileWriter.findMediaStoreAudioUri(context, localPath)
            if (mediaUri != null) {
                when (val result = tryDeleteMediaStoreUri(context, mediaUri, audioFile)) {
                    MediaStoreDeleteAttempt.Deleted -> {
                        deletedTargets.add(target)
                    }
                    is MediaStoreDeleteAttempt.NeedsRecoverableQ -> {
                        recoverableQ.add(Triple(target, mediaUri, result.intentSender))
                    }
                    MediaStoreDeleteAttempt.NeedsDeleteRequestR -> {
                        pendingMediaR.add(target to mediaUri)
                    }
                    MediaStoreDeleteAttempt.Failed -> {
                        if (!audioFile.exists()) {
                            deletedTargets.add(target)
                        } else {
                            needsDirectoryTargets.add(target)
                        }
                    }
                }
                continue
            }

            // 4. MediaStore 未索引且未能直接删除：若文件已不在磁盘则直接清理残余记录，否则请求目录授权
            if (!audioFile.exists()) {
                deletedTargets.add(target)
            } else {
                needsDirectoryTargets.add(target)
            }
        }

        // Android 11+ 批量请求 MediaStore 删除授权（一次系统弹窗即可删除多首）
        if (pendingMediaR.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val uris = pendingMediaR.map { it.second }
            val pendingIntent = runCatching {
                MediaStore.createDeleteRequest(context.contentResolver, uris)
            }.onFailure {
                Log.w(TAG, "无法创建系统删除授权请求：${it.javaClass.simpleName}")
            }.getOrNull()
            if (pendingIntent != null) {
                return@withContext LocalDeleteOutcome.NeedsMediaDeletePermission(
                    intentSender = pendingIntent.intentSender,
                    alreadyDeletedTargets = deletedTargets,
                    pendingTargets = pendingMediaR.map { it.first },
                    pendingMediaUris = uris,
                    requiresManualDeleteAfterGrant = false,
                    remainingTargets = needsDirectoryTargets,
                )
            }
            // 创建系统删除弹窗失败时，退回目录授权流程
            needsDirectoryTargets.addAll(pendingMediaR.map { it.first })
        }

        // Android 10 通过 RecoverableSecurityException 逐项请求删除授权
        if (recoverableQ.isNotEmpty()) {
            val first = recoverableQ.first()
            val rest = recoverableQ.drop(1).map { it.first } + needsDirectoryTargets
            return@withContext LocalDeleteOutcome.NeedsMediaDeletePermission(
                intentSender = first.third,
                alreadyDeletedTargets = deletedTargets,
                pendingTargets = listOf(first.first),
                pendingMediaUris = listOf(first.second),
                requiresManualDeleteAfterGrant = true,
                remainingTargets = rest,
            )
        }

        // 未走通 MediaStore 的现存文件（如外置 U 盘），申请 SAF 目录授权
        if (needsDirectoryTargets.isNotEmpty()) {
            val firstParent = needsDirectoryTargets
                .firstNotNullOfOrNull { it.localPath?.let(::File)?.takeIf(File::isAbsolute)?.parentFile }
            return@withContext LocalDeleteOutcome.NeedsDirectoryPermission(
                initialUri = LocalMediaFileWriter.suggestInitialDirectoryUri(firstParent),
                alreadyDeletedTargets = deletedTargets,
                remainingTargets = needsDirectoryTargets,
            )
        }

        LocalDeleteOutcome.Completed(deletedTargets = deletedTargets, failedCount = 0)
    }

    /**
     * 系统媒体删除授权回调后确认删除结果；如还有剩余目标（例如外置存储文件），继续处理。
     */
    suspend fun completeAfterMediaDeletePermission(
        context: Context,
        outcome: LocalDeleteOutcome.NeedsMediaDeletePermission,
    ): LocalDeleteOutcome = withContext(Dispatchers.IO) {
        val newlyDeleted = ArrayList<LocalSongDeleteTarget>()
        var failedCount = 0

        outcome.pendingTargets.forEachIndexed { index, target ->
            val uri = outcome.pendingMediaUris.getOrNull(index)
            val audioFile = target.localPath?.takeIf { it.isNotBlank() }?.let(::File)
            val removed = if (outcome.requiresManualDeleteAfterGrant) {
                val rows = uri?.let {
                    runCatching { context.contentResolver.delete(it, null, null) }.getOrDefault(0)
                } ?: 0
                rows > 0 || (audioFile != null && !audioFile.exists())
            } else {
                // Android 11+ createDeleteRequest 确认后由系统直接删除，核验文件或媒体记录是否已移除。
                val fileGone = audioFile == null || !audioFile.exists()
                val mediaGone = target.localPath.isNullOrBlank() ||
                    LocalMediaFileWriter.findMediaStoreAudioUri(context, target.localPath) == null
                fileGone || mediaGone
            }
            if (removed) {
                newlyDeleted.add(target)
            } else {
                failedCount++
            }
        }

        val combinedDeleted = outcome.alreadyDeletedTargets + newlyDeleted
        if (outcome.remainingTargets.isNotEmpty()) {
            return@withContext when (val next = deleteLocalSongs(context, outcome.remainingTargets)) {
                is LocalDeleteOutcome.Completed -> LocalDeleteOutcome.Completed(
                    deletedTargets = combinedDeleted + next.deletedTargets,
                    failedCount = failedCount + next.failedCount,
                    failureReason = next.failureReason,
                )
                is LocalDeleteOutcome.NeedsMediaDeletePermission -> next.copy(
                    alreadyDeletedTargets = combinedDeleted + next.alreadyDeletedTargets,
                )
                is LocalDeleteOutcome.NeedsDirectoryPermission -> next.copy(
                    alreadyDeletedTargets = combinedDeleted + next.alreadyDeletedTargets,
                )
            }
        }

        LocalDeleteOutcome.Completed(
            deletedTargets = combinedDeleted,
            failedCount = failedCount,
            failureReason = if (failedCount > 0) "部分音频文件未能从设备删除" else null,
        )
    }

    internal fun deleteDirectFileIfRemoved(file: File): Boolean = try {
        when {
            !file.exists() -> true
            !file.isFile -> false
            else -> file.delete() && !file.exists()
        }
    } catch (error: SecurityException) {
        Log.w(TAG, "直接删除本地音频无权限：${error.javaClass.simpleName}")
        false
    } catch (error: Exception) {
        Log.w(TAG, "直接删除本地音频失败：${error.javaClass.simpleName}")
        false
    }

    private sealed interface MediaStoreDeleteAttempt {
        data object Deleted : MediaStoreDeleteAttempt
        data object NeedsDeleteRequestR : MediaStoreDeleteAttempt
        data class NeedsRecoverableQ(val intentSender: IntentSender) : MediaStoreDeleteAttempt
        data object Failed : MediaStoreDeleteAttempt
    }

    private fun tryDeleteMediaStoreUri(
        context: Context,
        mediaUri: Uri,
        audioFile: File,
    ): MediaStoreDeleteAttempt {
        return try {
            val rows = context.contentResolver.delete(mediaUri, null, null)
            if (rows > 0 && !audioFile.exists()) {
                MediaStoreDeleteAttempt.Deleted
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MediaStoreDeleteAttempt.NeedsDeleteRequestR
            } else {
                MediaStoreDeleteAttempt.Failed
            }
        } catch (security: SecurityException) {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> MediaStoreDeleteAttempt.NeedsDeleteRequestR
                Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && security is RecoverableSecurityException -> {
                    MediaStoreDeleteAttempt.NeedsRecoverableQ(security.userAction.actionIntent.intentSender)
                }
                else -> MediaStoreDeleteAttempt.Failed
            }
        } catch (error: Exception) {
            Log.w(TAG, "通过 MediaStore 删除音频失败：${error.javaClass.simpleName}")
            MediaStoreDeleteAttempt.Failed
        }
    }

    private fun cleanupMediaStoreRecord(context: Context, audioPath: String, existingUri: Uri?) {
        val uri = existingUri ?: LocalMediaFileWriter.findMediaStoreAudioUri(context, audioPath)
        if (uri != null) {
            runCatching { context.contentResolver.delete(uri, null, null) }
        }
        LocalMediaFileWriter.rescanAudio(context, audioPath)
    }
}

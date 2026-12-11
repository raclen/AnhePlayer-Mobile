package com.dd3boh.outertune.ui.utils

import android.app.Activity
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.dd3boh.outertune.utils.LocalMediaFileWriter
import com.dd3boh.outertune.utils.LocalSaveOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class LocalMediaSaveRequest(
    val write: suspend () -> LocalSaveOutcome,
    val keepInApp: suspend () -> Boolean,
    val onSaved: (LocalSaveOutcome.Success) -> Unit,
)

internal class LocalMediaSaver(
    val isBusy: Boolean,
    val save: (LocalMediaSaveRequest) -> Unit,
)

/** 允许针对同一次保存选择一次目录；失败时不反复打开车机的授权界面。 */
@Composable
internal fun rememberLocalMediaSaver(): LocalMediaSaver {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var pendingDirectory by remember { mutableStateOf<Pair<LocalMediaSaveRequest, () -> Unit>?>(null) }
    var pendingTag by remember {
        mutableStateOf<Pair<LocalMediaSaveRequest, LocalSaveOutcome.NeedsMediaWritePermission>?>(null)
    }

    suspend fun reportFailure(request: LocalMediaSaveRequest, message: String) {
        val retained = try {
            request.keepInApp()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("LocalMediaSaver", "无法保留应用内副本：${error.javaClass.simpleName}")
            false
        }
        val text = if (retained) "$message。已在应用内保留副本。" else message
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    val directoryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val (request, retry) = pendingDirectory ?: return@rememberLauncherForActivityResult
        pendingDirectory = null
        if (uri != null && context.persistWritableDirectory(uri)) {
            retry()
        } else {
            working = true
            scope.launch {
                try {
                    reportFailure(request, "未获得目录写权限")
                } finally {
                    working = false
                }
            }
        }
    }
    val tagLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val (request, outcome) = pendingTag ?: return@rememberLauncherForActivityResult
        pendingTag = null
        working = true
        scope.launch {
            try {
                if (result.resultCode != Activity.RESULT_OK) {
                    reportFailure(request, "未获得音频文件的修改权限")
                } else if (LocalMediaFileWriter.commitStagedToUri(context, outcome.stagedFile, outcome.targetUri, outcome.audioPath)) {
                    request.onSaved(LocalSaveOutcome.Success(outcome.audioPath))
                } else {
                    reportFailure(request, "无法写入音频文件，请确认存储可写后重试")
                }
            } finally {
                LocalMediaFileWriter.discardStagedFile(outcome.stagedFile)
                working = false
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { pendingTag?.second?.stagedFile?.let(LocalMediaFileWriter::discardStagedFile) }
    }

    fun perform(request: LocalMediaSaveRequest, allowDirectoryRequest: Boolean) {
        working = true
        scope.launch {
            try {
                val outcome = try {
                    request.write()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w("LocalMediaSaver", "无法读取或保存媒体附加信息：${error.javaClass.simpleName}")
                    LocalSaveOutcome.Failure("无法读取或保存，请确认存储已连接且可写")
                }
                when (outcome) {
                    is LocalSaveOutcome.Success -> request.onSaved(outcome)
                    is LocalSaveOutcome.Failure -> reportFailure(request, outcome.reason)
                    is LocalSaveOutcome.NeedsDirectoryPermission -> {
                        if (!allowDirectoryRequest) {
                            reportFailure(request, "无法写入歌曲目录，请确认选中的是歌曲所在文件夹，且存储不是只读")
                        } else {
                            pendingDirectory = request to { perform(request, allowDirectoryRequest = false) }
                            if (directoryLauncher.tryLaunchStorageAccess(outcome.initialUri)) {
                                Toast.makeText(context, "请选择并授权歌曲所在文件夹", Toast.LENGTH_SHORT).show()
                            } else {
                                pendingDirectory = null
                                reportFailure(request, "无法打开系统目录授权界面，可把歌曲复制到设备内部存储后重试")
                            }
                        }
                    }
                    is LocalSaveOutcome.NeedsMediaWritePermission -> {
                        pendingTag = request to outcome
                        if (!tagLauncher.tryLaunchStorageAccess(IntentSenderRequest.Builder(outcome.pendingIntent.intentSender).build())) {
                            pendingTag = null
                            LocalMediaFileWriter.discardStagedFile(outcome.stagedFile)
                            reportFailure(request, "无法打开系统文件修改授权界面")
                        }
                    }
                }
            } finally {
                working = false
            }
        }
    }

    return LocalMediaSaver(working || pendingDirectory != null || pendingTag != null) { request ->
        if (!working && pendingDirectory == null && pendingTag == null) perform(request, allowDirectoryRequest = true)
    }
}

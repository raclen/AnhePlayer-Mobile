package com.dd3boh.outertune.ui.utils

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.dd3boh.outertune.source.lx.LxScriptReadFailure
import com.dd3boh.outertune.source.lx.LxScriptReadResult
import com.dd3boh.outertune.source.lx.LxScriptReader
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.utils.AppLogManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class LxScriptPicker(
    val busy: Boolean,
    val showingRetry: Boolean,
    val launch: (targetSourceId: String?) -> Unit,
)

/** 新增、手动替换和更新提示共用同一条文件读取路径。只有完整读到脚本才进入保存流程。 */
@Composable
internal fun rememberLxScriptPicker(
    onError: (String) -> Unit,
    onScript: suspend (targetSourceId: String?, script: String, hint: String) -> Unit,
): LxScriptPicker {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    // null 表示新导入。重选和 Activity 重建都必须保留原替换目标，不保存脚本本身。
    var targetId by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var askToRetry by rememberSaveable { mutableStateOf(false) }
    // 读取协程随页面销毁而取消，不能在重建时恢复为读取中。
    var processing by remember { mutableStateOf(false) }

    val picker = rememberRoutedDocumentPicker(
        onUnavailable = { onError("无法打开文件选择器，请启用文件管理器或从在线链接导入") },
    ) { uri, route ->
        if (!choosing) return@rememberRoutedDocumentPicker
        choosing = false
        if (uri == null) return@rememberRoutedDocumentPicker
        processing = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val read = LxScriptReader.read { resolver.openInputStream(uri) }
                    if (read is LxScriptReadResult.Failure) {
                        // 只记录分类，不记录 URI、文件名、脚本内容或系统异常原文。
                        val downloads = uri.authority == "com.android.providers.downloads.documents"
                        AppLogManager.w("LxScriptPicker", "读取失败 route=$route downloads=$downloads reason=${read.reason}")
                    }
                    read
                }
                when (result) {
                    is LxScriptReadResult.Success -> onScript(targetId, result.script, uri.lastPathSegment.orEmpty())
                    is LxScriptReadResult.Failure -> when (result.reason) {
                        LxScriptReadFailure.PERMISSION -> if (route == DocumentPickerRoute.OPEN_DOCUMENT) {
                            askToRetry = true
                        } else {
                            onError("系统未授权读取，请将脚本复制到「文档」目录后重试，或从在线链接导入")
                        }
                        LxScriptReadFailure.UNREADABLE -> onError("无法读取所选文件，请检查文件是否可用或换个目录重试")
                        LxScriptReadFailure.EMPTY -> onError("所选脚本内容为空，请重新选择 .js 文件")
                        LxScriptReadFailure.TOO_LARGE -> onError("音源脚本不能超过 2 MB，请重新选择 .js 文件")
                    }
                }
            } finally {
                processing = false
            }
        }
    }

    if (askToRetry) {
        DefaultDialog(
            title = { Text("系统未授权读取文件") },
            onDismiss = { askToRetry = false },
            buttons = {
                TextButton(onClick = { askToRetry = false }) { Text("取消") }
                TextButton(
                    onClick = {
                        if (askToRetry) {
                            askToRetry = false
                            choosing = picker.launchContent()
                        }
                    },
                ) { Text("换种方式选择") }
            },
        ) {
            Text("可以改用另一种方式选择脚本。建议从「内部存储」进入文件所在目录，或将脚本复制到「文档」目录后再选。")
        }
    }

    return LxScriptPicker(busy = choosing || processing || askToRetry, showingRetry = askToRetry) { id ->
        if (!choosing && !processing && !askToRetry) {
            targetId = id
            choosing = picker.launch(arrayOf("application/javascript", "text/javascript", "text/plain", "*/*"))
        }
    }
}

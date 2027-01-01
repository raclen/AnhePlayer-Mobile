package com.dd3boh.outertune.ui.utils

import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

internal enum class DocumentPickerRoute { OPEN_DOCUMENT, GET_CONTENT }

@Composable
internal fun rememberSafeDocumentPicker(onResult: (Uri?) -> Unit): SafeDocumentPicker {
    val context = LocalContext.current.applicationContext
    return rememberRoutedDocumentPicker(
        onUnavailable = {
            Toast.makeText(context, "系统没有可用的文件选择器，请启用文件管理器后重试", Toast.LENGTH_LONG).show()
        },
        onResult = { uri, _ -> onResult(uri) },
    )
}

/** 以实际返回结果的选择器为准，避免启动时已回退，读取失败后又回退到同一个入口。 */
@Composable
internal fun rememberRoutedDocumentPicker(
    onUnavailable: () -> Unit,
    onResult: (Uri?, DocumentPickerRoute) -> Unit,
): SafeDocumentPicker {
    val documentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { onResult(it, DocumentPickerRoute.OPEN_DOCUMENT) }
    val contentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { onResult(it, DocumentPickerRoute.GET_CONTENT) }

    return SafeDocumentPicker(
        openDocument = { documentLauncher.launch(it) },
        // GetContent 不支持多 MIME 白名单；用通配类型保证备用选择器可浏览常见文件。
        getContent = { contentLauncher.launch("*/*") },
        onUnavailable = onUnavailable,
    )
}

internal class SafeDocumentPicker(
    private val openDocument: (Array<String>) -> Unit,
    private val getContent: () -> Unit,
    private val onUnavailable: () -> Unit,
) {
    fun launch(mimeTypes: Array<String>): Boolean = tryLaunch { openDocument(mimeTypes) } || launchContent()

    fun launchContent(): Boolean = tryLaunch(getContent).also { if (!it) onUnavailable() }

    private inline fun tryLaunch(start: () -> Unit): Boolean = try {
        start()
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

package com.dd3boh.outertune.ui.utils

import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** 在系统文档选择器不可用时回退到通用内容选择器，避免启动 Intent 导致应用崩溃。 */
@Composable
internal fun rememberSafeDocumentPicker(onResult: (Uri?) -> Unit): SafeDocumentPicker {
    val context = LocalContext.current.applicationContext
    val documentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
        onResult,
    )
    val contentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
        onResult,
    )

    return remember(context, documentLauncher, contentLauncher) {
        SafeDocumentPicker { mimeTypes ->
            try {
                documentLauncher.launch(mimeTypes)
                true
            } catch (_: ActivityNotFoundException) {
                try {
                    // GetContent 不支持多 MIME 白名单；用通配类型保证备用选择器可浏览常见文件。
                    contentLauncher.launch("*/*")
                    true
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(
                        context,
                        "系统没有可用的文件选择器，请启用文件管理器后重试",
                        Toast.LENGTH_LONG,
                    ).show()
                    false
                }
            }
        }
    }
}

internal class SafeDocumentPicker(
    private val launchAction: (Array<String>) -> Boolean,
) {
    fun launch(mimeTypes: Array<String>): Boolean = launchAction(mimeTypes)
}

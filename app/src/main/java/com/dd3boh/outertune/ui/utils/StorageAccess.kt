package com.dd3boh.outertune.ui.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.activity.result.ActivityResultLauncher

/** 部分车机未安装系统目录选择器，或会在启动授权界面时拒绝请求。 */
internal fun <I> ActivityResultLauncher<I>.tryLaunchStorageAccess(input: I): Boolean = try {
    launch(input)
    true
} catch (error: RuntimeException) {
    Log.w("StorageAccess", "无法打开系统文件授权界面：${error.javaClass.simpleName}")
    false
}

internal fun Context.persistWritableDirectory(uri: Uri): Boolean = try {
    val resolver = contentResolver
    resolver.takePersistableUriPermission(
        uri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
    )
    resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }
} catch (error: RuntimeException) {
    Log.w("StorageAccess", "无法保留目录读写授权：${error.javaClass.simpleName}")
    false
}

package com.dd3boh.outertune.utils

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 播放器自定义背景图：选中的图片统一缩放、压缩并保存到应用私有目录，
 * 避免长期依赖系统文件授权，也不把大图直接交给播放器解码。
 */
object CustomPlayerBackgroundStore {
    private const val FILE_PREFIX = "custom_player_background_"
    private const val FILE_SUFFIX = ".webp"

    private const val MAX_SOURCE_BYTES = 30L * 1024 * 1024
    private const val MAX_STORED_BYTES = 2L * 1024 * 1024
    private const val TARGET_SIZE = 1080

    fun savedFiles(context: Context): List<File> =
        context.filesDir.listFiles { file ->
            file.name.startsWith(FILE_PREFIX) && file.name.endsWith(FILE_SUFFIX)
        }.orEmpty().toList()

    fun hasBackground(context: Context): Boolean = savedFiles(context).any { it.length() > 0 }

    fun delete(context: Context) {
        savedFiles(context).forEach { it.delete() }
    }

    suspend fun save(context: Context, uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val mime = context.contentResolver.getType(uri)
            require(mime?.startsWith("image/") == true) { "请选择图片文件" }

            val sourceSize = context.contentResolver
                .query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getLong(cursor.getColumnIndexOrThrow(OpenableColumns.SIZE))
                    } else {
                        -1L
                    }
                } ?: -1L
            require(sourceSize <= MAX_SOURCE_BYTES) { "图片不能超过 30 MB" }

            // Coil 会按目标尺寸下采样并处理 EXIF 方向，避免相册竖拍图被横向保存。
            val request = ImageRequest.Builder(context)
                .data(uri)
                .size(TARGET_SIZE, TARGET_SIZE)
                .allowHardware(false)
                .build()
            val bitmap = context.imageLoader.execute(request).image?.toBitmap()
                ?: throw IllegalStateException("无法读取图片")

            var bytes = compress(bitmap, 82)
            if (bytes.size > MAX_STORED_BYTES) {
                val scaled = Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * 0.72f).toInt().coerceAtLeast(1),
                    (bitmap.height * 0.72f).toInt().coerceAtLeast(1),
                    true,
                )
                bytes = compress(scaled, 68)
            }
            require(bytes.size <= MAX_STORED_BYTES) { "图片压缩后仍然过大，请换一张图片" }

            // 每次保存使用新文件名，避免 Coil 命中旧图缓存；成功后清理上一张图
            val timestamp = System.currentTimeMillis()
            val target = File(context.filesDir, "$FILE_PREFIX$timestamp$FILE_SUFFIX")
            val temp = File(context.filesDir, "${FILE_PREFIX}temp_$timestamp.tmp")
            try {
                temp.outputStream().use { it.write(bytes) }
                require(temp.renameTo(target)) { "无法保存背景图片" }
                savedFiles(context).forEach { if (it != target) it.delete() }
            } finally {
                if (temp.exists()) temp.delete()
            }
            target
        }
    }

    private fun compress(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.WEBP, quality, out)) { "图片压缩失败" }
        return out.toByteArray()
    }
}

package com.dd3boh.outertune.playback.downloadManager

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.InputStream

/**
 * 内置默认下载目录：内部存储 `Music/AnhePlayer`，兼容读取 `Music/OuterTune`
 *
 * Android 10+ 走 MediaStore 写入，不需要任何 SAF 授权，也不需要存储写权限；
 * Android 9 及以下退回直接写文件 + 通知媒体库扫描。
 * 用户如果在设置里选择了自定义目录，则不会使用这个后端。
 */
class MediaStoreDownloadDir(private val context: Context) {
    private val resolver = context.contentResolver

    /** 相对路径（带结尾 /），MediaStore 要求 */
    private val relativePath: String = "${Environment.DIRECTORY_MUSIC}/AnhePlayer/"

    /** 旧品牌目录仅用于兼容读取，不搬迁或自动清理文件 */
    private val legacyRelativePath: String = "${Environment.DIRECTORY_MUSIC}/OuterTune/"

    /** mediaId -> uri 缓存，避免频繁查询 */
    private val cache = HashMap<String, Uri>()

    fun getDisplayPath(): String = "/storage/emulated/0/$relativePath"

    fun ensureWritable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return
        val root = Environment.getExternalStorageDirectory()
        val directory = File(root, relativePath)
        val existingParent = generateSequence(directory) { it.parentFile }
            .takeWhile { it == root || it.path.startsWith("${root.path}${File.separator}") }
            .firstOrNull { it.exists() }
        if (existingParent?.isDirectory != true || !existingParent.canWrite()) {
            // 按设备实际可写性判断，不另加旧版的全局写权限或擅自切换保存位置。
            throw DownloadStorageException(DownloadStorageException.LEGACY_PERMISSION_MESSAGE)
        }
    }

    private fun collectionUri(): Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    } else {
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    }

    fun saveFile(
        mediaId: String,
        input: InputStream,
        displayName: String?,
        fileExtension: String = ".mka",
    ): Uri? = withDownloadStorageAccess {
        ensureWritable()
        val extension = fileExtension.removePrefix(".").ifBlank { "mka" }
        val mimeType = AudioFormatDetector.mimeTypeForExtension(extension)
        val fileName = "${displayName ?: mediaId} [$mediaId].$extension"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(fileName, mimeType, input).also { uri ->
                if (uri != null) cache[mediaId] = uri
            }
        } else {
            saveViaFile(fileName, input).also { uri ->
                if (uri != null) cache[mediaId] = uri
            }
        }
    }

    private fun saveViaMediaStore(fileName: String, mimeType: String, input: InputStream): Uri? {
        val collection = collectionUri()
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw DownloadStorageException()
        writeDownloadFile(uri, cleanup = { resolver.delete(it, null, null) }) {
            resolver.openOutputStream(uri)?.use { out ->
                input.copyTo(out)
            } ?: throw DownloadStorageException()
            val done = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            if (resolver.update(uri, done, null, null) <= 0) throw DownloadStorageException()
        }
        return uri
    }

    private fun saveViaFile(fileName: String, input: InputStream): Uri? {
        val dir = File(Environment.getExternalStorageDirectory(), relativePath)
        if (!dir.exists() && !dir.mkdirs()) {
            throw DownloadStorageException()
        }
        val file = File(dir, fileName)
        val temp = File.createTempFile(".anhe-download-", ".tmp", dir)
        writeDownloadFile(temp, cleanup = { it.delete() }) {
            it.outputStream().use { out -> input.copyTo(out) }
            // 只清理由本次创建的临时文件，避免失败时删除之前的同名下载。
            if (!it.renameTo(file)) throw DownloadStorageException()
        }
        runCatching { MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null) }
        return Uri.fromFile(file)
    }

    fun getFilePathIfExists(mediaId: String): Uri? {
        cache[mediaId]?.let { if (exists(it)) return it }
        return getAvailableFiles()[mediaId]
    }

    fun deleteFile(mediaId: String): Boolean = runCatching {
        val uri = getFilePathIfExists(mediaId) ?: return@runCatching false
        cache.remove(mediaId)
        resolver.delete(uri, null, null) > 0
    }.getOrDefault(false)

    /** 已下载文件：mediaId -> uri */
    fun getAvailableFiles(): Map<String, Uri> = withDownloadStorageAccess {
        val result = HashMap<String, Uri>()
        val collection = collectionUri()
        // 先读旧目录再读新目录，相同 mediaId 优先使用新目录文件。
        for (path in listOf(legacyRelativePath, relativePath)) {
            val selection: String
            val args: Array<String>
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
                args = arrayOf("$path%")
            } else {
                selection = "${MediaStore.Audio.Media.DATA} LIKE ?"
                args = arrayOf("%/$path%")
            }
            resolver.query(
                collection,
                arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME),
                selection,
                args,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val name = cursor.getString(1) ?: continue
                    val mediaId = name.substringAfterLast('[', "").substringBeforeLast(']', "")
                    if (mediaId.isBlank()) continue
                    result[mediaId] = android.content.ContentUris.withAppendedId(collection, id)
                }
            } ?: throw DownloadStorageException()
        }
        cache.putAll(result)
        result
    }

    fun getUsage(): Long {
        val collection = collectionUri()
        val selection: String
        val args: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
            args = arrayOf("$relativePath%", "$legacyRelativePath%")
        } else {
            selection = "${MediaStore.Audio.Media.DATA} LIKE ? OR ${MediaStore.Audio.Media.DATA} LIKE ?"
            args = arrayOf("%/$relativePath%", "%/$legacyRelativePath%")
        }
        return runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.Audio.Media.SIZE),
                selection,
                args,
                null,
            )?.use { cursor ->
                var total = 0L
                while (cursor.moveToNext()) total += cursor.getLong(0)
                total
            } ?: 0L
        }.getOrDefault(0L)
    }

    private fun exists(uri: Uri): Boolean = withDownloadStorageAccess {
        resolver.query(uri, arrayOf(MediaStore.Audio.Media._ID), null, null, null)?.use { it.moveToFirst() }
            ?: throw DownloadStorageException()
    }
}

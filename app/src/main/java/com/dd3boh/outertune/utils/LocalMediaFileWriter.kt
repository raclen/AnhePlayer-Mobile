package com.dd3boh.outertune.utils

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.system.Os
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.dd3boh.outertune.playback.DownloadedMetadataWriter
import com.dd3boh.outertune.utils.scanners.documentFileFromUri
import com.dd3boh.outertune.utils.scanners.fileFromUri
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

sealed interface LocalSaveOutcome {
    data class Success(val locationDescription: String) : LocalSaveOutcome
    data class NeedsDirectoryPermission(val initialUri: Uri?) : LocalSaveOutcome
    data class NeedsMediaWritePermission(
        val pendingIntent: PendingIntent,
        val stagedFile: File,
        val targetUri: Uri,
        val audioPath: String,
    ) : LocalSaveOutcome
    data class Failure(val reason: String) : LocalSaveOutcome
}

/**
 * 本地歌曲同目录导出（`.lrc` / `.jpg`）与内嵌标签写入（TagLib 暂存副本安全回写）。
 */
object LocalMediaFileWriter {

    suspend fun writeTagsIntoAudio(
        context: Context,
        audioPath: String,
        title: String,
        artist: String,
        album: String,
        year: String,
    ): LocalSaveOutcome = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext LocalSaveOutcome.Failure("歌名不能为空")
        editAudioTagsViaStagedCopy(context, audioPath) { stagedFile ->
            fun openFd() = ParcelFileDescriptor.open(stagedFile, ParcelFileDescriptor.MODE_READ_WRITE).detachFd()
            val propertyMap = TagLib.getMetadata(openFd(), readPictures = false)?.propertyMap ?: HashMap()
            fun setTag(key: String, value: String) {
                if (value.isBlank()) propertyMap.remove(key) else propertyMap[key] = arrayOf(value)
            }
            setTag("TITLE", title.trim())
            setTag("ARTIST", artist.trim())
            setTag("ALBUM", album.trim())
            setTag("DATE", year.trim())
            TagLib.savePropertyMap(openFd(), propertyMap)
        }
    }

    suspend fun saveLyricsSidecar(
        context: Context,
        audioPath: String,
        lyrics: String,
    ): LocalSaveOutcome = withContext(Dispatchers.IO) {
        if (lyrics.isBlank()) return@withContext LocalSaveOutcome.Failure("暂无可保存的歌词内容")
        val audioFile = File(audioPath)
        val targetName = "${audioFile.nameWithoutExtension}.lrc"
        saveSidecarToAudioDir(
            context = context,
            audioFile = audioFile,
            targetFileName = targetName,
            mimeType = "application/octet-stream",
            bytes = lyrics.toByteArray(Charsets.UTF_8),
        )
    }

    suspend fun saveCoverSidecar(
        context: Context,
        audioPath: String,
        imageBytes: ByteArray,
        mimeType: String,
    ): LocalSaveOutcome = withContext(Dispatchers.IO) {
        if (imageBytes.isEmpty()) return@withContext LocalSaveOutcome.Failure("暂无可保存的封面图片")
        val audioFile = File(audioPath)
        val resolvedMime = DownloadedMetadataWriter.detectImageMimeType(imageBytes) ?: mimeType
        val ext = when (resolvedMime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val targetName = "${audioFile.nameWithoutExtension}.$ext"
        saveSidecarToAudioDir(
            context = context,
            audioFile = audioFile,
            targetFileName = targetName,
            mimeType = resolvedMime,
            bytes = imageBytes,
        )
    }

    suspend fun embedLyricsIntoAudio(
        context: Context,
        audioPath: String,
        lyrics: String,
    ): LocalSaveOutcome = withContext(Dispatchers.IO) {
        if (lyrics.isBlank()) return@withContext LocalSaveOutcome.Failure("暂无可写入的歌词内容")
        editAudioTagsViaStagedCopy(context, audioPath) { stagedFile ->
            fun openFd() = ParcelFileDescriptor.open(stagedFile, ParcelFileDescriptor.MODE_READ_WRITE).detachFd()
            val propertyMap = TagLib.getMetadata(openFd(), readPictures = false)?.propertyMap ?: HashMap()
            propertyMap["LYRICS"] = arrayOf(lyrics)
            TagLib.savePropertyMap(openFd(), propertyMap)
        }
    }

    suspend fun embedCoverIntoAudio(
        context: Context,
        audioPath: String,
        imageBytes: ByteArray,
        mimeType: String,
    ): LocalSaveOutcome = withContext(Dispatchers.IO) {
        if (imageBytes.isEmpty()) return@withContext LocalSaveOutcome.Failure("暂无可写入的封面图片")
        val resolvedMime = DownloadedMetadataWriter.detectImageMimeType(imageBytes) ?: mimeType
        val picture = Picture(
            data = imageBytes,
            description = "Front Cover",
            pictureType = "Front Cover",
            mimeType = resolvedMime,
        )
        editAudioTagsViaStagedCopy(context, audioPath) { stagedFile ->
            fun openFd() = ParcelFileDescriptor.open(stagedFile, ParcelFileDescriptor.MODE_READ_WRITE).detachFd()
            TagLib.savePictures(openFd(), arrayOf(picture))
        }
    }

    suspend fun commitStagedToUri(
        context: Context,
        stagedFile: File,
        targetUri: Uri,
        audioPath: String,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val written = writeStagedToUri(context, stagedFile, targetUri)
            if (written) rescanAudio(context, audioPath)
            written
        } finally {
            discardStagedFile(stagedFile)
        }
    }

    /** 提取当前歌曲可用的封面字节（优先本地内嵌/同目录/离线持久化目录，其次在线 URL）。 */
    suspend fun resolveCoverBytes(
        context: Context,
        songId: String,
        localPath: String?,
        thumbnailUrl: String?,
    ): Pair<ByteArray, String>? = withContext(Dispatchers.IO) {
        if (!localPath.isNullOrBlank()) {
            extractEmbeddedPictureBytes(localPath)?.let { return@withContext it }
            LocalArtworkHelper.findSidecarCoverFile(localPath)?.let { file ->
                val bytes = runCatching { file.readBytes() }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    val mime = DownloadedMetadataWriter.detectImageMimeType(bytes) ?: "image/jpeg"
                    return@withContext bytes to mime
                }
            }
        }
        OfflineMediaAssetStore.findCoverFile(context, songId, localPath)?.let { file ->
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                val mime = DownloadedMetadataWriter.detectImageMimeType(bytes) ?: "image/jpeg"
                return@withContext bytes to mime
            }
        }
        if (!thumbnailUrl.isNullOrBlank()) {
            if (thumbnailUrl.startsWith("http://") || thumbnailUrl.startsWith("https://")) {
                // 封面可下载时不依赖缓存可写，仍允许直接导出到用户授权的目录。
                return@withContext OfflineMediaAssetStore.fetchCoverBytes(thumbnailUrl)?.also { (bytes, mimeType) ->
                    OfflineMediaAssetStore.saveCoverBytes(context, songId, localPath, bytes, mimeType)
                }
            } else if (thumbnailUrl.startsWith("/")) {
                val file = File(thumbnailUrl)
                if (file.isFile && LocalArtworkHelper.isImagePath(thumbnailUrl)) {
                    val bytes = runCatching { file.readBytes() }.getOrNull()
                    if (bytes != null && bytes.isNotEmpty()) {
                        val mime = DownloadedMetadataWriter.detectImageMimeType(bytes) ?: "image/jpeg"
                        return@withContext bytes to mime
                    }
                }
            }
        }
        null
    }

    private fun extractEmbeddedPictureBytes(audioPath: String): Pair<ByteArray, String>? {
        return try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(audioPath)
                val bytes = retriever.embeddedPicture ?: return null
                if (bytes.isEmpty()) return null
                val mime = DownloadedMetadataWriter.detectImageMimeType(bytes) ?: "image/jpeg"
                bytes to mime
            } finally {
                runCatching { retriever.release() }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun saveSidecarToAudioDir(
        context: Context,
        audioFile: File,
        targetFileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): LocalSaveOutcome {
        val parentDir = audioFile.takeIf(File::isAbsolute)?.parentFile
            ?: return LocalSaveOutcome.Failure("无法定位音频所在目录")

        // 1. 优先通过已授权的 SAF 目录树写入（适配 Android 11+ 与外置 U 盘）
        findSafDirectory(context, parentDir)?.let { docDir ->
            val saved = writeBytesToSafDir(context, docDir, targetFileName, mimeType, bytes)
            if (saved) {
                return LocalSaveOutcome.Success(File(parentDir, targetFileName).absolutePath)
            }
        }

        // 2. 回退到直接文件写入（Android <= 9 或有写权限的目录）
        if (parentDir.isDirectory && parentDir.canWrite()) {
            val targetFile = File(parentDir, targetFileName)
            if (replaceAlongside(targetFile) { it.writeBytes(bytes) }) {
                return LocalSaveOutcome.Success(targetFile.absolutePath)
            }
        }

        return LocalSaveOutcome.NeedsDirectoryPermission(suggestInitialDirectoryUri(parentDir))
    }

    private fun editAudioTagsViaStagedCopy(
        context: Context,
        audioPath: String,
        editStaged: (File) -> Boolean,
    ): LocalSaveOutcome {
        var stagedFile: File? = null
        var keepStagedForPermission = false
        try {
            val audioFile = File(audioPath)
            val parentDir = audioFile.takeIf(File::isAbsolute)?.parentFile
                ?: return LocalSaveOutcome.Failure("无法定位音频所在目录")
            val docFile = findSafDirectory(context, parentDir)?.let { dir ->
                runCatching { dir.findFile(audioFile.name)?.takeIf { it.isFile && it.canWrite() } }.getOrNull()
            }
            val canReadDirectly = audioFile.isFile && audioFile.canRead()
            val canReplaceDirectly = canReadDirectly && audioFile.canWrite() && parentDir.canWrite()
            val mediaUri by lazy {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) findMediaStoreAudioUri(context, audioPath) else null
            }
            if (docFile == null && !canReplaceDirectly && mediaUri == null) {
                return LocalSaveOutcome.NeedsDirectoryPermission(suggestInitialDirectoryUri(parentDir))
            }

            val ext = audioFile.extension.ifBlank { "mp3" }
            val staged = File.createTempFile("anhe_tag_", ".$ext", context.cacheDir).also { stagedFile = it }
            val input = if (canReadDirectly) audioFile.inputStream() else {
                docFile?.let { context.contentResolver.openInputStream(it.uri) }
            } ?: return LocalSaveOutcome.Failure("找不到或无法读取音频文件")
            input.use { source -> staged.outputStream().use { source.copyTo(it) } }
            val ok = runCatching { editStaged(staged) }.getOrDefault(false)
            if (!ok || staged.length() <= 0L) {
                return LocalSaveOutcome.Failure("该音频格式暂不支持写入标签")
            }

            // 目录可写时先用同目录临时文件替换，复制失败不会截断原曲。
            if (canReplaceDirectly && replaceAlongside(audioFile) { staged.copyTo(it, overwrite = true) }) {
                rescanAudio(context, audioPath)
                return LocalSaveOutcome.Success(audioPath)
            }

            docFile?.let {
                if (writeStagedToUri(context, staged, it.uri)) {
                    rescanAudio(context, audioPath)
                    return LocalSaveOutcome.Success(audioPath)
                }
                return LocalSaveOutcome.Failure("无法写入音频文件，请确认存储已连接且可写")
            }

            // 3. Android 11+ 通过 MediaStore.createWriteRequest 申请单文件写入授权
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                mediaUri?.let { uri ->
                    val pendingIntent = runCatching { MediaStore.createWriteRequest(context.contentResolver, listOf(uri)) }.getOrNull()
                    if (pendingIntent != null) {
                        keepStagedForPermission = true
                        return LocalSaveOutcome.NeedsMediaWritePermission(pendingIntent, staged, uri, audioPath)
                    }
                }
            }

            return LocalSaveOutcome.NeedsDirectoryPermission(suggestInitialDirectoryUri(parentDir))
        } catch (error: Exception) {
            Log.w("LocalMediaFileWriter", "无法准备或保存音频标签：${error.javaClass.simpleName}")
            return LocalSaveOutcome.Failure("无法读取或写入音频文件，请确认存储已连接且有可用空间")
        } finally {
            if (!keepStagedForPermission) stagedFile?.let(::discardStagedFile)
        }
    }

    internal fun discardStagedFile(file: File) {
        runCatching { file.delete() }
    }

    internal fun rescanAudio(context: Context, audioPath: String) {
        runCatching { MediaScannerConnection.scanFile(context, arrayOf(audioPath), null, null) }
    }

    private fun writeStagedToUri(context: Context, staged: File, target: Uri): Boolean = try {
        // 先打开完整的暂存副本，避免暂存文件已被清理时仍打开并截断目标音频。
        staged.inputStream().use { input ->
            context.contentResolver.openOutputStream(target, "wt")?.use { output -> input.copyTo(output) }
        } != null
    } catch (error: Exception) {
        Log.w("LocalMediaFileWriter", "无法写入媒体文件：${error.javaClass.simpleName}")
        false
    }

    private inline fun replaceAlongside(target: File, write: (File) -> Unit): Boolean {
        val parent = target.parentFile ?: return false
        return try {
            val suffix = if (target.extension.isBlank()) ".tmp" else ".${target.extension}"
            val temp = File.createTempFile(".anhe-save-", suffix, parent)
            try {
                write(temp)
                Os.rename(temp.absolutePath, target.absolutePath)
                true
            } finally {
                discardStagedFile(temp)
            }
        } catch (error: Exception) {
            Log.w("LocalMediaFileWriter", "无法替换本地文件：${error.javaClass.simpleName}")
            false
        }
    }

    private fun writeBytesToSafDir(
        context: Context,
        dir: DocumentFile,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): Boolean {
        var newFile: DocumentFile? = null
        return try {
            if (!dir.canWrite()) return false
            val target = dir.findFile(fileName)
                ?: dir.createFile(mimeType, fileName)?.also { newFile = it }
                ?: return false
            context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IOException("No output stream")
            true
        } catch (error: Exception) {
            runCatching { newFile?.delete() }
            Log.w("LocalMediaFileWriter", "无法写入授权目录：${error.javaClass.simpleName}")
            false
        }
    }

    internal fun findSafDirectory(context: Context, targetDir: File): DocumentFile? {
        fun normalizedPath(file: File): String =
            (runCatching { file.canonicalPath }.getOrNull() ?: file.absoluteFile.normalize().path).trimEnd(File.separatorChar)

        val targetPath = normalizedPath(targetDir)
        val permissions = runCatching { context.contentResolver.persistedUriPermissions }.getOrNull().orEmpty()
        return permissions.asSequence()
            .filter { it.isReadPermission && it.isWritePermission }
            .mapNotNull { permission ->
                val root = runCatching { fileFromUri(context, permission.uri) }.getOrNull() ?: return@mapNotNull null
                val rootPath = normalizedPath(root)
                if (rootPath.isEmpty() || (targetPath != rootPath && !targetPath.startsWith("$rootPath${File.separator}"))) {
                    return@mapNotNull null
                }
                permission.uri to rootPath
            }
            .sortedByDescending { (_, path) -> path.length }
            .firstNotNullOfOrNull { (uri, rootPath) ->
                runCatching {
                    var current = documentFileFromUri(context, uri)?.takeIf { it.isDirectory } ?: return@runCatching null
                    val segments = targetPath.removePrefix(rootPath).split(File.separatorChar).filter(String::isNotEmpty)
                    // 只沿已授权的实际子目录查找，不按同名目录猜测，也不在查找时创建文件夹。
                    for (segment in segments) {
                        current = current.findFile(segment)?.takeIf { it.isDirectory } ?: return@runCatching null
                    }
                    current
                }.getOrNull()
            }
    }

    internal fun findMediaStoreAudioUri(context: Context, audioPath: String): Uri? = runCatching {
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.DATA} = ?",
            arrayOf(audioPath),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                return@runCatching ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
            }
        }
        // 部分设备在分区存储下 DATA 列可能与物理路径存在规范化差异，Android 10+ 按相对路径与文件名兜底查询。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val primaryPrefix = "/storage/emulated/0/"
            if (audioPath.startsWith(primaryPrefix)) {
                val relFull = audioPath.removePrefix(primaryPrefix)
                val fileName = relFull.substringAfterLast('/', "")
                val relDir = relFull.substringBeforeLast('/', "")
                val relativePath = if (relDir.isEmpty()) "" else "$relDir/"
                if (fileName.isNotEmpty()) {
                    context.contentResolver.query(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        arrayOf(MediaStore.Audio.Media._ID),
                        "${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND ${MediaStore.Audio.Media.DISPLAY_NAME} = ?",
                        arrayOf(relativePath, fileName),
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val id = cursor.getLong(0)
                            return@runCatching ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        }
                    }
                }
            }
        }
        null
    }.getOrNull()

    internal fun suggestInitialDirectoryUri(dir: File?): Uri? {
        val path = dir?.absolutePath ?: return null
        val primaryPrefix = "/storage/emulated/0/"
        if (!path.startsWith(primaryPrefix)) return null
        val rel = path.removePrefix(primaryPrefix).trim('/')
        return runCatching {
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$rel")
        }.getOrNull()
    }
}

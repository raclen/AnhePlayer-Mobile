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
import androidx.documentfile.provider.DocumentFile
import com.dd3boh.outertune.playback.DownloadedMetadataWriter
import com.dd3boh.outertune.utils.scanners.documentFileFromUri
import com.dd3boh.outertune.utils.scanners.fileFromUri
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed interface LocalSaveOutcome {
    data class Success(val locationDescription: String) : LocalSaveOutcome
    data class NeedsDirectoryPermission(val initialUri: Uri?) : LocalSaveOutcome
    data class NeedsMediaWritePermission(
        val pendingIntent: PendingIntent,
        val stagedFile: File,
        val targetUri: Uri,
    ) : LocalSaveOutcome
    data class Failure(val reason: String) : LocalSaveOutcome
}

/**
 * 本地歌曲同目录导出（`.lrc` / `.jpg`）与内嵌标签写入（TagLib 暂存副本安全回写）。
 */
object LocalMediaFileWriter {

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
        val ext = when (DownloadedMetadataWriter.detectImageMimeType(imageBytes) ?: mimeType) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val targetName = "${audioFile.nameWithoutExtension}.$ext"
        saveSidecarToAudioDir(
            context = context,
            audioFile = audioFile,
            targetFileName = targetName,
            mimeType = mimeType,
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
        audioPath: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val written = context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                stagedFile.inputStream().use { input -> input.copyTo(out) }
                true
            } ?: false
            if (written && !audioPath.isNullOrBlank()) {
                MediaScannerConnection.scanFile(context, arrayOf(audioPath), null, null)
            }
            written
        } catch (_: Exception) {
            false
        } finally {
            stagedFile.delete()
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
                OfflineMediaAssetStore.downloadAndSaveCover(context, songId, localPath, thumbnailUrl)?.let { saved ->
                    val bytes = runCatching { saved.readBytes() }.getOrNull()
                    if (bytes != null && bytes.isNotEmpty()) {
                        val mime = DownloadedMetadataWriter.detectImageMimeType(bytes) ?: "image/jpeg"
                        return@withContext bytes to mime
                    }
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
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(audioPath)
            val bytes = retriever.embeddedPicture ?: return null
            if (bytes.isEmpty()) return null
            val mime = DownloadedMetadataWriter.detectImageMimeType(bytes) ?: "image/jpeg"
            bytes to mime
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun saveSidecarToAudioDir(
        context: Context,
        audioFile: File,
        targetFileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): LocalSaveOutcome {
        val parentDir = audioFile.parentFile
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
            val written = runCatching {
                val temp = File(parentDir, "$targetFileName.tmp")
                temp.writeBytes(bytes)
                if (targetFile.exists()) targetFile.delete()
                if (!temp.renameTo(targetFile)) {
                    temp.copyTo(targetFile, overwrite = true)
                    temp.delete()
                }
                true
            }.getOrDefault(false)
            if (written) {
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
        val audioFile = File(audioPath)
        if (!audioFile.isFile || !audioFile.canRead()) {
            return LocalSaveOutcome.Failure("找不到或无法读取音频文件")
        }
        val ext = audioFile.extension.ifBlank { "mp3" }
        val stagedFile = File.createTempFile("anhe_tag_", ".$ext", context.cacheDir)
        var keepStagedForPermission = false
        try {
            audioFile.copyTo(stagedFile, overwrite = true)
            val ok = runCatching { editStaged(stagedFile) }.getOrDefault(false)
            if (!ok || stagedFile.length() <= 0L) {
                return LocalSaveOutcome.Failure("该音频格式暂不支持写入标签")
            }

            // 1. SAF 目录树直写
            findSafFile(context, audioFile)?.let { docFile ->
                val written = runCatching {
                    context.contentResolver.openOutputStream(docFile.uri, "wt")?.use { out ->
                        stagedFile.inputStream().use { input -> input.copyTo(out) }
                        true
                    } ?: false
                }.getOrDefault(false)
                if (written) {
                    MediaScannerConnection.scanFile(context, arrayOf(audioPath), null, null)
                    return LocalSaveOutcome.Success(audioPath)
                }
            }

            // 2. 直接 File 写入
            if (audioFile.canWrite()) {
                val written = runCatching {
                    stagedFile.inputStream().use { input ->
                        audioFile.outputStream().use { out -> input.copyTo(out) }
                    }
                    true
                }.getOrDefault(false)
                if (written) {
                    MediaScannerConnection.scanFile(context, arrayOf(audioPath), null, null)
                    return LocalSaveOutcome.Success(audioPath)
                }
            }

            // 3. Android 11+ 通过 MediaStore.createWriteRequest 申请单文件写入授权
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val mediaUri = findMediaStoreAudioUri(context, audioPath)
                if (mediaUri != null) {
                    val pendingIntent = MediaStore.createWriteRequest(context.contentResolver, listOf(mediaUri))
                    keepStagedForPermission = true
                    return LocalSaveOutcome.NeedsMediaWritePermission(
                        pendingIntent = pendingIntent,
                        stagedFile = stagedFile,
                        targetUri = mediaUri,
                    )
                }
            }

            return LocalSaveOutcome.NeedsDirectoryPermission(suggestInitialDirectoryUri(audioFile.parentFile))
        } catch (e: Exception) {
            return LocalSaveOutcome.Failure(e.message ?: "写入失败")
        } finally {
            if (!keepStagedForPermission) {
                stagedFile.delete()
            }
        }
    }

    private fun writeBytesToSafDir(
        context: Context,
        dir: DocumentFile,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): Boolean = runCatching {
        val existing = dir.findFile(fileName)
        val target = existing ?: dir.createFile(mimeType, fileName) ?: return false
        context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
            out.write(bytes)
            out.flush()
            true
        } ?: false
    }.getOrDefault(false)

    private fun findSafDirectory(context: Context, targetDir: File): DocumentFile? {
        val targetPath = targetDir.absolutePath.trimEnd(File.separatorChar)
        val permissions = context.contentResolver.persistedUriPermissions
            .filter { it.isWritePermission }
            .sortedByDescending { fileFromUri(context, it.uri)?.absolutePath?.length ?: 0 }

        for (perm in permissions) {
            val rootFile = fileFromUri(context, perm.uri) ?: continue
            val rootPath = rootFile.absolutePath.trimEnd(File.separatorChar)
            if (targetPath != rootPath && !targetPath.startsWith("$rootPath${File.separator}")) continue

            var current: DocumentFile = documentFileFromUri(context, perm.uri) ?: continue
            if (targetPath == rootPath) return current
            val relative = targetPath.removePrefix(rootPath).trimStart(File.separatorChar)
            for (segment in relative.split(File.separatorChar)) {
                if (segment.isBlank()) continue
                current = current.findFile(segment)?.takeIf { it.isDirectory }
                    ?: current.createDirectory(segment)
                    ?: break
            }
            if (fileFromUri(context, current.uri)?.absolutePath?.trimEnd(File.separatorChar) == targetPath ||
                current.name == targetDir.name
            ) {
                return current
            }
        }
        return null
    }

    private fun findSafFile(context: Context, targetFile: File): DocumentFile? {
        val parent = targetFile.parentFile ?: return null
        val dir = findSafDirectory(context, parent) ?: return null
        return dir.findFile(targetFile.name)
    }

    private fun findMediaStoreAudioUri(context: Context, audioPath: String): Uri? = runCatching {
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.DATA} = ?",
            arrayOf(audioPath),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
            } else {
                null
            }
        }
    }.getOrNull()

    private fun suggestInitialDirectoryUri(dir: File?): Uri? {
        val path = dir?.absolutePath ?: return null
        val primaryPrefix = "/storage/emulated/0/"
        if (!path.startsWith(primaryPrefix)) return null
        val rel = path.removePrefix(primaryPrefix).trim('/')
        return runCatching {
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$rel")
        }.getOrNull()
    }
}

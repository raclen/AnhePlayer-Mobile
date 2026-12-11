package com.dd3boh.outertune.utils

import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import com.kyant.taglib.TagLib
import java.io.File

/**
 * 本地音频封面辅助工具：
 * - 优先检测音频文件自身的内嵌封面（TagLib + `MediaMetadataRetriever` 双通道兼容）；
 * - 其次查找同目录同名图片（`歌名.jpg/.png/...`）或专辑通用封面（`cover.jpg/.png/...`）。
 */
object LocalArtworkHelper {
    private val IMAGE_EXTENSIONS = listOf("jpg", "jpeg", "png", "webp", "JPG", "JPEG", "PNG", "WEBP")
    private val COMMON_COVER_NAMES = listOf("cover", "Cover", "folder", "Folder")

    /** 查找音频文件同目录下的同名图片或通用 `cover.*` / `folder.*` 图片。 */
    fun findSidecarCoverFile(audioPath: String): File? {
        val audioFile = File(audioPath)
        val parent = audioFile.parentFile ?: return null
        if (!parent.isDirectory) return null

        val baseName = audioFile.nameWithoutExtension
        if (baseName.isNotBlank()) {
            for (ext in IMAGE_EXTENSIONS) {
                val candidate = File(parent, "$baseName.$ext")
                if (candidate.isFile && candidate.canRead() && candidate.length() > 0L) {
                    return candidate
                }
            }
        }

        for (coverName in COMMON_COVER_NAMES) {
            for (ext in IMAGE_EXTENSIONS) {
                val candidate = File(parent, "$coverName.$ext")
                if (candidate.isFile && candidate.canRead() && candidate.length() > 0L) {
                    return candidate
                }
            }
        }
        return null
    }

    /** 读取音频文件内嵌封面字节数据（优先 TagLib，回退 MediaMetadataRetriever）。 */
    fun readEmbeddedPictureBytes(audioPath: String): ByteArray? {
        if (audioPath.isBlank()) return null
        val file = File(audioPath)
        if (file.isFile && file.canRead()) {
            val tagLibBytes = runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    TagLib.getFrontCover(pfd.dup().detachFd())?.data?.takeIf { it.isNotEmpty() }
                }
            }.getOrNull()
            if (tagLibBytes != null) return tagLibBytes
        }

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(audioPath)
            retriever.embeddedPicture?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** 判断音频文件自身是否包含可读取的内嵌封面。 */
    fun hasEmbeddedPicture(audioPath: String): Boolean =
        readEmbeddedPictureBytes(audioPath) != null

    /** 判断路径是否为常见本地图片文件。 */
    fun isImagePath(path: String?): Boolean {
        if (path.isNullOrBlank() || !path.startsWith("/")) return false
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in setOf("jpg", "jpeg", "png", "webp", "bmp")
    }

    /** 判断本地歌曲是否已有内嵌封面或同目录本地封面图。 */
    fun hasLocalArtwork(audioPath: String): Boolean =
        hasEmbeddedPicture(audioPath) || findSidecarCoverFile(audioPath) != null
}

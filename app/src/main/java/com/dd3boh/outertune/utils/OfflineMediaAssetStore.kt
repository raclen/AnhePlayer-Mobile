package com.dd3boh.outertune.utils

import android.content.Context
import com.dd3boh.outertune.playback.DownloadedMetadataWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 应用私有离线媒体资源存储（不改动原始音频文件）：
 * - `filesDir/offline_covers/`：自动持久化联网匹配到的封面图，断网或系统清理缓存后仍可正常显示。
 * - `filesDir/offline_lyrics/`：自动持久化联网匹配到的歌词文本，避免重扫或重建数据库后丢失。
 */
object OfflineMediaAssetStore {
    private const val COVERS_DIR = "offline_covers"
    private const val LYRICS_DIR = "offline_lyrics"
    private val IMAGE_EXTENSIONS = listOf("jpg", "jpeg", "png", "webp")
    private val MANAGED_COVER_FILENAME_REGEX = Regex("^[0-9a-f]{64}\\.(jpg|png|webp)$")

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private fun coversDir(context: Context): File = File(context.filesDir, COVERS_DIR)

    private fun lyricsDir(context: Context): File = File(context.filesDir, LYRICS_DIR)

    /** 判断路径是否位于本应用私有离线封面目录。 */
    fun isManagedCoverPath(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val dirPath = coversDir(context).absolutePath.trimEnd(File.separatorChar) + File.separatorChar
        return path.startsWith(dirPath) && File(path).isFile
    }

    /** 无需 Context 的受管离线封面路径判断，适用于数据库合并与播放元数据同步事务。 */
    fun isManagedCoverPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        val parent = file.parentFile ?: return false
        val filesParent = parent.parentFile ?: return false
        return parent.name == COVERS_DIR &&
            filesParent.name == "files" &&
            MANAGED_COVER_FILENAME_REGEX.matches(file.name) &&
            file.isFile
    }

    /** 查找歌曲已持久化的离线封面文件（优先按本地路径键查找，再按歌曲 ID 键查找）。 */
    fun findCoverFile(context: Context, songId: String?, localPath: String?): File? =
        findCoverFileInDir(File(context.filesDir, COVERS_DIR), songId, localPath)

    internal fun findCoverFileInDir(dir: File, songId: String?, localPath: String?): File? {
        if (!dir.isDirectory) return null
        for (key in candidateKeys(songId, localPath)) {
            for (ext in IMAGE_EXTENSIONS) {
                val file = File(dir, "$key.$ext")
                if (file.isFile && file.canRead() && file.length() > 0L) {
                    return file
                }
            }
        }
        return null
    }

    fun findCoverFileByPath(context: Context, localPath: String?): File? =
        findCoverFile(context, songId = null, localPath = localPath)

    /** 下载在线封面并原子写入应用私有离线目录。 */
    suspend fun downloadAndSaveCover(
        context: Context,
        songId: String?,
        localPath: String?,
        coverUrl: String,
    ): File? = withContext(Dispatchers.IO) {
        if (!coverUrl.startsWith("http://") && !coverUrl.startsWith("https://")) return@withContext null
        val fetched = fetchCoverBytes(coverUrl) ?: return@withContext null
        saveCoverBytes(context, songId, localPath, fetched.first, fetched.second)
    }

    /** 将图片字节写入应用私有离线目录（同键旧扩展名自动清理）。 */
    fun saveCoverBytes(
        context: Context,
        songId: String?,
        localPath: String?,
        bytes: ByteArray,
        mimeType: String? = null,
    ): File? = saveCoverBytesToDir(coversDir(context), songId, localPath, bytes, mimeType)

    internal fun saveCoverBytesToDir(
        dir: File,
        songId: String?,
        localPath: String?,
        bytes: ByteArray,
        mimeType: String? = null,
    ): File? {
        if (bytes.isEmpty()) return null
        val detectedMime = DownloadedMetadataWriter.detectImageMimeType(bytes) ?: mimeType
        val ext = when (detectedMime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val keys = candidateKeys(songId, localPath)
        val primaryKey = keys.firstOrNull() ?: return null
        val saved = writeInPrivateDir(dir, "$primaryKey.$ext") { it.writeBytes(bytes) } ?: return null
        for (otherExt in IMAGE_EXTENSIONS) {
            if (otherExt != ext) runCatching { File(dir, "$primaryKey.$otherExt").delete() }
        }
        return saved
    }

    /** 持久化歌词到本地私有离线目录。 */
    fun saveLyrics(
        context: Context,
        songId: String?,
        localPath: String?,
        lyrics: String,
    ): File? = saveLyricsToDir(lyricsDir(context), songId, localPath, lyrics)

    internal fun saveLyricsToDir(
        dir: File,
        songId: String?,
        localPath: String?,
        lyrics: String,
    ): File? {
        if (lyrics.isBlank()) return null
        val primaryKey = candidateKeys(songId, localPath).firstOrNull() ?: return null
        return writeInPrivateDir(dir, "$primaryKey.lrc") { it.writeText(lyrics, Charsets.UTF_8) }
    }

    /** 读取应用私有离线目录保存的歌词。 */
    fun readLyrics(context: Context, songId: String?, localPath: String?): String? =
        readLyricsFromDir(File(context.filesDir, LYRICS_DIR), songId, localPath)

    internal fun readLyricsFromDir(dir: File, songId: String?, localPath: String?): String? {
        if (!dir.isDirectory) return null
        for (key in candidateKeys(songId, localPath)) {
            val file = File(dir, "$key.lrc")
            if (file.isFile && file.canRead() && file.length() > 0L) {
                val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                if (!text.isNullOrBlank()) return text
            }
        }
        return null
    }

    fun deleteLyrics(context: Context, songId: String?, localPath: String?) {
        deleteLyricsFromDir(File(context.filesDir, LYRICS_DIR), songId, localPath)
    }

    internal fun deleteLyricsFromDir(dir: File, songId: String?, localPath: String?) {
        if (!dir.isDirectory) return
        for (key in candidateKeys(songId, localPath)) {
            File(dir, "$key.lrc").delete()
        }
    }

    fun deleteCover(context: Context, songId: String?, localPath: String?) {
        deleteCoverFromDir(File(context.filesDir, COVERS_DIR), songId, localPath)
    }

    internal fun deleteCoverFromDir(dir: File, songId: String?, localPath: String?) {
        if (!dir.isDirectory) return
        for (key in candidateKeys(songId, localPath)) {
            for (ext in IMAGE_EXTENSIONS) {
                File(dir, "$key.$ext").delete()
            }
        }
    }

    internal fun fetchCoverBytes(coverUrl: String): Pair<ByteArray, String>? = runCatching {
        val builder = Request.Builder()
            .url(coverUrl)
            .header("User-Agent", DownloadedMetadataWriter.USER_AGENT)
            .header("Accept", "image/*,*/*")
        DownloadedMetadataWriter.refererForCoverUrl(coverUrl)?.let { builder.header("Referer", it) }
        httpClient.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val bytes = response.body.bytes()
            if (bytes.isEmpty()) return@use null
            val headerMime = response.header("Content-Type")
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase()
                ?.takeIf { it.startsWith("image/") }
            val mimeType = DownloadedMetadataWriter.detectImageMimeType(bytes) ?: headerMime ?: return@use null
            bytes to mimeType
        }
    }.getOrNull()

    private inline fun writeInPrivateDir(dir: File, name: String, write: (File) -> Unit): File? {
        return try {
            if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) return null
            val target = File(dir, name)
            val temp = File.createTempFile(".offline-", ".tmp", dir)
            try {
                // 不先删除旧文件，也不在替换失败时覆盖它。Android 的同目录重命名可原子替换。
                write(temp)
                target.takeIf { temp.renameTo(it) }
            } finally {
                runCatching { temp.delete() }
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun candidateKeys(songId: String?, localPath: String?): List<String> = buildList {
        localPath?.takeIf { it.isNotBlank() }?.let { add(sha256("path:$it")) }
        songId?.takeIf { it.isNotBlank() }?.let { add(sha256("id:$it")) }
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

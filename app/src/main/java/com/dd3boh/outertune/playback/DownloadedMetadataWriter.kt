package com.dd3boh.outertune.playback

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.Log
import com.dd3boh.outertune.constants.AutoMatchLyricsKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.lyrics.LrcLibLyricsProvider
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.SourceResolver
import com.dd3boh.outertune.source.lx.LxLyricMatcher
import com.dd3boh.outertune.source.lx.LxMetadataClient
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class DownloadMetadataWarning {
    TAGS, COVER, TAGS_AND_COVER, PREPARATION;

    internal companion object {
        fun fromWriteResults(tagsWritten: Boolean, coverWrittenOrNotAvailable: Boolean): DownloadMetadataWarning? = when {
            !tagsWritten && !coverWrittenOrNotAvailable -> TAGS_AND_COVER
            !tagsWritten -> TAGS
            !coverWrittenOrNotAvailable -> COVER
            else -> null
        }
    }
}

/** 将下载歌曲的封面和歌词写入音频文件，失败时不影响已下载文件。 */
@Singleton
class DownloadedMetadataWriter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MusicDatabase,
) {
    private val httpClient = OkHttpClient()

    /** 直接写入本地暂存文件（推荐路径：写入完成后再提交到 MediaStore / SAF）。 */
    suspend fun write(file: File, song: MediaMetadata): DownloadMetadataWarning? = withContext(Dispatchers.IO) {
        val (cover, lyrics) = fetchCoverAndLyrics(song)
        currentCoroutineContext().ensureActive()
        // 每次独立打开暂存文件；dup 虽有独立描述符，却与原描述符共享读写偏移。
        fun openFd() = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE).detachFd()
        val tagsWritten = attemptWrite("文本标签") {
            val propertyMap = TagLib.getMetadata(openFd(), readPictures = false)?.propertyMap ?: HashMap()
            propertyMap["TITLE"] = arrayOf(song.title)
            song.artists.joinToString(" / ") { it.name }
                .takeIf(String::isNotBlank)
                ?.let { propertyMap["ARTIST"] = arrayOf(it) }
            song.album?.title
                ?.takeIf(String::isNotBlank)
                ?.let { propertyMap["ALBUM"] = arrayOf(it) }
            lyrics?.let { propertyMap["LYRICS"] = arrayOf(it) }
            TagLib.savePropertyMap(openFd(), propertyMap)
        }
        val coverWritten = cover == null || attemptWrite("封面") { TagLib.savePictures(openFd(), arrayOf(cover)) }
        DownloadMetadataWarning.fromWriteResults(tagsWritten, coverWritten)
    }

    private suspend fun fetchCoverAndLyrics(song: MediaMetadata): Pair<Picture?, String?> = coroutineScope {
        val coverDeferred = async { optionalAsset { fetchCover(song) } }
        val lyricsDeferred = async { optionalAsset { fetchLyrics(song) } }
        coverDeferred.await() to lyricsDeferred.await()
    }

    private suspend fun <T> optionalAsset(fetch: suspend () -> T?): T? = try {
        fetch()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w(TAG, "补全下载附加资源失败：${error.javaClass.simpleName}")
        null
    }

    private fun attemptWrite(part: String, write: () -> Boolean): Boolean = try {
        write().also { if (!it) Log.w(TAG, "写入${part}返回失败") }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w(TAG, "写入${part}失败：${error.javaClass.simpleName}")
        false
    } catch (error: LinkageError) {
        Log.w(TAG, "写入${part}失败：${error.javaClass.simpleName}")
        false
    }

    private suspend fun fetchCover(song: MediaMetadata): Picture? {
        val musicInfo = song.sourceData
            ?.let { runCatching { lxJson.decodeFromString<LxMusicInfo>(it) }.getOrNull() }
        val coverUrls = buildList {
            // 洛雪音源提供的封面优先
            if (song.source != null) {
                runCatching { LxSourceRuntime.resolvePic(song) }.getOrNull()?.let(::add)
            }
            song.thumbnailUrl?.takeIf { it.startsWith("http") }?.let(::add)
            musicInfo?.let { runCatching { LxSearchClient.loadCover(it) }.getOrNull() }?.let(::add)
            if (song.source != null) {
                runCatching { LxMetadataClient.fetchCover(song) }.getOrNull()?.let(::add)
            }
        }.distinct()
        for (coverUrl in coverUrls) {
            fetchCover(coverUrl)?.let { return it }
        }
        return null
    }

    private fun fetchCover(coverUrl: String): Picture? = runCatching {
        val builder = Request.Builder()
            .url(coverUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "image/*,*/*")
        refererForCoverUrl(coverUrl)?.let { builder.header("Referer", it) }
        val request = builder.build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val bytes = response.body.bytes()
            if (bytes.isEmpty()) return@use null
            val headerMime = response.header("Content-Type")
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.startsWith("image/") }
            val mimeType = detectImageMimeType(bytes) ?: headerMime ?: return@use null
            Picture(
                data = bytes,
                description = "Front Cover",
                pictureType = "Front Cover",
                mimeType = mimeType,
            )
        }
    }.getOrNull()

    private suspend fun fetchLyrics(song: MediaMetadata): String? {
        fun String?.validLyrics() = this?.takeUnless {
            it.isBlank() || it == LyricsEntity.LYRICS_NOT_FOUND
        }

        // 先查数据库已缓存的有效歌词，避免重复请求；命中后直接复用
        val dbLyrics = database.lyrics(song.id).first()?.lyrics.validLyrics()

        // 洛雪音源脚本与公开平台接口优先（SourceResolver 内部先试脚本再回退平台公开接口）
        if (song.source != null) {
            val resolved = try {
                SourceResolver.resolveLyric(song)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                null
            }.validLyrics()
            if (resolved != null) {
                if (dbLyrics == null) {
                    runCatching { database.query { upsert(LyricsEntity(song.id, resolved)) } }
                }
                return resolved
            }
        }

        if (dbLyrics != null) return dbLyrics

        // 跨平台自动匹配歌词（按开关启用，与播放页逻辑一致）
        if (context.dataStore.get(AutoMatchLyricsKey, true)) {
            val matched = try {
                LxLyricMatcher.matchLyric(song)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                null
            }.validLyrics()
            if (matched != null) {
                runCatching { database.query { upsert(LyricsEntity(song.id, matched)) } }
                return matched
            }
        }

        // 兜底查询 LrcLib（只读不写 LYRICS_NOT_FOUND，避免后续播放被误缓存挡住重试）
        if (LrcLibLyricsProvider.isEnabled(context)) {
            val artist = song.artists.joinToString { it.name }
            val fallback = LrcLibLyricsProvider.getLyrics(song.id, song.title, artist, song.duration)
                .getOrNull()
                .validLyrics()
            if (fallback != null) {
                runCatching { database.query { upsert(LyricsEntity(song.id, fallback)) } }
                return fallback
            }
        }
        return null
    }

    internal companion object {
        const val TAG = "DownloadedMetadata"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        fun refererForCoverUrl(url: String): String? {
            val host = runCatching { URI(url).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return null
            return when {
                host.endsWith("gtimg.cn") || host.endsWith("qq.com") -> "https://y.qq.com/"
                host.endsWith("kuwo.cn") -> "https://www.kuwo.cn/"
                host.endsWith("126.net") || host.endsWith("163.com") -> "https://music.163.com/"
                host.endsWith("kugou.com") -> "https://www.kugou.com/"
                else -> null
            }
        }

        fun detectImageMimeType(bytes: ByteArray): String? = when {
            bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
                bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte() -> "image/png"
            bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "image/jpeg"
            bytes.size >= 12 &&
                bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
                bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
                bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() &&
                bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte() -> "image/webp"
            bytes.size >= 6 &&
                bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() &&
                bytes[2] == 0x46.toByte() && bytes[3] == 0x38.toByte() -> "image/gif"
            else -> null
        }
    }
}

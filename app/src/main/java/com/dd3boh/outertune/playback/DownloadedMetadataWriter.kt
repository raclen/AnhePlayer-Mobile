package com.dd3boh.outertune.playback

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.Log
import com.dd3boh.outertune.constants.AutoMatchLyricsKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.lyrics.LrcLibLyricsProvider
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.playback.downloadManager.StagedDownload
import com.dd3boh.outertune.source.SourceResolver
import com.dd3boh.outertune.source.lx.LxLyricMatcher
import com.dd3boh.outertune.source.lx.LxMetadataClient
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.source.lx.LxTrackMatcher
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class DownloadMetadataWarning {
    TAGS, COVER, TAGS_AND_COVER, PREPARATION, COVER_NOT_FOUND, TAGS_AND_COVER_NOT_FOUND;

    internal companion object {
        fun fromWriteResults(
            tagsWritten: Boolean,
            coverWritten: Boolean,
            coverAvailable: Boolean = true,
        ): DownloadMetadataWarning? = when {
            !coverWritten && !coverAvailable && !tagsWritten -> TAGS_AND_COVER_NOT_FOUND
            !coverWritten && !coverAvailable -> COVER_NOT_FOUND
            !tagsWritten && !coverWritten -> TAGS_AND_COVER
            !tagsWritten -> TAGS
            !coverWritten -> COVER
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
    private val httpClient = OkHttpClient.Builder()
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    /** 每项写入独立副本；失败项回退，成功项保留，原始音频始终不变。 */
    internal suspend fun write(file: File, song: MediaMetadata): StagedDownload = withContext(Dispatchers.IO) {
        val (cover, lyrics) = fetchCoverAndLyrics(song)
        currentCoroutineContext().ensureActive()
        // 每次独立打开暂存文件；dup 虽有独立描述符，却与原描述符共享读写偏移。
        fun openFd(target: File) = ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_WRITE).detachFd()
        stageDownloadMetadataParts(
            original = file,
            coverAvailable = cover != null,
            hasEmbeddedCover = { target ->
                attemptWrite("读取已有封面") {
                    TagLib.getPictures(openFd(target)).any {
                        it.pictureType == "Front Cover" && detectImageMimeType(it.data) != null
                    }
                }
            },
            writeTags = { target ->
                attemptWrite("文本标签") {
                    // 读取失败时不以空标签表覆盖原文件。
                    val propertyMap = TagLib.getMetadata(openFd(target), readPictures = false)?.propertyMap
                        ?: return@attemptWrite false
                    populateDownloadTags(propertyMap, song, lyrics)
                    TagLib.savePropertyMap(openFd(target), propertyMap)
                }
            },
            writeCover = { target ->
                attemptWrite("封面") {
                    val picture = cover ?: return@attemptWrite false
                    val pictures = mergeDownloadCover(TagLib.getPictures(openFd(target)), picture)
                    TagLib.savePictures(openFd(target), pictures) &&
                        containsDownloadCover(TagLib.getPictures(openFd(target)), picture)
                }
            },
        )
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
        return resolveDownloadCover(
            coverSources = listOf(
                { song.thumbnailUrl },
                { musicInfo?.meta?.picUrl },
                { if (song.source != null) LxSourceRuntime.resolvePic(song) else null },
                { musicInfo?.let { LxSearchClient.loadCover(it) } },
                // 缓存地址已实际尝试过，必须允许按原 RID / ID 重新查询，而不是重复返回失效地址。
                { if (song.source != null) LxMetadataClient.fetchCover(song, useCachedCover = false) else null },
            ),
            loadCover = { fetchCover(it) },
            // 不更换歌曲或下载音源，只从其它平台补充同曲封面。
            matchCover = { load -> LxTrackMatcher.matchCoverAsset(song, load) },
        )
    }

    private suspend fun fetchCover(coverUrl: String): Picture? {
        val builder = Request.Builder()
            .url(coverUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "image/*,*/*")
        refererForCoverUrl(coverUrl)?.let { builder.header("Referer", it) }
        return suspendCancellableCoroutine { continuation ->
            val call = httpClient.newCall(builder.build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val picture = response.use(::readCoverResponse)
                        if (continuation.isActive) continuation.resume(picture)
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
        }
    }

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
        private const val MAX_COVER_BYTES = 10L * 1024 * 1024
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        fun readCoverResponse(response: Response): Picture? {
            if (!response.isSuccessful || response.body.contentLength() > MAX_COVER_BYTES) return null
            val source = response.body.source()
            source.request(MAX_COVER_BYTES + 1)
            if (source.buffer.size > MAX_COVER_BYTES) return null
            val bytes = source.buffer.readByteArray()
            // 不相信 Content-Type，防止错误页伪装成图片并阻止跨平台兜底。
            val mimeType = detectImageMimeType(bytes) ?: return null
            return Picture(bytes, "Front Cover", "Front Cover", mimeType)
        }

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

internal fun mergeDownloadCover(existing: Array<Picture>, cover: Picture): Array<Picture> =
    (existing.filter { it.pictureType != "Front Cover" } + cover).toTypedArray()

/** 回读真正的内嵌图片，不能把 TagLib 的 save 返回值当作 APIC / PICTURE 已存在。 */
internal fun containsDownloadCover(pictures: Array<Picture>, cover: Picture): Boolean = pictures.any {
    it.pictureType == "Front Cover" && it.mimeType.equals(cover.mimeType, ignoreCase = true) &&
        it.data.contentEquals(cover.data)
}

/** 仅覆盖有值的下载标签，保留原文件其它标签及已有内嵌歌词。 */
internal fun populateDownloadTags(
    propertyMap: HashMap<String, Array<String>>,
    song: MediaMetadata,
    lyrics: String?,
) {
    propertyMap["TITLE"] = arrayOf(song.title)
    song.artists.map { it.name.trim() }.filter(String::isNotBlank)
        .takeIf { it.isNotEmpty() }
        ?.let { propertyMap["ARTIST"] = arrayOf(it.joinToString(" / ")) }
    song.album?.title?.takeIf(String::isNotBlank)?.let { propertyMap["ALBUM"] = arrayOf(it) }
    song.genre?.map { it.title.trim() }?.filter(String::isNotBlank)
        ?.takeIf { it.isNotEmpty() }?.let { propertyMap["GENRE"] = it.toTypedArray() }
    song.getDateString()?.let { propertyMap["DATE"] = arrayOf(it) }
    song.trackNumber?.takeIf { it > 0 }?.let { propertyMap["TRACKNUMBER"] = arrayOf(it.toString()) }
    song.discNumber?.takeIf { it > 0 }?.let { propertyMap["DISCNUMBER"] = arrayOf(it.toString()) }
    lyrics?.takeIf { it.isNotBlank() && it != LyricsEntity.LYRICS_NOT_FOUND }
        ?.let { propertyMap["LYRICS"] = arrayOf(it) }
}

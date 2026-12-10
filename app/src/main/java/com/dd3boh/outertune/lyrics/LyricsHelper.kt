package com.dd3boh.outertune.lyrics

import android.content.Context
import android.util.LruCache
import com.dd3boh.outertune.constants.AutoMatchLyricsKey
import com.dd3boh.outertune.constants.LyricSourcePrefKey
import com.dd3boh.outertune.constants.LyricTrimKey
import com.dd3boh.outertune.constants.MultilineLrcKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.SourceResolver
import com.dd3boh.outertune.source.lx.LxLyricMatcher
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.OfflineMediaAssetStore
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.reportException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import org.akanework.gramophone.logic.utils.LrcUtils
import org.akanework.gramophone.logic.utils.SemanticLyrics
import org.akanework.gramophone.logic.utils.parseLrc
import java.util.Collections
import javax.inject.Inject

class LyricsHelper @Inject constructor(
    @ApplicationContext private val context: Context,
    val database: MusicDatabase
) {
    // 在线歌词按真实来源路由；开启自动匹配时按歌名+歌手跨中文平台兜底，最后再回退 LrcLib。
    private val lyricsProviders = listOf(LrcLibLyricsProvider)
    private val cache = LruCache<String, List<LyricsResult>>(MAX_CACHE_SIZE)
    private val negativeCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(NEGATIVE_CACHE_SIZE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
                size > NEGATIVE_CACHE_SIZE
        }
    )

    /**
     * 获取歌曲歌词。
     *
     * 内嵌歌词始终优先；不存在内嵌歌词时，再根据本地歌词偏好决定同目录歌词、数据库缓存和在线源的顺序。
     *
     * @param mediaMetadata 待获取歌词的歌曲
     */
    suspend fun getLyrics(mediaMetadata: MediaMetadata): SemanticLyrics? =
        getLyricsWithSource(mediaMetadata).lyrics

    /** 清除指定歌曲的内存负缓存（供歌词菜单点击刷新时强制重新联网获取）。 */
    fun clearNegativeCache(mediaId: String) {
        synchronized(negativeCache) {
            negativeCache.keys.removeAll { it.startsWith("$mediaId|") }
        }
    }

    /**
     * 与 [getLyrics] 相同，额外返回歌词来源，供播放页显示来源标签。
     */
    suspend fun getLyricsWithSource(mediaMetadata: MediaMetadata): LoadedLyrics {
        val trim = context.dataStore.get(LyricTrimKey, defaultValue = false)
        val multiline = context.dataStore.get(MultilineLrcKey, defaultValue = true)
        val prefLocal = context.dataStore.get(LyricSourcePrefKey, true)
        val autoMatch = context.dataStore.get(AutoMatchLyricsKey, true)

        val parserOptions = LrcUtils.LrcParserOptions(trim, multiline, "Unable to parse lyrics")
        getEmbeddedLyrics(mediaMetadata, parserOptions)?.let {
            return LoadedLyrics(it, LyricsSource.EMBEDDED)
        }

        val cached = cache.get(mediaMetadata.id)?.firstOrNull()
        if (cached != null) {
            return LoadedLyrics(parseLrc(cached.lyrics, trim, multiline), LyricsSource.ONLINE)
        }
        val dbLyrics = LyricsCachePolicy.usable(mediaMetadata.source, database.lyrics(mediaMetadata.id).first()?.lyrics)
            ?: OfflineMediaAssetStore.readLyrics(context, mediaMetadata.id, mediaMetadata.localPath)?.also { offlineText ->
                runCatching {
                    database.query { upsert(LyricsEntity(id = mediaMetadata.id, lyrics = offlineText)) }
                }
            }
        if (dbLyrics != null && !prefLocal) {
            return LoadedLyrics(parseLrc(dbLyrics, trim, multiline), LyricsSource.ONLINE)
        }

        val localLyrics: SemanticLyrics? =
            getLocalLyrics(mediaMetadata, parserOptions)
        val remoteLyrics: String?

        // fallback to secondary provider when primary is unavailable
        if (prefLocal) {
            if (localLyrics != null) {
                return LoadedLyrics(localLyrics, LyricsSource.LOCAL)
            }
            if (dbLyrics != null) {
                return LoadedLyrics(parseLrc(dbLyrics, trim, multiline), LyricsSource.ONLINE)
            }

            remoteLyrics = fetchRemoteIfNotRecentlyMissed(mediaMetadata, autoMatch)
            if (remoteLyrics != null) {
                persistLyrics(mediaMetadata, remoteLyrics)
                return LoadedLyrics(parseLrc(remoteLyrics, trim, multiline), LyricsSource.ONLINE)
            }
        } else {
            remoteLyrics = fetchRemoteIfNotRecentlyMissed(mediaMetadata, autoMatch)
            if (remoteLyrics != null) {
                persistLyrics(mediaMetadata, remoteLyrics)
                return LoadedLyrics(parseLrc(remoteLyrics, trim, multiline), LyricsSource.ONLINE)
            } else if (localLyrics != null) {
                return LoadedLyrics(localLyrics, LyricsSource.LOCAL)
            }
        }

        return LoadedLyrics(null, null)
    }

    private suspend fun persistLyrics(mediaMetadata: MediaMetadata, lyrics: String) {
        clearNegativeCache(mediaMetadata.id)
        OfflineMediaAssetStore.saveLyrics(context, mediaMetadata.id, mediaMetadata.localPath, lyrics)
        database.query {
            upsert(
                LyricsEntity(
                    id = mediaMetadata.id,
                    lyrics = lyrics,
                )
            )
        }
    }

    private suspend fun fetchRemoteIfNotRecentlyMissed(
        mediaMetadata: MediaMetadata,
        autoMatch: Boolean,
    ): String? {
        val negKey = "${mediaMetadata.id}|$autoMatch"
        val now = System.currentTimeMillis()
        val missedAt = synchronized(negativeCache) { negativeCache[negKey] }
        if (missedAt != null && now - missedAt < NEGATIVE_CACHE_TTL_MS) {
            return null
        }

        val fetched = getRemoteLyrics(mediaMetadata, autoMatch)
        if (fetched != null) {
            clearNegativeCache(mediaMetadata.id)
            return fetched
        }
        synchronized(negativeCache) {
            negativeCache[negKey] = System.currentTimeMillis()
        }
        return null
    }

    /**
     * Lookup lyrics from remote providers
     */
    private suspend fun getRemoteLyrics(mediaMetadata: MediaMetadata, autoMatch: Boolean): String? {
        // 概念版和洛雪各自解析，不把账号歌曲参数传给脚本。
        if (mediaMetadata.source != null) {
            runCatching { SourceResolver.resolveLyric(mediaMetadata) }
                .onFailure {
                    if (it is CancellationException) throw it
                    // 歌词失败会回退到其他歌词源，仅记 debug 级便于排查，不挤占错误日志额度。
                    AppLogManager.d("LyricsHelper", "原平台歌词解析失败，尝试兜底：${it.message ?: "未知原因"}")
                }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }
        if (autoMatch) {
            runCatching { LxLyricMatcher.matchLyric(mediaMetadata) }
                .onFailure {
                    if (it is CancellationException) throw it
                    AppLogManager.d("LyricsHelper", "跨平台自动匹配歌词失败：${it.message ?: "未知原因"}")
                }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }
        lyricsProviders.forEach { provider ->
            if (provider.isEnabled(context)) {
                provider.getLyrics(
                    mediaMetadata.id,
                    mediaMetadata.title,
                    mediaMetadata.artists.joinToString { it.name },
                    mediaMetadata.duration
                ).onSuccess { lyrics ->
                    if (lyrics.isNotBlank()) return lyrics
                }.onFailure {
                    reportException(it)
                }
            }
        }
        return null
    }

    /**
     * Lookup lyrics from local disk (.lrc) file
     */
    private fun getLocalLyrics(
        mediaMetadata: MediaMetadata,
        parserOptions: LrcUtils.LrcParserOptions
    ): SemanticLyrics? {
        if (LocalLyricsProvider.isEnabled(context) && mediaMetadata.localPath != null) {
            return LocalLyricsProvider.getLyricsNew(
                mediaMetadata.localPath,
                parserOptions
            )
        }

        return null
    }

    private fun getEmbeddedLyrics(
        mediaMetadata: MediaMetadata,
        parserOptions: LrcUtils.LrcParserOptions
    ): SemanticLyrics? {
        return mediaMetadata.localPath?.let { path ->
            LocalLyricsProvider.getEmbeddedLyrics(path, parserOptions)
        }
    }

    suspend fun getAllLyrics(
        mediaId: String,
        songTitle: String,
        songArtists: String,
        duration: Int,
        callback: (LyricsResult) -> Unit,
    ) {
        val cacheKey = "search:$songArtists-$songTitle".replace(" ", "")
        cache.get(cacheKey)?.let { results ->
            results.forEach {
                callback(it)
            }
            return
        }
        val allResult = Collections.synchronizedList(mutableListOf<LyricsResult>())
        coroutineScope {
            val cnJob = async {
                runCatching {
                    LxLyricMatcher.searchAllLyrics(songTitle, songArtists, duration) { result ->
                        allResult += result
                        callback(result)
                    }
                }.onFailure {
                    if (it is CancellationException) throw it
                }
            }
            val providerJobs = lyricsProviders.map { provider ->
                async {
                    if (provider.isEnabled(context)) {
                        runCatching {
                            provider.getAllLyrics(mediaId, songTitle, songArtists, duration) { lyrics ->
                                val result = LyricsResult(provider.name, lyrics)
                                allResult += result
                                callback(result)
                            }
                        }.onFailure {
                            if (it is CancellationException) throw it
                        }
                    }
                }
            }
            cnJob.await()
            providerJobs.awaitAll()
        }
        if (allResult.isNotEmpty()) {
            cache.put(cacheKey, allResult.toList())
        }
    }

    companion object {
        private const val MAX_CACHE_SIZE = 10
        private const val NEGATIVE_CACHE_SIZE = 64
        private const val NEGATIVE_CACHE_TTL_MS = 5 * 60 * 1000L
    }
}

data class LyricsResult(
    val providerName: String,
    val lyrics: String,
)

/** 歌词来源，仅用于界面展示。 */
enum class LyricsSource {
    EMBEDDED, LOCAL, ONLINE
}

data class LoadedLyrics(
    val lyrics: SemanticLyrics?,
    val source: LyricsSource?,
)

/**
 * 播放页当前歌词。[mediaId] 用于识别歌词归属，避免切歌瞬间显示上一首的歌词。
 * [lyrics] 为 null 表示未找到歌词。
 */
data class PlayerLyrics(
    val mediaId: String,
    val lyrics: SemanticLyrics?,
    val source: LyricsSource?,
)

package com.dd3boh.outertune.playback

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxSameTrackLookup
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.source.lx.LxSourceRuntime.AutomaticDownloadSource
import com.dd3boh.outertune.source.lx.LxSourceRuntime.ResolvedAudio
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 单次自动下载固定偏好和脚本。匹配曲只供取址与续址，不替换原曲、下载 ID 或标签。 */
internal class AutomaticDownloadPlan(
    private val original: MediaMetadata,
    private val source: AutomaticDownloadSource,
    preference: String,
    allowCrossPlatform: Boolean,
    private val searchSongs: suspend (String, LxSearchSource) -> List<LxMusicInfo> = { query, platform ->
        LxSearchClient.search(query, platform).getOrThrow()
    },
) {
    private val platforms = LxSearchSource.entries.filter {
        allowCrossPlatform && preference == "320k" && it.sourceId != original.source &&
            source.qualitiesFor(it.sourceId)?.contains("320k") != false
    }
    private val originalQualities = automaticDownloadQualities(source.qualitiesFor(original.source), preference).let { order ->
        val catalog = explicitDownloadQualities(original)
        if (catalog == null) order else order.filter { it in catalog }
    }
    val qualities = if (platforms.isEmpty()) originalQualities else (listOf("320k") + originalQualities).distinct()

    private enum class Lookup { ORIGINAL_FIRST, SEARCH_NEXT, FINISHED }
    private var lookup = when {
        platforms.isEmpty() -> Lookup.FINISHED
        "320k" !in originalQualities -> Lookup.SEARCH_NEXT
        else -> Lookup.ORIGINAL_FIRST
    }
    private var matched: MediaMetadata? = null
    val matchedPlatform: String? get() = matched?.source

    /** 原取址失败或文件不可用时，先给同曲 320k 一次机会，不消耗下一档。 */
    fun scheduleMatch(quality: String?): Boolean {
        if (quality != "320k" || lookup != Lookup.ORIGINAL_FIRST) return false
        lookup = Lookup.SEARCH_NEXT
        return true
    }

    suspend fun resolve(quality: String): ResolvedAudio {
        if (quality != "320k") return source.resolve(original, quality)
        matched?.let { return checkNotNull(resolveCandidate(it)) { "匹配歌曲的 320k 下载地址已不可用" } }
        val audio = if (lookup != Lookup.SEARCH_NEXT) source.resolve(original, quality) else null
        if (audio != null && (lookup == Lookup.FINISHED || (audio.reportedQuality ?: audio.quality) != "128k")) {
            return audio
        }

        // 仅返回低档时先保留地址；找不到同曲仍可使用，不反复搜索或重新请求原地址。
        lookup = Lookup.FINISHED
        val result = LxSameTrackLookup(
            original = original, searchSongs = searchSongs, sources = platforms,
            searchTimeoutMs = 4_000L, resolveTimeoutMs = 4_000L, totalTimeoutMs = 15_000L,
        ) { song -> resolveCandidate(song)?.let { song to it } }.next()
        currentCoroutineContext().ensureActive()
        if (result == null) return checkNotNull(audio) { "未找到可下载的同曲 320k 音源" }
        matched = result.first
        return result.second
    }

    private suspend fun resolveCandidate(song: MediaMetadata): ResolvedAudio? {
        if (explicitDownloadQualities(song)?.contains("320k") == false) return null
        return source.resolve(song, "320k").takeIf {
            it.quality == "320k" && (it.reportedQuality == null || it.reportedQuality == "320k") &&
                it.url.toHttpUrlOrNull() != null
        }
    }
}

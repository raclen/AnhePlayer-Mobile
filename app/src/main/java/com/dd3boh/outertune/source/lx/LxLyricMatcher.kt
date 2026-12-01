package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.lyrics.LyricsResult
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.utils.AppLogManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 跨平台歌词自动匹配与中文平台搜词工具（对齐 PC 端自动匹配歌词逻辑）。
 *
 * - 全部使用各平台免登录公开搜索与歌词接口（不触碰酷狗概念版账号凭据）；
 * - 仅返回歌词文本，不修改歌曲本身的 `source` / `sourceId` / `sourceData`。
 */
object LxLyricMatcher {
    private val matcher by lazy {
        LxLyricMatcherClient(
            searchSongs = { query, source ->
                LxSearchClient.search(query, source).getOrDefault(emptyList())
            },
            fetchSongLyric = { info -> LxMetadataClient.fetchLyrics(info) },
        )
    }

    /** 为缺失原平台歌词的歌曲跨平台自动匹配最合适歌词。 */
    suspend fun matchLyric(song: MediaMetadata): String? = matcher.matchLyric(song)

    /** 并发搜索 QQ / 网易云 / 酷狗 / 酷我歌词，供手动「搜索歌词」弹窗展示。 */
    suspend fun searchAllLyrics(
        title: String,
        artist: String,
        durationSeconds: Int,
        callback: suspend (LyricsResult) -> Unit,
    ) = matcher.searchAllLyrics(title, artist, durationSeconds, callback)
}

internal class LxLyricMatcherClient(
    private val sources: List<LxSearchSource> = DEFAULT_SOURCES,
    private val searchSongs: suspend (String, LxSearchSource) -> List<LxMusicInfo>,
    private val fetchSongLyric: suspend (LxMusicInfo) -> String?,
) {
    suspend fun matchLyric(song: MediaMetadata): String? {
        val cleanTitle = song.title.trim()
        if (cleanTitle.isBlank()) return null

        val rawArtist = song.artists.joinToString(" ") { it.name }
        val cleanArtist = sanitizeArtist(rawArtist)
        val query = buildQuery(cleanTitle, cleanArtist)
        // 原平台已由 SourceResolver 尝试过；酷狗概念版同时跳过公开酷狗避免重复请求与混淆。
        val excludedSource = when {
            SourceCapabilities.isConcept(song.source) -> LxSearchSource.KUGOU.sourceId
            else -> song.source
        }

        return withTimeoutOrNull(TOTAL_MATCH_TIMEOUT_MS) {
            for (source in sources) {
                if (source.sourceId == excludedSource) continue
                val matched = withTimeoutOrNull(PER_SOURCE_TIMEOUT_MS) {
                    matchInSource(
                        source = source,
                        query = query,
                        targetTitle = cleanTitle,
                        targetArtist = cleanArtist,
                        targetDurationSec = song.duration,
                    )
                }
                if (!matched.isNullOrBlank()) {
                    AppLogManager.d(TAG, "自动匹配歌词命中：${source.displayName}")
                    return@withTimeoutOrNull matched
                }
            }
            null
        }
    }

    suspend fun searchAllLyrics(
        title: String,
        artist: String,
        durationSeconds: Int,
        callback: suspend (LyricsResult) -> Unit,
    ) {
        val cleanTitle = title.trim()
        val cleanArtist = sanitizeArtist(artist)
        val query = buildQuery(cleanTitle, cleanArtist)
        if (query.isBlank()) return

        coroutineScope {
            sources.map { source ->
                async {
                    val items = withTimeoutOrNull(MANUAL_SEARCH_TIMEOUT_MS) {
                        runCatching { searchSongs(query, source) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                    if (items.isEmpty()) return@async

                    val ranked = rankCandidates(
                        items = items,
                        targetTitle = cleanTitle,
                        targetArtist = cleanArtist,
                        targetDurationSec = durationSeconds,
                        strict = false,
                    ).take(MANUAL_MAX_PER_SOURCE)

                    for (candidate in ranked) {
                        val lyrics = withTimeoutOrNull(MANUAL_SEARCH_TIMEOUT_MS) {
                            runCatching { fetchSongLyric(candidate) }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrNull()
                        }?.takeIf { it.isNotBlank() } ?: continue

                        val label = buildString {
                            append(source.displayName)
                            append(" · ")
                            append(candidate.name)
                            if (candidate.singer.isNotBlank()) {
                                append(" - ")
                                append(candidate.singer)
                            }
                        }
                        callback(LyricsResult(label, lyrics))
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun matchInSource(
        source: LxSearchSource,
        query: String,
        targetTitle: String,
        targetArtist: String,
        targetDurationSec: Int,
    ): String? {
        val items = runCatching { searchSongs(query, source) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault(emptyList())
        if (items.isEmpty()) return null

        val ranked = rankCandidates(
            items = items,
            targetTitle = targetTitle,
            targetArtist = targetArtist,
            targetDurationSec = targetDurationSec,
            strict = true,
        ).take(AUTO_MAX_CANDIDATES_PER_SOURCE)

        for (candidate in ranked) {
            val lyrics = runCatching { fetchSongLyric(candidate) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
            if (lyrics != null) return lyrics
        }
        return null
    }

    internal fun rankCandidates(
        items: List<LxMusicInfo>,
        targetTitle: String,
        targetArtist: String,
        targetDurationSec: Int,
        strict: Boolean,
    ): List<LxMusicInfo> {
        val scored = items.mapIndexedNotNull { index, item ->
            val score = scoreCandidate(targetTitle, targetArtist, targetDurationSec, item)
            if (strict && (score == null || score < MIN_ACCEPT_SCORE)) {
                null
            } else {
                Triple(item, score ?: (0 - index), index)
            }
        }
        return scored
            .sortedWith(compareByDescending<Triple<LxMusicInfo, Int, Int>> { it.second }.thenBy { it.third })
            .map { it.first }
    }

    internal fun scoreCandidate(
        targetTitle: String,
        targetArtist: String,
        targetDurationSec: Int,
        candidate: LxMusicInfo,
    ): Int? {
        val normTargetTitle = normalize(targetTitle)
        val normCandidateTitle = normalize(candidate.name)
        if (normTargetTitle.isBlank() || normCandidateTitle.isBlank()) return null

        val baseTargetTitle = stripBrackets(normTargetTitle)
        val baseCandidateTitle = stripBrackets(normCandidateTitle)

        var score = when {
            normTargetTitle == normCandidateTitle -> 100
            baseTargetTitle.isNotBlank() && baseTargetTitle == baseCandidateTitle -> 75
            containsMeaningfully(normCandidateTitle, normTargetTitle) -> 45
            baseTargetTitle.isNotBlank() && baseCandidateTitle.isNotBlank() &&
                containsMeaningfully(baseCandidateTitle, baseTargetTitle) -> 35
            else -> return null
        }

        // 若原歌名不是伴奏/DJ/Live 等变体而候选是，适当降权，避免误配纯伴奏
        if (!hasVariantKeyword(normTargetTitle) && hasVariantKeyword(normCandidateTitle)) {
            score -= 45
        }

        if (targetArtist.isNotBlank()) {
            val targetTokens = splitArtists(targetArtist)
            val candidateTokens = splitArtists(candidate.singer)
            val artistMatched = targetTokens.any { t ->
                candidateTokens.any { c -> c == t || c.contains(t) || t.contains(c) }
            }
            score += if (artistMatched) 50 else -20
        }

        val candidateDuration = candidate.interval.toDurationSeconds()
        if (targetDurationSec > 0 && candidateDuration > 0) {
            val diff = kotlin.math.abs(targetDurationSec - candidateDuration)
            score += when {
                diff <= 3 -> 30
                diff <= 10 -> 15
                diff > 30 -> -40
                else -> 0
            }
        }

        return score
    }

    private fun containsMeaningfully(haystack: String, needle: String): Boolean {
        if (haystack == needle) return true
        val shorter = if (haystack.length <= needle.length) haystack else needle
        val longer = if (haystack.length <= needle.length) needle else haystack
        if (shorter.length < 2) return false
        return longer.contains(shorter) && shorter.length * 2 >= longer.length
    }

    private fun hasVariantKeyword(normalizedTitle: String): Boolean =
        VARIANT_KEYWORDS.any { normalizedTitle.contains(it) }

    private fun sanitizeArtist(artist: String): String {
        val trimmed = artist.trim()
        if (trimmed.isBlank()) return ""
        val lower = trimmed.lowercase()
        if (lower in IGNORED_ARTISTS) return ""
        return trimmed
    }

    private fun buildQuery(title: String, artist: String): String =
        if (artist.isNotBlank()) "$title $artist".trim() else title.trim()

    private fun splitArtists(raw: String): List<String> =
        raw.split('/', ',', '，', '、', '&', ';')
            .map { normalize(it) }
            .filter { it.isNotBlank() && it !in IGNORED_ARTISTS }

    private fun normalize(text: String): String =
        text.lowercase()
            .replace('\u3000', ' ')
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    private fun stripBrackets(text: String): String =
        text.replace(BRACKET_CONTENT_REGEX, "").replace(MULTI_SPACE_REGEX, " ").trim()

    companion object {
        private const val TAG = "LxLyricMatcher"
        private const val TOTAL_MATCH_TIMEOUT_MS = 15_000L
        private const val PER_SOURCE_TIMEOUT_MS = 6_000L
        private const val MANUAL_SEARCH_TIMEOUT_MS = 8_000L
        private const val AUTO_MAX_CANDIDATES_PER_SOURCE = 2
        private const val MANUAL_MAX_PER_SOURCE = 2
        private const val MIN_ACCEPT_SCORE = 60

        val DEFAULT_SOURCES = listOf(
            LxSearchSource.QQ,
            LxSearchSource.NETEASE,
            LxSearchSource.KUGOU,
            LxSearchSource.KUWO,
        )

        private val IGNORED_ARTISTS = setOf("<unknown>", "unknown", "未知歌手", "未知艺人", "群星", "various artists")
        private val VARIANT_KEYWORDS = listOf("伴奏", "instrumental", "karaoke", "dj", "remix", "纯音乐", "live")
        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val BRACKET_CONTENT_REGEX = Regex("[\\(（\\[【][^\\)）\\]】]*[\\)）\\]】]")
    }
}

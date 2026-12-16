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

data class TrackMetadataMatch(
    val sourceName: String,
    val title: String,
    val artist: String,
    val album: String,
)

/**
 * 跨平台曲目、封面与歌词统一匹配器（对齐 PC 端与 any-listen 精细匹配策略）。
 *
 * - 支持缺失歌手标签时按 `-` 正反拆解歌名与文件名；
 * - 结合标题、多歌手归一化、版本关键词防串味与时长容差打分；
 * - 全部走免登录公开接口，不触碰酷狗概念版凭据，也不修改原曲目的 `source` / `sourceId` / `sourceData`。
 */
object LxTrackMatcher {
    private val client by lazy {
        LxTrackMatcherClient(
            searchSongs = { query, source ->
                LxSearchClient.search(query, source).getOrDefault(emptyList())
            },
            fetchSongCover = { info -> LxSearchClient.loadCover(info) },
            fetchSongLyric = { info -> LxMetadataClient.fetchLyrics(info) },
        )
    }

    /** 为缺失原平台封面的歌曲跨平台自动匹配封面地址。 */
    suspend fun matchCover(song: MediaMetadata): String? = client.matchCover(song)

    /** 下载时以实际读到的图片为命中条件，失效地址继续尝试下一候选或平台。 */
    internal suspend fun <T : Any> matchCoverAsset(
        song: MediaMetadata,
        loadCover: suspend (String) -> T?,
    ): T? = client.matchCoverAsset(song, loadCover)

    /** 为缺失原平台封面或手动搜封面时跨平台并发搜索封面候选。 */
    suspend fun searchAllCovers(
        title: String,
        artist: String,
        durationSeconds: Int,
        callback: suspend (CoverResult) -> Unit,
    ) = client.searchAllCovers(title, artist, durationSeconds, callback)

    /** 搜索可用于本地音频标签的歌名、歌手和专辑候选。 */
    suspend fun searchAllMetadata(
        title: String,
        artist: String,
        durationSeconds: Int,
    ): List<TrackMetadataMatch> = client.searchAllMetadata(title, artist, durationSeconds)

    /** 为缺失原平台歌词的歌曲跨平台自动匹配歌词。 */
    suspend fun matchLyric(song: MediaMetadata): String? = client.matchLyric(song)

    /** 并发搜索 QQ / 网易云 / 酷狗 / 酷我歌词，供手动「搜索歌词」弹窗展示。 */
    suspend fun searchAllLyrics(
        title: String,
        artist: String,
        durationSeconds: Int,
        callback: suspend (LyricsResult) -> Unit,
    ) = client.searchAllLyrics(title, artist, durationSeconds, callback)
}

internal class LxTrackMatcherClient(
    private val sources: List<LxSearchSource> = DEFAULT_SOURCES,
    private val searchSongs: suspend (String, LxSearchSource) -> List<LxMusicInfo>,
    private val fetchSongCover: suspend (LxMusicInfo) -> String? = { it.meta.picUrl },
    private val fetchSongLyric: suspend (LxMusicInfo) -> String? = { null },
) {
    internal data class MatchQuery(
        val title: String,
        val artist: String,
    ) {
        val searchKeyword: String
            get() = if (artist.isNotBlank()) "$title $artist".trim() else title.trim()
    }

    suspend fun matchCover(song: MediaMetadata): String? =
        matchAcrossSources(song, tag = "封面", excludeOriginalSource = false) { candidate ->
            fetchSongCover(candidate)?.takeIf { it.startsWith("https://") }
        }

    suspend fun <T : Any> matchCoverAsset(
        song: MediaMetadata,
        loadCover: suspend (String) -> T?,
    ): T? =
        matchAcrossSources(song, tag = "封面", excludeOriginalSource = false, forDownload = true) { candidate ->
            fetchSongCover(candidate)?.takeIf { it.startsWith("https://") }?.let { loadCover(it) }
        }

    suspend fun matchLyric(song: MediaMetadata): String? {
        val queries = buildQueryCandidates(
            rawTitle = song.title,
            rawArtist = song.artists.joinToString(" / ") { it.name },
            localPath = song.localPath,
        )
        if (queries.isEmpty()) return null

        val excludedSource = when {
            SourceCapabilities.isConcept(song.source) -> LxSearchSource.KUGOU.sourceId
            else -> song.source
        }

        var unsyncedFallback: String? = null
        return withTimeoutOrNull(TOTAL_MATCH_TIMEOUT_MS) {
            for (query in queries) {
                for (source in sources) {
                    if (source.sourceId == excludedSource) continue
                    val matched = withTimeoutOrNull(PER_SOURCE_TIMEOUT_MS) {
                        matchLyricInSource(source, query, song.duration)
                    } ?: continue
                    if (hasSyncedTimestamps(matched)) {
                        AppLogManager.d(TAG, "自动匹配同步歌词命中：${source.displayName}")
                        return@withTimeoutOrNull matched
                    }
                    if (unsyncedFallback == null) {
                        unsyncedFallback = matched
                    }
                }
            }
            unsyncedFallback
        }
    }

    private suspend fun matchLyricInSource(
        source: LxSearchSource,
        query: MatchQuery,
        targetDurationSec: Int,
    ): String? {
        val items = runCatching { searchSongs(query.searchKeyword, source) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault(emptyList())
        if (items.isEmpty()) return null

        val ranked = rankCandidates(
            items = items,
            targetTitle = query.title,
            targetArtist = query.artist,
            targetDurationSec = targetDurationSec,
            strict = true,
        ).take(AUTO_MAX_CANDIDATES_PER_SOURCE)

        var unsyncedFallback: String? = null
        for (candidate in ranked) {
            val lyric = runCatching { fetchSongLyric(candidate) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: continue
            if (hasSyncedTimestamps(lyric)) {
                return lyric
            }
            if (unsyncedFallback == null) {
                unsyncedFallback = lyric
            }
        }
        return unsyncedFallback
    }

    suspend fun searchAllCovers(
        title: String,
        artist: String,
        durationSeconds: Int,
        callback: suspend (CoverResult) -> Unit,
    ) {
        val cleanTitle = title.trim()
        val cleanArtist = sanitizeArtist(artist)
        val query = MatchQuery(cleanTitle, cleanArtist).searchKeyword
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
                        val coverUrl = withTimeoutOrNull(MANUAL_SEARCH_TIMEOUT_MS) {
                            runCatching { fetchSongCover(candidate) }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrNull()
                        }?.takeIf { it.startsWith("https://") } ?: continue

                        callback(
                            CoverResult(
                                sourceName = source.displayName,
                                title = candidate.name,
                                artist = candidate.singer,
                                coverUrl = coverUrl,
                            )
                        )
                    }
                }
            }.awaitAll()
        }
    }

    suspend fun searchAllMetadata(
        title: String,
        artist: String,
        durationSeconds: Int,
    ): List<TrackMetadataMatch> {
        val cleanTitle = title.trim()
        val cleanArtist = sanitizeArtist(artist)
        val query = MatchQuery(cleanTitle, cleanArtist).searchKeyword
        if (query.isBlank()) return emptyList()

        return coroutineScope {
            sources.map { source ->
                async {
                    val items = withTimeoutOrNull(MANUAL_SEARCH_TIMEOUT_MS) {
                        runCatching { searchSongs(query, source) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                    rankCandidates(
                        items = items,
                        targetTitle = cleanTitle,
                        targetArtist = cleanArtist,
                        targetDurationSec = durationSeconds,
                        strict = false,
                    ).take(MANUAL_MAX_PER_SOURCE).map { candidate ->
                        TrackMetadataMatch(
                            sourceName = source.displayName,
                            title = candidate.name,
                            artist = candidate.singer,
                            album = candidate.meta.albumName,
                        )
                    }
                }
            }.awaitAll().flatten()
        }
    }

    private suspend fun <T : Any> matchAcrossSources(
        song: MediaMetadata,
        tag: String,
        excludeOriginalSource: Boolean,
        forDownload: Boolean = false,
        extract: suspend (LxMusicInfo) -> T?,
    ): T? {
        val queries = buildQueryCandidates(
            rawTitle = song.title,
            rawArtist = song.artists.joinToString(" / ") { it.name },
            localPath = song.localPath,
        )
        if (queries.isEmpty()) return null

        // 原平台歌词已由 SourceResolver 尝试过；酷狗概念版始终跳过公开酷狗接口。
        val excludedSource = when {
            SourceCapabilities.isConcept(song.source) -> LxSearchSource.KUGOU.sourceId
            excludeOriginalSource -> song.source
            else -> null
        }

        return withTimeoutOrNull(TOTAL_MATCH_TIMEOUT_MS) {
            for (query in queries) {
                for (source in sources) {
                    if (source.sourceId == excludedSource) continue
                    val matched = withTimeoutOrNull(PER_SOURCE_TIMEOUT_MS) {
                        matchInSource(
                            source = source,
                            query = query,
                            targetDurationSec = song.duration,
                            forDownload = forDownload,
                            extract = extract,
                        )
                    }
                    if (matched != null) {
                        AppLogManager.d(TAG, "自动匹配${tag}命中：${source.displayName}")
                        return@withTimeoutOrNull matched
                    }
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
        val query = MatchQuery(cleanTitle, cleanArtist).searchKeyword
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

    private suspend fun <T : Any> matchInSource(
        source: LxSearchSource,
        query: MatchQuery,
        targetDurationSec: Int,
        forDownload: Boolean,
        extract: suspend (LxMusicInfo) -> T?,
    ): T? {
        val items = runCatching { searchSongs(query.searchKeyword, source) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault(emptyList())
        if (items.isEmpty()) return null

        val ranked = rankCandidates(
            items = if (forDownload) items.filter {
                isDownloadCoverCandidate(query.title, targetDurationSec, it)
            } else items,
            targetTitle = query.title,
            targetArtist = query.artist,
            targetDurationSec = targetDurationSec,
            strict = true,
        ).take(AUTO_MAX_CANDIDATES_PER_SOURCE)

        for (candidate in ranked) {
            val result = runCatching { extract(candidate) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (result != null) return result
        }
        return null
    }

    /** 下载封面不能靠歌手加分抵消版本冲突或明显时长差；未知时长仍可按标题、歌手匹配。 */
    internal fun isDownloadCoverCandidate(
        targetTitle: String,
        targetDurationSec: Int,
        candidate: LxMusicInfo,
    ): Boolean {
        fun variants(title: String): Set<Int> {
            val normalized = normalize(title)
            return DOWNLOAD_VARIANTS.mapIndexedNotNull { index, keywords ->
                index.takeIf {
                    keywords.any { keyword ->
                        if (keyword.all { it in 'a'..'z' }) {
                            Regex("(?<![a-z])$keyword(?![a-z])").containsMatchIn(normalized)
                        } else normalized.contains(keyword)
                    }
                }
            }.toSet()
        }
        if (variants(targetTitle) != variants(candidate.name)) return false
        val duration = candidate.interval.toDurationSeconds()
        return targetDurationSec <= 0 || duration <= 0 ||
            kotlin.math.abs(targetDurationSec.toLong() - duration.toLong()) <= 20L
    }

    /**
     * 构造有序查询候选：
     * 1. 原始标题 + 歌手；
     * 2. 当歌手为空且标题包含 `-` 时，按 `歌名 - 歌手` 与 `歌手 - 歌名` 正反拆解；
     * 3. 当提供本地路径且去扩展名后的文件名与标题不同，补充文件名正反拆解。
     */
    internal fun buildQueryCandidates(
        rawTitle: String,
        rawArtist: String,
        localPath: String? = null,
    ): List<MatchQuery> {
        val cleanTitle = rawTitle.trim()
        val cleanArtist = sanitizeArtist(rawArtist)
        val result = LinkedHashSet<MatchQuery>()

        if (cleanTitle.isNotBlank()) {
            result += MatchQuery(cleanTitle, cleanArtist)
            if (cleanArtist.isBlank()) {
                splitDashPair(cleanTitle)?.let { (left, right) ->
                    // 先假定 "歌手 - 歌名"（最常见文件名习惯），再试 "歌名 - 歌手"
                    result += MatchQuery(right, left)
                    result += MatchQuery(left, right)
                }
            }
        }

        val fileBase = localPath?.let(::extractFileBaseName).orEmpty()
        if (fileBase.isNotBlank() && fileBase != cleanTitle) {
            val dashed = splitDashPair(fileBase)
            if (dashed != null) {
                val (left, right) = dashed
                result += MatchQuery(right, left)
                result += MatchQuery(left, right)
            } else if (cleanArtist.isBlank()) {
                result += MatchQuery(fileBase, "")
            }
        }

        return result.filter { it.title.isNotBlank() }.take(MAX_QUERY_ATTEMPTS)
    }

    internal fun rankCandidates(
        items: List<LxMusicInfo>,
        targetTitle: String,
        targetArtist: String,
        targetDurationSec: Int,
        strict: Boolean,
    ): List<LxMusicInfo> {
        val scored = items.mapIndexedNotNull { index, item ->
            val score = scoreCandidate(targetTitle, targetArtist, targetDurationSec, item, strict = strict)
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
        strict: Boolean = true,
    ): Int? {
        val normTargetTitle = normalize(targetTitle)
        val normCandidateTitle = normalize(candidate.name)
        if (normTargetTitle.isBlank() || normCandidateTitle.isBlank()) return null

        val compactTargetTitle = stripPunctuation(normTargetTitle)
        val compactCandidateTitle = stripPunctuation(normCandidateTitle)
        val baseTargetTitle = stripBrackets(normTargetTitle)
        val baseCandidateTitle = stripBrackets(normCandidateTitle)

        var score = when {
            normTargetTitle == normCandidateTitle -> 100
            compactTargetTitle.isNotBlank() && compactTargetTitle == compactCandidateTitle -> 92
            baseTargetTitle.isNotBlank() && baseTargetTitle == baseCandidateTitle -> 75
            containsMeaningfully(normCandidateTitle, normTargetTitle) -> 45
            baseTargetTitle.isNotBlank() && baseCandidateTitle.isNotBlank() &&
                containsMeaningfully(baseCandidateTitle, baseTargetTitle) -> 35
            else -> return null
        }

        // 若原歌名未含伴奏/Live/DJ/翻唱等版本字，而候选包含则重罚，防止错配版本
        if (VARIANT_KEYWORDS.any { !normTargetTitle.contains(it) && normCandidateTitle.contains(it) }) {
            score -= 65
        }

        if (targetArtist.isNotBlank()) {
            val targetTokens = splitArtists(targetArtist)
            val candidateTokens = splitArtists(candidate.singer)
            val artistMatched = targetTokens.isNotEmpty() && targetTokens.any { t ->
                candidateTokens.any { c -> c == t || c.contains(t) || t.contains(c) }
            }
            // 已知歌曲歌手时，自动匹配绝不把别的歌手（如翻唱/同名异曲）误配过来
            if (strict && targetTokens.isNotEmpty() && !artistMatched) {
                return null
            }
            val normalizedTargetAll = targetTokens.sorted().joinToString("、")
            val normalizedCandidateAll = candidateTokens.sorted().joinToString("、")
            score += when {
                normalizedTargetAll.isNotBlank() && normalizedTargetAll == normalizedCandidateAll -> 55
                artistMatched -> 45
                else -> -25
            }
        }

        val candidateDuration = candidate.interval.toDurationSeconds()
        if (targetDurationSec > 0 && candidateDuration > 0) {
            val diff = kotlin.math.abs(targetDurationSec - candidateDuration)
            score += when {
                diff <= 5 -> 35
                diff <= 10 -> 15
                diff > 20 -> -65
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

    private fun splitDashPair(text: String): Pair<String, String>? {
        val match = DASH_SPLIT_REGEX.find(text) ?: return null
        val left = text.substring(0, match.range.first).trim()
        val right = text.substring(match.range.last + 1).trim()
        if (left.isBlank() || right.isBlank()) return null
        return left to right
    }

    private fun extractFileBaseName(path: String): String {
        val name = path.substringAfterLast('/').substringAfterLast('\\')
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot).trim() else name.trim()
    }

    private fun sanitizeArtist(artist: String): String {
        val tokens = splitArtists(artist)
        return tokens.joinToString(" / ")
    }

    private fun splitArtists(raw: String): List<String> =
        raw.split('/', ',', '，', '、', '&', ';')
            .map { normalize(it) }
            .filter { it.isNotBlank() && it !in IGNORED_ARTISTS }

    private fun normalize(text: String): String =
        ChineseScriptNormalizer.toSimplified(text)
            .lowercase()
            .replace('\u3000', ' ')
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    private fun hasSyncedTimestamps(lyrics: String): Boolean =
        SYNCED_TIMESTAMP_REGEX.containsMatchIn(lyrics)

    private fun stripPunctuation(text: String): String =
        text.replace(PUNCT_REGEX, "")

    private fun stripBrackets(text: String): String =
        text.replace(BRACKET_CONTENT_REGEX, "").replace(MULTI_SPACE_REGEX, " ").trim()

    companion object {
        private const val TAG = "LxTrackMatcher"
        private const val TOTAL_MATCH_TIMEOUT_MS = 15_000L
        private const val PER_SOURCE_TIMEOUT_MS = 6_000L
        private const val MANUAL_SEARCH_TIMEOUT_MS = 8_000L
        private const val AUTO_MAX_CANDIDATES_PER_SOURCE = 2
        private const val MANUAL_MAX_PER_SOURCE = 2
        private const val MAX_QUERY_ATTEMPTS = 4
        private const val MIN_ACCEPT_SCORE = 60

        val DEFAULT_SOURCES = listOf(
            LxSearchSource.QQ,
            LxSearchSource.NETEASE,
            LxSearchSource.KUGOU,
            LxSearchSource.KUWO,
        )

        private val IGNORED_ARTISTS = setOf("<unknown>", "unknown", "未知歌手", "未知艺人", "群星", "various artists")
        private val VARIANT_KEYWORDS = listOf(
            "伴奏", "instrumental", "karaoke", "dj", "remix", "纯音乐",
            "live", "现场", "翻唱", "cover", "acapella", "清唱", "片段", "试听", "铃声",
        )
        private val DOWNLOAD_VARIANTS = listOf(
            listOf("live", "现场", "演唱会"),
            listOf("伴奏", "instrumental", "karaoke", "纯音乐"),
            listOf("dj"), listOf("remix"), listOf("翻唱", "cover"),
            listOf("acapella", "清唱"), listOf("片段"), listOf("试听"), listOf("铃声"),
        )
        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val BRACKET_CONTENT_REGEX = Regex("[\\(（\\[【][^\\)）\\]】]*[\\)）\\]】]")
        private val PUNCT_REGEX = Regex("[\\s'.,，&\"、()（）`~\\-<>|/\\[\\]!！]")
        private val DASH_SPLIT_REGEX = Regex("\\s*[-–—]\\s*")
        private val SYNCED_TIMESTAMP_REGEX = Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?]")
    }
}

data class CoverResult(
    val sourceName: String,
    val title: String,
    val artist: String,
    val coverUrl: String,
)

package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_ID_PREFIX
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

internal data class LxPlaybackFallbackResult(val song: MediaMetadata, val url: String, val sourceItem: LxSourceItem? = null)
internal enum class LxPlaybackFallbackStage { INITIALIZING, INITIALIZE_FAILED, SEARCHING, SEARCH_FAILED, NO_MATCH, RESOLVING, RESOLVE_FAILED, READY }

/**
 * 仅供普通洛雪在线歌曲播放失败后调用；不用于下载、本地文件、概念版或电台。
 * 每首原曲创建一个实例，连续调用 next() 时不会再次尝试已搜索过的平台。
 * 返回地址只代表解析成功，实际起播与音源/整轮预算由播放服务管理。
 */
internal class LxPlaybackFallbackClient(
    original: MediaMetadata,
    searchSongs: suspend (String, LxSearchSource) -> List<LxMusicInfo>,
    resolveSong: suspend (MediaMetadata) -> String,
    initiallyExcluded: Set<String> = emptySet(),
    sources: List<LxSearchSource> = listOf(
        LxSearchSource.KUGOU,
        LxSearchSource.QQ,
        LxSearchSource.KUWO,
        LxSearchSource.NETEASE,
        LxSearchSource.QISHUI,
    ),
    searchTimeoutMs: Long = 3_500L,
    resolveTimeoutMs: Long = 4_500L,
    totalTimeoutMs: Long = 12_000L,
    onStage: suspend (String, LxPlaybackFallbackStage) -> Unit = { _, _ -> },
) {
    private val lookup = LxSameTrackLookup(
        original, searchSongs, sources, searchTimeoutMs, resolveTimeoutMs, totalTimeoutMs, initiallyExcluded, onStage,
    ) { song ->
        resolveSong(song).toHttpUrlOrNull()?.let { LxPlaybackFallbackResult(song, it.toString()) }
    }
    val exhausted: Boolean get() = lookup.exhausted
    suspend fun next(): LxPlaybackFallbackResult? = lookup.next()
}

/** 播放和下载仅共用严格同曲筛选及超时控制，各自决定怎样取流、验收和保留结果。 */
internal class LxSameTrackLookup<T : Any>(
    private val original: MediaMetadata,
    private val searchSongs: suspend (String, LxSearchSource) -> List<LxMusicInfo>,
    sources: List<LxSearchSource>,
    private val searchTimeoutMs: Long,
    private val resolveTimeoutMs: Long,
    private val totalTimeoutMs: Long,
    initiallyExcluded: Set<String> = emptySet(),
    private val onStage: suspend (String, LxPlaybackFallbackStage) -> Unit = { _, _ -> },
    private val resolveSong: suspend (MediaMetadata) -> T?,
) {
    private val mutex = Mutex()
    private val platforms = sources.distinctBy { it.sourceId }
    private val excluded = initiallyExcluded.toMutableSet().apply { original.source?.let(::add) }
    private val pendingCandidates = ArrayDeque<Pair<LxSearchSource, LxMusicInfo>>()
    val exhausted: Boolean get() = !isEligible(original) || targetTitle.base.isBlank() ||
        pendingCandidates.isEmpty() && platforms.none { it.sourceId !in excluded }
    private val targetTitle = playbackTitle(original.title)
    private val targetArtistNames = original.artists.flatMap { artistParts(it.name) }
    private val targetArtistTokens = targetArtistNames.map(::artistToken)
    private val targetArtists = targetArtistTokens.toSet()
    private val targetAlbum = compact(original.album?.title.orEmpty())
    private val keyword = (listOf(original.title.trim()) + targetArtistNames).joinToString(" ").trim()

    init {
        require(searchTimeoutMs > 0 && resolveTimeoutMs > 0 && totalTimeoutMs > 0) {
            "同曲匹配超时必须大于零"
        }
    }

    /** 每次返回下一个平台的可解析严格匹配候选；耗尽或本次超时返回 null。 */
    suspend fun next(): T? {
        currentCoroutineContext().ensureActive()
        if (!isEligible(original) || targetTitle.base.isBlank()) return null

        // 等待并发 next() 的锁也计入本次预算，不能因排队而无限延长调用。
        return withTimeoutOrNull(totalTimeoutMs) {
            mutex.withLock {
                try { nextInLock() } catch (cancelled: CancellationException) {
                    pendingCandidates.clear()
                    throw cancelled
                }
            }
        }
    }

    private suspend fun nextInLock(): T? {
        while (true) {
            currentCoroutineContext().ensureActive()
            if (pendingCandidates.isEmpty()) {
                val source = platforms.firstOrNull { it.sourceId !in excluded } ?: return null
                // 搜索开始即消耗平台；失败、超时和调用方取消后都不重新搜索它。
                excluded += source.sourceId
                onStage(source.sourceId, LxPlaybackFallbackStage.SEARCHING)
                val items = safely {
                    withTimeoutOrNull(searchTimeoutMs) { searchSongs(keyword, source) }
                }
                currentCoroutineContext().ensureActive()
                if (items == null) {
                    onStage(source.sourceId, LxPlaybackFallbackStage.SEARCH_FAILED)
                    continue
                }
                val ranked = rankCandidates(items, source).take(MAX_CANDIDATES_PER_PLATFORM)
                if (ranked.isEmpty()) onStage(source.sourceId, LxPlaybackFallbackStage.NO_MATCH)
                ranked.forEach { pendingCandidates.addLast(source to it) }
            }
            while (pendingCandidates.isNotEmpty()) {
                // 在解析前移出队列，取消/超时也不能重新尝试同一候选。
                val (source, candidate) = pendingCandidates.removeFirst()
                currentCoroutineContext().ensureActive()
                onStage(source.sourceId, LxPlaybackFallbackStage.RESOLVING)
                val result = safely {
                    withTimeoutOrNull(resolveTimeoutMs) {
                        // 使用候选的完整脚本参数，不复制原 ID 后只覆盖 source。
                        val resolved = resolveSong(candidate.toMediaMetadata())
                        currentCoroutineContext().ensureActive()
                        resolved
                    }
                }
                if (result != null) {
                    onStage(source.sourceId, LxPlaybackFallbackStage.READY)
                    return result
                }
                onStage(source.sourceId, LxPlaybackFallbackStage.RESOLVE_FAILED)
            }
        }
    }

    private fun rankCandidates(items: List<LxMusicInfo>, source: LxSearchSource): List<LxMusicInfo> =
        items.mapIndexedNotNull { index, candidate ->
            if (candidate.source != source.sourceId ||
                candidate.id.isBlank() || candidate.meta.songId.isBlank() ||
                candidate.id.startsWith(KUGOU_CONCEPT_ID_PREFIX) ||
                candidate.meta.songId.startsWith(KUGOU_CONCEPT_ID_PREFIX)
            ) return@mapIndexedNotNull null

            val title = playbackTitle(candidate.name)
            if (title.base != targetTitle.base || title.versions != targetTitle.versions) {
                return@mapIndexedNotNull null
            }
            val artistTokens = artistParts(candidate.singer).map(::artistToken)
            val duration = playbackDuration(candidate.interval)
            val knownDuration = original.duration > 0 && duration > 0
            val difference = if (knownDuration) abs(original.duration.toLong() - duration) else Long.MAX_VALUE
            if (knownDuration && difference > MAX_DURATION_DIFFERENCE_SECONDS) return@mapIndexedNotNull null

            if (targetArtists.isEmpty()) {
                // 没有可靠歌手时，不靠基础标题或版本别名猜测同曲。
                if (!knownDuration || title.full != targetTitle.full) return@mapIndexedNotNull null
            } else if (artistTokens.toSet() != targetArtists) {
                // 整个 token 集合相同：合唱不可缺歌手，也不可混入新的歌手。
                return@mapIndexedNotNull null
            }

            RankedCandidate(
                song = candidate,
                titleRank = when {
                    title.normalized == targetTitle.normalized -> 0
                    title.full == targetTitle.full -> 1
                    else -> 2
                },
                artistRank = if (artistTokens == targetArtistTokens) 0 else 1,
                albumRank = when {
                    targetAlbum.isBlank() -> 0
                    compact(candidate.meta.albumName) == targetAlbum -> 0
                    candidate.meta.albumName.isBlank() -> 1
                    else -> 2
                },
                durationDifference = difference,
                index = index,
            )
        }.sortedWith(
            compareBy<RankedCandidate> { it.titleRank }
                .thenBy { it.artistRank }
                .thenBy { it.albumRank }
                .thenBy { it.durationDifference }
                .thenBy { it.index }
        ).distinctBy { it.song.id to it.song.meta.songId }.map { it.song }

    private data class RankedCandidate(
        val song: LxMusicInfo,
        val titleRank: Int,
        val artistRank: Int,
        val albumRank: Int,
        val durationDifference: Long,
        val index: Int,
    )

    private data class PlaybackTitle(
        val normalized: String,
        val full: String,
        val base: String,
        val versions: Set<Int>,
    )

    private companion object {
        const val MAX_CANDIDATES_PER_PLATFORM = 2
        const val MAX_DURATION_DIFFERENCE_SECONDS = 5L

        val ARTIST_SEPARATOR = Regex(
            "[/,、&;|+]|\\s+(?:feat\\.?|ft\\.?|featuring)\\s+",
        )
        val UNKNOWN_ARTISTS = setOf(
            "unknown", "unknownartist", "unknownartists", "未知", "未知歌手", "未知艺人",
            "群星", "variousartists", "佚名", "不详", "na", "null", "none",
        )
        val SPACES = Regex("\\s+")
        val BRACKET_SUFFIX = Regex("\\(([^()]*)\\)$|\\[([^\\[\\]]*)]$|【([^【】]*)】$")
        val VERSION_SEPARATOR_SUFFIX = Regex("[\\s,、/;&+|·:：~—–.!?。…-]+$")

        // 补齐现有轻量映射未覆盖的常见歌曲与版本用字。
        val ADDITIONAL_SIMPLIFIED = mapOf(
            '現' to '现', '場' to '场', '樣' to '样', '錄' to '录', '製' to '制', '輯' to '辑',
            '後' to '后', '髮' to '发', '發' to '发', '簡' to '简', '單' to '单', '廣' to '广',
            '兒' to '儿', '讓' to '让', '隻' to '只', '盧' to '卢', '趕' to '赶', '認' to '认',
        )

        // 版本词须出现在后缀，英文还需词边界，避免把 Live Forever 或 Discovery 拆成版本。
        val VERSION_MARKERS = listOf(
            versionMarker("live|concert", "演唱会|现场"),
            versionMarker("a\\s*capp?ella", "清唱|无伴奏"),
            versionMarker("instrumental", "伴奏"),
            versionMarker("karaoke", "卡拉ok"),
            versionMarker("", "纯音乐"),
            versionMarker("dj"),
            versionMarker("remix", "混音"),
            versionMarker("cover", "翻唱"),
            versionMarker("clip|snippet", "片段|节选"),
            versionMarker("preview|trial", "试听"),
            versionMarker("ringtone", "铃声"),
            versionMarker("acoustic|unplugged", "不插电"),
            versionMarker("demo", "小样"),
            versionMarker("remaster(?:ed)?", "重制"),
            versionMarker("re[ -]?record(?:ed|ing)?", "重录"),
            versionMarker("radio\\s+edit", "电台剪辑"),
            versionMarker("extended(?:\\s+mix)?", "加长"),
            versionMarker("sped\\s+up|speed\\s+up|speedup", "加速"),
            versionMarker("slowed(?:\\s+down)?", "慢速|降速"),
        )

        fun versionMarker(english: String, chinese: String? = null): Regex {
            val word = "(?<![\\p{IsLatin}\\p{N}\\p{M}])(?:$english)(?![\\p{IsLatin}\\p{N}\\p{M}])"
            val marker = when {
                english.isEmpty() -> checkNotNull(chinese)
                chinese == null -> word
                else -> "$word|$chinese"
            }
            return Regex("(?:$marker)(?:\\s*(?:版本|版|version|ver\\.?))?$")
        }

        fun playbackTitle(raw: String): PlaybackTitle {
            val normalized = normalize(raw)
            val versions = mutableSetOf<Int>()
            var base = stripVersionSeparators(normalized)
            while (base.isNotEmpty()) {
                val bracket = BRACKET_SUFFIX.find(base)
                if (bracket != null) {
                    // 只剥离内容全是已知版本词的括号，保留其他副标题、年份、地点等信息。
                    val content = bracket.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: break
                    val (prefix, tags) = peelVersionSuffix(content)
                    if (tags.isEmpty() || prefix.isNotEmpty()) break
                    base = stripVersionSeparators(base.substring(0, bracket.range.first))
                    versions += tags
                } else {
                    val (prefix, tags) = peelVersionSuffix(base)
                    // Live、Cover 等也可能是歌名。仅明确括号标记才允许剥离到空标题。
                    if (tags.isEmpty() || lettersAndDigits(prefix).isEmpty()) break
                    base = prefix
                    versions += tags
                }
            }
            return PlaybackTitle(normalized, lettersAndDigits(normalized), lettersAndDigits(base), versions)
        }

        fun peelVersionSuffix(text: String): Pair<String, Set<Int>> {
            var prefix = stripVersionSeparators(text)
            val tags = mutableSetOf<Int>()
            while (prefix.isNotEmpty()) {
                // 同时命中长短词时取最长后缀，例如「无伴奏」属于清唱而非伴奏。
                val match = VERSION_MARKERS.mapIndexedNotNull { tag, marker ->
                    marker.find(prefix)?.let { tag to it.range.first }
                }.minByOrNull { it.second } ?: break
                tags += match.first
                prefix = stripVersionSeparators(prefix.substring(0, match.second))
            }
            return prefix to tags
        }

        fun stripVersionSeparators(text: String): String = text.replace(VERSION_SEPARATOR_SUFFIX, "")

        fun normalize(raw: String): String {
            val simplified = ChineseScriptNormalizer.toSimplified(Normalizer.normalize(raw, Normalizer.Form.NFKC))
            val supplemented = buildString(simplified.length) {
                simplified.forEach { append(ADDITIONAL_SIMPLIFIED[it] ?: it) }
            }
            return supplemented.lowercase(Locale.ROOT).replace(SPACES, " ").trim()
        }

        fun lettersAndDigits(text: String): String = text.filter { it.isLetterOrDigit() }

        fun compact(raw: String): String = lettersAndDigits(normalize(raw))

        fun artistToken(name: String): String = name.filter { it.isLetterOrDigit() || it == ' ' }
            .replace(SPACES, " ").trim()

        fun artistParts(raw: String): List<String> {
            val normalized = normalize(raw)
            if (lettersAndDigits(normalized) in UNKNOWN_ARTISTS) return emptyList()
            return ARTIST_SEPARATOR.split(normalized).map { it.trim() }.filter {
                lettersAndDigits(it).let { token -> token.isNotBlank() && token !in UNKNOWN_ARTISTS }
            }
        }

        fun isEligible(song: MediaMetadata): Boolean = !song.isLocal && song.localPath == null &&
            SourceCapabilities.isLx(song.source) && !song.id.startsWith(KUGOU_CONCEPT_ID_PREFIX) &&
            song.sourceId?.startsWith(KUGOU_CONCEPT_ID_PREFIX) != true

        // 不复用宽松的 mapNotNull 时长解析，畸形字段不能被删掉一段后误当成已知时长。
        fun playbackDuration(raw: String?): Long {
            val parts = raw?.trim()?.split(':') ?: return -1L
            if (parts.size !in 2..3) return -1L
            val values = parts.map { part ->
                if (part.isBlank() || part.any { !it.isDigit() }) return -1L
                part.toLongOrNull()?.takeIf { it <= Int.MAX_VALUE.toLong() } ?: return -1L
            }
            if (values.last() !in 0..59 || (values.size == 3 && values[1] !in 0..59)) return -1L
            val seconds = if (values.size == 2) values[0] * 60 + values[1]
            else values[0] * 3600 + values[1] * 60 + values[2]
            return seconds.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: -1L
        }

        suspend fun <T> safely(block: suspend () -> T): T? = try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 搜索/解析错误只影响当前候选或平台，不输出曲目、查询、地址或上游错误。
            null
        }
    }
}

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

/** 一轮只前进，不因短播、底层重试或换脚本而重置 90 秒截止时间。 */
internal class LxPlaybackSourceRecoveryClient(
    private val original: MediaMetadata,
    items: List<LxSourceItem>,
    private val supportedSources: suspend (LxSourceItem) -> Set<String>,
    private val searchSongs: suspend (String, LxSearchSource) -> List<LxMusicInfo>,
    private val resolveSong: suspend (MediaMetadata, LxSourceItem) -> String,
    private val nowMs: () -> Long,
    private val deadlineMs: Long,
    private val initiallyFailedPlatform: String? = original.source,
    private val perSourceBudgetMs: Long = 30_000L,
    private val onStage: suspend (LxSourceItem, String?, LxPlaybackFallbackStage) -> Unit = { _, _, _ -> },
) {
    private val mutex = Mutex()
    private val sources = items.filter { it.script.isNotBlank() }.distinctBy { it.id }
    private val searches = mutableMapOf<String, List<LxMusicInfo>>()
    private var index = 0
    private var client: LxPlaybackFallbackClient? = null
    private var originalPending = false
    private var sourceDeadlineMs = 0L
    val currentSource: LxSourceItem? get() = sources.getOrNull(index)
    val timeLeftMs: Long get() = (minOf(deadlineMs, sourceDeadlineMs) - nowMs()).coerceAtLeast(0)

    init { require(perSourceBudgetMs > 0) }

    suspend fun next(): LxPlaybackFallbackResult? {
        currentCoroutineContext().ensureActive()
        if (original.isLocal || original.localPath != null || !SourceCapabilities.isLx(original.source) ||
            original.id.startsWith(KUGOU_CONCEPT_ID_PREFIX) || original.sourceId?.startsWith(KUGOU_CONCEPT_ID_PREFIX) == true) return null
        val remaining = deadlineMs - nowMs()
        if (remaining <= 0) return null
        return withTimeoutOrNull(remaining) { mutex.withLock { nextInLock() } }
    }

    private suspend fun nextInLock(): LxPlaybackFallbackResult? {
        while (index < sources.size && nowMs() < deadlineMs) {
            currentCoroutineContext().ensureActive()
            val item = sources[index]
            if (client == null) {
                sourceDeadlineMs = minOf(deadlineMs, nowMs() + perSourceBudgetMs)
                onStage(item, null, LxPlaybackFallbackStage.INITIALIZING)
                val supported = safely {
                    withTimeoutOrNull(timeLeftMs.coerceAtLeast(1)) { supportedSources(item) }
                }
                if (supported == null || timeLeftMs <= 0) {
                    onStage(item, null, LxPlaybackFallbackStage.INITIALIZE_FAILED)
                    advance()
                    continue
                }
                if (supported.isEmpty()) {
                    onStage(item, null, LxPlaybackFallbackStage.NO_MATCH)
                    advance()
                    continue
                }
                val excluded = if (index == 0) setOfNotNull(initiallyFailedPlatform) else emptySet()
                originalPending = original.source in supported && original.source !in excluded
                client = LxPlaybackFallbackClient(
                    original = original,
                    searchSongs = { query, platform ->
                        searches[platform.sourceId] ?: searchSongs(query, platform).also { searches[platform.sourceId] = it }
                    },
                    resolveSong = { song -> resolveSong(song, item) },
                    sources = listOf(LxSearchSource.KUGOU, LxSearchSource.QQ, LxSearchSource.KUWO,
                        LxSearchSource.NETEASE, LxSearchSource.QISHUI).filter { it.sourceId in supported },
                    initiallyExcluded = excluded,
                    onStage = { platform, stage -> onStage(item, platform, stage) },
                )
            }
            if (timeLeftMs <= 0) { advance(); continue }
            if (originalPending) {
                originalPending = false
                onStage(item, original.source, LxPlaybackFallbackStage.RESOLVING)
                val url = safely {
                    withTimeoutOrNull(minOf(4_500L, timeLeftMs).coerceAtLeast(1)) { resolveSong(original, item) }
                }?.toHttpUrlOrNull()?.takeIf { it.scheme == "http" || it.scheme == "https" }
                if (url != null && timeLeftMs > 0) {
                    onStage(item, original.source, LxPlaybackFallbackStage.READY)
                    return LxPlaybackFallbackResult(original, url.toString(), item)
                }
                onStage(item, original.source, LxPlaybackFallbackStage.RESOLVE_FAILED)
            }
            val active = checkNotNull(client)
            val result = withTimeoutOrNull(timeLeftMs.coerceAtLeast(1)) { active.next() }
            if (result != null && timeLeftMs > 0) return result.copy(sourceItem = item)
            // 单次匹配窗口结束未必耗尽平台；仍在同源预算内继续，不提前换源。
            if (active.exhausted || timeLeftMs <= 0) advance()
        }
        return null
    }

    private fun advance() { index++; client = null; originalPending = false }

    private suspend fun <T> safely(block: suspend () -> T): T? = try { block() }
    catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { null }
}

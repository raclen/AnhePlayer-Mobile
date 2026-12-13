package com.dd3boh.outertune.viewmodels

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 单次「播放全部」最多补齐的页数，避免超大歌单无限请求。 */
internal const val MAX_LOAD_ALL_PAGES = 200

/** 补齐全部分页后的结果；notice 是需要提示用户的降级说明。 */
internal data class PlayAllOutcome(val songs: List<MediaMetadata>, val notice: String?)

/** 只管理公开目录的浏览快照，不读取账号，也不修改播放器队列。 */
internal class PublicPlaylistPager(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<OnlinePlaylistState>,
    private val failureMessage: String,
    private val loadPage: suspend (page: Int, forceRefresh: Boolean) -> LxPage<MediaMetadata>,
) {
    private var loadJob: Job? = null
    private var generation = 0L
    // 补齐全部期间滚动翻页必须让路，否则同一页会被并发请求并互相覆盖。
    private var loadingAll = false

    fun loadMore() {
        val previous = state.value
        if (loadingAll || previous.loading || previous.refreshing || (previous.page > 0 && !previous.hasMore)) return
        val requestGeneration = generation
        state.value = previous.copy(loading = true, error = null, refreshError = null)
        loadJob = scope.launch {
            try {
                val page = loadPage(previous.page + 1, false)
                ensureActive()
                if (requestGeneration != generation) return@launch
                state.value = previous.copy(
                    songs = (previous.songs + page.items).distinctBy { it.id },
                    page = previous.page + 1,
                    hasMore = page.hasMore,
                    loading = false,
                    error = null,
                    refreshError = null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestGeneration == generation) {
                    state.value = previous.copy(loading = false, error = e.message ?: failureMessage, refreshError = null)
                }
            }
        }
    }

    /**
     * 补齐剩余分页，供「播放全部」一次拿到整张歌单。
     * 中途失败或超过页数上限时保留已加载结果，并通过 notice 说明降级原因。
     */
    suspend fun loadRemaining(): PlayAllOutcome {
        // 连点按钮时第二次直接沿用当前目录，不重复请求整张歌单。
        if (loadingAll) return PlayAllOutcome(state.value.songs, null)
        val requestGeneration = generation
        loadingAll = true
        return try {
            loadRemainingPages(requestGeneration)
        } finally {
            loadingAll = false
            // 离开页面等取消不能把列表留在加载态；期间发生刷新时由刷新流程接管。
            if (generation == requestGeneration && state.value.loading) {
                state.value = state.value.copy(loading = false)
            }
        }
    }

    private suspend fun loadRemainingPages(requestGeneration: Long): PlayAllOutcome {
        // 单页翻页可能已在途，先等它结束，避免同一页被并发请求。
        loadJob?.join()
        var previous = state.value
        if (previous.refreshing) return PlayAllOutcome(previous.songs, null)
        val songs = ArrayList(previous.songs)
        val seen = previous.songs.mapTo(HashSet(songs.size)) { it.id }
        var pages = 0
        var notice: String? = null
        while (previous.hasMore) {
            // 期间发生了下拉刷新：交回本次已补齐的目录，不能再用旧快照覆盖刷新结果。
            if (requestGeneration != generation) return PlayAllOutcome(ArrayList(songs), null)
            if (pages >= MAX_LOAD_ALL_PAGES) {
                notice = "歌单曲目过多，本次仅播放已加载的 ${songs.size} 首"
                break
            }
            state.value = previous.copy(loading = true, error = null, refreshError = null)
            val page = try {
                loadPage(previous.page + 1, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: failureMessage
                state.value = previous.copy(loading = false, error = message)
                notice = "$message，本次仅播放已加载的 ${songs.size} 首"
                break
            }
            currentCoroutineContext().ensureActive()
            // 请求返回时也要复核代次，落后于刷新的分页不能写回状态。
            if (requestGeneration != generation) return PlayAllOutcome(ArrayList(songs), null)
            page.items.forEach { if (seen.add(it.id)) songs.add(it) }
            previous = previous.copy(
                songs = ArrayList(songs),
                page = previous.page + 1,
                // 上游声称还有下一页却返回空列表时按结束处理，避免补齐循环空转。
                hasMore = page.hasMore && page.items.isNotEmpty(),
                loading = false,
                error = null,
                refreshError = null,
            )
            state.value = previous
            pages++
            if (page.items.isEmpty()) break
        }
        return PlayAllOutcome(previous.songs, notice)
    }

    fun refresh() {
        val previous = state.value
        if (previous.refreshing) return
        // 翻页可能已在途：先作废代次再取消，不能让旧页在刷新后拼回新列表。
        val requestGeneration = ++generation
        loadJob?.cancel()
        state.value = previous.copy(loading = false, refreshing = true, refreshError = null)
        loadJob = scope.launch {
            try {
                val page = loadPage(1, true)
                ensureActive()
                if (requestGeneration != generation) return@launch
                state.value = OnlinePlaylistState(
                    songs = page.items.distinctBy { it.id },
                    page = 1,
                    hasMore = page.hasMore,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestGeneration == generation) {
                    // 保留旧目录及其分页位置；刷新错误不能冒充旧目录已加载结束。
                    state.value = previous.copy(
                        loading = false,
                        refreshing = false,
                        refreshError = e.message ?: failureMessage,
                    )
                }
            }
        }
    }
}

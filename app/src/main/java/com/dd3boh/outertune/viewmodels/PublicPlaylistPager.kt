package com.dd3boh.outertune.viewmodels

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 只管理公开目录的浏览快照，不读取账号，也不修改播放器队列。 */
internal class PublicPlaylistPager(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<OnlinePlaylistState>,
    private val failureMessage: String,
    private val loadPage: suspend (page: Int, forceRefresh: Boolean) -> LxPage<MediaMetadata>,
) {
    private var loadJob: Job? = null
    private var generation = 0L

    fun loadMore() {
        val previous = state.value
        if (previous.loading || previous.refreshing || (previous.page > 0 && !previous.hasMore)) return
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

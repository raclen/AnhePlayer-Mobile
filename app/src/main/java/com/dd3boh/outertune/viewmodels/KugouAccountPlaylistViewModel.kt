package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.kugou.KugouAccountPagination
import com.dd3boh.outertune.source.kugou.KugouAccountPlaylist
import com.dd3boh.outertune.source.kugou.KugouAccountStatus
import com.dd3boh.outertune.source.kugou.KugouConcept
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class KugouAccountPlaylistViewModel @Inject constructor(savedStateHandle: SavedStateHandle) : ViewModel() {
    // 固定打开时的 scope，任何新账号都不能重新绑定这个详情。
    private val accountScope = savedStateHandle.get<String>("accountScope").orEmpty()
    private val listId = savedStateHandle.get<String>("listId").orEmpty()
    private val mutableState = MutableStateFlow(KugouAccountPlaylistUiState())
    val state = mutableState.asStateFlow()
    private var pageJob: Job? = null
    private var allJob: Job? = null
    private var generation = 0L
    private var allGeneration = 0L
    private var invalidated = false

    init {
        viewModelScope.launch {
            try { KugouConcept.awaitRestored() } catch (e: CancellationException) { throw e } catch (_: Exception) {
                invalidated = true
                mutableState.value = KugouAccountPlaylistUiState(invalidated = true)
                return@launch
            }
            KugouConcept.accountState.map { it.status to it.accountScope }.distinctUntilChanged().collect { (status, _) ->
                if (status == KugouAccountStatus.RESTORING) return@collect
                if (canPlay() && listId.isNotBlank()) {
                    if (mutableState.value.pagination.page == 0 && !mutableState.value.loading) loadMore()
                } else {
                    invalidated = true
                    cancelLoading()
                    mutableState.value = KugouAccountPlaylistUiState(invalidated = true)
                }
            }
        }
    }

    fun canPlay(): Boolean = !invalidated && KugouConcept.isAccountScopeActive(accountScope)
    fun refresh() = loadPage(refresh = true)
    fun loadMore() = loadPage(refresh = false)

    private fun loadPage(refresh: Boolean) {
        if (!canPlay() || listId.isBlank()) return
        val snapshot = mutableState.value
        if (!refresh && (snapshot.loading || !snapshot.pagination.hasMore)) return
        pageJob?.cancel()
        cancelAll()
        val request = ++generation
        val pagination = if (refresh) KugouAccountPagination() else snapshot.pagination
        mutableState.value = snapshot.copy(loading = true, loadingAll = false, allError = null, error = null, retryRefresh = refresh)
        pageJob = viewModelScope.launch {
            try {
                val playlist = KugouConcept.getAccountPlaylist(accountScope, listId)
                val result = KugouConcept.getAccountPlaylistSongs(accountScope, listId, pagination.requireNextPage())
                val next = pagination.advance(result)
                if (request == generation && canPlay()) {
                    mutableState.value = KugouAccountPlaylistUiState(
                        playlist = playlist, songs = (if (refresh) emptyList() else snapshot.songs) + result.items,
                        pagination = next,
                    )
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (request == generation && canPlay()) {
                    mutableState.value = mutableState.value.copy(loading = false, error = e.message ?: "歌单曲目加载失败，请重试")
                }
            }
        }
    }

    fun retry() { if (mutableState.value.retryRefresh) refresh() else loadMore() }

    fun playAll(onReady: (List<MediaMetadata>) -> Unit) {
        if (!canPlay() || listId.isBlank() || mutableState.value.loadingAll || mutableState.value.loading) return
        val request = ++allGeneration
        mutableState.value = mutableState.value.copy(loadingAll = true, allError = null)
        allJob = viewModelScope.launch {
            try {
                val songs = KugouConcept.getAllAccountPlaylistSongs(accountScope, listId)
                check(songs.isNotEmpty()) { "歌单暂无可播放歌曲" }
                if (request == allGeneration && canPlay()) {
                    mutableState.value = mutableState.value.copy(loadingAll = false)
                    onReady(songs)
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (request == allGeneration && canPlay()) {
                    mutableState.value = mutableState.value.copy(loadingAll = false, allError = e.message ?: "完整歌单加载失败，请重试")
                }
            }
        }
    }

    fun cancelAll() {
        allGeneration++
        allJob?.cancel()
        mutableState.value = mutableState.value.copy(loadingAll = false)
    }

    fun cancelLoading() {
        generation++
        pageJob?.cancel()
        cancelAll()
        mutableState.value = mutableState.value.copy(loading = false)
    }
}

data class KugouAccountPlaylistUiState(
    val playlist: KugouAccountPlaylist? = null,
    val songs: List<MediaMetadata> = emptyList(),
    val pagination: KugouAccountPagination = KugouAccountPagination(),
    val loading: Boolean = false,
    val error: String? = null,
    val retryRefresh: Boolean = false,
    val loadingAll: Boolean = false,
    val allError: String? = null,
    val invalidated: Boolean = false,
)

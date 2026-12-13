package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
class KugouAccountPlaylistsViewModel @Inject constructor() : ViewModel() {
    private val mutableState = MutableStateFlow(KugouAccountPlaylistsUiState())
    val state = mutableState.asStateFlow()
    val accountState = KugouConcept.accountState
    private var job: Job? = null
    private var generation = 0L
    private var accountScope = ""

    init {
        viewModelScope.launch {
            accountState.map { it.status to it.accountScope }.distinctUntilChanged().collect { (status, scope) ->
                cancelLoading()
                accountScope = scope.orEmpty()
                mutableState.value = KugouAccountPlaylistsUiState(accountScope = accountScope)
                if (status == KugouAccountStatus.SIGNED_IN) loadMore()
            }
        }
    }

    fun refresh() = loadPage(refresh = true)
    fun loadMore() = loadPage(refresh = false)

    private fun loadPage(refresh: Boolean) {
        if (!KugouConcept.isAccountScopeActive(accountScope)) return
        val snapshot = mutableState.value
        if (!refresh && (snapshot.loading || !snapshot.pagination.hasMore)) return
        job?.cancel()
        val request = ++generation
        val scope = accountScope
        val pagination = if (refresh) KugouAccountPagination() else snapshot.pagination
        mutableState.value = snapshot.copy(loading = true, error = null, retryRefresh = refresh)
        job = viewModelScope.launch {
            try {
                val result = KugouConcept.getAccountPlaylists(scope, pagination.requireNextPage())
                val next = pagination.advance(result)
                if (request == generation && KugouConcept.isAccountScopeActive(scope)) {
                    mutableState.value = KugouAccountPlaylistsUiState(
                        accountScope = scope,
                        playlists = ((if (refresh) emptyList() else snapshot.playlists) + result.items).distinctBy { it.listId },
                        pagination = next,
                    )
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (request == generation && KugouConcept.isAccountScopeActive(scope)) {
                    mutableState.value = mutableState.value.copy(loading = false, error = e.message ?: "我的歌单加载失败，请重试")
                }
            }
        }
    }

    fun retry() { if (mutableState.value.retryRefresh) refresh() else loadMore() }

    fun cancelLoading() {
        generation++
        job?.cancel()
        mutableState.value = mutableState.value.copy(loading = false)
    }
}

data class KugouAccountPlaylistsUiState(
    val accountScope: String = "",
    val playlists: List<KugouAccountPlaylist> = emptyList(),
    val pagination: KugouAccountPagination = KugouAccountPagination(),
    val loading: Boolean = false,
    val error: String? = null,
    val retryRefresh: Boolean = false,
)

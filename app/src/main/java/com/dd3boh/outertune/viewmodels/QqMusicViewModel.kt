package com.dd3boh.outertune.viewmodels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.lx.toMediaMetadata
import com.dd3boh.outertune.source.qq.QqAccountApi
import com.dd3boh.outertune.source.qq.QqAccountStore
import com.dd3boh.outertune.source.qq.QqLoginExpired
import com.dd3boh.outertune.source.qq.QqProfile
import com.dd3boh.outertune.source.qq.qqWebLogin
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal enum class QqMusicTab(val label: String) {
    RECOMMEND("猜你喜欢"), CREATED("我创建的"), COLLECTED("我收藏的"),
}

internal data class QqMusicState(
    val restoring: Boolean = true,
    val profile: QqProfile? = null,
    val accountScope: String? = null,
    val tab: QqMusicTab = QqMusicTab.RECOMMEND,
    val songs: List<MediaMetadata> = emptyList(),
    val playlists: List<LxPlaylistInfo> = emptyList(),
    val nextOffset: Int? = null,
    val loading: Boolean = false,
    val signingOut: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
internal class QqMusicViewModel @Inject constructor(application: Application) : AndroidViewModel(application) {
    private val account = QqAccountStore.getInstance(application)
    private val mutableState = MutableStateFlow(QqMusicState())
    val state = mutableState.asStateFlow()
    private var loadJob: Job? = null
    private var lastAttemptOffset = 0

    init {
        viewModelScope.launch {
            account.awaitSession()
            account.session.collect { session ->
                val previous = state.value
                if (!previous.restoring && previous.accountScope == session?.scopeId) return@collect
                loadJob?.cancel()
                mutableState.value = QqMusicState(
                    restoring = false,
                    profile = session?.profile,
                    accountScope = session?.scopeId,
                    tab = previous.tab,
                    signingOut = previous.signingOut,
                )
                if (session != null) load(0)
            }
        }
    }

    fun select(tab: QqMusicTab) {
        if (state.value.tab == tab) return
        loadJob?.cancel()
        mutableState.update { it.copy(tab = tab, songs = emptyList(), playlists = emptyList(), nextOffset = null, error = null) }
        load(0)
    }

    fun refresh() = load(0)

    fun retry() = load(lastAttemptOffset)

    fun loadMore() {
        val state = state.value
        if (!state.loading && state.error == null) state.nextOffset?.let(::load)
    }

    private fun load(offset: Int) {
        val session = account.session.value ?: return
        val before = state.value
        if (session.scopeId != before.accountScope || before.signingOut) return
        loadJob?.cancel()
        lastAttemptOffset = offset
        mutableState.update { it.copy(loading = true, error = null) }
        loadJob = viewModelScope.launch {
            try {
                if (before.tab == QqMusicTab.RECOMMEND) {
                    val songs = QqAccountApi.recommendations(session).getOrThrow().map { it.toMediaMetadata() }
                    ensureActive()
                    if (account.session.value !== session) return@launch
                    mutableState.update { it.copy(songs = songs, loading = false) }
                } else {
                    val page = QqAccountApi.playlists(session, before.tab == QqMusicTab.COLLECTED, offset).getOrThrow()
                    ensureActive()
                    if (account.session.value !== session) return@launch
                    val items = if (offset == 0) page.items else (before.playlists + page.items).distinctBy { it.id }
                    mutableState.update { it.copy(playlists = items, nextOffset = page.nextOffset, loading = false) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: QqLoginExpired) {
                account.logout(expected = session)
            } catch (e: Exception) {
                mutableState.update { it.copy(loading = false, error = e.message ?: "加载 QQ 音乐失败，请重试") }
            }
        }
    }

    suspend fun signIn(cookie: String) = account.signIn(cookie)

    fun logout() {
        if (state.value.signingOut) return
        mutableState.update { it.copy(signingOut = true) }
        loadJob?.cancel()
        viewModelScope.launch {
            account.logout()
            try {
                qqWebLogin.clear()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 网页组件不可用时也保留本地退出结果。
            } finally {
                mutableState.update { it.copy(signingOut = false) }
            }
        }
    }
}

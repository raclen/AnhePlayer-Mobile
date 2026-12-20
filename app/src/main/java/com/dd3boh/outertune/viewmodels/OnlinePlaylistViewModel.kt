package com.dd3boh.outertune.viewmodels

import android.app.Application
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.constants.OnlinePlaylistFavoritesKey
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxDiscoverClient
import com.dd3boh.outertune.source.lx.LxPage
import com.dd3boh.outertune.source.lx.LxPlaylistClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.source.lx.toMediaMetadata
import com.dd3boh.outertune.source.netease.NETEASE_PLAYLIST_PAGE_SIZE
import com.dd3boh.outertune.source.netease.NeteaseAccountStore
import com.dd3boh.outertune.source.netease.NeteaseApi
import com.dd3boh.outertune.source.netease.NeteaseLoginExpired
import com.dd3boh.outertune.source.playlist.FavoriteOnlinePlaylist
import com.dd3boh.outertune.source.playlist.OnlinePlaylistFavorites
import com.dd3boh.outertune.source.qq.QqAccountApi
import com.dd3boh.outertune.source.qq.QqAccountStore
import com.dd3boh.outertune.source.qq.QqLoginExpired
import com.dd3boh.outertune.source.subsonic.SubsonicClient
import com.dd3boh.outertune.source.subsonic.SubsonicServerStore
import com.dd3boh.outertune.source.qishui.QishuiAccountApi
import com.dd3boh.outertune.source.qishui.QishuiAccountStore
import com.dd3boh.outertune.source.qishui.QishuiLoginExpired
import com.dd3boh.outertune.utils.dataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnlinePlaylistViewModel @Inject constructor(savedStateHandle: SavedStateHandle, application: Application) : ViewModel() {
    private val appContext = application
    private val routeSource = savedStateHandle.get<String>("source").orEmpty()
    private val subsonicServerId = routeSource.takeIf { it.startsWith("subsonic:") }?.removePrefix("subsonic:")
    private val isSubsonicPlaylist = subsonicServerId != null
    private val source = if (isSubsonicPlaylist) null else LxSearchSource.entries.firstOrNull { it.sourceId == routeSource }
    private val playlistId = savedStateHandle.get<String>("id").orEmpty()
    val isToplist = savedStateHandle.get<String>("kind") == "toplist"
    val isAccountPlaylist = savedStateHandle.get<String>("kind") == "account"
    private val accountScope = savedStateHandle.get<String>("accountScope").orEmpty()
    private val neteaseAccount = if (isAccountPlaylist && source == LxSearchSource.NETEASE) NeteaseAccountStore.getInstance(application) else null
    private val qqAccount = if (isAccountPlaylist && source == LxSearchSource.QQ) QqAccountStore.getInstance(application) else null
    private val qishuiAccount = if (isAccountPlaylist && source == LxSearchSource.QISHUI) QishuiAccountStore.getInstance(application) else null
    private var trackIds: List<String>? = null
    private val qishuiCursors = mutableSetOf<String>()
    private var neteaseTitle = ""
    private var loadJob: Job? = null
    private var accountReady = !isAccountPlaylist
    val title = if (isAccountPlaylist) "我的歌单" else savedStateHandle.get<String>("title").orEmpty()
        .ifBlank { if (isToplist) "在线排行榜" else "在线歌单" }
    private val subsonicServerName = subsonicServerId?.let { id ->
        SubsonicServerStore.get(application).getServer(id)?.name?.ifBlank { "音乐服务器" }
    }.orEmpty()
    val sourceName = if (isSubsonicPlaylist) subsonicServerName else source?.displayName.orEmpty()
    val sourceLabel = if (isToplist) "${sourceName}排行榜" else "${sourceName}歌单"
    val coverUrl = savedStateHandle.get<String>("cover")?.let { cover ->
        if (cover.startsWith("https://") || cover.startsWith("subsonic-cover:")) cover else null
    }
    val subtitle = savedStateHandle.get<String>("subtitle").orEmpty()
    val description = savedStateHandle.get<String>("description").orEmpty()
    val canFavorite: Boolean = !isToplist && !isAccountPlaylist && !isSubsonicPlaylist && source != null &&
        LxPlaylistClient.supports(source) && playlistId.isNotBlank()
    val isFavorite: StateFlow<Boolean> = if (canFavorite && source != null) {
        application.dataStore.data
            .map { prefs -> OnlinePlaylistFavorites.isFavorite(prefs[OnlinePlaylistFavoritesKey], source.sourceId, playlistId) }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    } else {
        MutableStateFlow(false)
    }
    private val mutableState = MutableStateFlow(OnlinePlaylistState(loading = isAccountPlaylist))
    val state = mutableState.asStateFlow()
    private val publicPager = if (!isAccountPlaylist) PublicPlaylistPager(
        scope = viewModelScope,
        state = mutableState,
        failureMessage = if (isToplist) "排行榜加载失败" else "歌单加载失败",
    ) { page, forceRefresh ->
        if (isSubsonicPlaylist) {
            val serverId = subsonicServerId ?: error("歌单参数无效")
            require(playlistId.isNotBlank()) { "歌单参数无效" }
            val account = SubsonicServerStore.get(appContext).getServer(serverId)
                ?: error("该音乐服务器已不可用，请重新选择平台")
            // Subsonic 歌单详情一次返回全部曲目，不分页；后续页直接结束。
            val songs = if (page == 1) SubsonicClient(account).playlistSongs(playlistId) else emptyList()
            LxPage(songs, false)
        } else {
            val selectedSource = source
            require(selectedSource != null && playlistId.isNotBlank()) {
                if (isToplist) "排行榜参数无效" else "歌单参数无效"
            }
            val result = if (isToplist) {
                LxDiscoverClient.topListSongs(playlistId, selectedSource, page, forceRefresh = forceRefresh)
            } else {
                LxPlaylistClient.songs(playlistId, selectedSource, page, forceRefresh = forceRefresh)
            }.getOrThrow()
            LxPage(result.items.map { it.toMediaMetadata() }, result.hasMore)
        }
    } else null

    init {
        if (!isAccountPlaylist) {
            loadMore()
            if (canFavorite && source != null) {
                viewModelScope.launch {
                    combine(mutableState, isFavorite) { current, fav -> current to fav }.collect { (current, fav) ->
                        if (!fav) return@collect
                        val fallbackCover = coverUrl ?: current.songs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                        val fullCount = current.songs.size.takeIf { current.page > 0 && !current.hasMore && it > 0 }
                        if (fallbackCover == null && fullCount == null) return@collect
                        appContext.dataStore.edit { prefs ->
                            val updated = OnlinePlaylistFavorites.updateMetadataIfChanged(
                                encoded = prefs[OnlinePlaylistFavoritesKey],
                                sourceId = source.sourceId,
                                playlistId = playlistId,
                                coverUrl = fallbackCover,
                                songCount = fullCount,
                            )
                            if (updated != null) prefs[OnlinePlaylistFavoritesKey] = updated
                        }
                    }
                }
            }
        } else viewModelScope.launch {
            neteaseAccount?.awaitSession()
            qqAccount?.awaitSession()
            qishuiAccount?.awaitSession()
            if (!matchesAccount()) {
                invalidateAccount()
                return@launch
            }
            accountReady = true
            mutableState.value = OnlinePlaylistState()
            loadMore()
            neteaseAccount?.session?.collect { if (it?.scopeId != accountScope) invalidateAccount() }
            qqAccount?.session?.collect { if (it?.scopeId != accountScope) invalidateAccount() }
            qishuiAccount?.session?.collect { if (it?.scopeId != accountScope) invalidateAccount() }
        }
    }

    private fun matchesAccount(): Boolean = accountScope.isNotBlank() &&
        (neteaseAccount?.session?.value?.scopeId == accountScope ||
            qqAccount?.session?.value?.scopeId == accountScope ||
            qishuiAccount?.session?.value?.scopeId == accountScope)

    private fun invalidateAccount() {
        accountReady = false
        loadJob?.cancel()
        trackIds = null
        qishuiCursors.clear()
        neteaseTitle = ""
        mutableState.value = OnlinePlaylistState(error = "账号已退出或切换，请返回歌单列表", canRetry = false)
    }

    fun loadMore() {
        if (!isAccountPlaylist) {
            publicPager?.loadMore()
            return
        }
        val previous = mutableState.value
        if (!accountReady || previous.loading || (previous.page > 0 && !previous.hasMore)) return
        val selectedSource = source
        if (selectedSource == null || playlistId.isBlank()) {
            mutableState.update { it.copy(error = if (isToplist) "排行榜参数无效" else "歌单参数无效") }
            return
        }
        if (isAccountPlaylist && !matchesAccount()) {
            invalidateAccount()
            return
        }
        val netease = neteaseAccount?.session?.value
        val qq = qqAccount?.session?.value
        val qishui = qishuiAccount?.session?.value
        mutableState.update { it.copy(loading = true, error = null) }
        loadJob = viewModelScope.launch {
            try {
                var title = previous.accountTitle
                var nextCursor = previous.remoteCursor
                val page = when {
                    netease != null -> {
                        val ids = trackIds ?: NeteaseApi.getPlaylistTrackIds(netease.cookie, playlistId).getOrThrow()
                            .let { detail ->
                                neteaseTitle = detail.title
                                detail.ids.also { trackIds = it }
                            }
                        title = neteaseTitle
                        val offset = previous.page * NETEASE_PLAYLIST_PAGE_SIZE
                        val pageIds = ids.drop(offset).take(NETEASE_PLAYLIST_PAGE_SIZE)
                        NeteaseApi.getPlaylistSongs(netease.cookie, pageIds, offset + pageIds.size < ids.size).getOrThrow()
                    }
                    qq != null -> QqAccountApi.playlistSongs(qq, playlistId, previous.remoteOffset).getOrThrow().let {
                        title = it.title.ifBlank { title }
                        it.songs
                    }
                    qishui != null -> QishuiAccountApi.playlistTracks(qishui, playlistId, previous.remoteCursor).getOrThrow().let {
                        title = it.title.ifBlank { title }
                        nextCursor = it.nextCursor
                        if (it.nextCursor != null && it.nextCursor in qishuiCursors) {
                            error("汽水的歌单分页游标重复，请稍后重试")
                        }
                        it.songs
                    }
                    isToplist -> LxDiscoverClient.topListSongs(playlistId, selectedSource, previous.page + 1).getOrThrow()
                    else -> LxPlaylistClient.songs(playlistId, selectedSource, previous.page + 1).getOrThrow()
                }
                ensureActive()
                if (isAccountPlaylist && !matchesAccount()) return@launch
                if (qishui != null) nextCursor?.let { qishuiCursors.add(it) }
                val combined = previous.songs + page.items.map { it.toMediaMetadata() }
                mutableState.value = OnlinePlaylistState(
                    songs = if (isAccountPlaylist) combined else combined.distinctBy { it.id },
                    page = previous.page + 1, hasMore = page.hasMore,
                    remoteOffset = previous.remoteOffset + page.items.size,
                    remoteCursor = nextCursor,
                    accountTitle = title,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: NeteaseLoginExpired) {
                neteaseAccount?.logout(expectedScope = accountScope)
                invalidateAccount()
            } catch (e: QqLoginExpired) {
                if (qq != null) qqAccount.logout(expected = qq)
                invalidateAccount()
            } catch (e: QishuiLoginExpired) {
                if (qishui != null) qishuiAccount.logout(expected = qishui)
                invalidateAccount()
            } catch (e: Exception) {
                mutableState.update {
                    it.copy(loading = false, error = e.message ?: if (isToplist) "排行榜加载失败" else "歌单加载失败")
                }
            }
        }
    }

    fun refresh() {
        publicPager?.refresh()
    }

    /** 「播放全部」是否正在补齐剩余分页，用来让按钮显示进度而不是重复触发。 */
    private val mutableLoadingAll = MutableStateFlow(false)
    val loadingAll = mutableLoadingAll.asStateFlow()

    /**
     * 补齐公开榜单/歌单的剩余分页，返回整张目录；失败时降级为已加载歌曲。
     * 补齐进行中再次触发时返回 null，避免同一页被并发请求。
     */
    internal suspend fun loadAllSongs(): PlayAllOutcome? {
        val pager = publicPager ?: return PlayAllOutcome(mutableState.value.songs, null)
        if (!mutableLoadingAll.compareAndSet(expect = false, update = true)) return null
        return try {
            pager.loadRemaining()
        } finally {
            mutableLoadingAll.value = false
        }
    }

    suspend fun expandedToplistDescription(): String = if (isToplist && source != null) {
        LxDiscoverClient.expandedToplistDescription(source, playlistId, description)
    } else description

    fun toggleFavorite(onResult: (Boolean) -> Unit = {}) {
        val selectedSource = source ?: return
        if (!canFavorite) return
        val current = mutableState.value
        val resolvedCover = coverUrl ?: current.songs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
        val fullCount = current.songs.size.takeIf { current.page > 0 && !current.hasMore && it > 0 }
        viewModelScope.launch {
            var added = false
            appContext.dataStore.edit { prefs ->
                val (next, nowFavorite) = OnlinePlaylistFavorites.toggle(
                    encoded = prefs[OnlinePlaylistFavoritesKey],
                    target = FavoriteOnlinePlaylist(
                        sourceId = selectedSource.sourceId,
                        playlistId = playlistId,
                        name = title,
                        coverUrl = resolvedCover,
                        subtitle = subtitle,
                        songCount = fullCount,
                    ),
                )
                prefs[OnlinePlaylistFavoritesKey] = next
                added = nowFavorite
            }
            onResult(added)
        }
    }
}

data class OnlinePlaylistState(
    val songs: List<MediaMetadata> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val canRetry: Boolean = true,
    val remoteOffset: Int = 0,
    val remoteCursor: String? = null,
    val accountTitle: String = "",
    val refreshing: Boolean = false,
    val refreshError: String? = null,
)

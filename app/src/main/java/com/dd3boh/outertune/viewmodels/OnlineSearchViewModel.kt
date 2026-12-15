package com.dd3boh.outertune.viewmodels

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxPlaylistClient
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.source.lx.toMediaMetadata
import com.dd3boh.outertune.utils.hiddenSongsFlow
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnlineSearchViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val savedStateHandle: SavedStateHandle,
    database: MusicDatabase,
) : ViewModel() {
    // Navigation 已解码参数，再次 URLDecoder 会破坏名称中的 + 和 %。
    val query = savedStateHandle.get<String>("query").orEmpty()
    private val initialSource = LxSearchSource.entries.firstOrNull {
        it.sourceId == (savedStateHandle.get<String>(KEY_SELECTED_SOURCE) ?: savedStateHandle.get<String>("source"))
    } ?: LxSearchSource.KUWO
    private val initialType = if ((savedStateHandle.get<String>(KEY_SELECTED_TYPE) ?: savedStateHandle.get<String>("type")) == "playlists") {
        OnlineSearchType.PLAYLISTS
    } else {
        OnlineSearchType.SONGS
    }
    private val remoteViewState = MutableStateFlow(LxSearchViewState(source = initialSource, type = initialType))
    private var searchJob: Job? = null
    private var generation = 0
    private var scrollState = SearchScrollState(
        source = initialSource,
        type = initialType,
        index = savedStateHandle.get<Int>(KEY_SCROLL_INDEX) ?: 0,
        offset = savedStateHandle.get<Int>(KEY_SCROLL_OFFSET) ?: 0,
        userScrolled = savedStateHandle.get<Boolean>(KEY_USER_SCROLLED) ?: false,
    )
    private val localSongs = combine(
        database.searchSongsAllLocal(query),
        database.searchLocalArtistSongs(query),
        database.searchLocalAlbumSongs(query),
        context.hiddenSongsFlow(),
    ) { titleMatches, artistMatches, albumMatches, hiddenState ->
        hiddenState.filterVisible((titleMatches + artistMatches + albumMatches).distinctBy { it.id })
    }
    val viewState = combine(remoteViewState, localSongs, database.searchPlaylists(query)) { remote, songs, playlists ->
        remote.copy(localSongs = songs, localPlaylists = playlists)
    }.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000),
        LxSearchViewState(source = initialSource, type = initialType, isLoading = true),
    )

    init { loadMore() }

    fun selectSource(source: LxSearchSource) {
        if (remoteViewState.value.source == source) return
        reset(source, remoteViewState.value.type)
    }

    fun selectType(type: OnlineSearchType) {
        if (remoteViewState.value.type == type) return
        reset(remoteViewState.value.source, type)
    }

    private fun reset(source: LxSearchSource, type: OnlineSearchType) {
        generation++
        searchJob?.cancel()
        savedStateHandle[KEY_SELECTED_SOURCE] = source.sourceId
        savedStateHandle[KEY_SELECTED_TYPE] = if (type == OnlineSearchType.PLAYLISTS) "playlists" else "songs"
        scrollState = SearchScrollState(source = source, type = type)
        savedStateHandle[KEY_SCROLL_INDEX] = 0
        savedStateHandle[KEY_SCROLL_OFFSET] = 0
        savedStateHandle[KEY_USER_SCROLLED] = false
        remoteViewState.value = LxSearchViewState(source = source, type = type)
        loadMore()
    }

    fun scrollStateFor(source: LxSearchSource, type: OnlineSearchType): SearchScrollState =
        if (scrollState.source == source && scrollState.type == type) scrollState else SearchScrollState(source, type)

    fun markUserScrolled(source: LxSearchSource, type: OnlineSearchType) {
        if (scrollState.source != source || scrollState.type != type || scrollState.userScrolled) return
        scrollState = scrollState.copy(userScrolled = true)
        savedStateHandle[KEY_USER_SCROLLED] = true
    }

    fun updateScrollPosition(source: LxSearchSource, type: OnlineSearchType, index: Int, offset: Int) {
        if (scrollState.source != source || scrollState.type != type) return
        if (scrollState.index == index && scrollState.offset == offset) return
        scrollState = scrollState.copy(index = index, offset = offset)
        savedStateHandle[KEY_SCROLL_INDEX] = index
        savedStateHandle[KEY_SCROLL_OFFSET] = offset
    }

    fun loadMore() {
        val previous = remoteViewState.value
        if (previous.isLoading || (!previous.hasMore && previous.page > 0)) return
        if (previous.type == OnlineSearchType.PLAYLISTS && !LxPlaylistClient.supports(previous.source)) return
        val requestGeneration = generation
        val nextPage = previous.page + 1
        remoteViewState.update { it.copy(isLoading = true, error = null) }
        searchJob = viewModelScope.launch {
            val result = when (previous.type) {
                OnlineSearchType.SONGS -> LxSearchClient.searchPage(query, previous.source, nextPage).map { page ->
                    previous.copy(
                        items = (previous.items + page.items.map { it.toMediaMetadata() }).distinctBy { it.id },
                        page = nextPage, hasMore = page.hasMore,
                    )
                }
                OnlineSearchType.PLAYLISTS -> LxPlaylistClient.search(query, previous.source, nextPage).map { page ->
                    previous.copy(
                        playlists = (previous.playlists + page.items).distinctBy { it.id },
                        page = nextPage, hasMore = page.hasMore,
                    )
                }
            }
            // 即使旧来源返回较晚，也不能覆盖用户已经切换的新结果。
            if (!isActive || requestGeneration != generation) return@launch
            result.onSuccess { next ->
                remoteViewState.update { current ->
                    next.copy(
                        items = (current.items + next.items).distinctBy { it.id },
                        isLoading = false, error = null,
                    )
                }
            }.onFailure { remoteViewState.update { state -> state.copy(isLoading = false, error = it.message ?: "搜索失败") } }
        }
    }

    suspend fun preparePlaybackQueue(selectedId: String): List<MediaMetadata> {
        val items = remoteViewState.value.items
        val selectedIndex = items.indexOfFirst { it.id == selectedId }
        if (selectedIndex == -1) return items
        val selected = ensureCover(items[selectedIndex])
        // 补封面的等待期间可能已经加载下一页，不能用旧快照覆盖新增结果。
        remoteViewState.update { state -> state.copy(items = state.items.map { if (it.id == selectedId) selected else it }) }
        return items.toMutableList().apply { this[selectedIndex] = selected }
    }

    private suspend fun ensureCover(item: MediaMetadata): MediaMetadata {
        val musicInfo = item.sourceData?.let { sourceData ->
            runCatching { com.dd3boh.outertune.source.lx.lxJson.decodeFromString<LxMusicInfo>(sourceData) }.getOrNull()
        } ?: return item
        return LxSearchClient.loadCover(musicInfo)?.let { item.copy(thumbnailUrl = it) } ?: item
    }

    private companion object {
        const val KEY_SELECTED_SOURCE = "selected_source"
        const val KEY_SELECTED_TYPE = "selected_type"
        const val KEY_SCROLL_INDEX = "scroll_index"
        const val KEY_SCROLL_OFFSET = "scroll_offset"
        const val KEY_USER_SCROLLED = "user_scrolled"
    }
}

data class SearchScrollState(
    val source: LxSearchSource,
    val type: OnlineSearchType,
    val index: Int = 0,
    val offset: Int = 0,
    val userScrolled: Boolean = false,
)

enum class OnlineSearchType(val displayName: String) {
    SONGS("歌曲"), PLAYLISTS("歌单"),
}

data class LxSearchViewState(
    val localSongs: List<Song> = emptyList(),
    val localPlaylists: List<Playlist> = emptyList(),
    val items: List<MediaMetadata> = emptyList(),
    val playlists: List<LxPlaylistInfo> = emptyList(),
    val source: LxSearchSource = LxSearchSource.KUWO,
    val type: OnlineSearchType = OnlineSearchType.SONGS,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
)

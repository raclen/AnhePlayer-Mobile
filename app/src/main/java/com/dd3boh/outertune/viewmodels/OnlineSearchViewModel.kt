package com.dd3boh.outertune.viewmodels

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.Artist
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.source.SearchArtist
import com.dd3boh.outertune.source.SearchPlatform
import com.dd3boh.outertune.source.SearchPlaylist
import com.dd3boh.outertune.source.lx.LxArtistClient
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxPage
import com.dd3boh.outertune.source.lx.LxPlaylistClient
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.toMediaMetadata
import com.dd3boh.outertune.source.subsonic.SubsonicSearch
import com.dd3boh.outertune.source.subsonic.SubsonicServerStore
import com.dd3boh.outertune.utils.hiddenSongsFlow
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    private val configuredServers = SubsonicServerStore.get(context).servers.value
    private val initialPlatform = SearchPlatform.fromId(
        savedStateHandle.get<String>(KEY_SELECTED_PLATFORM)
            ?: savedStateHandle.get<String>(KEY_SELECTED_SOURCE)
            ?: savedStateHandle.get<String>("source"),
        configuredServers,
    ) ?: SearchPlatform.entries(configuredServers).firstOrNull() ?: SearchPlatform.KUWO
    private val initialType = OnlineSearchType.fromRoute(
        savedStateHandle.get<String>(KEY_SELECTED_TYPE) ?: savedStateHandle.get<String>("type"),
    ).let { type ->
        if (type.supportedBy(initialPlatform)) type else OnlineSearchType.SONGS
    }
    private val remoteViewState = MutableStateFlow(LxSearchViewState(platform = initialPlatform, type = initialType))
    private var searchJob: Job? = null
    private var generation = 0
    private var scrollState = SearchScrollState(
        platform = initialPlatform,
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
    private val localPlaylists = database.searchPlaylists(query)
    private val localArtists = database.searchArtists(query)
    val viewState = combine(
        remoteViewState,
        localSongs,
        localPlaylists,
        localArtists,
    ) { remote, songs, playlists, artists ->
        remote.copy(localSongs = songs, localPlaylists = playlists, localArtists = artists)
    }.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000),
        LxSearchViewState(platform = initialPlatform, type = initialType, isLoading = true),
    )

    init { loadMore() }

    fun selectPlatform(platform: SearchPlatform) {
        if (remoteViewState.value.platform == platform) return
        val currentType = remoteViewState.value.type
        val nextType = if (currentType.supportedBy(platform)) currentType else OnlineSearchType.SONGS
        reset(platform, nextType)
    }

    fun selectType(type: OnlineSearchType) {
        if (remoteViewState.value.type == type) return
        reset(remoteViewState.value.platform, type)
    }

    private fun reset(platform: SearchPlatform, type: OnlineSearchType) {
        generation++
        searchJob?.cancel()
        savedStateHandle[KEY_SELECTED_PLATFORM] = platform.platformId
        savedStateHandle[KEY_SELECTED_SOURCE] = platform.lxSource?.sourceId ?: platform.platformId
        savedStateHandle[KEY_SELECTED_TYPE] = type.routeValue
        scrollState = SearchScrollState(platform = platform, type = type)
        savedStateHandle[KEY_SCROLL_INDEX] = 0
        savedStateHandle[KEY_SCROLL_OFFSET] = 0
        savedStateHandle[KEY_USER_SCROLLED] = false
        remoteViewState.value = LxSearchViewState(platform = platform, type = type)
        loadMore()
    }

    fun scrollStateFor(platform: SearchPlatform, type: OnlineSearchType): SearchScrollState =
        if (scrollState.platform == platform && scrollState.type == type) scrollState else SearchScrollState(platform, type)

    fun markUserScrolled(platform: SearchPlatform, type: OnlineSearchType) {
        if (scrollState.platform != platform || scrollState.type != type || scrollState.userScrolled) return
        scrollState = scrollState.copy(userScrolled = true)
        savedStateHandle[KEY_USER_SCROLLED] = true
    }

    fun updateScrollPosition(platform: SearchPlatform, type: OnlineSearchType, index: Int, offset: Int) {
        if (scrollState.platform != platform || scrollState.type != type) return
        if (scrollState.index == index && scrollState.offset == offset) return
        scrollState = scrollState.copy(index = index, offset = offset)
        savedStateHandle[KEY_SCROLL_INDEX] = index
        savedStateHandle[KEY_SCROLL_OFFSET] = offset
    }

    fun loadMore() {
        val previous = remoteViewState.value
        if (previous.isLoading || (!previous.hasMore && previous.page > 0)) return
        if (!previous.type.supportedBy(previous.platform)) return
        val requestGeneration = generation
        val nextPage = previous.page + 1
        remoteViewState.update { it.copy(isLoading = true, error = null) }
        searchJob = viewModelScope.launch {
            try {
                when (previous.type) {
                    OnlineSearchType.SONGS -> {
                        val result: LxPage<MediaMetadata> = if (previous.platform.isMusicServer) {
                            val serverId = previous.platform.subsonicServerId
                            val page = if (serverId == null) {
                                SubsonicSearch.searchSongs(query, nextPage)
                            } else {
                                SubsonicSearch.searchSongs(query, nextPage, serverId)
                            }
                            LxPage(page.items, page.hasMore)
                        } else {
                            val lxSource = previous.platform.lxSource ?: error("${previous.platform.displayName}暂不支持搜索")
                            val page = LxSearchClient.searchPage(query, lxSource, nextPage).getOrThrow()
                            LxPage(page.items.map { it.toMediaMetadata() }, page.hasMore)
                        }
                        // 即使旧来源返回较晚，也不能覆盖用户已经切换的新结果。
                        if (requestGeneration != generation) return@launch
                        remoteViewState.update { current ->
                            current.copy(
                                items = (current.items + result.items).distinctBy { it.id },
                                page = nextPage, hasMore = result.hasMore, isLoading = false, error = null,
                            )
                        }
                    }
                    OnlineSearchType.FAVORITES -> {
                        val serverId = previous.platform.subsonicServerId
                        val page = if (serverId == null) {
                            SubsonicSearch.searchFavorites(query, nextPage)
                        } else {
                            SubsonicSearch.searchFavorites(query, nextPage, serverId)
                        }
                        if (requestGeneration != generation) return@launch
                        remoteViewState.update { current ->
                            current.copy(
                                items = (current.items + page.items).distinctBy { it.id },
                                page = nextPage, hasMore = page.hasMore, isLoading = false, error = null,
                            )
                        }
                    }
                    OnlineSearchType.PLAYLISTS -> {
                        val result: LxPage<SearchPlaylist> = if (previous.platform.isMusicServer) {
                            val serverId = previous.platform.subsonicServerId
                            val page = if (serverId == null) {
                                SubsonicSearch.searchPlaylists(query, nextPage)
                            } else {
                                SubsonicSearch.searchPlaylists(query, nextPage, serverId)
                            }
                            LxPage(page.items, page.hasMore)
                        } else {
                            val lxSource = previous.platform.lxSource
                                ?: error("${previous.platform.displayName}暂不支持歌单搜索")
                            val page = LxPlaylistClient.search(query, lxSource, nextPage).getOrThrow()
                            LxPage(page.items.map { it.toSearchPlaylist() }, page.hasMore)
                        }
                        if (requestGeneration != generation) return@launch
                        remoteViewState.update { current ->
                            current.copy(
                                playlists = (current.playlists + result.items).distinctBy { it.id },
                                page = nextPage, hasMore = result.hasMore, isLoading = false, error = null,
                            )
                        }
                    }
                    OnlineSearchType.ARTISTS -> {
                        val result: LxPage<SearchArtist> = if (previous.platform.isMusicServer) {
                            val serverId = previous.platform.subsonicServerId
                            val page = if (serverId == null) {
                                SubsonicSearch.searchArtists(query, nextPage)
                            } else {
                                SubsonicSearch.searchArtists(query, nextPage, serverId)
                            }
                            LxPage(page.items, page.hasMore)
                        } else {
                            val lxSource = previous.platform.lxSource
                                ?: error("${previous.platform.displayName}暂不支持歌手搜索")
                            LxArtistClient.search(query, lxSource, nextPage).getOrThrow()
                        }
                        if (requestGeneration != generation) return@launch
                        remoteViewState.update { current ->
                            current.copy(
                                artists = (current.artists + result.items).distinctBy { it.id },
                                page = nextPage, hasMore = result.hasMore, isLoading = false, error = null,
                            )
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (requestGeneration == generation) {
                    remoteViewState.update { state ->
                        state.copy(isLoading = false, error = error.message ?: "搜索失败")
                    }
                }
            }
        }
    }

    suspend fun prepareSinglePlayback(selectedId: String): MediaMetadata? {
        val selectedItem = remoteViewState.value.items.firstOrNull { it.id == selectedId } ?: return null
        // 音乐服务器封面为本地可解析引用，无需逐首请求。
        if (remoteViewState.value.platform.isMusicServer) return selectedItem
        val selected = ensureCover(selectedItem)
        // 补封面的等待期间可能已经加载下一页，不能用旧快照覆盖新增结果。
        remoteViewState.update { state -> state.copy(items = state.items.map { if (it.id == selectedId) selected else it }) }
        return selected
    }

    private suspend fun ensureCover(item: MediaMetadata): MediaMetadata {
        val musicInfo = item.sourceData?.let { sourceData ->
            runCatching { com.dd3boh.outertune.source.lx.lxJson.decodeFromString<LxMusicInfo>(sourceData) }.getOrNull()
        } ?: return item
        return LxSearchClient.loadCover(musicInfo)?.let { item.copy(thumbnailUrl = it) } ?: item
    }

    private fun LxPlaylistInfo.toSearchPlaylist() = SearchPlaylist(
        id = "${source.sourceId}:$id",
        name = name,
        creator = creator,
        songCount = songCount,
        thumbnailUrl = thumbnailUrl,
        routeSource = source.sourceId,
        playlistId = id,
    )

    private companion object {
        const val KEY_SELECTED_PLATFORM = "selected_platform"
        const val KEY_SELECTED_SOURCE = "selected_source"
        const val KEY_SELECTED_TYPE = "selected_type"
        const val KEY_SCROLL_INDEX = "scroll_index"
        const val KEY_SCROLL_OFFSET = "scroll_offset"
        const val KEY_USER_SCROLLED = "user_scrolled"
    }
}

data class SearchScrollState(
    val platform: SearchPlatform,
    val type: OnlineSearchType,
    val index: Int = 0,
    val offset: Int = 0,
    val userScrolled: Boolean = false,
)

enum class OnlineSearchType(val displayName: String, val routeValue: String) {
    SONGS("歌曲", "songs"),
    PLAYLISTS("歌单", "playlists"),
    ARTISTS("歌手", "artists"),
    FAVORITES("收藏", "favorites");

    fun supportedBy(platform: SearchPlatform): Boolean = when (this) {
        SONGS -> true
        PLAYLISTS -> platform.supportsPlaylists
        ARTISTS -> platform.supportsArtists
        FAVORITES -> platform.supportsFavorites
    }

    companion object {
        fun fromRoute(value: String?): OnlineSearchType =
            entries.firstOrNull { it.routeValue == value } ?: SONGS
    }
}

data class LxSearchViewState(
    val localSongs: List<Song> = emptyList(),
    val localPlaylists: List<Playlist> = emptyList(),
    val localArtists: List<Artist> = emptyList(),
    val items: List<MediaMetadata> = emptyList(),
    val playlists: List<SearchPlaylist> = emptyList(),
    val artists: List<SearchArtist> = emptyList(),
    val platform: SearchPlatform = SearchPlatform.KUWO,
    val type: OnlineSearchType = OnlineSearchType.SONGS,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
)

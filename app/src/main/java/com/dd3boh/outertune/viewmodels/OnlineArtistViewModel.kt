package com.dd3boh.outertune.viewmodels

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.toMediaMetadata
import com.dd3boh.outertune.source.lx.LxArtistSongsClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.source.subsonic.SubsonicClient
import com.dd3boh.outertune.source.subsonic.SubsonicServerStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnlineArtistState(
    val songs: List<MediaMetadata> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

/** 在线歌手详情：按来源与远端歌手 ID 读取曲目，只用于浏览与播放。 */
@HiltViewModel
class OnlineArtistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val application: Application,
) : ViewModel() {
    val routeSource = savedStateHandle.get<String>("source").orEmpty()
    private val artistId = savedStateHandle.get<String>("id").orEmpty()
    val artistName = savedStateHandle.get<String>("name").orEmpty()
    private val source = LxSearchSource.entries.firstOrNull { it.sourceId == routeSource }
    private val subsonicServerId = routeSource.takeIf { it.startsWith("subsonic:") }?.removePrefix("subsonic:")
    private val mutableState = MutableStateFlow(OnlineArtistState())
    val state = mutableState.asStateFlow()
    private var loadJob: Job? = null

    init {
        loadMore()
    }

    fun loadMore() {
        val previous = mutableState.value
        if (previous.loading || (previous.page > 0 && !previous.hasMore)) return
        if (artistId.isBlank()) {
            mutableState.update { it.copy(error = "歌手参数无效") }
            return
        }
        if (subsonicServerId == null && source == null) {
            mutableState.update { it.copy(error = "该歌手来源暂不可用") }
            return
        }
        mutableState.update { it.copy(loading = true, error = null) }
        loadJob = viewModelScope.launch {
            try {
                val nextPage = previous.page + 1
                val page = if (subsonicServerId != null) {
                    val account = SubsonicServerStore.get(application).getServer(subsonicServerId)
                        ?: error("该音乐服务器已不可用，请重新选择平台")
                    // Subsonic 艺人曲目一次返回全部结果，不分页。
                    OnlineArtistState(
                        songs = if (nextPage == 1) SubsonicClient(account).artistSongs(artistId) else emptyList(),
                        page = 1,
                        hasMore = false,
                    )
                } else {
                    val result = LxArtistSongsClient.songs(source!!, artistId, artistName, nextPage).getOrThrow()
                    OnlineArtistState(
                        songs = result.items.map { it.toMediaMetadata() },
                        page = nextPage,
                        hasMore = result.hasMore,
                    )
                }
                mutableState.update { current ->
                    current.copy(
                        songs = (current.songs + page.songs).distinctBy { it.id },
                        page = page.page,
                        hasMore = page.hasMore,
                        loading = false,
                        error = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(loading = false, error = error.message ?: "歌手歌曲加载失败") }
            }
        }
    }
}

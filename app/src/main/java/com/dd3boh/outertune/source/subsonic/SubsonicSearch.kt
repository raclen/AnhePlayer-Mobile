package com.dd3boh.outertune.source.subsonic

import com.dd3boh.outertune.App
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.SearchArtist
import com.dd3boh.outertune.source.SearchPlaylist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** 音乐服务器搜索结果页；[hasMore] 表示至少一台服务器本页返回满额。 */
internal data class SubsonicSearchPage<T>(
    val items: List<T>,
    val hasMore: Boolean,
)

/** 音乐服务器作为统一搜索平台时的歌曲、歌单、收藏与歌手搜索。 */
internal object SubsonicSearch {
    const val PAGE_SIZE = 15

    const val NOT_CONFIGURED_MESSAGE = "尚未添加音乐服务器，请前往设置添加"
    const val SEARCH_FAILED_MESSAGE = "音乐服务器搜索失败，请检查服务器连接和账号权限"

    suspend fun searchSongs(query: String, page: Int): SubsonicSearchPage<MediaMetadata> =
        searchAll(query, page, { it.id }) { account, text, count, offset ->
            SubsonicClient(account).searchSongs(text, count, offset)
        }

    suspend fun searchSongs(query: String, page: Int, serverId: String): SubsonicSearchPage<MediaMetadata> =
        searchServer(serverId, query, page, { it.id }) { account, text, count, offset ->
            SubsonicClient(account).searchSongs(text, count, offset)
        }

    suspend fun searchPlaylists(query: String, page: Int): SubsonicSearchPage<SearchPlaylist> =
        searchAll(query, page, { it.id }) { account, text, count, offset ->
            SubsonicClient(account).searchPlaylists(text, count, offset)
                .map { playlist -> playlist.toSearchPlaylist(account) }
        }

    suspend fun searchPlaylists(query: String, page: Int, serverId: String): SubsonicSearchPage<SearchPlaylist> =
        searchServer(serverId, query, page, { it.id }) { account, text, count, offset ->
            SubsonicClient(account).searchPlaylists(text, count, offset)
                .map { playlist -> playlist.toSearchPlaylist(account) }
        }

    suspend fun searchFavorites(query: String, page: Int): SubsonicSearchPage<MediaMetadata> =
        searchAll(query, page, { it.id }) { account, text, count, offset ->
            SubsonicClient(account).searchFavorites(text, count, offset)
        }

    suspend fun searchFavorites(query: String, page: Int, serverId: String): SubsonicSearchPage<MediaMetadata> =
        searchServer(serverId, query, page, { it.id }) { account, text, count, offset ->
            SubsonicClient(account).searchFavorites(text, count, offset)
        }

    suspend fun searchArtists(query: String, page: Int): SubsonicSearchPage<SearchArtist> =
        searchAll(query, page, { it.id }) { account, text, count, offset ->
            SubsonicClient(account).searchArtists(text, count, offset)
                .map { artist -> artist.toSearchArtist(account) }
        }

    suspend fun searchArtists(query: String, page: Int, serverId: String): SubsonicSearchPage<SearchArtist> =
        searchServer(serverId, query, page, { it.id }) { account, text, count, offset ->
            SubsonicClient(account).searchArtists(text, count, offset)
                .map { artist -> artist.toSearchArtist(account) }
        }

    private suspend fun <T> searchAll(
        query: String,
        page: Int,
        identity: (T) -> String,
        fetch: suspend (SubsonicServerAccount, String, Int, Int) -> List<T>,
    ): SubsonicSearchPage<T> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return SubsonicSearchPage(emptyList(), false)
        require(page >= 1) { "搜索页码无效" }
        val servers = SubsonicServerStore.get(App.instance).servers.value
        if (servers.isEmpty()) throw IllegalStateException(NOT_CONFIGURED_MESSAGE)
        return aggregate(servers, keyword, page, identity, fetch)
    }

    private suspend fun <T> searchServer(
        serverId: String,
        query: String,
        page: Int,
        identity: (T) -> String,
        fetch: suspend (SubsonicServerAccount, String, Int, Int) -> List<T>,
    ): SubsonicSearchPage<T> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return SubsonicSearchPage(emptyList(), false)
        require(page >= 1) { "搜索页码无效" }
        val store = SubsonicServerStore.get(App.instance)
        if (store.servers.value.isEmpty()) throw IllegalStateException(NOT_CONFIGURED_MESSAGE)
        val account = store.getServer(serverId)
            ?: throw IllegalStateException("该音乐服务器已不可用，请重新选择平台")
        return aggregate(listOf(account), keyword, page, identity, fetch)
    }

    internal suspend fun <T> aggregate(
        servers: List<SubsonicServerAccount>,
        query: String,
        page: Int,
        identity: (T) -> String,
        fetch: suspend (SubsonicServerAccount, String, Int, Int) -> List<T>,
    ): SubsonicSearchPage<T> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return SubsonicSearchPage(emptyList(), false)
        require(page >= 1) { "搜索页码无效" }
        require(servers.isNotEmpty()) { NOT_CONFIGURED_MESSAGE }
        val offset = (page - 1) * PAGE_SIZE
        // 单台服务器失败不能拖垮其他服务器；全部失败才返回统一的脱敏错误。
        val results = coroutineScope {
            servers.map { account ->
                async {
                    try {
                        Result.success(fetch(account, keyword, PAGE_SIZE, offset))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                }
            }.awaitAll()
        }
        val pages = results.mapNotNull { it.getOrNull() }
        if (pages.isEmpty()) throw IllegalStateException(SEARCH_FAILED_MESSAGE)
        return SubsonicSearchPage(
            items = pages.flatten().distinctBy(identity),
            hasMore = pages.any { it.size >= PAGE_SIZE },
        )
    }

    private fun SubsonicPlaylist.toSearchPlaylist(account: SubsonicServerAccount) = SearchPlaylist(
        id = "subsonic:${account.id}:$id",
        name = name,
        songCount = songCount,
        thumbnailUrl = SubsonicArtwork.reference(account.id, coverArt),
        routeSource = "subsonic:${account.id}",
        playlistId = id,
    )

    private fun SubsonicArtist.toSearchArtist(account: SubsonicServerAccount) = SearchArtist(
        id = "subsonic:${account.id}:$id",
        name = name,
        routeSource = "subsonic:${account.id}",
        artistId = id,
        thumbnailUrl = SubsonicArtwork.reference(account.id, coverArt),
        songCount = null,
        albumCount = albumCount.takeIf { it > 0 },
    )

    internal fun artistThumbnail(serverId: String, coverArt: String?): String? =
        SubsonicArtwork.reference(serverId, coverArt)
}

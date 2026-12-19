package com.dd3boh.outertune.source.subsonic

import com.dd3boh.outertune.App
import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** 音乐服务器搜索结果页；[hasMore] 表示至少一台服务器本页返回满额。 */
internal data class SubsonicSearchPage(
    val items: List<MediaMetadata>,
    val hasMore: Boolean,
)

/** 音乐服务器作为统一搜索平台时的曲目搜索，聚合全部已配置服务器。 */
internal object SubsonicSearch {
    const val PAGE_SIZE = 15

    const val NOT_CONFIGURED_MESSAGE = "尚未添加音乐服务器，请前往设置添加"
    const val SEARCH_FAILED_MESSAGE = "音乐服务器搜索失败，请检查服务器连接和账号权限"

    suspend fun searchSongs(query: String, page: Int): SubsonicSearchPage {
        val keyword = query.trim()
        if (keyword.isEmpty()) return SubsonicSearchPage(emptyList(), false)
        require(page >= 1) { "搜索页码无效" }
        val servers = SubsonicServerStore.get(App.instance).servers.value
        if (servers.isEmpty()) throw IllegalStateException(NOT_CONFIGURED_MESSAGE)
        return searchSongs(servers, keyword, page) { account, text, count, offset ->
            SubsonicClient(account).searchSongs(text, count, offset)
        }
    }

    suspend fun searchSongs(query: String, page: Int, serverId: String): SubsonicSearchPage {
        val keyword = query.trim()
        if (keyword.isEmpty()) return SubsonicSearchPage(emptyList(), false)
        require(page >= 1) { "搜索页码无效" }
        val store = SubsonicServerStore.get(App.instance)
        if (store.servers.value.isEmpty()) throw IllegalStateException(NOT_CONFIGURED_MESSAGE)
        val account = store.getServer(serverId)
            ?: throw IllegalStateException("该音乐服务器已不可用，请重新选择平台")
        return searchSongs(listOf(account), keyword, page) { server, text, count, offset ->
            SubsonicClient(server).searchSongs(text, count, offset)
        }
    }

    internal suspend fun searchSongs(
        servers: List<SubsonicServerAccount>,
        query: String,
        page: Int,
        fetch: suspend (SubsonicServerAccount, String, Int, Int) -> List<MediaMetadata>,
    ): SubsonicSearchPage {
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
            items = pages.flatten().distinctBy { it.id },
            hasMore = pages.any { it.size >= PAGE_SIZE },
        )
    }
}

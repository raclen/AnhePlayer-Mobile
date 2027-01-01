package com.dd3boh.outertune.source

import com.dd3boh.outertune.source.lx.LxPlaylistClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.source.subsonic.SubsonicServerAccount

/** 统一搜索平台：洛雪公开平台与已配置音乐服务器共用同一套搜索页与结果列表。 */
data class SearchPlatform(
    val platformId: String,
    val displayName: String,
    val lxSource: LxSearchSource? = null,
    val subsonicServerId: String? = null,
) {
    val supportsPlaylists: Boolean
        get() = if (isMusicServer) true else lxSource?.let(LxPlaylistClient::supports) == true

    val supportsArtists: Boolean
        get() = isMusicServer || lxSource != null

    /** 收藏搜索仅对已配置的音乐服务器开放。 */
    val supportsFavorites: Boolean
        get() = isMusicServer

    val isMusicServer: Boolean
        get() = platformId == "music_server" || subsonicServerId != null

    companion object {
        val KUGOU = SearchPlatform("kg", "酷狗", LxSearchSource.KUGOU)
        val NETEASE = SearchPlatform("wy", "网易云", LxSearchSource.NETEASE)
        val QQ = SearchPlatform("tx", "QQ 音乐", LxSearchSource.QQ)
        val KUWO = SearchPlatform("kw", "酷我", LxSearchSource.KUWO)
        val QISHUI = SearchPlatform("qs", "汽水", LxSearchSource.QISHUI)

        private val lxPlatforms = listOf(KUGOU, NETEASE, QQ, KUWO, QISHUI)

        fun musicServer(account: SubsonicServerAccount): SearchPlatform = SearchPlatform(
            platformId = "music_server:${account.id}",
            displayName = account.name.ifBlank { "音乐服务器" },
            subsonicServerId = account.id,
        )

        // 仅展示已配置的服务器，且排在公开平台之后；未配置时不占用搜索平台栏。
        fun entries(servers: List<SubsonicServerAccount>): List<SearchPlatform> =
            lxPlatforms + servers.map(::musicServer)

        fun resolveInitial(
            routeId: String?,
            preferredId: String?,
            servers: List<SubsonicServerAccount> = emptyList(),
        ): SearchPlatform? =
            fromId(routeId, servers)
                ?: fromId(preferredId, servers)
                ?: entries(servers).firstOrNull()

        fun fromId(id: String?, servers: List<SubsonicServerAccount> = emptyList()): SearchPlatform? =
            id?.takeIf(String::isNotBlank)?.let { value ->
                when {
                    value == "music_server" -> servers.firstOrNull()?.let(::musicServer)
                    value.startsWith("music_server:") -> servers.firstOrNull { "music_server:${it.id}" == value }?.let(::musicServer)
                    else -> lxPlatforms.firstOrNull { it.platformId == value }
                }
            }
    }
}

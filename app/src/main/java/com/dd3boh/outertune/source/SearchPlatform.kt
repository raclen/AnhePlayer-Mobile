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
        get() = lxSource?.let(LxPlaylistClient::supports) == true

    val isMusicServer: Boolean
        get() = platformId == "music_server" || subsonicServerId != null

    companion object {
        val KUGOU = SearchPlatform("kg", "酷狗", LxSearchSource.KUGOU)
        val NETEASE = SearchPlatform("wy", "网易云", LxSearchSource.NETEASE)
        val QQ = SearchPlatform("tx", "QQ 音乐", LxSearchSource.QQ)
        val KUWO = SearchPlatform("kw", "酷我", LxSearchSource.KUWO)
        val QISHUI = SearchPlatform("qs", "汽水", LxSearchSource.QISHUI)

        private val lxPlatforms = listOf(KUGOU, NETEASE, QQ, KUWO, QISHUI)
        private val unconfiguredMusicServer = SearchPlatform("music_server", "音乐服务器")

        fun musicServer(account: SubsonicServerAccount): SearchPlatform = SearchPlatform(
            platformId = "music_server:${account.id}",
            displayName = account.name.ifBlank { "音乐服务器" },
            subsonicServerId = account.id,
        )

        fun entries(servers: List<SubsonicServerAccount>): List<SearchPlatform> =
            (if (servers.isEmpty()) listOf(unconfiguredMusicServer) else servers.map(::musicServer)) + lxPlatforms

        fun fromId(id: String?, servers: List<SubsonicServerAccount> = emptyList()): SearchPlatform? =
            id?.takeIf(String::isNotBlank)?.let { value ->
                when {
                    value == "music_server" -> servers.firstOrNull()?.let(::musicServer) ?: unconfiguredMusicServer
                    value.startsWith("music_server:") -> servers.firstOrNull { "music_server:${it.id}" == value }?.let(::musicServer)
                    else -> lxPlatforms.firstOrNull { it.platformId == value }
                }
            }
    }
}

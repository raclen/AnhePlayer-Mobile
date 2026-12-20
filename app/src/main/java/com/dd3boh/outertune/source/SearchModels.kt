package com.dd3boh.outertune.source

/** 统一搜索结果中的歌手条目，公开平台与音乐服务器共用。 */
data class SearchArtist(
    val id: String,
    val name: String,
    val thumbnailUrl: String? = null,
    val songCount: Int? = null,
    val albumCount: Int? = null,
    /** 详情路由来源：洛雪来源标识，或 `subsonic:<serverId>`。 */
    val routeSource: String = "",
    val artistId: String = "",
)

/** 统一搜索结果中的歌单条目，公开平台与音乐服务器共用。 */
data class SearchPlaylist(
    val id: String,
    val name: String,
    val creator: String = "",
    val songCount: Int? = null,
    val thumbnailUrl: String? = null,
    /** 详情路由来源：洛雪来源标识，或 `subsonic:<serverId>`。 */
    val routeSource: String,
    val playlistId: String,
)

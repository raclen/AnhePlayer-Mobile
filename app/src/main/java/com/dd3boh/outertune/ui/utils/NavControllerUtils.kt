package com.dd3boh.outertune.ui.utils

import androidx.navigation.NavController
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_SOURCE
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.lx.toplistRouteSummary
import com.dd3boh.outertune.utils.urlEncode

val NavController.canNavigateUp: Boolean
    get() = currentBackStackEntry?.destination?.parent?.route != null

fun NavController.backToMain() {
    do { navigateUp() } while (canNavigateUp)
}

fun songSearchRoute(query: String, source: String? = null, playlists: Boolean = false): String {
    val keyword = query.urlEncode()
    if (source == KUGOU_CONCEPT_SOURCE) return "kugou/search?query=$keyword"
    return buildString {
        append("search/$keyword")
        val arguments = buildList {
            source?.takeIf { it.isNotBlank() }?.let { add("source=${it.urlEncode()}") }
            if (playlists) add("type=playlists")
        }
        if (arguments.isNotEmpty()) append("?").append(arguments.joinToString("&"))
    }
}

fun onlinePlaylistRoute(playlist: LxPlaylistInfo): String = buildString {
    append("online_playlist/${playlist.source.sourceId}/${playlist.id.urlEncode()}?title=${playlist.name.urlEncode()}")
    appendOnlineSummary(cover = playlist.thumbnailUrl, subtitle = playlist.creator.takeIf { it.isNotBlank() }?.let { "创建者：$it" })
}

// 私人歌单详情不把账号 ID、Cookie、标题或封面写入导航状态。
internal fun accountPlaylistRoute(playlist: LxPlaylistInfo, accountScope: String): String =
    "online_playlist/${playlist.source.sourceId}/${playlist.id.urlEncode()}?kind=account&accountScope=${accountScope.urlEncode()}"

fun onlineToplistRoute(topList: com.dd3boh.outertune.source.lx.LxTopListInfo): String = buildString {
    append("online_playlist/${topList.source.sourceId}/${topList.id.urlEncode()}?title=${topList.name.urlEncode()}&kind=toplist")
    appendOnlineSummary(cover = topList.thumbnailUrl, subtitle = topList.updateFrequency, description = topList.description)
}

// 只把有界的公开摘要放进导航状态，进入页面不额外取榜单说明。
private fun StringBuilder.appendOnlineSummary(cover: String?, subtitle: String?, description: String? = null) {
    if (!cover.isNullOrBlank() && cover.length <= 2048) append("&cover=${cover.urlEncode()}")
    if (!subtitle.isNullOrBlank()) append("&subtitle=${subtitle.take(120).urlEncode()}")
    if (!description.isNullOrBlank()) append("&description=${toplistRouteSummary(description).urlEncode()}")
}

fun MediaMetadata.artistBrowseRoute(artist: MediaMetadata.Artist): String? {
    // 在线歌手没有可供本地详情页查询的 ID；入库生成的 ID 也不是平台歌手 ID。
    return if (isLocal && !artist.id.isNullOrBlank()) {
        "artist/${artist.id.urlEncode()}"
    } else {
        artist.name.takeIf { it.isNotBlank() }?.let { songSearchRoute(it, source) }
    }
}

fun MediaMetadata.albumBrowseRoute(): String? {
    val album = album ?: return null
    return if (isLocal && album.id.isNotBlank()) {
        "album/${album.id.urlEncode()}"
    } else {
        album.title.takeIf { it.isNotBlank() }?.let { songSearchRoute(it, source) }
    }
}

package com.dd3boh.outertune.source.netease

import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxPage
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException

internal const val NETEASE_PLAYLIST_PAGE_SIZE = 50

internal data class NeteasePlaylistPage(val items: List<LxPlaylistInfo>, val nextOffset: Int?)
internal data class NeteasePlaylistTracks(val title: String, val ids: List<String>)

internal object NeteasePlaylists {
    fun userPage(body: String, offset: Int): NeteasePlaylistPage {
        val root = checked(body)
        val rows = root["playlist"] as? JsonArray ?: invalid()
        val more = when (root.text("more")) {
            "true" -> true
            "false" -> false
            else -> invalid()
        }
        if (more && rows.isEmpty()) invalid()
        val playlists = rows.map { entry ->
            val row = entry as? JsonObject ?: invalid()
            val id = row.text("id")?.takeIf(::isNeteaseId) ?: invalid()
            val cover = row.text("coverImgUrl")?.replaceFirst("http://", "https://")
                ?.takeIf { it.startsWith("https://") }
            LxPlaylistInfo(
                id = id,
                name = row.text("name").orEmpty().ifBlank { "未命名歌单" },
                source = LxSearchSource.NETEASE,
                creator = (row["creator"] as? JsonObject)?.text("nickname").orEmpty(),
                songCount = row.text("trackCount")?.toIntOrNull()?.takeIf { it >= 0 },
                thumbnailUrl = cover,
            )
        }
        // 首屏可能额外返回「我喜欢的音乐」；offset 不计入这张额外歌单。
        return NeteasePlaylistPage(playlists.distinctBy { it.id }, (offset + NETEASE_PLAYLIST_PAGE_SIZE).takeIf { more })
    }

    fun trackIds(body: String, playlistId: String): NeteasePlaylistTracks {
        val details = checked(body)["playlist"] as? JsonObject ?: invalid()
        if (details.text("id") != playlistId) invalid()
        val rows = details["trackIds"] as? JsonArray ?: invalid()
        if ((details.text("trackCount")?.toIntOrNull() ?: rows.size) > rows.size) invalid()
        val ids = rows.map { (it as? JsonObject)?.text("id")?.takeIf(::isNeteaseId) ?: invalid() }
        return NeteasePlaylistTracks(details.text("name").orEmpty(), ids)
    }

    fun songs(body: String, ids: List<String>, hasMore: Boolean): LxPage<LxMusicInfo> {
        val rows = checked(body)["songs"] as? JsonArray ?: invalid()
        val byId = rows.mapNotNull { (it as? JsonObject)?.let(LxSearchClient::parseNeteaseMusicInfo) }
            .associateBy { it.songmid }
        // 接口返回顺序不固定；按歌单原序还原，也保留重复出现的曲目。
        val songs = ids.mapNotNull(byId::get)
        if (songs.size != ids.size || songs.any { it.name.isBlank() }) invalid()
        return LxPage(songs, hasMore)
    }

    private fun checked(body: String): JsonObject {
        val root = Json.parseToJsonElement(body) as? JsonObject ?: invalid()
        when (root.text("code")) {
            "200" -> return root
            "301", "401" -> throw NeteaseLoginExpired()
            else -> invalid()
        }
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun invalid(): Nothing = throw IOException("网易云歌单数据不完整，请稍后重试")
}

internal fun isNeteaseId(value: String): Boolean = (value.toLongOrNull() ?: 0) > 0 && value.all { it in '0'..'9' }

package com.dd3boh.outertune.source.qishui

import com.dd3boh.outertune.source.lx.LxPage
import com.dd3boh.outertune.source.lx.qishuiCleanText
import com.dd3boh.outertune.source.lx.qishuiLunaTrack
import com.dd3boh.outertune.source.lx.qishuiSearchTrack
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val QISHUI_CAR_PLAYLIST_PATH = "/playlist/detail/"

internal fun qishuiPlaylistId(value: String): String = value.takeIf {
    it.length in 1..30 && it.all { ch -> ch in '0'..'9' } && it.any { ch -> ch != '0' }
} ?: throw QishuiProtocolException("汽水歌单参数无效")

internal suspend fun readQishuiCarPlaylistPage(
    playlist: QishuiCarPlaylist,
    cursor: String?,
    readDirectory: suspend (JsonObject) -> JsonObject,
    readAccount: suspend (JsonObject) -> JsonObject,
): QishuiPlaylistTracks {
    val liked = playlist.type == 1
    val currentCursor = cursor ?: if (liked) "" else "0"
    val body = buildJsonObject {
        put("playlist_id", qishuiPlaylistId(playlist.item.id))
        put("owner_id", playlist.ownerId.orEmpty())
        put("count", 100)
        put("cursor", currentCursor)
        if (liked) put("type", 1) else put("type", JsonNull)
    }
    // 仅明确公开的普通歌单使用客户端令牌，不把账号请求失败当作改用匿名请求的理由。
    val data = if (playlist.usesPublicDirectory) readDirectory(body) else readAccount(body)
    return parseQishuiPlaylistPage(
        data, currentCursor, car = true, expectedCount = playlist.item.songCount.takeIf { cursor == null },
    )
}

internal fun qishuiBoolean(value: String): Boolean? = when (value.lowercase()) {
    "true", "1" -> true
    "false", "0" -> false
    else -> null
}

internal fun parseQishuiPlaylistPage(
    data: JsonObject,
    currentCursor: String?,
    car: Boolean,
    expectedCount: Int? = null,
): QishuiPlaylistTracks {
    val rows = (if (car) {
        data.carArray("media_entities") ?: data.carArray("media_list")
    } else {
        data.carArray("media_resources")
    }) ?: throw QishuiProtocolException("汽水未返回歌单歌曲列表，请稍后重试")
    val songs = rows.mapNotNull { row ->
        val item = row as? JsonObject ?: return@mapNotNull null
        val entity = item.carObj("entity")
        val track = item.carObj("track_entity")
            ?: entity?.carObj("media")?.carObj("track_entity")
            ?: entity?.carObj("track_entity")
            ?: entity?.carObj("track_wrapper")?.carObj("track")
            ?: entity?.carObj("track")
            ?: item.carObj("track_wrapper")?.carObj("track")
            ?: item.carObj("track")
            ?: item.takeIf { it.carObj("base_info") != null || it.carText("id").isNotBlank() }
            ?: return@mapNotNull null
        if (track.carObj("base_info") != null) {
            try {
                qishuiSearchTrack(track)
            } catch (_: IllegalStateException) {
                null
            }
        } else {
            qishuiLunaTrack(track)
        }
    }
    val playlist = data.carObj("playlist")
    val base = playlist?.carObj("base_info") ?: playlist
    val next = data.carText("next_cursor").takeIf(String::isNotBlank)
    val moreFlag = data.carText("has_more")
    val hasMore = if (moreFlag.isBlank()) {
        !car && next != null && next != currentCursor && next != "0"
    } else {
        qishuiBoolean(moreFlag) ?: throw QishuiProtocolException("汽水歌单分页状态异常，请稍后重试")
    }
    if (hasMore && (next == null || next == currentCursor || (car && next == "0"))) {
        throw QishuiProtocolException("汽水歌单的下一页没有前进，请稍后重试")
    }
    if (songs.isEmpty() && (rows.isNotEmpty() || hasMore)) {
        throw QishuiProtocolException("汽水返回的歌单歌曲无法识别，请稍后重试")
    }
    val detailCount = playlist?.carObj("resource_cnt")?.carText("track_cnt")?.toIntOrNull()
        ?: base?.carText("count_tracks")?.toIntOrNull()
    if (songs.isEmpty() && currentCursor in setOf(null, "", "0") && (detailCount ?: expectedCount ?: 0) > 0) {
        throw QishuiProtocolException("歌单有歌曲，但汽水未返回可读取的曲目，请刷新后重试")
    }
    return QishuiPlaylistTracks(
        title = qishuiCleanText(base?.carText("title").orEmpty().ifBlank { base?.carText("name").orEmpty() }),
        songs = LxPage(songs, hasMore),
        nextCursor = next.takeIf { hasMore },
    )
}

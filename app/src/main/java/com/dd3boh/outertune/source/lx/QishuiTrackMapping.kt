package com.dd3boh.outertune.source.lx

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

private val searchTags = Regex("<[^>]+>")

/**
 * 车机公共目录把 vid 放在 player_info 中（顶层也可能有）。
 * 只读取标识字段，不复制 player_info 的 URL、token 或播放凭据。
 */
private fun JsonObject.qishuiTrackVid(): String = qishuiText("vid").ifBlank {
    ((this["preview"] as? JsonObject)?.qishuiText("vid")).orEmpty()
}.ifBlank {
    val playerInfo = this["player_info"] as? JsonObject ?: return@ifBlank ""
    playerInfo.qishuiText("vid").ifBlank {
        (playerInfo["full"] as? JsonObject)?.qishuiText("vid").orEmpty()
    }.ifBlank {
        (playerInfo["preview"] as? JsonObject)?.qishuiText("vid").orEmpty()
    }
}

/**
 * 音质档位只保留 br / size / quality 三个目录字段。
 * 车机目录把整曲档位放在 player_info.full.bit_rates，预览档位在 player_info.preview.bit_rates。
 */
private fun JsonObject.qishuiTrackBitRates(): JsonArray? {
    fun sanitize(entries: JsonElement?): JsonArray? {
        val rows = entries as? JsonArray ?: return null
        val cleaned = rows.mapNotNull { entry ->
            val item = entry as? JsonObject ?: return@mapNotNull null
            buildJsonObject {
                item["br"]?.let { put("br", it) }
                item["size"]?.let { put("size", it) }
                item.qishuiText("quality").takeIf(String::isNotBlank)?.let { put("quality", JsonPrimitive(it)) }
            }.takeIf { it.isNotEmpty() }
        }
        return cleaned.takeIf { it.isNotEmpty() }?.let { JsonArray(it) }
    }
    sanitize(this["bit_rates"])?.let { return it }
    val playerInfo = this["player_info"] as? JsonObject ?: return null
    return sanitize((playerInfo["full"] as? JsonObject)?.get("bit_rates"))
        ?: sanitize((playerInfo["preview"] as? JsonObject)?.get("bit_rates"))
}

/**
 * 公共搜索与账号歌单使用两套上游目录结构，但都必须映射成洛雪脚本可消费的 track。
 * 这里只保留目录字段和脚本需要的 vid / bit_rates，不复制 player_info、preview 等播放凭据。
 */
internal fun qishuiSearchTrack(track: JsonObject): LxMusicInfo {
    val base = track["base_info"] as? JsonObject
        ?: throw IllegalStateException("汽水搜索结果缺少歌曲信息，请稍后重试")
    // JSON 整数也按原始文本取值，不经过 Double，避免 19 位歌曲 ID 精度丢失。
    val songId = base.qishuiText("id").takeIf(String::isNotBlank)
        ?: throw IllegalStateException("汽水搜索结果缺少歌曲 ID，请稍后重试")
    val title = qishuiCleanText(base.qishuiText("name")).takeIf(String::isNotBlank)
        ?: throw IllegalStateException("汽水搜索结果缺少歌曲名称，请稍后重试")
    val related = track["related_info"] as? JsonObject
    val artists = (related?.get("artist_links") as? JsonArray).orEmpty().mapNotNull { artist ->
        val item = artist as? JsonObject ?: return@mapNotNull null
        val name = qishuiCleanText(item.qishuiText("name")).takeIf(String::isNotBlank) ?: return@mapNotNull null
        JsonObject(mapOf("id" to JsonPrimitive(item.qishuiText("id")), "name" to JsonPrimitive(name)))
    }
    val singer = artists.joinToString(" / ") { it.qishuiText("name") }.ifBlank { "未知歌手" }
    val album = related?.get("album_link") as? JsonObject
    val albumName = qishuiCleanText(album?.qishuiText("name").orEmpty())
    val albumId = album?.qishuiText("id")?.takeIf(String::isNotBlank)
    val picUrl = QishuiSearchClient.coverUrl((track["display_info"] as? JsonObject)?.get("cover_url"))
    val duration = base.qishuiText("duration_ms").toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
        ?.div(1000)?.takeIf { it <= Int.MAX_VALUE }
    val seconds = duration?.roundToInt()
    val interval = seconds?.let { "%02d:%02d".format(it / 60, it % 60) }
    // 映射为现有脚本兼容的 track 形状，只保留目录字段；player_info 等播放凭据不得持久化。
    val raw = JsonObject(buildMap {
        put("id", JsonPrimitive(songId))
        put("name", JsonPrimitive(title))
        put("artists", JsonArray(artists))
        put("singer", JsonPrimitive(singer))
        put("albumName", JsonPrimitive(albumName))
        put("album", JsonObject(buildMap {
            put("name", JsonPrimitive(albumName))
            albumId?.let { put("id", JsonPrimitive(it)) }
            picUrl?.let { put("url_cover", JsonPrimitive(it)) }
        }))
        duration?.let { put("duration", JsonPrimitive(it)) }
        interval?.let { put("interval", JsonPrimitive(it)) }
        track.qishuiTrackVid().takeIf(String::isNotBlank)?.let { put("vid", JsonPrimitive(it)) }
        track.qishuiTrackBitRates()?.let { put("bit_rates", it) }
    })
    return LxMusicInfo(
        id = "qs_$songId", songmid = songId, name = title, singer = singer,
        source = LxSearchSource.QISHUI.sourceId, interval = interval,
        meta = LxMusicMeta(songId = songId, albumName = albumName, albumId = albumId, picUrl = picUrl),
        // 汽水 bit_rates 不冒充洛雪 qualitys，仍由脚本决定播放音质。
        raw = raw,
    )
}

/** 账号歌单详情返回的是精简 track，字段与公共搜索不同。 */
internal fun qishuiLunaTrack(track: JsonObject): LxMusicInfo? {
    val songId = track.qishuiText("id").takeIf(String::isNotBlank) ?: return null
    val title = qishuiCleanText(track.qishuiText("name").ifBlank { track.qishuiText("trackName") })
        .takeIf(String::isNotBlank) ?: return null
    val artists = (track["artists"] as? JsonArray).orEmpty().mapNotNull { artist ->
        val item = artist as? JsonObject ?: return@mapNotNull null
        val name = qishuiCleanText(
            item.qishuiText("name").ifBlank {
                item.qishuiText("simple_display_name").ifBlank {
                    (item["user_info"] as? JsonObject)?.qishuiText("nickname").orEmpty()
                }
            },
        ).takeIf(String::isNotBlank) ?: return@mapNotNull null
        JsonObject(buildMap {
            item.qishuiText("id").takeIf(String::isNotBlank)?.let { put("id", JsonPrimitive(it)) }
            put("name", JsonPrimitive(name))
        })
    }
    val singer = artists.joinToString(" / ") { it.qishuiText("name") }.ifBlank { "未知歌手" }
    val album = track["album"] as? JsonObject
    val albumName = qishuiCleanText(album?.qishuiText("name").orEmpty())
    val albumId = album?.qishuiText("id")?.takeIf(String::isNotBlank)
    val picUrl = QishuiSearchClient.coverUrl(album?.get("url_cover"))
    val durationMs = track.qishuiText("duration").toDoubleOrNull()?.toLong()
        ?: track.qishuiText("duration_ms").toDoubleOrNull()?.toLong()
    val duration = durationMs?.takeIf { it >= 0 }?.div(1000.0)?.takeIf { it <= Int.MAX_VALUE }
    val seconds = duration?.roundToInt()
    val interval = seconds?.let { "%02d:%02d".format(it / 60, it % 60) }
    val raw = buildJsonObject {
        put("id", JsonPrimitive(songId))
        put("name", JsonPrimitive(title))
        put("artists", JsonArray(artists))
        put("singer", JsonPrimitive(singer))
        put("albumName", JsonPrimitive(albumName))
        put("album", buildJsonObject {
            put("name", JsonPrimitive(albumName))
            albumId?.let { put("id", JsonPrimitive(it)) }
            picUrl?.let { put("url_cover", JsonPrimitive(it)) }
        })
        duration?.let { put("duration", JsonPrimitive(it)) }
        interval?.let { put("interval", JsonPrimitive(it)) }
        track.qishuiTrackVid().takeIf(String::isNotBlank)?.let { put("vid", JsonPrimitive(it)) }
        track.qishuiText("media_type").takeIf(String::isNotBlank)?.let { put("media_type", JsonPrimitive(it)) }
        // 只保留音质档位本身，避免未来上游在 track 内追加 URL、token 等字段后随队列持久化。
        track.qishuiTrackBitRates()?.let { put("bit_rates", it) }
    }
    return LxMusicInfo(
        id = "qs_$songId", songmid = songId, name = title, singer = singer,
        source = LxSearchSource.QISHUI.sourceId, interval = interval,
        meta = LxMusicMeta(songId = songId, albumName = albumName, albumId = albumId, picUrl = picUrl),
        raw = raw,
    )
}

internal fun qishuiCleanText(value: String): String = value.replace(searchTags, "")
    .replace("&nbsp;", " ").replace("&amp;", "&").trim()

internal fun JsonObject.qishuiText(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

internal fun JsonElement.qishuiText(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

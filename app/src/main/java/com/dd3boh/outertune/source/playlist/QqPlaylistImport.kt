package com.dd3boh.outertune.source.playlist

import android.text.Html
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxPlaylistClient
import com.dd3boh.outertune.source.lx.LxPlaylistHttpResponse
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.toMediaMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

internal object QqPlaylistImport {
    private const val PAGE_SIZE = 200
    // 公共导入有独立的资源上限，异常响应不能无限翻页。
    private const val MAX_TRACKS = 10_000
    private const val TIMEOUT_MS = 45_000L
    private val validMid = Regex("[A-Za-z0-9]{1,32}")

    suspend fun load(
        playlistId: String,
        fetch: suspend (Long, Int, Int) -> LxPlaylistHttpResponse = LxPlaylistClient::fetchQqMusicu,
    ): ImportedPlaylist {
        val id = playlistId.toLongOrNull()?.takeIf { it > 0 } ?: throw IOException("QQ 音乐歌单 ID 无效")
        return withTimeoutOrNull(TIMEOUT_MS) { read(id, fetch) }
            ?: throw IOException("QQ 音乐歌单读取超时，请稍后重试")
    }

    private suspend fun read(id: Long, fetch: suspend (Long, Int, Int) -> LxPlaylistHttpResponse): ImportedPlaylist {
        val songs = mutableListOf<MediaMetadata>()
        var offset = 0
        var title = ""
        var coverUrl: String? = null
        var skipped = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val response = try {
                fetch(id, offset, PAGE_SIZE)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                throw IOException("QQ 音乐歌单请求失败，请检查网络或稍后重试")
            }
            if (response.status !in 200..299) invalid()
            val root = try {
                lxJson.parseToJsonElement(response.body) as? JsonObject ?: invalid()
            } catch (_: SerializationException) {
                invalid()
            }
            val envelope = root.obj("req_0") ?: invalid()
            if (root.text("code") != "0" || envelope.text("code") != "0") invalid()
            val data = envelope.obj("data") ?: invalid()
            if (data.text("code") == "-100006" || data.text("subcode") == "4000") {
                throw IOException("QQ 音乐歌单不可读取，请确认歌单存在且已公开")
            }
            val info = data.obj("dirinfo") ?: invalid()
            val rows = data["songlist"] as? JsonArray ?: invalid()
            val total = data.text("total_song_num")?.toIntOrNull() ?: invalid()
            val more = data.text("hasmore")?.toIntOrNull() ?: invalid()
            if (data.text("code") != "0" || data.text("subcode")?.let { it != "0" } == true ||
                info.text("id")?.toLongOrNull() != id || total < 0 || more !in 0..1 || rows.size > PAGE_SIZE
            ) invalid()

            val nextOffset = offset + rows.size
            if (maxOf(total, nextOffset) > MAX_TRACKS) throw IOException("QQ 音乐歌单曲目数超出导入上限")
            if ((more == 1 && (rows.isEmpty() || nextOffset >= total)) || (more == 0 && nextOffset != total)) {
                throw IOException("QQ 音乐歌单返回的曲目不完整，请稍后重试")
            }
            if (offset == 0) {
                title = info.text("title")?.let(::displayText).orEmpty()
                coverUrl = (info.text("picurl") ?: info.text("logo"))?.toHttpUrlOrNull()
                    ?.takeIf { it.isHttps && it.host == "y.gtimg.cn" }?.toString()
            }
            // 保留预览原顺序与重复项，不用解析成功的条数计算下一页。
            for (row in rows) {
                val track = (row as? JsonObject)?.let(::track)
                if (track == null) skipped++ else songs += track
            }
            if (more == 0) break
            offset = nextOffset
        }
        currentCoroutineContext().ensureActive()
        if (songs.isEmpty()) throw IOException("QQ 音乐歌单没有可导入的歌曲")
        return ImportedPlaylist(title.ifBlank { "QQ 音乐歌单 $id" }, coverUrl, PlaylistPlatform.QQ, songs, skipped)
    }

    private fun track(row: JsonObject): MediaMetadata? {
        val mid = row.text("mid")?.takeIf(validMid::matches) ?: return null
        val info = LxSearchClient.parseQqMusicInfo(row)?.takeIf { it.songmid == mid && it.name.isNotBlank() } ?: return null
        val numericId = row.text("id")?.takeIf { it.toLongOrNull()?.let { value -> value > 0 } == true }
        val mediaMid = row.obj("file")?.text("media_mid")?.takeIf(validMid::matches)
        val albumMid = row.obj("album")?.text("mid")?.takeIf(validMid::matches)
        val base = lxJson.encodeToJsonElement(info).jsonObject
        // 只保存目录字段；数字 ID 和媒体 MID 给音源脚本，不替换本地歌曲身份。
        val sourceData = buildJsonObject {
            base.forEach { (key, value) -> put(key, value) }
            numericId?.let { put("songId", it) }
            mediaMid?.let { put("strMediaMid", it) }
            albumMid?.let { put("albumMid", it) }
            put("meta", buildJsonObject {
                base.getValue("meta").jsonObject.forEach { (key, value) -> put(key, value) }
                numericId?.let { put("id", it) }
                mediaMid?.let { put("strMediaMid", it) }
                albumMid?.let { put("albumMid", it) }
            })
        }
        return info.toMediaMetadata(sourceData = sourceData.toString())
    }

    private fun displayText(value: String): String =
        if ('&' in value || '<' in value) Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim() else value

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)

    private fun invalid(): Nothing = throw IOException("QQ 音乐歌单接口响应异常，请稍后重试")
}

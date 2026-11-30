package com.dd3boh.outertune.source.playlist

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxMusicMeta
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.toMediaMetadata
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

internal class LxPlaylistFormatException(message: String) : IOException(message)

internal object LxPlaylistFile {
    // Android 端解析后还要容纳 JSON 树与歌曲模型，限制解压后而不只是磁盘上的大小。
    private const val MAX_BYTES = 8 * 1024 * 1024
    private val sources = setOf("kw", "kg", "tx", "wy", "mg")
    private fun invalid(): Nothing = throw LxPlaylistFormatException("无法识别洛雪歌单，请选择导出的歌单，而不是设置或完整备份。")

    fun read(input: InputStream): List<ImportedPlaylist> {
        val buffered = input.buffered()
        buffered.mark(2)
        val gzip = buffered.read() == 0x1f && buffered.read() == 0x8b
        buffered.reset()
        val text = (if (gzip) GZIPInputStream(buffered) else buffered).use { stream ->
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val count = stream.read(chunk)
                if (count == -1) break
                if (out.size() + count > MAX_BYTES) throw LxPlaylistFormatException("歌单内容超过 8 MB，请在洛雪中分歌单导出。")
                out.write(chunk, 0, count)
            }
            out.toString("UTF-8").removePrefix("\uFEFF")
        }
        val root = try {
            lxJson.parseToJsonElement(text) as? JsonObject ?: invalid()
        } catch (_: SerializationException) {
            invalid()
        }
        val type = root.text("type") ?: invalid()
        val sheets = when (type) {
            "playListPart", "playListPart_v2" -> listOf(root["data"] as? JsonObject ?: invalid())
            "playList", "playList_v2" -> (root["data"] as? JsonArray ?: invalid()).map { it as? JsonObject ?: invalid() }
            else -> invalid()
        }
        val v2 = type.endsWith("_v2")
        return sheets.mapIndexed { index, sheet ->
            val rows = sheet["list"] as? JsonArray ?: invalid()
            val seen = HashSet<String>()
            val songs = rows.mapNotNull { row -> (row as? JsonObject)?.toSong(v2)?.takeIf { seen.add(it.id) } }
            ImportedPlaylist(
                title = sheet.text("name") ?: "未命名歌单 ${index + 1}",
                coverUrl = songs.firstNotNullOfOrNull { it.thumbnailUrl },
                platform = PlaylistPlatform.LX_FILE,
                songs = songs,
                skipped = rows.size - songs.size,
            )
        }
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)
        ?.takeIf { it.isString || it.longOrNull != null }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    private fun JsonObject.url(key: String) = text(key)?.let {
        when {
            it.startsWith("https://", true) -> it
            it.startsWith("http://", true) -> "https://" + it.substring(7)
            else -> null
        }
    }

    private fun JsonObject.toSong(v2: Boolean): MediaMetadata? {
        val source = text("source")?.takeIf { it in sources } ?: return null
        val title = text("name") ?: return null
        val meta = if (v2) this["meta"] as? JsonObject ?: return null else this
        val songmid = meta.text(if (v2) "songId" else "songmid")
        val hash = meta.text("hash")
        val id = when (source) {
            "kg" -> hash
            "mg" -> meta.text("copyrightId") ?: songmid
            else -> songmid
        } ?: return null
        val album = meta.text("albumName").orEmpty()
        val cover = meta.url(if (v2) "picUrl" else "img")
        val info = LxMusicInfo(
            id = "${source}_$id", songmid = songmid ?: id, name = title,
            singer = text("singer") ?: "未知歌手", source = source, interval = text("interval"),
            hash = hash, mid = id.takeIf { source == "tx" }, musicId = id.takeIf { source == "wy" },
            meta = LxMusicMeta(songId = songmid ?: id, albumName = album, albumId = meta.text("albumId"), picUrl = cover),
        )
        val types = (meta[if (v2) "qualitys" else "types"] as? JsonArray).orEmpty().mapNotNull { value ->
            val q = value as? JsonObject ?: return@mapNotNull null
            val type = q.text("type") ?: return@mapNotNull null
            buildJsonObject {
                put("type", type)
                q.text("size")?.let { put("size", it) }
                q.text("hash")?.let { put("hash", it) }
            }
        }
        val byType = buildJsonObject {
            (meta[if (v2) "_qualitys" else "_types"] as? JsonObject)?.forEach { (type, value) ->
                if (type.isNotBlank() && value is JsonObject) put(type, buildJsonObject {
                    value.text("size")?.let { put("size", it) }
                    value.text("hash")?.let { put("hash", it) }
                })
            }
        }
        // 只携带目录和取流所需字段。v2 meta 和旧式扁平字段都供用户现有音源读取。
        val fields = buildJsonObject {
            when (source) {
                "kg" -> {
                    put("hash", id)
                    meta.text("albumAudioId")?.let { put("albumAudioId", it) }
                }
                "tx" -> for (key in listOf("strMediaMid", "albumMid")) meta.text(key)?.let { put(key, it) }
                "mg" -> {
                    for (key in listOf("copyrightId", "contentId")) meta.text(key)?.let { put(key, it) }
                    for (key in listOf("lrcUrl", "mrcUrl", "trcUrl")) meta.url(key)?.let { put(key, it) }
                }
            }
        }
        val numericId = if (source == "tx") meta.text(if (v2) "id" else "songId") else null
        val base = lxJson.encodeToJsonElement(info).jsonObject
        val data = buildJsonObject {
            base.forEach { (key, value) -> put(key, value) }
            fields.forEach { (key, value) -> put(key, value) }
            put("meta", buildJsonObject {
                base.getValue("meta").jsonObject.forEach { (key, value) -> put(key, value) }
                fields.forEach { (key, value) -> put(key, value) }
                numericId?.let { put("id", it) }
                put("qualitys", JsonArray(types))
                put("_qualitys", byType)
            })
            numericId?.let { put("songId", it) }
            put("albumName", album)
            info.meta.albumId?.let { put("albumId", it) }
            cover?.let { put("img", it) }
            put("types", JsonArray(types))
            put("_types", byType)
            put("typeUrl", JsonObject(emptyMap()))
        }
        return info.toMediaMetadata(sourceId = id, sourceData = data.toString())
    }
}

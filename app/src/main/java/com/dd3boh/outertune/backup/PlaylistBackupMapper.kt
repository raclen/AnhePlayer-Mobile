package com.dd3boh.outertune.backup

import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.radio.RadioStation
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxMusicMeta
import com.dd3boh.outertune.source.lx.LxQuality
import com.dd3boh.outertune.source.lx.LxQualityInfo
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.toDurationSeconds
import com.dd3boh.outertune.source.lx.toMediaMetadata
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class BackupSheet(
    val id: String,
    val title: String,
    val musicList: List<JsonObject>,
)

data class BackupData(
    val version: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val musicSheets: List<BackupSheet>,
)

internal object PlaylistBackupMapper {
    const val DEFAULT_FAVORITE_SHEET_ID = "favorite"
    const val RADIO_FAVORITE_SHEET_ID = "__radio_favorite__"
    const val RADIO_BROWSER_PLATFORM = "radio-browser"

    private val syncablePlatforms = setOf("wy", "tx", "kg", "kw", "qs", "mg")
    private val json = Json { ignoreUnknownKeys = true }

    fun parseBackupJson(raw: String): BackupData {
        val root = json.parseToJsonElement(raw) as? JsonObject
            ?: throw IllegalArgumentException("不支持的备份文件格式")
        val version = (root["version"] as? JsonPrimitive)?.intOrNull
        val sheetsEl = root["musicSheets"] as? JsonArray
            ?: throw IllegalArgumentException("不支持的备份文件格式")
        if (version != null && version != 1) {
            throw IllegalArgumentException("不支持的备份文件格式")
        }
        val sheets = sheetsEl.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id").ifBlank { return@mapNotNull null }
            val title = obj.str("title").ifBlank { "未命名歌单" }
            val list = (obj["musicList"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            BackupSheet(id = id, title = title, musicList = list)
        }
        val createdAt = (root["createdAt"] as? JsonPrimitive)?.longOrNull ?: System.currentTimeMillis()
        return BackupData(version = 1, createdAt = createdAt, musicSheets = sheets)
    }

    fun encodeBackupJson(data: BackupData): String {
        val obj = buildJsonObject {
            put("version", 1)
            put("createdAt", data.createdAt)
            put(
                "musicSheets",
                buildJsonArray {
                    data.musicSheets.forEach { sheet ->
                        add(
                            buildJsonObject {
                                put("id", sheet.id)
                                put("title", sheet.title)
                                put("musicList", JsonArray(sheet.musicList))
                            },
                        )
                    }
                },
            )
        }
        return json.encodeToString(obj)
    }

    /** 双路 FNV-1a 哈希（与桌面端 hashText 完全一致） */
    fun hashText(raw: String): String {
        var h1 = 0x811c9dc5u
        var h2 = 0x9e3779b9u
        for (i in raw.indices) {
            val ch = raw[i].code.toUInt()
            h1 = (h1 xor ch) * 0x01000193u
            h2 = (h2 xor ch) * 0x85ebca6bu
        }
        return h1.toString(16).padStart(8, '0') +
            h2.toString(16).padStart(8, '0') +
            raw.length.toString(16)
    }

    /** 计算歌单集合规范化哈希（与桌面端 computeSheetsHash 格式对齐） */
    fun computeSheetsHash(sheets: List<BackupSheet>): String {
        val canonical = buildJsonArray {
            sheets.forEach { sheet ->
                add(
                    buildJsonObject {
                        put("id", sheet.id)
                        put("title", sheet.title)
                        put(
                            "keys",
                            buildJsonArray {
                                sheet.musicList.forEach { item ->
                                    val platform = item.str("platform")
                                    val id = item.str("id")
                                    add(JsonPrimitive("$platform\u0000$id"))
                                }
                            },
                        )
                    },
                )
            }
        }
        return hashText(json.encodeToString(canonical))
    }

    /** 合并本地与远程歌单：保留双方歌单及歌曲并去重 */
    fun mergeBackupSheets(
        localSheets: List<BackupSheet>,
        remoteSheets: List<BackupSheet>,
    ): List<BackupSheet> {
        val merged = mutableListOf<BackupSheet>()
        val usedRemoteIndexes = HashSet<Int>()

        fun findMatchingRemoteIndex(localSheet: BackupSheet): Int {
            val byId = remoteSheets.indexOfFirst { it.id == localSheet.id }
            if (byId >= 0 && byId !in usedRemoteIndexes) return byId

            if (localSheet.id == DEFAULT_FAVORITE_SHEET_ID || localSheet.id == RADIO_FAVORITE_SHEET_ID) {
                return -1
            }
            return remoteSheets.indices.firstOrNull { idx ->
                idx !in usedRemoteIndexes &&
                    remoteSheets[idx].id != DEFAULT_FAVORITE_SHEET_ID &&
                    remoteSheets[idx].id != RADIO_FAVORITE_SHEET_ID &&
                    remoteSheets[idx].title == localSheet.title
            } ?: -1
        }

        fun mergeItems(primary: List<JsonObject>, secondary: List<JsonObject>): List<JsonObject> {
            val seen = HashSet<String>()
            val result = ArrayList<JsonObject>(primary.size + secondary.size)
            for (item in primary + secondary) {
                val key = "${item.str("platform")}\u0000${item.str("id")}"
                if (seen.add(key)) {
                    result.add(item)
                }
            }
            return result
        }

        for (localSheet in localSheets) {
            val remoteIdx = findMatchingRemoteIndex(localSheet)
            if (remoteIdx >= 0) {
                usedRemoteIndexes.add(remoteIdx)
                val remoteSheet = remoteSheets[remoteIdx]
                merged.add(
                    BackupSheet(
                        id = localSheet.id,
                        title = localSheet.title,
                        musicList = mergeItems(localSheet.musicList, remoteSheet.musicList),
                    ),
                )
            } else {
                merged.add(localSheet.copy(musicList = localSheet.musicList.toList()))
            }
        }

        remoteSheets.forEachIndexed { idx, remoteSheet ->
            if (idx !in usedRemoteIndexes) {
                merged.add(remoteSheet.copy(musicList = remoteSheet.musicList.toList()))
            }
        }
        return merged
    }

    /** 将备份条目转为 Android MediaMetadata（仅处理支持的在线音源歌曲） */
    fun jsonItemToMediaMetadata(item: JsonObject): MediaMetadata? {
        val platform = item.str("platform").takeIf { it in syncablePlatforms } ?: return null
        val rawId = item.str("id").ifBlank { return null }
        val title = item.str("title", "name").ifBlank { return null }
        val singer = item.str("artist", "singer").ifBlank { "未知歌手" }
        val metaObj = item["meta"] as? JsonObject
        val albumName = item.str("album", "albumName").ifBlank { metaObj?.str("albumName").orEmpty() }
        val albumId = item.str("albumId").ifBlank { metaObj?.str("albumId").orEmpty() }.ifBlank { null }
        val artwork = item.httpsUrl("artwork", "img", "picUrl")
            ?: metaObj?.httpsUrl("picUrl", "img")

        val intervalText = item.str("interval").takeIf { it.isNotBlank() }
        val durationSec = item.durationSeconds()
            ?: intervalText.toDurationSeconds().takeIf { it > 0 }
            ?: -1
        val interval = intervalText ?: durationSec.takeIf { it > 0 }?.let { "%02d:%02d".format(it / 60, it % 60) }

        val songmid = item.str("songmid").ifBlank { metaObj?.str("songId").orEmpty() }.ifBlank { rawId }
        val hash = item.str("hash").ifBlank { if (platform == "kg") rawId else "" }.ifBlank { null }
        val mid = item.str("mid").ifBlank { if (platform == "tx") songmid else "" }.ifBlank { null }
        val musicId = item.str("musicId").ifBlank { if (platform == "wy") rawId else "" }.ifBlank { null }
        val rawObj = item["raw"] as? JsonObject

        val qualitysArray = (metaObj?.get("qualitys") as? JsonArray)
            ?: (item["types"] as? JsonArray)
            ?: buildJsonArray { add(buildJsonObject { put("type", "128k") }) }
        val qualityMapObj = (metaObj?.get("_qualitys") as? JsonObject)
            ?: (item["_types"] as? JsonObject)
            ?: buildJsonObject { put("128k", buildJsonObject {}) }

        val qualities = qualitysArray.mapNotNull { q ->
            val qObj = q as? JsonObject ?: return@mapNotNull null
            val type = qObj.str("type").ifBlank { return@mapNotNull null }
            LxQuality(type = type, size = qObj.str("size").ifBlank { null })
        }.ifEmpty { listOf(LxQuality("128k")) }
        val qualityMap = qualityMapObj.mapNotNull { (k, v) ->
            if (k.isBlank() || v !is JsonObject) null else k to LxQualityInfo(v.str("size").ifBlank { null })
        }.toMap().ifEmpty { mapOf("128k" to LxQualityInfo()) }

        val info = LxMusicInfo(
            id = "${platform}_$rawId",
            songmid = songmid,
            name = title,
            singer = singer,
            source = platform,
            interval = interval,
            meta = LxMusicMeta(
                songId = songmid,
                albumName = albumName,
                albumId = albumId,
                picUrl = artwork,
                qualitys = qualities,
                _qualitys = qualityMap,
            ),
            hash = hash,
            mid = mid,
            musicId = musicId,
            raw = rawObj,
        )

        val base = lxJson.encodeToJsonElement(LxMusicInfo.serializer(), info).jsonObject
        val extraFields = listOf(
            "strMediaMid",
            "albumMid",
            "songId",
            "rid",
            "vid",
            "albumAudioId",
            "copyrightId",
            "contentId",
            "lrcUrl",
            "mrcUrl",
            "trcUrl",
        )
        val sourceDataObj = buildJsonObject {
            base.forEach { (k, v) -> put(k, v) }
            extraFields.forEach { key ->
                item[key]?.takeUnless { it is JsonNull }?.let { put(key, it) }
            }
            put(
                "meta",
                buildJsonObject {
                    base.getValue("meta").jsonObject.forEach { (k, v) -> put(k, v) }
                    extraFields.forEach { key ->
                        (metaObj?.get(key) ?: item[key])?.takeUnless { it is JsonNull }?.let { put(key, it) }
                    }
                    put("qualitys", qualitysArray)
                    put("_qualitys", qualityMapObj)
                },
            )
            put("albumName", albumName)
            albumId?.let { put("albumId", it) }
            artwork?.let { put("img", it) }
            put("types", qualitysArray)
            put("_types", qualityMapObj)
            put("typeUrl", JsonObject(emptyMap()))
        }

        val artists = singer.split(" / ", "/", "、", ",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf("未知歌手") }
            .map { MediaMetadata.Artist(id = null, name = it) }

        return MediaMetadata(
            id = "${platform}_$rawId",
            title = title,
            artists = artists,
            duration = durationSec,
            thumbnailUrl = artwork,
            album = albumName.takeIf { it.isNotBlank() }?.let {
                MediaMetadata.Album(id = albumId ?: "$platform:$albumName", title = it)
            },
            genre = null,
            source = platform,
            sourceId = rawId,
            sourceData = sourceDataObj.toString(),
        )
    }

    /** 将 Android Room Song 导出为桌面端兼容的 IMusicItem JSON */
    fun songToBackupJson(song: Song): JsonObject? {
        if (song.song.isLocal) return null
        val platform = song.song.source?.takeIf { SourceCapabilities.isLx(it) } ?: return null
        val rawId = song.song.sourceId?.takeIf { it.isNotBlank() }
            ?: song.id.removePrefix("${platform}_").takeIf { it.isNotBlank() }
            ?: return null

        val sourceObj = song.song.sourceData?.let { raw ->
            runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        }
        val artistText = song.artists.joinToString(" / ") { it.name }.ifBlank {
            sourceObj?.str("singer").orEmpty()
        }
        val albumTitle = song.album?.title ?: song.song.albumName.orEmpty()
        val artwork = song.thumbnailUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val durationSec = song.song.duration.takeIf { it > 0 }

        return buildJsonObject {
            // 保留洛雪播放所需的辅助字段（songmid/hash/mid/musicId/raw/types 等）
            sourceObj?.forEach { (k, v) ->
                if (k != "id" && k != "platform") {
                    put(k, v)
                }
            }
            put("id", rawId)
            put("platform", platform)
            put("title", song.title)
            put("artist", artistText)
            put("album", albumTitle)
            artwork?.let { put("artwork", it) }
            durationSec?.let { put("duration", it) }
        }
    }

    fun radioStationToBackupJson(station: RadioStation): JsonObject? {
        val uuid = station.stationUuid.trim().ifBlank { return null }
        val playUrl = station.playUrl.ifBlank { return null }
        return buildJsonObject {
            put("platform", RADIO_BROWSER_PLATFORM)
            put("id", uuid)
            put("title", station.displayTitle)
            put("artist", station.displaySubtitle)
            station.favicon?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let {
                put("artwork", it)
            }
            put("url", playUrl)
            put(
                "radioBrowser",
                buildJsonObject {
                    put("country", station.country.orEmpty())
                    put("countryCode", station.countryCode.orEmpty())
                    put("language", station.language.orEmpty())
                    put("tags", buildJsonArray { station.tagList.forEach { add(JsonPrimitive(it)) } })
                    put("codec", station.codec.orEmpty())
                    put("bitrate", station.bitrate)
                    put("isHls", station.isHlsStream)
                    station.homepage?.let { put("homepage", it) }
                    put("clickCount", station.clickCount)
                    put("clickTrend", 0)
                    put("votes", station.votes)
                },
            )
        }
    }

    fun backupJsonToRadioStation(item: JsonObject): RadioStation? {
        if (item.str("platform") != RADIO_BROWSER_PLATFORM) return null
        val uuid = item.str("id").ifBlank { return null }
        val playUrl = item.httpsUrl("url") ?: return null
        val title = item.str("title", "name").ifBlank { "未命名电台" }
        val rb = item["radioBrowser"] as? JsonObject
        val tags = (rb?.get("tags") as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
            ?.joinToString(",")
        return RadioStation(
            stationUuid = uuid,
            name = title,
            url = playUrl,
            urlResolved = playUrl,
            homepage = rb?.httpsUrl("homepage"),
            favicon = item.httpsUrl("artwork", "favicon"),
            tags = tags,
            country = rb?.str("country")?.ifBlank { null },
            countryCode = rb?.str("countryCode")?.ifBlank { null },
            language = rb?.str("language")?.ifBlank { null },
            codec = rb?.str("codec")?.ifBlank { null },
            bitrate = (rb?.get("bitrate") as? JsonPrimitive)?.intOrNull ?: 0,
            hls = if ((rb?.get("isHls") as? JsonPrimitive)?.booleanOrNull == true) 1 else 0,
            votes = (rb?.get("votes") as? JsonPrimitive)?.intOrNull ?: 0,
            clickCount = (rb?.get("clickCount") as? JsonPrimitive)?.intOrNull ?: 0,
            lastCheckOk = 1,
        )
    }

    private fun JsonObject.str(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            val p = this[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            if (p.isString || p.longOrNull != null || p.contentOrNull != null) {
                p.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
            } else null
        }.orEmpty()

    private fun JsonObject.httpsUrl(vararg keys: String): String? =
        str(*keys).takeIf { it.isNotBlank() }?.let { raw ->
            when {
                raw.startsWith("https://", ignoreCase = true) -> raw
                raw.startsWith("http://", ignoreCase = true) -> "https://" + raw.substring(7)
                else -> null
            }
        }

    private fun JsonObject.durationSeconds(): Int? {
        val prim = this["duration"] as? JsonPrimitive ?: return null
        prim.intOrNull?.let { sec -> return sec.takeIf { it > 0 } }
        return prim.contentOrNull?.toDurationSeconds()?.takeIf { it > 0 }
    }
}

package com.dd3boh.outertune.backup

import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.radio.RadioStation
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_ID_PREFIX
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
import kotlinx.serialization.json.doubleOrNull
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

    private const val BACKUP_PLATFORM_KEY = "_backupPlatform"
    private const val BACKUP_ID_KEY = "_backupId"
    private val excludedSheetIds = setOf("__liked__", "__downloaded__")
    private val json = Json { ignoreUnknownKeys = true }

    fun parseBackupJson(raw: String): BackupData {
        val cleaned = raw.removePrefix("\uFEFF")
        val root = runCatching { json.parseToJsonElement(cleaned) as? JsonObject }.getOrNull()
            ?: throw IllegalArgumentException("不支持的备份文件格式")
        val format = (root["format"] as? JsonPrimitive)?.contentOrNull
        val version = (root["version"] as? JsonPrimitive)?.intOrNull
        val sheetsEl = (root["musicSheets"] as? JsonArray)
            ?: ((root["sections"] as? JsonObject)?.get("musicSheets") as? JsonArray)
                ?.takeIf { format == "musicfree-backup" }
            ?: throw IllegalArgumentException("不支持的备份文件格式")
        if (format != "musicfree-backup" && version != null && version != 1) {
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

    /**
     * 计算 Android 可管理条目的同步基线哈希：
     * - 将 MusicFree / 洛雪等平台显示名归一为稳定的 `(source, sourceId)` 键；
     * - 忽略桌面端本地音频等 Android 不入库的异构条目及空的隐藏电台歌单，避免拉取后产生误推送删除。
     */
    fun computeSyncSheetsHash(sheets: List<BackupSheet>): String {
        val normalized = mutableListOf<Triple<String, String, List<String>>>()
        var hasFavorite = false

        for (sheet in sheets) {
            if (sheet.id in excludedSheetIds) continue
            if (sheet.id == RADIO_FAVORITE_SHEET_ID) {
                val keys = sheet.musicList
                    .mapNotNull { item ->
                        backupJsonToRadioStation(item)?.let {
                            "$RADIO_BROWSER_PLATFORM\u0000${it.stationUuid.lowercase()}"
                        }
                    }
                    .distinct()
                if (keys.isNotEmpty()) {
                    normalized.add(Triple(RADIO_FAVORITE_SHEET_ID, "电台收藏", keys))
                }
                continue
            }

            val keys = sheet.musicList
                .mapNotNull { item ->
                    jsonItemToMediaMetadata(item)?.let { "${it.source}\u0000${it.sourceId}" }
                }
                .distinct()

            if (sheet.id == DEFAULT_FAVORITE_SHEET_ID) {
                if (!hasFavorite) {
                    hasFavorite = true
                    normalized.add(Triple(DEFAULT_FAVORITE_SHEET_ID, "默认收藏", keys))
                }
            } else {
                // 全部由桌面本地文件等异构条目构成的歌单不在 Android 建空壳，也不纳入同步哈希
                if (sheet.musicList.isNotEmpty() && keys.isEmpty()) continue
                normalized.add(Triple(sheet.id, sheet.title, keys))
            }
        }

        if (!hasFavorite) {
            normalized.add(Triple(DEFAULT_FAVORITE_SHEET_ID, "默认收藏", emptyList()))
        }

        val sorted = normalized.sortedBy { it.first }
        val canonical = buildJsonArray {
            sorted.forEach { (id, title, keys) ->
                add(
                    buildJsonObject {
                        put("id", id)
                        put("title", title)
                        put(
                            "keys",
                            buildJsonArray {
                                keys.forEach { add(JsonPrimitive(it)) }
                            },
                        )
                    },
                )
            }
        }
        return hashText(json.encodeToString(canonical))
    }

    /** 判断条目是否可由 Android 识别并纳入本地曲库/电台管理 */
    fun isAndroidSupportedItem(sheetId: String, item: JsonObject): Boolean =
        if (sheetId == RADIO_FAVORITE_SHEET_ID) {
            backupJsonToRadioStation(item) != null
        } else {
            jsonItemToMediaMetadata(item) != null
        }

    /** 生成用于跨端合并去重的规范化键（识别同源异名的平台标识与前缀 ID） */
    fun canonicalItemKey(sheetId: String, item: JsonObject): String {
        if (sheetId == RADIO_FAVORITE_SHEET_ID) {
            backupJsonToRadioStation(item)?.let {
                return "$RADIO_BROWSER_PLATFORM\u0000${it.stationUuid.lowercase()}"
            }
            return "raw:${item.str("platform")}\u0000${item.str("id")}"
        }
        jsonItemToMediaMetadata(item)?.let {
            return "${it.source}\u0000${it.sourceId}"
        }
        return "raw:${item.str("platform")}\u0000${item.str("id")}"
    }

    /**
     * 将本地歌单推送到远端前，合并保留远端原有的平台显示名字段及 Android 不支持的异构条目（如桌面本地音乐、其他插件源），
     * 避免 Android 同步或备份时误删远端 JSON 中无法入库的条目。
     */
    fun preparePushSheets(
        localSheets: List<BackupSheet>,
        remoteSheets: List<BackupSheet>,
    ): List<BackupSheet> {
        val result = mutableListOf<BackupSheet>()
        val usedRemoteIndexes = HashSet<Int>()

        for (localSheet in localSheets) {
            val remoteIdx = findMatchingRemoteSheetIndex(localSheet, remoteSheets, usedRemoteIndexes)
            if (remoteIdx >= 0) {
                usedRemoteIndexes.add(remoteIdx)
                val remoteSheet = remoteSheets[remoteIdx]
                val remoteSupportedByKey = LinkedHashMap<String, JsonObject>()
                val remoteForeignItems = ArrayList<JsonObject>()
                for (remoteItem in remoteSheet.musicList) {
                    if (isAndroidSupportedItem(remoteSheet.id, remoteItem)) {
                        remoteSupportedByKey.putIfAbsent(canonicalItemKey(remoteSheet.id, remoteItem), remoteItem)
                    } else {
                        remoteForeignItems.add(remoteItem)
                    }
                }
                val combined = ArrayList<JsonObject>(localSheet.musicList.size + remoteForeignItems.size)
                val seen = HashSet<String>()
                for (localItem in localSheet.musicList) {
                    val key = canonicalItemKey(localSheet.id, localItem)
                    if (seen.add(key)) {
                        combined.add(remoteSupportedByKey[key] ?: localItem)
                    }
                }
                for (foreignItem in remoteForeignItems) {
                    val key = canonicalItemKey(remoteSheet.id, foreignItem)
                    if (seen.add(key)) {
                        combined.add(foreignItem)
                    }
                }
                result.add(
                    BackupSheet(
                        id = localSheet.id,
                        title = localSheet.title,
                        musicList = combined,
                    ),
                )
            } else {
                result.add(localSheet.copy(musicList = localSheet.musicList.toList()))
            }
        }

        remoteSheets.forEachIndexed { idx, remoteSheet ->
            if (idx in usedRemoteIndexes) return@forEachIndexed
            val foreignItems = remoteSheet.musicList.filterNot { isAndroidSupportedItem(remoteSheet.id, it) }
            if (foreignItems.isNotEmpty()) {
                result.add(remoteSheet.copy(musicList = foreignItems))
            }
        }

        return result
    }

    /** 合并本地与远程歌单：按规范化曲目键去重，优先保留远端条目原始平台字段并保留异构条目 */
    fun mergeBackupSheets(
        localSheets: List<BackupSheet>,
        remoteSheets: List<BackupSheet>,
    ): List<BackupSheet> {
        val merged = mutableListOf<BackupSheet>()
        val usedRemoteIndexes = HashSet<Int>()

        fun mergeItems(sheetId: String, primary: List<JsonObject>, secondary: List<JsonObject>): List<JsonObject> {
            val secondaryByKey = LinkedHashMap<String, JsonObject>()
            for (item in secondary) {
                secondaryByKey.putIfAbsent(canonicalItemKey(sheetId, item), item)
            }
            val seen = HashSet<String>()
            val result = ArrayList<JsonObject>(primary.size + secondary.size)
            for (item in primary) {
                val key = canonicalItemKey(sheetId, item)
                if (seen.add(key)) {
                    result.add(secondaryByKey[key] ?: item)
                }
            }
            for (item in secondary) {
                val key = canonicalItemKey(sheetId, item)
                if (seen.add(key)) {
                    result.add(item)
                }
            }
            return result
        }

        for (localSheet in localSheets) {
            val remoteIdx = findMatchingRemoteSheetIndex(localSheet, remoteSheets, usedRemoteIndexes)
            if (remoteIdx >= 0) {
                usedRemoteIndexes.add(remoteIdx)
                val remoteSheet = remoteSheets[remoteIdx]
                merged.add(
                    BackupSheet(
                        id = localSheet.id,
                        title = localSheet.title,
                        musicList = mergeItems(localSheet.id, localSheet.musicList, remoteSheet.musicList),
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

    private fun findMatchingRemoteSheetIndex(
        localSheet: BackupSheet,
        remoteSheets: List<BackupSheet>,
        usedRemoteIndexes: Set<Int>,
    ): Int {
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

    /**
     * 将 MusicFree / 桌面端洛雪音源的平台名称归一为 Android 洛雪标准代码（wy/tx/kg/kw/mg/qs）。
     * 严格排除本地曲目、电台与酷狗概念版，保持来源边界隔离。
     */
    internal fun normalizeSyncPlatform(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || isExcludedPlatform(trimmed)) return null
        val lower = trimmed.lowercase()
        return when {
            lower == "wy" || lower == "netease" || lower == "163" || lower.endsWith("-wy") ||
                trimmed == "网易音乐" || trimmed.contains("网易云") || trimmed.contains("小芸") -> "wy"

            lower == "tx" || lower == "qq" || lower == "yqq" || lower == "qqmusic" ||
                lower == "tencent" || lower.endsWith("-tx") ||
                lower.contains("qq音乐") || lower.contains("qq 音乐") ||
                trimmed.contains("腾讯音乐") || trimmed.contains("小秋") -> "tx"

            lower == "kg" || lower == "kugou" || lower.endsWith("-kg") ||
                trimmed.contains("酷狗") || trimmed.contains("小枸") -> "kg"

            lower == "kw" || lower == "kuwo" || lower.endsWith("-kw") ||
                trimmed.contains("酷我") || trimmed.contains("小蜗") -> "kw"

            lower == "mg" || lower == "migu" || lower.endsWith("-mg") ||
                trimmed.contains("咪咕") || trimmed.contains("小蜜") -> "mg"

            lower == "qs" || lower == "qishui" || lower == "soda" ||
                lower.endsWith("-qs") || lower.endsWith("-qishui") ||
                trimmed.contains("汽水") -> "qs"

            else -> null
        }
    }

    private fun isExcludedPlatform(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase()
        return lower == "local" ||
            trimmed == "本地" ||
            trimmed == "本地音乐" ||
            lower == RADIO_BROWSER_PLATFORM ||
            lower == "kg_concept" ||
            trimmed.contains("概念") ||
            lower == "qsvip" ||
            lower == "qq svip"
    }

    private data class ResolvedItemOrigin(
        val platform: String,
        val cleanId: String,
        val backupPlatform: String,
        val backupId: String,
    )

    private fun resolveItemOrigin(item: JsonObject): ResolvedItemOrigin? {
        val rawPlatformField = item.str("platform")
        if (isExcludedPlatform(rawPlatformField)) return null

        val rawIdField = item.str("id").ifBlank { return null }
        val directPlatform = normalizeSyncPlatform(rawPlatformField)

        val atIndex = rawIdField.indexOf('@')
        val prefixText = if (atIndex > 0 && atIndex < rawIdField.length - 1) {
            rawIdField.substring(0, atIndex).trim()
        } else {
            ""
        }
        if (prefixText.isNotEmpty() && isExcludedPlatform(prefixText)) return null

        val idPrefixPlatform = prefixText.takeIf { it.isNotEmpty() }?.let(::normalizeSyncPlatform)
        val strippedId = if (idPrefixPlatform != null) rawIdField.substring(atIndex + 1).trim() else ""

        if (directPlatform != null && idPrefixPlatform != null && directPlatform != idPrefixPlatform) {
            return null
        }

        val platform = directPlatform
            ?: idPrefixPlatform
            ?: normalizeSyncPlatform(item.str("source"))
            ?: return null
        val cleanId = if (idPrefixPlatform == platform && strippedId.isNotBlank()) {
            strippedId
        } else {
            rawIdField
        }.ifBlank { return null }
        // 概念版曲目使用 kgc_ 前缀，绝不能被归一成洛雪 kg 曲目。
        if (platform == "kg" && cleanId.startsWith(KUGOU_CONCEPT_ID_PREFIX)) return null

        val backupPlatform = rawPlatformField
            .ifBlank { prefixText }
            .ifBlank { platform }

        return ResolvedItemOrigin(
            platform = platform,
            cleanId = cleanId,
            backupPlatform = backupPlatform,
            backupId = rawIdField,
        )
    }

    /** 将备份条目转为 Android MediaMetadata（兼容洛雪风格与 MusicFree 风格平台/ID） */
    fun jsonItemToMediaMetadata(item: JsonObject): MediaMetadata? {
        val origin = resolveItemOrigin(item) ?: return null
        val platform = origin.platform
        val cleanId = origin.cleanId

        val metaObj = item["meta"] as? JsonObject
        val rawObj = item["raw"] as? JsonObject
        val title = item.str("title", "name").ifBlank { return null }
        val singer = item.str("artist", "singer")
            .ifBlank {
                extractArtistsText(
                    item["artists"] ?: rawObj?.get("artists") ?: rawObj?.get("ar") ?: rawObj?.get("singer"),
                )
            }
            .ifBlank { "未知歌手" }

        val albumName = item.str("album", "albumName").ifBlank { metaObj?.str("albumName").orEmpty() }
        val albumId = item.str("albumId", "album_id")
            .ifBlank { metaObj?.str("albumId").orEmpty() }
            .ifBlank { null }
        val artwork = item.httpsUrl("artwork", "img", "picUrl", "coverImg")
            ?: metaObj?.httpsUrl("picUrl", "img")

        val intervalText = item.str("interval").takeIf { it.isNotBlank() }
        val durationSec = item.durationSeconds()
            ?: intervalText.toDurationSeconds().takeIf { it > 0 }
            ?: -1
        val interval = intervalText ?: durationSec.takeIf { it > 0 }?.let { "%02d:%02d".format(it / 60, it % 60) }

        val hash = item.str("hash", "HASH")
            .ifBlank { metaObj?.str("hash").orEmpty() }
            .ifBlank { rawObj?.str("hash", "HASH").orEmpty() }
            .ifBlank { if (platform == "kg") cleanId else "" }
            .ifBlank { null }
        if (platform == "kg" && hash?.startsWith(KUGOU_CONCEPT_ID_PREFIX) == true) return null
        val kwCleanId = cleanId.removePrefix("MUSIC_").removePrefix("music_")
        val rid = if (platform == "kw") {
            item.str("rid").removePrefix("MUSIC_").removePrefix("music_")
                .ifBlank { kwCleanId }
                .ifBlank { null }
        } else {
            item.str("rid").ifBlank { null }
        }
        val copyrightId = item.str("copyrightId")
            .ifBlank { metaObj?.str("copyrightId").orEmpty() }
            .ifBlank { rawObj?.str("copyrightId").orEmpty() }
            .ifBlank { null }
        val contentId = item.str("contentId")
            .ifBlank { metaObj?.str("contentId").orEmpty() }
            .ifBlank { rawObj?.str("contentId").orEmpty() }
            .ifBlank { null }

        val songmid = when (platform) {
            "tx" -> item.str("songmid", "mid")
                .ifBlank { metaObj?.str("songId").orEmpty() }
                .ifBlank { rawObj?.str("songmid", "mid").orEmpty() }
                .ifBlank { cleanId }
            "kg" -> item.str("songmid")
                .ifBlank { metaObj?.str("songId").orEmpty() }
                .ifBlank { hash ?: cleanId }
            "kw" -> item.str("songmid").removePrefix("MUSIC_").removePrefix("music_")
                .ifBlank { metaObj?.str("songId")?.removePrefix("MUSIC_")?.removePrefix("music_").orEmpty() }
                .ifBlank { rid ?: kwCleanId }
            "mg" -> item.str("songmid")
                .ifBlank { metaObj?.str("songId").orEmpty() }
                .ifBlank { copyrightId ?: cleanId }
            else -> item.str("songmid")
                .ifBlank { metaObj?.str("songId").orEmpty() }
                .ifBlank { cleanId }
        }

        val canonicalId = when (platform) {
            "kg" -> hash ?: cleanId
            "tx" -> songmid
            "kw" -> rid ?: kwCleanId
            "mg" -> copyrightId ?: songmid
            else -> cleanId
        }.ifBlank { return null }

        val mid = item.str("mid").ifBlank { if (platform == "tx") songmid else "" }.ifBlank { null }
        val musicId = item.str("musicId").removePrefix("MUSIC_").removePrefix("music_")
            .ifBlank { if (platform == "wy" || platform == "kw") canonicalId else "" }
            .ifBlank { null }
        val strMediaMid = item.str("strMediaMid", "mediaMid", "media_mid")
            .ifBlank { metaObj?.str("strMediaMid").orEmpty() }
            .ifBlank { rawObj?.str("strMediaMid", "media_mid").orEmpty() }
            .ifBlank { null }
        val albumMid = item.str("albumMid", "albummid")
            .ifBlank { metaObj?.str("albumMid").orEmpty() }
            .ifBlank { rawObj?.str("albumMid", "albummid").orEmpty() }
            .ifBlank { null }
        val albumAudioId = item.str("albumAudioId", "album_audio_id")
            .ifBlank { metaObj?.str("albumAudioId").orEmpty() }
            .ifBlank { rawObj?.str("albumAudioId", "album_audio_id", "audio_id").orEmpty() }
            .ifBlank { null }
        val txNumericSongId = if (platform == "tx") {
            item.str("songId", "songid").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                ?: metaObj?.str("id")?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                ?: rawObj?.str("songid", "id")?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                ?: cleanId.takeIf { it.isNotEmpty() && it.all(Char::isDigit) && it != songmid }
        } else {
            null
        }

        val mfQualities = parseMusicFreeQualities(item["qualities"] as? JsonObject)
        val qualitysArray = (metaObj?.get("qualitys") as? JsonArray)
            ?: (item["types"] as? JsonArray)
            ?: mfQualities?.first
            ?: buildJsonArray { add(buildJsonObject { put("type", "128k") }) }
        val qualityMapObj = (metaObj?.get("_qualitys") as? JsonObject)
            ?: (item["_types"] as? JsonObject)
            ?: mfQualities?.second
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
            id = "${platform}_$canonicalId",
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
            "media_mid",
            "albumMid",
            "songId",
            "rid",
            "MUSICRID",
            "DC_TARGETID",
            "vid",
            "albumAudioId",
            "copyrightId",
            "contentId",
            "lrc",
            "lrcUrl",
            "mrcUrl",
            "trcUrl",
        )
        val sourceDataObj = buildJsonObject {
            base.forEach { (k, v) -> put(k, v) }
            extraFields.forEach { key ->
                item[key]?.takeUnless { it is JsonNull }?.let { put(key, it) }
            }
            strMediaMid?.let { put("strMediaMid", it) }
            albumMid?.let { put("albumMid", it) }
            rid?.let { put("rid", it) }
            albumAudioId?.let { put("albumAudioId", it) }
            copyrightId?.let { put("copyrightId", it) }
            contentId?.let { put("contentId", it) }
            txNumericSongId?.let { put("songId", it) }
            put(
                "meta",
                buildJsonObject {
                    base.getValue("meta").jsonObject.forEach { (k, v) -> put(k, v) }
                    extraFields.forEach { key ->
                        (metaObj?.get(key) ?: item[key])?.takeUnless { it is JsonNull }?.let { put(key, it) }
                    }
                    hash?.let { put("hash", it) }
                    strMediaMid?.let { put("strMediaMid", it) }
                    albumMid?.let { put("albumMid", it) }
                    albumAudioId?.let { put("albumAudioId", it) }
                    copyrightId?.let { put("copyrightId", it) }
                    contentId?.let { put("contentId", it) }
                    txNumericSongId?.let { put("id", it) }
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
            put(BACKUP_PLATFORM_KEY, origin.backupPlatform)
            put(BACKUP_ID_KEY, origin.backupId)
        }

        val artists = singer.split(" / ", "/", "、", ",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf("未知歌手") }
            .map { MediaMetadata.Artist(id = null, name = it) }

        return MediaMetadata(
            id = "${platform}_$canonicalId",
            title = title,
            artists = artists,
            duration = durationSec,
            thumbnailUrl = artwork,
            album = albumName.takeIf { it.isNotBlank() }?.let {
                MediaMetadata.Album(id = albumId ?: "$platform:$albumName", title = it)
            },
            genre = null,
            source = platform,
            sourceId = canonicalId,
            sourceData = sourceDataObj.toString(),
        )
    }

    /** 将 Android Room Song 导出为桌面端兼容的 IMusicItem JSON（保留远端原有的平台名与 ID 形态） */
    fun songToBackupJson(song: Song): JsonObject? {
        if (song.song.isLocal) return null
        val platform = song.song.source?.takeIf { SourceCapabilities.isLx(it) } ?: return null
        val rawId = song.song.sourceId?.takeIf { it.isNotBlank() }
            ?: song.id.removePrefix("${platform}_").takeIf { it.isNotBlank() }
            ?: return null

        val sourceObj = song.song.sourceData?.let { raw ->
            runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        }
        val exportedPlatform = sourceObj?.str(BACKUP_PLATFORM_KEY)
            ?.takeIf { normalizeSyncPlatform(it) == platform }
            ?: platform
        val exportedId = sourceObj?.str(BACKUP_ID_KEY)
            ?.takeIf { it.isNotBlank() }
            ?: rawId

        val artistText = song.artists.joinToString(" / ") { it.name }.ifBlank {
            sourceObj?.str("singer").orEmpty()
        }
        val albumTitle = song.album?.title ?: song.song.albumName.orEmpty()
        val artwork = song.thumbnailUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val durationSec = song.song.duration.takeIf { it > 0 }

        return buildJsonObject {
            // 保留洛雪播放所需的辅助字段（songmid/hash/mid/musicId/raw/types 等），剥离内部备份元数据键
            sourceObj?.forEach { (k, v) ->
                if (k != "id" && k != "platform" && !k.startsWith("_backup")) {
                    put(k, v)
                }
            }
            put("id", exportedId)
            put("platform", exportedPlatform)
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

    private fun extractArtistsText(element: JsonElement?): String {
        val array = element as? JsonArray ?: return ""
        return array.mapNotNull { entry ->
            when (entry) {
                is JsonPrimitive -> entry.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                is JsonObject -> entry.str("name", "singername", "author_name").takeIf { it.isNotEmpty() }
                else -> null
            }
        }.joinToString(" / ")
    }

    private fun parseMusicFreeQualities(qualitiesObj: JsonObject?): Pair<JsonArray, JsonObject>? {
        if (qualitiesObj == null || qualitiesObj.isEmpty()) return null
        val mapped = LinkedHashMap<String, String?>()
        for ((rawKey, value) in qualitiesObj) {
            val lxType = when (rawKey.lowercase()) {
                "128k", "low" -> "128k"
                "320k", "standard", "high" -> "320k"
                "flac", "super", "sq" -> "flac"
                "flac24bit", "hires", "hr" -> "flac24bit"
                else -> null
            } ?: continue
            val size = (value as? JsonObject)?.str("size")?.ifBlank { null }
            if (!mapped.containsKey(lxType) || mapped[lxType] == null) {
                mapped[lxType] = size
            }
        }
        if (mapped.isEmpty()) return null
        val array = buildJsonArray {
            mapped.forEach { (type, size) ->
                add(
                    buildJsonObject {
                        put("type", type)
                        size?.let { put("size", it) }
                    },
                )
            }
        }
        val mapObj = buildJsonObject {
            mapped.forEach { (type, size) ->
                put(
                    type,
                    buildJsonObject {
                        size?.let { put("size", it) }
                    },
                )
            }
        }
        return array to mapObj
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
                raw.startsWith("//") -> "https:$raw"
                else -> null
            }
        }

    private fun JsonObject.durationSeconds(): Int? {
        val prim = this["duration"] as? JsonPrimitive ?: return null
        prim.intOrNull?.let { sec -> return sec.takeIf { it > 0 } }
        prim.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 }?.let { sec ->
            return sec.toInt().takeIf { it > 0 }
        }
        return prim.contentOrNull?.toDurationSeconds()?.takeIf { it > 0 }
    }
}

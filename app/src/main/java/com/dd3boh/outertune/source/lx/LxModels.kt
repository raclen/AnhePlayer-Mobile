package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

@Serializable
data class LxSourceItem(
    val id: String,
    val name: String,
    val script: String,
    val version: String? = null,
    val url: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
)

data class LxUpdateAlert(
    val sourceId: String,
    val sourceHash: String,
    val sourceName: String,
    val currentVersion: String? = null,
    val log: String,
    val updateUrl: String? = null,
) {
    val fingerprint: String get() = "$log\n${updateUrl.orEmpty()}"
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class LxMusicInfo(
    val id: String,
    val songmid: String,
    val name: String,
    val singer: String,
    val source: String,
    val interval: String? = null,
    val meta: LxMusicMeta,
    val hash: String? = null,
    val mid: String? = null,
    val musicId: String? = null,
    // 汽水取流需要完整 track（vid、bit_rates 等），随 sourceData 一同持久化。
    val raw: JsonObject? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val songId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val strMediaMid: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val albumMid: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class LxMusicMeta(
    val songId: String,
    val albumName: String = "",
    val albumId: String? = null,
    val picUrl: String? = null,
    val qualitys: List<LxQuality> = emptyList(),
    val _qualitys: Map<String, LxQualityInfo> = emptyMap(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val id: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val strMediaMid: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val albumMid: String? = null,
)

@Serializable
data class LxQuality(
    val type: String,
    val size: String? = null,
)

@Serializable
data class LxQualityInfo(
    val size: String? = null,
)

internal val lxJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** 只在脚本边界恢复平台参数，数据库和 UI 继续保留带平台前缀的稳定歌曲 ID。 */
internal fun JsonObject.toScriptMusicInfo(): JsonObject {
    val track = this["raw"] as? JsonObject
    val source = (this["source"] as? JsonPrimitive)?.contentOrNull
    val isLxCatalog = source in setOf("wy", "tx", "kw", "kg", "mg")
    val isQishui = source == "qs" || source == "qishui"
    if (track == null && !isLxCatalog && !isQishui && keys.none { it.startsWith("_backup") }) return this
    val metadata = this["meta"] as? JsonObject
    fun JsonElement?.nonBlankText(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
    val originalId = sequenceOf(
        track?.get("id").takeIf { isQishui }, this["songmid"], metadata?.get("songId"), this["musicId"],
    ).mapNotNull { it.nonBlankText() }.firstOrNull()
    // 酷狗的 hash 与目录 songmid 可以不同；优先读 id 的脚本需要音频 hash。
    val scriptId = if (source == "kg") this["hash"].nonBlankText() ?: metadata?.get("hash").nonBlankText() ?: originalId else originalId
    val omitInternalId = (isLxCatalog || isQishui) && scriptId == null && this["id"].nonBlankText()?.startsWith("${source}_") == true
    val scriptTrack = track?.let {
        JsonObject(it.filterKeys { key -> !key.startsWith("_backup") }.toMutableMap().apply {
            if (isQishui && originalId != null) put("id", JsonPrimitive(originalId))
        })
    }

    return buildJsonObject {
        scriptTrack?.forEach { (key, value) -> put(key, value) }
        this@toScriptMusicInfo.forEach { (key, value) ->
            if (!key.startsWith("_backup") && !(key == "id" && omitInternalId)) {
                put(key, if (key == "raw" && scriptTrack != null) scriptTrack else value)
            }
        }
        if (isQishui && originalId != null) {
            put("id", JsonPrimitive(originalId))
            put("songId", JsonPrimitive(originalId))
        } else if (track != null && !isLxCatalog && !isQishui) {
            val trackId = track["id"] ?: this@toScriptMusicInfo["songmid"]
            if (trackId != null) {
                put("id", trackId)
                put("songId", trackId)
            }
        }
        if (isLxCatalog) {
            // 一些脚本优先读取 id；不能让列表内部 ID 抢占原平台 songmid。
            if (scriptId != null) {
                put("id", JsonPrimitive(scriptId))
                put("songmid", JsonPrimitive(originalId ?: scriptId))
            }
            fun copyText(key: String, metadataKey: String = key) {
                sequenceOf(this@toScriptMusicInfo[key], scriptTrack?.get(key), metadata?.get(metadataKey))
                    .firstOrNull { it.nonBlankText() != null }?.let { put(key, it) }
            }
            // 洛雪旧格式脚本从顶层读取专辑等字段，保留 meta 兼容新格式消费者。
            copyText("albumName")
            copyText("albumId")
            copyText("picUrl")
            copyText("img", "picUrl")
            if (source == "tx") {
                // QQ 的数字歌曲 ID 与歌曲 MID、媒体文件 MID 分别保留，不能互换。
                copyText("songId", "id")
                copyText("strMediaMid")
                copyText("albumMid")
            }
        }
    }
}

fun LxMusicInfo.toMediaMetadata(
    sourceId: String = meta.songId,
    sourceData: String = lxJson.encodeToString(this),
) = MediaMetadata(
    id = id,
    title = name,
    artists = listOf(MediaMetadata.Artist(id = null, name = singer)),
    duration = interval.toDurationSeconds(),
    thumbnailUrl = meta.picUrl,
    album = meta.albumName.takeIf { it.isNotBlank() }?.let {
        MediaMetadata.Album(id = meta.albumId ?: "$source:${meta.albumName}", title = it)
    },
    genre = null,
    source = source,
    sourceId = sourceId,
    sourceData = sourceData,
)

internal fun String?.toDurationSeconds(): Int {
    val parts = this?.split(':')?.mapNotNull(String::toIntOrNull).orEmpty()
    return when (parts.size) {
        2 -> parts[0] * 60 + parts[1]
        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
        else -> -1
    }
}

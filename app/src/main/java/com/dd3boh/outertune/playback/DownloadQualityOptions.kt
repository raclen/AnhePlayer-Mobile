package com.dd3boh.outertune.playback

import android.content.Context
import android.text.format.Formatter
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.kugou.KugouLxDownloadAdapter
import com.dd3boh.outertune.source.lx.lxJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import java.io.IOException

internal data class DownloadQualityOption(
    val type: String,
    val sizeText: String? = null,
)

internal sealed interface DownloadQualityPlan {
    val targetSong: MediaMetadata
    val viaLx: Boolean

    data class Selectable(
        override val targetSong: MediaMetadata,
        val options: List<DownloadQualityOption>,
        override val viaLx: Boolean,
    ) : DownloadQualityPlan

    data class Unknown(
        override val targetSong: MediaMetadata,
        override val viaLx: Boolean,
    ) : DownloadQualityPlan
}

private val DOWNLOAD_QUALITY_ORDER = listOf("128k", "320k", "flac", "flac24bit")

private data class ParsedQualityMetadata(
    val options: List<DownloadQualityOption>,
    val isExplicit: Boolean,
)

private data class MutableQualityEntry(
    var sizeText: String? = null,
    var hasDetail: Boolean = false,
)

/** 判断歌曲下载前是否能明确列出可选音质。 */
internal fun planDownloadQuality(song: MediaMetadata, viaLx: Boolean): DownloadQualityPlan {
    if (viaLx) {
        val target = try {
            KugouLxDownloadAdapter.toDownloadSong(song)
        } catch (_: IOException) {
            return DownloadQualityPlan.Unknown(song, viaLx = true)
        }
        val parsed = parseQualityMetadata(target.sourceData)
        return if (parsed.options.isNotEmpty()) {
            DownloadQualityPlan.Selectable(target, parsed.options, viaLx = true)
        } else {
            DownloadQualityPlan.Unknown(target, viaLx = true)
        }
    }

    val parsed = parseQualityMetadata(song.sourceData)
    return if (parsed.isExplicit && parsed.options.isNotEmpty()) {
        DownloadQualityPlan.Selectable(song, parsed.options, viaLx = false)
    } else {
        DownloadQualityPlan.Unknown(song, viaLx = false)
    }
}

internal fun hasExplicitQualityMetadata(sourceData: String?): Boolean =
    parseQualityMetadata(sourceData).isExplicit

/** 合成的单个 128k 占位不限制自动取流，带大小或 hash 的真实档位仍需遵守。 */
internal fun explicitDownloadQualities(song: MediaMetadata): List<String>? =
    parseQualityMetadata(song.sourceData).takeIf { it.isExplicit }?.options?.map { it.type }

/** 只有默认 320k 的普通在线下载可以跳过仅剩 128k 的弹窗。概念版显式入口始终按 hash。 */
internal fun DownloadQualityPlan.Selectable.useAutomaticDownload(preference: String, declared: List<String>?): Boolean {
    if (preference != "320k" || viaLx || !SourceCapabilities.isLx(targetSong.source)) return false
    return options.none { it.type != "128k" && (declared == null || it.type in declared) }
}

internal fun filterDownloadOptionsByScript(
    options: List<DownloadQualityOption>,
    scriptQualities: List<String>?,
): List<DownloadQualityOption> {
    if (scriptQualities.isNullOrEmpty()) return options
    val filtered = options.filter { it.type in scriptQualities }
    return filtered.ifEmpty { options }
}

/** 仅在未知音质下载请求中去掉合成占位音质，避免 wy/kg 被固定截断到 128k。 */
internal fun JsonObject.withoutQualityRestrictions(): JsonObject = buildJsonObject {
    forEach { (key, value) ->
        when {
            key == "meta" && value is JsonObject -> {
                put(
                    "meta",
                    buildJsonObject {
                        value.forEach { (metaKey, metaValue) ->
                            when (metaKey) {
                                "qualitys" -> put("qualitys", JsonArray(emptyList()))
                                "_qualitys" -> put("_qualitys", JsonObject(emptyMap()))
                                else -> put(metaKey, metaValue)
                            }
                        }
                    },
                )
            }
            key == "types" -> put("types", JsonArray(emptyList()))
            key == "_types" -> put("_types", JsonObject(emptyMap()))
            else -> put(key, value)
        }
    }
}

internal fun formatDetectedDownloadQuality(
    resolvedQuality: String?,
    details: DownloadedAudioDetails?,
): String {
    val actualCodec = details?.codec
        ?.trim()
        ?.takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
    val isFlac = actualCodec.equals("FLAC", ignoreCase = true) ||
        details?.mimeType?.contains("flac", ignoreCase = true) == true
    if (isFlac) {
        // 只认实测到的采样率/位深，不用脚本的 flac24bit 声明覆盖普通 FLAC 实测结果。
        val isHiRes = (details?.sampleRate ?: 0) > 48_000 ||
            (details?.bitsPerSample ?: 0) > 16
        return if (isHiRes) {
            "Hi-Res（FLAC）"
        } else {
            "无损（FLAC）"
        }
    }
    val bitrate = details?.bitrate?.takeIf { it > 0 }
    if (bitrate != null) {
        val kbps = (bitrate.toLong() + 500) / 1000
        if (kbps > 0) {
            return if (actualCodec != null) "$kbps kbps（$actualCodec）" else "$kbps kbps"
        }
    }
    if (actualCodec != null) {
        // 实测只有编码格式时直接显示 codec，不用请求档位或上游类型补成无损/320k。
        return "$actualCodec（码率未知）"
    }
    return formatSourceReportedDownloadQuality(resolvedQuality)
}

/** 没有足够实测数据时只展示音源报告的档位，不把它伪装成实测结果。 */
private fun formatSourceReportedDownloadQuality(resolvedQuality: String?): String {
    val quality = resolvedQuality
        ?.trim()
        ?.takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
        ?: return "音质未知"
    return "${downloadQualityDisplayName(quality)}（音源报告）"
}

internal fun formatDownloadOptionSize(context: Context, rawSize: String?): String? {
    val trimmed = rawSize?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (trimmed.all(Char::isDigit)) {
        val bytes = trimmed.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return Formatter.formatShortFileSize(context, bytes)
    }
    return trimmed
}

private fun parseQualityMetadata(sourceData: String?): ParsedQualityMetadata {
    if (sourceData.isNullOrBlank()) return ParsedQualityMetadata(emptyList(), isExplicit = false)
    val root = runCatching { lxJson.parseToJsonElement(sourceData) as? JsonObject }.getOrNull()
        ?: return ParsedQualityMetadata(emptyList(), isExplicit = false)
    val meta = root["meta"] as? JsonObject
    val qualityArray = (meta?.get("qualitys") as? JsonArray) ?: (root["types"] as? JsonArray)
    val qualityMap = (meta?.get("_qualitys") as? JsonObject) ?: (root["_types"] as? JsonObject)

    val merged = linkedMapOf<String, MutableQualityEntry>()
    qualityArray.orEmpty().forEach { element ->
        val obj = element as? JsonObject ?: return@forEach
        val type = obj.nonBlankText("type") ?: return@forEach
        val size = obj.nonBlankText("size")
        val hash = obj.nonBlankText("hash")
        val entry = merged.getOrPut(type) { MutableQualityEntry() }
        if (entry.sizeText == null && size != null) entry.sizeText = size
        if (size != null || hash != null) entry.hasDetail = true
    }
    qualityMap.orEmpty().forEach { (rawType, element) ->
        val type = rawType.trim().takeIf { it.isNotEmpty() } ?: return@forEach
        val obj = element as? JsonObject
        val size = obj?.nonBlankText("size")
        val hash = obj?.nonBlankText("hash")
        val entry = merged.getOrPut(type) { MutableQualityEntry() }
        if (entry.sizeText == null && size != null) entry.sizeText = size
        if (size != null || hash != null) entry.hasDetail = true
    }

    if (merged.isEmpty()) return ParsedQualityMetadata(emptyList(), isExplicit = false)

    val orderedKeys = buildList {
        DOWNLOAD_QUALITY_ORDER.forEach { key -> if (key in merged) add(key) }
        merged.keys.forEach { key -> if (key !in DOWNLOAD_QUALITY_ORDER) add(key) }
    }
    val options = orderedKeys.map { type ->
        DownloadQualityOption(type = type, sizeText = merged.getValue(type).sizeText)
    }
    val isExplicit = options.size > 1 || (options.size == 1 && (merged.getValue(options[0].type).hasDetail || options[0].type != "128k"))
    return ParsedQualityMetadata(options, isExplicit)
}

private fun JsonObject.nonBlankText(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

package com.dd3boh.outertune.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes

internal data class AudioStreamDetails(
    val mimeType: String? = null,
    val codec: String? = null,
    val bitrate: Int? = null,
    val sampleRate: Int? = null,
    val bitsPerSample: Int? = null,
    val sizeBytes: Long? = null,
    val loudnessDb: Double? = null,
)

internal data class PlaybackAudioDetails(
    val mediaId: String,
    val details: AudioStreamDetails,
)

/** 仅传入提取器报告的输入格式，不能用解码器输出的 PCM 格式推测源音频。 */
internal fun Format.toAudioStreamDetails(): AudioStreamDetails {
    val audioMimeType = sampleMimeType.audioMimeType() ?: containerMimeType.audioMimeType()
    return AudioStreamDetails(
        mimeType = audioMimeType,
        codec = codecs?.trim()?.takeIf { it.isNotEmpty() } ?: audioCodecName(audioMimeType),
        // Format.bitrate 优先峰值，此处优先采用真实的平均码率。
        bitrate = averageBitrate.takeIf { it > 0 } ?: peakBitrate.takeIf { it > 0 },
        sampleRate = sampleRate.takeIf { it > 0 },
        bitsPerSample = when (audioMimeType) {
            MimeTypes.AUDIO_RAW, MimeTypes.AUDIO_FLAC, MimeTypes.AUDIO_ALAC -> pcmBitDepth(pcmEncoding)
            else -> null
        },
        // Format 不提供完整资源大小；ReplayGain 是增益，不是可直接展示的实测响度。
    )
}

/**
 * 解析 progressive 音频的完整资源大小，不适用于分片 HLS。
 * position/requestedLength 必须来自本次打开的 DataSpec，openedLength 是同一次 open 的返回值。
 */
internal fun audioResourceSize(
    headers: Map<String, List<String>>,
    position: Long,
    requestedLength: Long,
    openedLength: Long,
): Long? {
    if (position < 0) return null

    val contentEncoding = headers.headerValues("Content-Encoding")
    if (contentEncoding != null &&
        (contentEncoding.isEmpty() || contentEncoding.any { value ->
            value.split(',').any { !it.trim().equals("identity", ignoreCase = true) }
        })
    ) {
        // 编码传输的长度不代表解码后可供提取器读取的音频大小，包括 Content-Range 的 total。
        return null
    }

    val contentRange = headers.headerValues("Content-Range")
    if (contentRange != null) {
        // 该头不能合并多段范围；即使缺失 total 或格式非法，也不能退回分段 Content-Length。
        val value = contentRange.singleOrNull()?.trim() ?: return null
        val match = AUDIO_CONTENT_RANGE.matchEntire(value) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        return total.takeIf { start == position && start <= end && end < total }
    }

    // 不把缓存分段、探测请求或非零起点的剩余长度当成完整文件大小。
    if (position != 0L || requestedLength != C.LENGTH_UNSET.toLong()) return null

    val contentLength = headers.headerValues("Content-Length")
    if (contentLength != null) {
        // HTTP 允许重复的相同长度，但有冲突或非法值时不猜选其中一项。
        val lengths = contentLength.flatMap { it.split(',') }.map { it.trim().positiveByteCount() }
        if (lengths.isEmpty() || lengths.any { it == null } || lengths.distinct().size != 1) return null
        return lengths.first()
    }
    return openedLength.takeIf { it > 0 }
}

private fun String?.audioMimeType(): String? =
    this?.trim()?.takeIf { it.startsWith("audio/", ignoreCase = true) && it.length > 6 }
        ?.let(MimeTypes::normalizeMimeType)

private fun audioCodecName(mimeType: String?): String? = when (mimeType) {
    MimeTypes.AUDIO_MPEG -> "MP3"
    MimeTypes.AUDIO_MPEG_L1 -> "MP1"
    MimeTypes.AUDIO_MPEG_L2 -> "MP2"
    MimeTypes.AUDIO_AAC, "audio/aac" -> "AAC"
    MimeTypes.AUDIO_FLAC -> "FLAC"
    MimeTypes.AUDIO_ALAC -> "ALAC"
    MimeTypes.AUDIO_RAW -> "PCM"
    MimeTypes.AUDIO_OPUS -> "Opus"
    MimeTypes.AUDIO_VORBIS -> "Vorbis"
    MimeTypes.AUDIO_AC3 -> "AC-3"
    MimeTypes.AUDIO_E_AC3 -> "E-AC-3"
    MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3 JOC"
    MimeTypes.AUDIO_AC4 -> "AC-4"
    MimeTypes.AUDIO_TRUEHD -> "TrueHD"
    MimeTypes.AUDIO_DTS -> "DTS"
    MimeTypes.AUDIO_DTS_HD -> "DTS-HD"
    MimeTypes.AUDIO_AMR_NB -> "AMR-NB"
    MimeTypes.AUDIO_AMR_WB -> "AMR-WB"
    // MP4、Ogg、WAV 等容器并不能唯一确定音频 codec。
    else -> null
}

internal fun pcmBitDepth(encoding: Int): Int? = when (encoding) {
    C.ENCODING_PCM_8BIT -> 8
    C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
    C.ENCODING_PCM_20BIT, C.ENCODING_PCM_20BIT_BIG_ENDIAN -> 20
    C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
    C.ENCODING_PCM_DOUBLE -> 64
    else -> null
}

/** null 表示没有该头；空列表仍表示头已存在，防止非法 Range 触发完整长度回退。 */
private fun Map<String, List<String>>.headerValues(name: String): List<String>? {
    val matching = entries.filter { it.key.equals(name, ignoreCase = true) }
    return matching.takeIf { it.isNotEmpty() }?.flatMap { it.value }
}

private fun String.positiveByteCount(): Long? =
    takeIf { it.isNotEmpty() && it.all { character -> character in '0'..'9' } }
        ?.toLongOrNull()?.takeIf { it > 0 }

private val AUDIO_CONTENT_RANGE = Regex("bytes[ \\t]+([0-9]+)-([0-9]+)/([0-9]+)", RegexOption.IGNORE_CASE)

package com.dd3boh.outertune.playback

import android.content.ContentResolver
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.kyant.taglib.TagLib
import kotlinx.coroutines.CancellationException

internal data class DownloadedAudioDetails(
    val mimeType: String?,
    val codec: String?,
    val bitrate: Int?,
    val sampleRate: Int?,
    val sizeBytes: Long?,
    val bitsPerSample: Int? = null,
)

/** 只从实际音频取值，不使用音质设置或旧的在线播放格式缓存。调用方负责切到 IO。 */
internal fun readDownloadedAudioDetails(context: Context, uri: Uri): DownloadedAudioDetails? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT && uri.scheme != ContentResolver.SCHEME_FILE) return null
    val resolver = context.contentResolver
    var opened = false
    var sizeBytes: Long? = null
    val properties = tryReadAudio {
        resolver.openFileDescriptor(uri, "r")?.use { fd ->
            opened = true
            sizeBytes = fd.statSize.takeIf { it > 0 }
            // SAF 可能返回不可 seek 的流，不能直接交给 TagLib。
            if (sizeBytes != null) tryReadAudio { TagLib.getAudioProperties(fd.dup().detachFd()) } else null
        }
    }
    if (opened && sizeBytes == null && uri.scheme == ContentResolver.SCHEME_CONTENT) {
        sizeBytes = tryReadAudio {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0).takeIf { it > 0 } else null
            }
        }
    }

    val track = tryReadAudio {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            (0 until extractor.trackCount).asSequence().map(extractor::getTrackFormat)
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        } finally {
            extractor.release()
        }
    }
    var mimeType = track?.getString(MediaFormat.KEY_MIME)
    var bitrate = properties?.bitrate?.takeIf { it in 1..Int.MAX_VALUE / 1000 }?.times(1000)
        ?: track?.positiveInt(MediaFormat.KEY_BIT_RATE)
    if (mimeType == null || bitrate == null) {
        tryReadAudio {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                if (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes") {
                    if (mimeType == null) mimeType = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                    if (bitrate == null) {
                        bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                            ?.toIntOrNull()?.takeIf { it > 0 }
                    }
                }
            } finally {
                // 兼容尚未支持 AutoCloseable 的 Android 版本。
                retriever.release()
            }
        }
    }
    val sampleRate = properties?.sampleRate?.takeIf { it > 0 }
        ?: track?.positiveInt(MediaFormat.KEY_SAMPLE_RATE)
    val codec = properties?.codec?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
        ?: when (track?.getString(MediaFormat.KEY_MIME)) {
            "audio/mpeg" -> "MP3"
            "audio/mp4a-latm", "audio/aac", "audio/aac-adts" -> "AAC"
            "audio/flac" -> "FLAC"
            "audio/opus" -> "Opus"
            "audio/vorbis" -> "Vorbis"
            "audio/raw" -> "PCM"
            "audio/alac" -> "ALAC"
            else -> null
        }
    // 只对无损或 PCM 文件采用原文件轨道的位深，不把有损解码输出当作音频采样深度。
    val bitsPerSample = if (track?.getString(MediaFormat.KEY_MIME) in setOf("audio/raw", "audio/flac", "audio/alac")) {
        track?.positiveInt(MediaFormat.KEY_PCM_ENCODING)?.let(::pcmBitDepth)
    } else null
    if (mimeType == null && codec == null && bitrate == null && sampleRate == null && sizeBytes == null) return null
    return DownloadedAudioDetails(mimeType, codec, bitrate, sampleRate, sizeBytes, bitsPerSample)
}

private fun MediaFormat.positiveInt(key: String): Int? =
    if (containsKey(key)) tryReadAudio { getInteger(key).takeIf { it > 0 } } else null

private inline fun <T> tryReadAudio(block: () -> T): T? = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    null
} catch (_: LinkageError) {
    null
}

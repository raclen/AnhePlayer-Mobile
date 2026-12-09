package com.dd3boh.outertune.playback.downloadManager

import java.net.URI
import java.util.Locale

/** 根据音频文件头魔数、HTTP Content-Type 和请求地址探测真实容器扩展名。 */
internal object AudioFormatDetector {
    private val supportedExtensions = setOf(".flac", ".mp3", ".m4a", ".aac", ".ogg", ".wav")

    fun detectExtension(
        headerBytes: ByteArray,
        contentType: String?,
        requestUrl: String?,
        fallbackExtension: String,
    ): String {
        detectByMagic(headerBytes, contentType)?.let { return it }
        detectByContentType(contentType)?.let { return it }
        detectByUrl(requestUrl)?.let { return it }
        return normalizeExtension(fallbackExtension)
    }

    /** 严格校验：文件头是否为已知音频容器（用于下载完成后拒绝错误页/加密格式/空文件） */
    fun hasAudioMagic(headerBytes: ByteArray, contentType: String? = null): Boolean {
        if (headerBytes.size < 4) return false
        return detectByMagic(headerBytes, contentType) != null
    }

    fun mimeTypeForExtension(extension: String): String = when (extension.removePrefix(".").lowercase(Locale.ROOT)) {
        "flac" -> "audio/flac"
        "mp3" -> "audio/mpeg"
        "m4a", "mp4" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "oga", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        else -> "audio/mka"
    }

    private fun detectByMagic(bytes: ByteArray, contentType: String?): String? {
        if (bytes.size >= 4) {
            // fLaC
            if (bytes[0] == 0x66.toByte() && bytes[1] == 0x4C.toByte() &&
                bytes[2] == 0x61.toByte() && bytes[3] == 0x43.toByte()
            ) {
                return ".flac"
            }
            // OggS
            if (bytes[0] == 0x4F.toByte() && bytes[1] == 0x67.toByte() &&
                bytes[2] == 0x67.toByte() && bytes[3] == 0x53.toByte()
            ) {
                return ".ogg"
            }
        }
        // RIFF....WAVE
        if (bytes.size >= 12 &&
            bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x41.toByte() &&
            bytes[10] == 0x56.toByte() && bytes[11] == 0x45.toByte()
        ) {
            return ".wav"
        }
        // MP4 / M4A: ....ftyp
        if (bytes.size >= 8 &&
            bytes[4] == 0x66.toByte() && bytes[5] == 0x74.toByte() &&
            bytes[6] == 0x79.toByte() && bytes[7] == 0x70.toByte()
        ) {
            return ".m4a"
        }
        // ID3v2 头部通常属于 MP3，但极少数 FLAC 也可能前置 ID3 标签，此时结合 Content-Type 避免误判
        if (bytes.size >= 3 &&
            bytes[0] == 0x49.toByte() && bytes[1] == 0x44.toByte() && bytes[2] == 0x33.toByte()
        ) {
            return detectByContentType(contentType) ?: ".mp3"
        }
        // 裸帧同步头：FF Ex（layer != 0 为 MP3，layer == 0 且 sync 完整为 ADTS AAC）
        if (bytes.size >= 2 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xE0) == 0xE0
        ) {
            val layer = (bytes[1].toInt() and 0x06) ushr 1
            return if (layer == 0) ".aac" else ".mp3"
        }
        return null
    }

    private fun detectByContentType(contentType: String?): String? {
        val normalized = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) ?: return null
        return when (normalized) {
            "audio/flac", "audio/x-flac" -> ".flac"
            "audio/mpeg", "audio/mp3" -> ".mp3"
            "audio/mp4", "audio/m4a", "audio/x-m4a", "video/mp4" -> ".m4a"
            "audio/aac", "audio/aacp", "audio/x-aac" -> ".aac"
            "audio/ogg", "application/ogg", "audio/opus" -> ".ogg"
            "audio/wav", "audio/x-wav", "audio/wave" -> ".wav"
            else -> null
        }
    }

    private fun detectByUrl(requestUrl: String?): String? {
        val rawPath = requestUrl?.let { runCatching { URI(it).path }.getOrNull() } ?: return null
        val dotIndex = rawPath.lastIndexOf('.')
        if (dotIndex < 0) return null
        val ext = rawPath.substring(dotIndex).lowercase(Locale.ROOT)
        return when (ext) {
            ".mp4" -> ".m4a"
            ".oga", ".opus" -> ".ogg"
            in supportedExtensions -> ext
            else -> null
        }
    }

    private fun normalizeExtension(extension: String): String {
        val cleaned = extension.trim().lowercase(Locale.ROOT)
        if (cleaned.isBlank()) return ".mp3"
        return if (cleaned.startsWith('.')) cleaned else ".$cleaned"
    }
}

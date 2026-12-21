package com.dd3boh.outertune.playback.qmc

import com.dd3boh.outertune.playback.downloadManager.AudioFormatDetector
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * QMC 加密音频格式识别、URL 密钥提取（不误伤中转代理链接）以及文件尾元数据解析。
 */
object QmcFormatDetector {
    private val QMC_V2_EXTENSIONS = linkedMapOf(
        ".mflac" to ".flac",
        ".mflac0" to ".flac",
        ".mgg" to ".ogg",
        ".mgg0" to ".ogg",
        ".mgg1" to ".ogg",
        ".mggl" to ".ogg",
        ".mmp4" to ".m4a",
        ".mmp3" to ".mp3",
    )

    private val QMC_V1_EXTENSIONS = linkedMapOf(
        ".qmcflac" to ".flac",
        ".qmcogg" to ".ogg",
        ".qmc0" to ".mp3",
        ".qmc2" to ".ogg",
        ".qmc3" to ".mp3",
        ".qmc4" to ".ogg",
        ".qmc6" to ".ogg",
        ".qmc8" to ".ogg",
    )

    fun isQmcV2Path(pathOrUrl: String?): Boolean {
        val path = extractLowerPath(pathOrUrl) ?: return false
        return QMC_V2_EXTENSIONS.keys.any { path.endsWith(it) }
    }

    fun isQmcV1Path(pathOrUrl: String?): Boolean {
        val path = extractLowerPath(pathOrUrl) ?: return false
        return QMC_V1_EXTENSIONS.keys.any { path.endsWith(it) }
    }

    fun isQmcPath(pathOrUrl: String?): Boolean = isQmcV2Path(pathOrUrl) || isQmcV1Path(pathOrUrl)

    fun decryptedFallbackExtension(pathOrUrl: String?): String? {
        val path = extractLowerPath(pathOrUrl) ?: return null
        QMC_V2_EXTENSIONS.entries.firstOrNull { path.endsWith(it.key) }?.let { return it.value }
        QMC_V1_EXTENSIONS.entries.firstOrNull { path.endsWith(it.key) }?.let { return it.value }
        return null
    }

    /**
     * 解析音源返回的 URL 与可选显式 ekey：
     * 1. 若 URL 带有 `#ekey=...` 片段，提取并剥离 fragment，避免把密钥发往远端或留在 URL 中；
     * 2. 若仍无显式 ekey，仅当路径本身为 QMCv2 加密扩展名时尝试从 query 读取 ekey/key/ek 参数
     *    （避免把第三方服务端解密中转链接如 decrypt.php?ekey=... 误判为本机再解密）。
     */
    fun extractStreamMetadata(rawUrl: String, explicitEkey: String?): QmcResolvedUrl {
        var cleanUrl = rawUrl.trim()
        var ekey = explicitEkey?.trim()?.takeIf { it.isNotEmpty() }

        val hashIdx = cleanUrl.indexOf('#')
        if (hashIdx >= 0) {
            val fragment = cleanUrl.substring(hashIdx + 1)
            val fragmentKey = parseKeyFromParams(fragment)
            if (fragmentKey != null) {
                if (ekey == null) ekey = fragmentKey
                cleanUrl = cleanUrl.substring(0, hashIdx)
            }
        }

        if (ekey == null && isQmcV2Path(cleanUrl)) {
            val queryStart = cleanUrl.indexOf('?')
            if (queryStart >= 0) {
                val queryEnd = cleanUrl.indexOf('#', queryStart).takeIf { it >= 0 } ?: cleanUrl.length
                val query = cleanUrl.substring(queryStart + 1, queryEnd)
                ekey = parseKeyFromParams(query)
            }
        }

        return QmcResolvedUrl(url = cleanUrl, ekey = ekey)
    }

    private fun parseKeyFromParams(paramBlock: String): String? {
        if (paramBlock.isBlank()) return null
        for (pair in paramBlock.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val key = pair.substring(0, eqIdx).trim().lowercase(Locale.ROOT)
            if (key != "ekey" && key != "key" && key != "ek") continue
            val rawVal = pair.substring(eqIdx + 1).trim()
            if (rawVal.isEmpty()) continue
            val decoded = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal).trim()
            if (decoded.isNotEmpty()) return decoded
        }
        return null
    }

    private fun extractLowerPath(pathOrUrl: String?): String? {
        if (pathOrUrl.isNullOrBlank()) return null
        val trimmed = pathOrUrl.trim()
        val parsedPath = runCatching {
            if (trimmed.contains("://")) URI(trimmed).rawPath else trimmed
        }.getOrNull() ?: trimmed.substringBefore('?').substringBefore('#')
        return parsedPath.lowercase(Locale.ROOT)
    }
}

data class QmcResolvedUrl(
    val url: String,
    val ekey: String?,
)

/**
 * QMC 文件尾部元信息（仅用于完整下载文件去尾，不用于持久化密钥）。
 */
data class QmcFooterInfo(
    val audioLength: Long,
    val embeddedEkey: String? = null,
)

/**
 * 解析完整 QMC 文件末尾可能附带的 STag / QTag / musicex\0 尾部块。
 */
object QmcFooterParser {
    private val MAGIC_STAG = "STag".toByteArray(Charsets.US_ASCII)
    private val MAGIC_QTAG = "QTag".toByteArray(Charsets.US_ASCII)
    private val MAGIC_MUSICEX = byteArrayOf(
        'm'.code.toByte(), 'u'.code.toByte(), 's'.code.toByte(), 'i'.code.toByte(),
        'c'.code.toByte(), 'e'.code.toByte(), 'x'.code.toByte(), 0x00,
    )
    private const val MUSICEX_TAIL_SIZE = 192L

    fun inspect(file: File): QmcFooterInfo {
        val totalLen = file.length()
        if (totalLen < 8L) return QmcFooterInfo(totalLen)
        return RandomAccessFile(file, "r").use { raf ->
            // 1. 检查末尾 8 字节是否为 musicex\0（QQ 音乐新版客户端附加 192 字节元数据尾）
            if (totalLen > MUSICEX_TAIL_SIZE) {
                val tail8 = ByteArray(8)
                raf.seek(totalLen - 8L)
                raf.readFully(tail8)
                if (tail8.contentEquals(MAGIC_MUSICEX)) {
                    val dataSize = readUInt32LE(raf, totalLen - 16L)
                    val footerSize = if (dataSize in 16L until totalLen) dataSize else MUSICEX_TAIL_SIZE
                    return@use QmcFooterInfo(audioLength = totalLen - footerSize)
                }
            }

            // 2. 检查末尾 4 字节是否为 QTag / STag：[payload][4字节 BE 长度][4字节魔数]
            val tail8 = ByteArray(8)
            raf.seek(totalLen - 8L)
            raf.readFully(tail8)
            val magic = tail8.copyOfRange(4, 8)
            val payloadSize = readUInt32BE(tail8, 0)
            val totalFooter = payloadSize + 8L

            if (magic.contentEquals(MAGIC_STAG) && totalFooter in 8L until totalLen && payloadSize <= 65_536L) {
                return@use QmcFooterInfo(audioLength = totalLen - totalFooter)
            }
            if (magic.contentEquals(MAGIC_QTAG) && totalFooter in 8L until totalLen && payloadSize <= 65_536L) {
                val payload = ByteArray(payloadSize.toInt())
                raf.seek(totalLen - totalFooter)
                raf.readFully(payload)
                val rawText = payload.toString(Charsets.UTF_8)
                val firstField = rawText.substringBefore(',').trim().takeIf { it.isNotEmpty() }
                return@use QmcFooterInfo(
                    audioLength = totalLen - totalFooter,
                    embeddedEkey = firstField,
                )
            }

            QmcFooterInfo(audioLength = totalLen)
        }
    }

    private fun readUInt32BE(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFFL) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
            (bytes[offset + 3].toLong() and 0xFFL)

    private fun readUInt32LE(raf: RandomAccessFile, offset: Long): Long {
        val buf = ByteArray(4)
        raf.seek(offset)
        raf.readFully(buf)
        return (buf[0].toLong() and 0xFFL) or
            ((buf[1].toLong() and 0xFFL) shl 8) or
            ((buf[2].toLong() and 0xFFL) shl 16) or
            ((buf[3].toLong() and 0xFFL) shl 24)
    }
}

/**
 * 流式 QMC 解密 InputStream。
 */
class QmcDecryptingInputStream(
    input: InputStream,
    private val cipher: QmcStreamCipher,
    initialOffset: Long = 0L,
) : FilterInputStream(input) {
    private var fileOffset: Long = initialOffset
    private val singleByte = ByteArray(1)

    override fun read(): Int {
        val n = read(singleByte, 0, 1)
        return if (n <= 0) -1 else (singleByte[0].toInt() and 0xFF)
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        if (n > 0) {
            cipher.decrypt(b, off, n, fileOffset)
            fileOffset += n
        }
        return n
    }

    override fun skip(n: Long): Long {
        val skipped = super.skip(n)
        if (skipped > 0) fileOffset += skipped
        return skipped
    }
}

/**
 * 下载阶段 QMC 暂存文件解密器：在私有暂存目录中流式解密并剥离尾部元数据。
 */
object QmcDownloadDecryptor {
    private const val BUFFER_SIZE = 64 * 1024

    /**
     * 若 [encryptedFile] 需要 QMC 解密，流式写入 [outputFile] 并返回 true；
     * 若原文件本身已经是合法明文音频且无需解密，返回 false。
     */
    fun decryptFileIfNeeded(
        encryptedFile: File,
        outputFile: File,
        requestUrl: String,
        contentType: String?,
        explicitCipher: QmcStreamCipher?,
        checkCancelled: () -> Unit = {},
    ): Boolean {
        val isQmcV2 = QmcFormatDetector.isQmcV2Path(requestUrl)
        val isQmcV1 = QmcFormatDetector.isQmcV1Path(requestUrl)
        if (!isQmcV2 && !isQmcV1 && explicitCipher == null) return false

        val footer = QmcFooterParser.inspect(encryptedFile)
        val audioLength = footer.audioLength
        if (audioLength < 4L) throw QmcKeyException("QMC 音频内容为空")

        val rawHeader = ByteArray(minOf(16L, audioLength).toInt())
        encryptedFile.inputStream().use { input ->
            var read = 0
            while (read < rawHeader.size) {
                val n = input.read(rawHeader, read, rawHeader.size - read)
                if (n <= 0) break
                read += n
            }
        }

        val cipher = explicitCipher
            ?: footer.embeddedEkey?.let { QmcCipherFactory.fromEkey(it) }
            ?: if (isQmcV1) QmcCipherFactory.staticCipher() else null

        // 若上游实际返回的是明文（例如携带了冗余 ekey 但内容本身已是 FLAC/OGG/MP4/MP3），直接跳过解密。
        val rawLooksAudio = AudioFormatDetector.hasAudioMagic(rawHeader, contentType)
        if (cipher == null) {
            if (rawLooksAudio) return false
            throw QmcMissingKeyException("缺少 QMC 内存解密密钥，无法解密音频")
        }

        val decryptedHeader = rawHeader.copyOf()
        cipher.decrypt(decryptedHeader, 0, decryptedHeader.size, 0L)
        val decryptedLooksAudio = AudioFormatDetector.hasAudioMagic(decryptedHeader, contentType)
        if (!decryptedLooksAudio && rawLooksAudio) {
            return false
        }
        if (!decryptedLooksAudio) {
            throw QmcKeyException("QMC 解密结果未通过音频头校验")
        }

        encryptedFile.inputStream().use { input ->
            outputFile.outputStream().use { output ->
                val buffer = ByteArray(BUFFER_SIZE)
                var copied = 0L
                while (copied < audioLength) {
                    checkCancelled()
                    val toRead = minOf(buffer.size.toLong(), audioLength - copied).toInt()
                    val n = input.read(buffer, 0, toRead)
                    if (n <= 0) break
                    cipher.decrypt(buffer, 0, n, copied)
                    output.write(buffer, 0, n)
                    copied += n
                }
            }
        }
        return true
    }
}

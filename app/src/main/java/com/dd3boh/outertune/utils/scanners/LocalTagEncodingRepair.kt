package com.dd3boh.outertune.utils.scanners

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 本地音频标签与歌词文本的乱码修复工具。
 *
 * 车机常见旧 MP3（ID3v1 或 ID3v2 Latin-1 帧）会把 GBK / GB18030 / Big5 / UTF-8 字节直接按
 * ISO-8859-1 解码，产生 `0x80..0xFF` 范围的伪 Latin-1 字符（如 `Ê¯Í·¼Ç`）。
 * 本工具在保证不误伤正常西文重音字符（如 `Café`、`Éric`、`Naïve`）的前提下，将原始字节还原为正确的中文或 UTF-8。
 */
object LocalTagEncodingRepair {
    private val gbCharset: Charset? by lazy {
        runCatching { Charset.forName("GB18030") }.getOrNull()
            ?: runCatching { Charset.forName("GBK") }.getOrNull()
    }
    private val big5Charset: Charset? by lazy {
        runCatching { Charset.forName("Big5") }.getOrNull()
    }

    /** 修复疑似 Latin-1 错解码的标签文本；未命中特征或校验失败时原样返回。 */
    fun repair(raw: String): String {
        if (raw.isEmpty()) return raw
        var hasHighLatin1 = false
        for (i in raw.indices) {
            val code = raw[i].code
            if (code > 0xFF) return raw
            if (code >= 0x80) hasHighLatin1 = true
        }
        if (!hasHighLatin1) return raw

        val bytes = ByteArray(raw.length) { raw[it].code.toByte() }
        decodeUtf8Mojibake(bytes)?.let { return it }
        decodeDoubleByteMojibake(bytes, gbCharset, isGb = true)?.let { return it }
        decodeDoubleByteMojibake(bytes, big5Charset, isGb = false)?.let { return it }
        return raw
    }

    fun repairNullable(raw: String?): String? = raw?.let(::repair)

    /** 判断数据库中已入库的字符串是否仍存在疑似乱码或替换符 `\uFFFD`。 */
    fun needsRepair(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        if ('\uFFFD' in raw) return true
        return repair(raw) != raw
    }

    /** 读取本地歌词文本文件字节并按 UTF-8 / GB18030 / Big5 顺序严格解码。 */
    fun decodeLyricsBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val withoutUtf8Bom = if (
            bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            bytes.copyOfRange(3, bytes.size)
        } else {
            bytes
        }
        decodeStrict(withoutUtf8Bom, Charsets.UTF_8)?.let { return it.removePrefix("\uFEFF") }
        gbCharset?.let { charset ->
            decodeStrict(bytes, charset)?.let { return it.removePrefix("\uFEFF") }
        }
        big5Charset?.let { charset ->
            decodeStrict(bytes, charset)?.let { return it.removePrefix("\uFEFF") }
        }
        return withoutUtf8Bom.toString(Charsets.UTF_8).removePrefix("\uFEFF")
    }

    private fun decodeUtf8Mojibake(bytes: ByteArray): String? {
        val decoded = decodeStrict(bytes, Charsets.UTF_8) ?: return null
        val hasMultiByte3Plus = hasThreeOrFourByteUtf8(bytes)
        if (hasMultiByte3Plus && decoded.any(::isMeaningfulNonLatinScript)) {
            return decoded
        }
        // 避免将 GBK 两字节（如「为」0xCE 0xAA -> 希腊字母 Ϊ，或单字「迷」0xC3 0xA9）误判为 2 字节 UTF-8；
        // 若夹带 ASCII 字母（如「CafÃ©」），则是典型的 UTF-8 西文重音错解码。
        val nonAscii = decoded.filter { it.code >= 0x80 }
        val hasAsciiLetter = bytes.any { b ->
            val u = b.toInt() and 0xFF
            u in 'A'.code..'Z'.code || u in 'a'.code..'z'.code
        }
        if (nonAscii.isNotEmpty() && nonAscii.all { it.code in 0x00A0..0x00FF } &&
            (hasAsciiLetter || gbCharset?.let { decodeDoubleByteMojibake(bytes, it, isGb = true) } == null)
        ) {
            return decoded
        }
        if (hasMultiByte3Plus && decoded.none { it.code < 0x20 && it != '\n' && it != '\r' && it != '\t' }) {
            return decoded
        }
        return null
    }

    private fun decodeDoubleByteMojibake(bytes: ByteArray, charset: Charset?, isGb: Boolean): String? {
        charset ?: return null
        val decoded = decodeStrict(bytes, charset) ?: return null
        if (!decoded.any(::isCjkOrFullwidth)) return null

        // 统计是否出现 C1 控制字符字节（0x80..0x9F 在真 ISO-8859-1 西文中不会出现），
        // 以及是否把 ASCII 字母吞成了双字节尾字节（防止「Éric」「Naïve」误转）。
        var hasC1ControlByte = false
        var hasHighHighPair = false
        var swallowedAsciiLetter = false
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            if (b0 < 0x80) {
                i++
                continue
            }
            if (b0 in 0x80..0x9F) hasC1ControlByte = true
            if (i + 1 >= bytes.size) return null
            val b1 = bytes[i + 1].toInt() and 0xFF
            if (b1 in 0x80..0x9F) hasC1ControlByte = true

            // GB18030 四字节扩展（第二个字节 0x30..0x39）
            if (isGb && b1 in 0x30..0x39 && i + 3 < bytes.size) {
                i += 4
                continue
            }
            if (b0 >= 0xA1 && b1 >= 0xA1) {
                hasHighHighPair = true
            }
            if (b1 in 'A'.code..'Z'.code || b1 in 'a'.code..'z'.code) {
                swallowedAsciiLetter = true
            }
            i += 2
        }

        if (swallowedAsciiLetter && !hasC1ControlByte && !hasHighHighPair) {
            return null
        }
        return decoded
    }

    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? = runCatching {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()

    private fun hasThreeOrFourByteUtf8(bytes: ByteArray): Boolean {
        for (b in bytes) {
            val u = b.toInt() and 0xFF
            if (u >= 0xE0) return true
        }
        return false
    }

    private fun isCjkOrFullwidth(ch: Char): Boolean {
        val code = ch.code
        return code in 0x4E00..0x9FFF || // CJK 统一表意文字
            code in 0x3400..0x4DBF ||    // CJK 扩展 A
            code in 0xF900..0xFAFF ||    // CJK 兼容表意文字
            code in 0x3000..0x303F ||    // CJK 标点
            code in 0xFF00..0xFFEF       // 全角字符
    }

    private fun isMeaningfulNonLatinScript(ch: Char): Boolean {
        val code = ch.code
        return isCjkOrFullwidth(ch) ||
            code in 0x3040..0x30FF ||    // 日文假名
            code in 0xAC00..0xD7AF       // 韩文音节
    }
}

package com.dd3boh.outertune.playback.qmc

import java.io.IOException
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.tan

/**
 * QMC 解密异常：错误消息严禁包含任何 ekey 或密钥字节原文。
 */
open class QmcKeyException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * 遇到需要动态密钥的 QMCv2 加密音频，但内存中不存在有效密钥时抛出。
 * 阻断密文进入磁盘缓存，并允许上层播放器触发自动换源。
 */
class QmcMissingKeyException(message: String = "缺少 QMC 内存解密密钥") : QmcKeyException(message)

/**
 * 支持按文件绝对字节偏移随机解密的 QMC 流式密码接口。
 * 所有实现构造后保持不可变，可安全并发调用 [decrypt]。
 */
interface QmcStreamCipher {
    fun decrypt(buffer: ByteArray, offsetInBuffer: Int, length: Int, fileOffset: Long)
}

/**
 * QMC 密码构造入口。
 */
object QmcCipherFactory {
    fun fromEkey(ekey: String): QmcStreamCipher {
        val derived = QmcKeyDeriver.deriveKey(ekey)
        return fromDerivedKey(derived)
    }

    fun fromDerivedKey(derivedKey: ByteArray): QmcStreamCipher {
        if (derivedKey.isEmpty()) throw QmcKeyException("QMC 派生密钥为空")
        return if (derivedKey.size > 300) {
            QmcRc4Cipher(derivedKey)
        } else {
            QmcMapCipher(derivedKey)
        }
    }

    fun staticCipher(): QmcStreamCipher = QmcStaticCipher
}

/**
 * QMCv1 静态表解密（.qmc0 / .qmc3 / .qmcflac / .qmcogg 等）。
 */
object QmcStaticCipher : QmcStreamCipher {
    private const val OFFSET_BOUNDARY = 0x7FFFL

    // 128 字节静态密钥表，数学上等价于旧版 256 字节 staticCipherBox[(offset^2 + 27) & 0xFF]。
    internal val STATIC_KEY: ByteArray = byteArrayOf(
        0xC3.toByte(), 0x4A, 0xD6.toByte(), 0xCA.toByte(), 0x90.toByte(), 0x67, 0xF7.toByte(), 0x52,
        0xD8.toByte(), 0xA1.toByte(), 0x66, 0x62, 0x9F.toByte(), 0x5B, 0x09, 0x00,
        0xC3.toByte(), 0x5E, 0x95.toByte(), 0x23, 0x9F.toByte(), 0x13, 0x11, 0x7E,
        0xD8.toByte(), 0x92.toByte(), 0x3F, 0xBC.toByte(), 0x90.toByte(), 0xBB.toByte(), 0x74, 0x0E,
        0xC3.toByte(), 0x47, 0x74, 0x3D, 0x90.toByte(), 0xAA.toByte(), 0x3F, 0x51,
        0xD8.toByte(), 0xF4.toByte(), 0x11, 0x84.toByte(), 0x9F.toByte(), 0xDE.toByte(), 0x95.toByte(), 0x1D,
        0xC3.toByte(), 0xC6.toByte(), 0x09, 0xD5.toByte(), 0x9F.toByte(), 0xFA.toByte(), 0x66, 0xF9.toByte(),
        0xD8.toByte(), 0xF0.toByte(), 0xF7.toByte(), 0xA0.toByte(), 0x90.toByte(), 0xA1.toByte(), 0xD6.toByte(), 0xF3.toByte(),
        0xC3.toByte(), 0xF3.toByte(), 0xD6.toByte(), 0xA1.toByte(), 0x90.toByte(), 0xA0.toByte(), 0xF7.toByte(), 0xF0.toByte(),
        0xD8.toByte(), 0xF9.toByte(), 0x66, 0xFA.toByte(), 0x9F.toByte(), 0xD5.toByte(), 0x09, 0xC6.toByte(),
        0xC3.toByte(), 0x1D, 0x95.toByte(), 0xDE.toByte(), 0x9F.toByte(), 0x84.toByte(), 0x11, 0xF4.toByte(),
        0xD8.toByte(), 0x51, 0x3F, 0xAA.toByte(), 0x90.toByte(), 0x3D, 0x74, 0x47,
        0xC3.toByte(), 0x0E, 0x74, 0xBB.toByte(), 0x90.toByte(), 0xBC.toByte(), 0x3F, 0x92.toByte(),
        0xD8.toByte(), 0x7E, 0x11, 0x13, 0x9F.toByte(), 0x23, 0x95.toByte(), 0x5E,
        0xC3.toByte(), 0x00, 0x09, 0x5B, 0x9F.toByte(), 0x62, 0x66, 0xA1.toByte(),
        0xD8.toByte(), 0x52, 0xF7.toByte(), 0x67, 0x90.toByte(), 0xCA.toByte(), 0xD6.toByte(), 0x4A,
    )

    override fun decrypt(buffer: ByteArray, offsetInBuffer: Int, length: Int, fileOffset: Long) {
        transformWithTable128(STATIC_KEY, buffer, offsetInBuffer, length, fileOffset)
    }

    internal fun transformWithTable128(
        table: ByteArray,
        buffer: ByteArray,
        offsetInBuffer: Int,
        length: Int,
        fileOffset: Long,
    ) {
        if (length <= 0) return
        require(fileOffset >= 0L) { "fileOffset 不能为负数" }
        var pos = fileOffset
        val end = offsetInBuffer + length
        for (i in offsetInBuffer until end) {
            val mapped = if (pos > OFFSET_BOUNDARY) pos % OFFSET_BOUNDARY else pos
            val mask = table[(mapped and 0x7FL).toInt()].toInt()
            buffer[i] = (buffer[i].toInt() xor mask).toByte()
            pos++
        }
    }
}

/**
 * QMCv2 Map 解密（派生密钥长度 1..300 字节）。
 * 构造时将密钥压缩为 128 字节掩码表，与 lib_um_crypto_rust 的 QMC2Map 实现一致。
 */
class QmcMapCipher(key: ByteArray) : QmcStreamCipher {
    private val table: ByteArray = compressKey(key)

    override fun decrypt(buffer: ByteArray, offsetInBuffer: Int, length: Int, fileOffset: Long) {
        QmcStaticCipher.transformWithTable128(table, buffer, offsetInBuffer, length, fileOffset)
    }

    companion object {
        internal fun compressKey(key: ByteArray): ByteArray {
            if (key.isEmpty()) throw QmcKeyException("QMC Map 密钥为空")
            val n = key.size
            val compressed = ByteArray(128)
            for (i in 0 until 128) {
                val idx = (i * i + 71214) % n
                val k = key[idx].toInt() and 0xFF
                val shift = (idx + 4) and 7
                compressed[i] = (((k shl shift) or (k ushr shift)) and 0xFF).toByte()
            }
            return compressed
        }
    }
}

/**
 * QMCv2 RC4 分段解密（派生密钥长度 > 300 字节）。
 * 构造时一次性预计算 5632 字节（0x1400 + 0x200）密钥流缓存，任意偏移解密均为 O(n) 查表异或。
 */
class QmcRc4Cipher(derivedKey: ByteArray) : QmcStreamCipher {
    private val key: ByteArray = derivedKey.copyOf()
    private val hash: Double = computeHash(key).toDouble()
    private val keyStream: ByteArray = buildKeyStream(key)

    override fun decrypt(buffer: ByteArray, offsetInBuffer: Int, length: Int, fileOffset: Long) {
        if (length <= 0) return
        require(fileOffset >= 0L) { "fileOffset 不能为负数" }

        var remaining = length
        var bufPos = offsetInBuffer
        var curOffset = fileOffset

        // 首段 [0, 128) 使用独立的单字节分段映射
        if (curOffset < FIRST_SEGMENT_SIZE) {
            val take = minOf(remaining.toLong(), FIRST_SEGMENT_SIZE - curOffset).toInt()
            decryptFirstSegment(buffer, bufPos, take, curOffset)
            bufPos += take
            curOffset += take
            remaining -= take
        }

        // 后续每 5120 字节（0x1400）为一段，按段号与种子计算 keyStream 起始偏移
        while (remaining > 0) {
            val segId = curOffset / SEGMENT_SIZE
            val blockOffset = (curOffset % SEGMENT_SIZE).toInt()
            val take = minOf(remaining, SEGMENT_SIZE - blockOffset)
            val seed = key[(segId % key.size.toLong()).toInt()].toInt() and 0xFF
            val skip = (getSegmentKey(segId, seed, hash) and 0x1FFL).toInt()
            val streamStart = skip + blockOffset
            for (i in 0 until take) {
                buffer[bufPos + i] = (buffer[bufPos + i].toInt() xor keyStream[streamStart + i].toInt()).toByte()
            }
            bufPos += take
            curOffset += take
            remaining -= take
        }
    }

    private fun decryptFirstSegment(buffer: ByteArray, offsetInBuffer: Int, length: Int, fileOffset: Long) {
        val n = key.size.toLong()
        for (i in 0 until length) {
            val pos = fileOffset + i
            val seed = key[(pos % n).toInt()].toInt() and 0xFF
            val keyIdx = (getSegmentKey(pos, seed, hash) % n).toInt()
            buffer[offsetInBuffer + i] = (buffer[offsetInBuffer + i].toInt() xor key[keyIdx].toInt()).toByte()
        }
    }

    companion object {
        internal const val FIRST_SEGMENT_SIZE = 0x80
        internal const val SEGMENT_SIZE = 0x1400
        private const val MAX_SKIP_SIZE = 0x200
        private const val KEY_STREAM_CACHE_SIZE = SEGMENT_SIZE + MAX_SKIP_SIZE

        internal fun computeHash(key: ByteArray): Long {
            var h = 1L
            for (b in key) {
                val v = b.toInt() and 0xFF
                if (v == 0) continue
                val next = (h * v.toLong()) and 0xFFFFFFFFL
                if (next == 0L || next <= h) break
                h = next
            }
            return h
        }

        internal fun getSegmentKey(id: Long, seed: Int, hash: Double): Long {
            if (seed == 0) return 0L
            val denom = (id + 1L).toDouble() * seed.toDouble()
            return floor((hash / denom) * 100.0).toLong()
        }

        internal fun rc4Xor(key: ByteArray, data: ByteArray, offset: Int = 0, length: Int = data.size) {
            val n = key.size
            if (n == 0) throw QmcKeyException("QMC RC4 密钥为空")
            val s = IntArray(n) { it and 0xFF }
            var j = 0
            for (i in 0 until n) {
                j = (j + s[i] + (key[i].toInt() and 0xFF)) % n
                val tmp = s[i]
                s[i] = s[j]
                s[j] = tmp
            }
            var i = 0
            j = 0
            val end = offset + length
            for (k in offset until end) {
                i = (i + 1) % n
                j = (j + s[i]) % n
                val tmp = s[i]
                s[i] = s[j]
                s[j] = tmp
                val mask = s[(s[i] + s[j]) % n]
                data[k] = (data[k].toInt() xor mask).toByte()
            }
        }

        private fun buildKeyStream(key: ByteArray): ByteArray {
            val stream = ByteArray(KEY_STREAM_CACHE_SIZE)
            rc4Xor(key, stream, 0, stream.size)
            return stream
        }
    }
}

/**
 * QMCv2 EKey（V1 与 EncV2）密钥派生器。
 */
object QmcKeyDeriver {
    private val ENCV2_PREFIX = "QQMusic EncV2,Key:".toByteArray(Charsets.US_ASCII)

    private val ENCV2_KEY1 = byteArrayOf(
        0x33, 0x38, 0x36, 0x5A, 0x4A, 0x59, 0x21, 0x40,
        0x23, 0x2A, 0x24, 0x25, 0x5E, 0x26, 0x29, 0x28,
    )

    private val ENCV2_KEY2 = byteArrayOf(
        0x2A, 0x2A, 0x23, 0x21, 0x28, 0x23, 0x24, 0x25,
        0x26, 0x5E, 0x61, 0x31, 0x63, 0x5A, 0x2C, 0x54,
    )

    private val SIMPLE_KEY = simpleMakeKey(106, 8)

    fun deriveKey(ekey: String): ByteArray {
        val cleaned = ekey.trim().trimEnd('\u0000')
        if (cleaned.isEmpty()) throw QmcKeyException("ekey 为空")

        val raw = QmcBase64.decode(cleaned)
        if (raw.size < 16) throw QmcKeyException("ekey 长度无效")

        val v1Raw = if (startsWithPrefix(raw, ENCV2_PREFIX)) {
            decryptEncV2ToV1Raw(raw.copyOfRange(ENCV2_PREFIX.size, raw.size))
        } else {
            raw
        }
        return deriveV1Raw(v1Raw)
    }

    private fun decryptEncV2ToV1Raw(payload: ByteArray): ByteArray {
        val stage1 = QmcTcTea.decrypt(payload, ENCV2_KEY1)
        val stage2 = QmcTcTea.decrypt(stage1, ENCV2_KEY2)
        val zeroIdx = stage2.indexOf(0.toByte())
        val trimmed = if (zeroIdx >= 0) stage2.copyOfRange(0, zeroIdx) else stage2
        val b64 = trimmed.toString(Charsets.US_ASCII).trim()
        if (b64.isEmpty()) throw QmcKeyException("EncV2 内层密钥为空")
        return QmcBase64.decode(b64)
    }

    private fun deriveV1Raw(raw: ByteArray): ByteArray {
        if (raw.size < 16) throw QmcKeyException("V1 ekey 长度不足")
        val header = raw.copyOfRange(0, 8)
        val teaKey = ByteArray(16)
        for (i in 0 until 8) {
            teaKey[i * 2] = SIMPLE_KEY[i]
            teaKey[i * 2 + 1] = header[i]
        }
        val decryptedBody = QmcTcTea.decrypt(raw.copyOfRange(8, raw.size), teaKey)
        val masterKey = ByteArray(header.size + decryptedBody.size)
        header.copyInto(masterKey, destinationOffset = 0)
        decryptedBody.copyInto(masterKey, destinationOffset = header.size)
        return masterKey
    }

    internal fun simpleMakeKey(salt: Int, length: Int): ByteArray =
        ByteArray(length) { i ->
            // 与 Rust f32 语义对齐：0.1f、tan(f32) 与 *100f 都必须逐步舍入，并取绝对值。
            val angle = salt.toFloat() + i.toFloat() * 0.1f
            val scaled = abs(tan(angle)) * 100f
            val value = when {
                scaled <= 0f -> 0
                scaled >= 255f -> 255
                else -> scaled.toInt()
            }
            value.toByte()
        }

    private fun startsWithPrefix(data: ByteArray, prefix: ByteArray): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }
}

/**
 * 腾讯 16 轮 TC-TEA tweaked-CBC 解密实现。
 */
internal object QmcTcTea {
    private const val DELTA = 0x9E3779B9L
    private const val ROUNDS = 16
    private const val SALT_LEN = 2
    private const val ZERO_LEN = 7

    fun decrypt(cipher: ByteArray, key: ByteArray): ByteArray {
        if (key.size != 16) throw QmcKeyException("TC-TEA 密钥长度错误")
        if (cipher.size < 16 || cipher.size % 8 != 0) throw QmcKeyException("TC-TEA 密文块长度错误")

        val k0 = readUInt32BE(key, 0)
        val k1 = readUInt32BE(key, 4)
        val k2 = readUInt32BE(key, 8)
        val k3 = readUInt32BE(key, 12)

        val dest = ByteArray(cipher.size)
        var iv1High = 0L
        var iv1Low = 0L
        var iv2High = 0L
        var iv2Low = 0L

        var pos = 0
        while (pos < cipher.size) {
            val blockHigh = readUInt32BE(cipher, pos)
            val blockLow = readUInt32BE(cipher, pos + 4)
            // tweaked CBC：当前密文块先与上一轮的 TEA 输出异或，解密后再与上一密文块异或。
            val inputHigh = blockHigh xor iv2High
            val inputLow = blockLow xor iv2Low
            val (decryptedHigh, decryptedLow) = decryptBlock(inputHigh, inputLow, k0, k1, k2, k3)

            writeUInt32BE(dest, pos, decryptedHigh xor iv1High)
            writeUInt32BE(dest, pos + 4, decryptedLow xor iv1Low)
            iv1High = blockHigh
            iv1Low = blockLow
            iv2High = decryptedHigh
            iv2Low = decryptedLow
            pos += 8
        }

        val padLen = dest[0].toInt() and 0x07
        val start = 1 + padLen + SALT_LEN
        val end = dest.size - ZERO_LEN
        if (start > end) throw QmcKeyException("TC-TEA 填充校验失败")

        var zeroCheck = 0
        for (i in end until dest.size) {
            zeroCheck = zeroCheck or (dest[i].toInt() and 0xFF)
        }
        if (zeroCheck != 0) throw QmcKeyException("TC-TEA 末尾校验失败")

        return dest.copyOfRange(start, end)
    }

    private fun decryptBlock(
        v0Init: Long,
        v1Init: Long,
        k0: Long,
        k1: Long,
        k2: Long,
        k3: Long,
    ): Pair<Long, Long> {
        var v0 = v0Init and 0xFFFFFFFFL
        var v1 = v1Init and 0xFFFFFFFFL
        var sum = (DELTA * ROUNDS) and 0xFFFFFFFFL
        repeat(ROUNDS) {
            val t1 = (((v0 shl 4) + k2) xor (v0 + sum) xor ((v0 ushr 5) + k3)) and 0xFFFFFFFFL
            v1 = (v1 - t1) and 0xFFFFFFFFL
            val t0 = (((v1 shl 4) + k0) xor (v1 + sum) xor ((v1 ushr 5) + k1)) and 0xFFFFFFFFL
            v0 = (v0 - t0) and 0xFFFFFFFFL
            sum = (sum - DELTA) and 0xFFFFFFFFL
        }
        return v0 to v1
    }

    private fun readUInt32BE(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFFL) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
            (bytes[offset + 3].toLong() and 0xFFL)

    private fun writeUInt32BE(bytes: ByteArray, offset: Int, value: Long) {
        bytes[offset] = ((value ushr 24) and 0xFFL).toByte()
        bytes[offset + 1] = ((value ushr 16) and 0xFFL).toByte()
        bytes[offset + 2] = ((value ushr 8) and 0xFFL).toByte()
        bytes[offset + 3] = (value and 0xFFL).toByte()
    }
}

/**
 * 兼容 Android API 24+ 与纯 JVM 测试的轻量 Base64 解码器。
 * 支持标准与 URL-safe 字符表、自动跳过空白及可选的 '=' 填充。
 */
internal object QmcBase64 {
    private val DECODE_TABLE = IntArray(128) { -1 }.apply {
        for (c in 'A'..'Z') this[c.code] = c - 'A'
        for (c in 'a'..'z') this[c.code] = c - 'a' + 26
        for (c in '0'..'9') this[c.code] = c - '0' + 52
        this['+'.code] = 62
        this['-'.code] = 62
        this['/'.code] = 63
        this['_'.code] = 63
    }

    fun decode(input: String): ByteArray {
        val out = ByteArray((input.length * 3) / 4 + 3)
        var outLen = 0
        var acc = 0
        var bits = 0
        var seenPadding = false

        for (ch in input) {
            if (ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t') continue
            if (ch == '=') {
                seenPadding = true
                continue
            }
            if (seenPadding) throw QmcKeyException("Base64 填充格式错误")
            val code = ch.code
            val value = if (code in 0..127) DECODE_TABLE[code] else -1
            if (value < 0) throw QmcKeyException("Base64 包含非法字符")
            acc = (acc shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outLen++] = ((acc ushr bits) and 0xFF).toByte()
            }
        }
        return out.copyOf(outLen)
    }
}

package com.dd3boh.outertune.playback.qmc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class QmcCipherTest {

    @Test
    fun `qmc v1 static cipher matches canonical vectors including 0x7FFF boundary`() {
        // 测试向量来源：lib_um_crypto_rust v1.rs
        val startCipher = byteArrayOf(
            0xAB.toByte(), 0x2F, 0xBA.toByte(), 0xA6.toByte(),
            0xFF.toByte(), 0x47, 0x80.toByte(), 0x3D,
            0xAA.toByte(), 0xCD.toByte(), 0x02,
        )
        QmcStaticCipher.decrypt(startCipher, 0, startCipher.size, 0L)
        assertEquals("hello world", startCipher.toString(Charsets.US_ASCII))

        val boundaryPlain = byteArrayOf(
            0xFA.toByte(), 0xFB.toByte(), 0xFC.toByte(), 0xFD.toByte(),
            0xFE.toByte(), 0xFF.toByte(), 0x00, 0x01, 0x02, 0x03, 0x04,
        )
        val expectedBoundary = byteArrayOf(
            0x0D, 0x9C.toByte(), 0x6C, 0x37, 0x28, 0xB5.toByte(),
            0x4A, 0xD7.toByte(), 0xC8.toByte(), 0x93.toByte(), 0x63,
        )
        QmcStaticCipher.decrypt(boundaryPlain, 0, boundaryPlain.size, 0x7FFAL)
        assertArrayEquals(expectedBoundary, boundaryPlain)
    }

    @Test
    fun `qmc2 map key compression and boundary decrypt match canonical vectors`() {
        val alpha = (('a'..'z') + ('A'..'Z') + ('0'..'9')).map { it.code.toByte() }.toByteArray()
        val longKey = ByteArray(325) { alpha[it % alpha.size] }
        val compressed = QmcMapCipher.compressKey(longKey)
        val expectedCompressed = byteArrayOf(
            0x79, 0xF4.toByte(), 0x00, 0x75, 0x9E.toByte(), 0x36, 0x00, 0x14,
            0x8A.toByte(), 0x63, 0x00, 0xB4.toByte(), 0xBE.toByte(), 0x77, 0x00, 0x17,
            0xBA.toByte(), 0x00, 0x37, 0x00, 0x00, 0x00, 0xBF.toByte(), 0x80.toByte(),
            0x41, 0xBF.toByte(), 0x83.toByte(), 0xDD.toByte(), 0xBC.toByte(), 0x5C, 0x02, 0x43,
            0x14, 0x82.toByte(), 0x49, 0x02, 0x00, 0x55, 0xBE.toByte(), 0x6D,
            0xBF.toByte(), 0x49, 0x80.toByte(), 0x8E.toByte(), 0x43, 0x00, 0xFA.toByte(), 0x41,
            0x67, 0xA8.toByte(), 0x17, 0xF4.toByte(), 0xAE.toByte(), 0x16, 0x15, 0x00,
            0xC1.toByte(), 0x37, 0x82.toByte(), 0xDD.toByte(), 0x36, 0x21, 0x38, 0x55,
            0x00, 0x79, 0x41, 0x9E.toByte(), 0x42, 0xC1.toByte(), 0x36, 0xFA.toByte(),
            0xCF.toByte(), 0x35, 0x00, 0x00, 0x41, 0xDD.toByte(), 0x43, 0x42,
            0x17, 0x4D, 0x8E.toByte(), 0x8A.toByte(), 0xDD.toByte(), 0x00, 0xBE.toByte(), 0xF5.toByte(),
            0x38, 0xB4.toByte(), 0xBF.toByte(), 0x00, 0x7A, 0xCC.toByte(), 0x4D, 0x02,
            0x00, 0xCF.toByte(), 0xC1.toByte(), 0xC1.toByte(), 0x02, 0xA8.toByte(), 0x00, 0x16,
            0xC1.toByte(), 0xBF.toByte(), 0xC2.toByte(), 0x42, 0x00, 0x49, 0x00, 0xC1.toByte(),
            0xC2.toByte(), 0xF5.toByte(), 0x00, 0x17, 0x41, 0xDC.toByte(), 0x83.toByte(), 0xC2.toByte(),
            0x00, 0x9E.toByte(), 0x41, 0xC1.toByte(), 0x71, 0x36, 0x00, 0x80.toByte(),
        )
        assertArrayEquals(expectedCompressed, compressed)

        val cipher = QmcMapCipher(longKey)
        val data = byteArrayOf(
            0x00, 0x9E.toByte(), 0x41, 0xC1.toByte(), 0x71, 0x36, 0x00, 0x80.toByte(),
            0xF4.toByte(), 0x00, 0x75, 0x9E.toByte(), 0x36, 0x00, 0x14, 0x8A.toByte(),
        )
        cipher.decrypt(data, 0, data.size, 32760L)
        assertArrayEquals(ByteArray(16), data)
    }

    @Test
    fun `qmc2 rc4 hash segment key rc4xor and multi-segment decrypt match canonical vectors`() {
        assertEquals(4045008896L, QmcRc4Cipher.computeHash("hello world".toByteArray(Charsets.US_ASCII)))
        assertEquals(0L, QmcRc4Cipher.getSegmentKey(1L, 0, 12345.0))
        assertEquals(5018L, QmcRc4Cipher.getSegmentKey(1L, 123, 12345.0))
        assertEquals(28373784L, QmcRc4Cipher.getSegmentKey(51L, 35, 516402887.0))
        assertEquals(5921575757L, QmcRc4Cipher.getSegmentKey(0L, 66, 3908240000.0))

        val rc4Data = "hello world".toByteArray(Charsets.US_ASCII)
        QmcRc4Cipher.rc4Xor("this is a test key".toByteArray(Charsets.US_ASCII), rc4Data)
        assertArrayEquals(
            byteArrayOf(0x68, 0x75, 0x6B, 0x64, 0x64, 0x24, 0x7F, 0x60, 0x7C, 0x7D, 0x60),
            rc4Data,
        )

        val alpha = (('a'..'z') + ('A'..'Z') + ('0'..'9')).map { it.code.toByte() }.toByteArray()
        val key512 = ByteArray(512) { alpha[it % alpha.size] }
        val cipher = QmcRc4Cipher(key512)
        val vec = byteArrayOf(
            0x39, 0x5A, 0x4F, 0x75, 0x38, 0x71, 0x37, 0x6B, 0x36, 0x51, 0x53, 0x6D, 0x7A, 0x66, 0x53, 0x4B,
            0x66, 0x50, 0x69, 0x34, 0x67, 0x6C, 0x33, 0x7A, 0x55, 0x62, 0x35, 0x5A, 0x32, 0x75, 0x4F, 0x68,
            0x44, 0x52, 0x6D, 0x65, 0x75, 0x6E, 0x39, 0x52, 0x30, 0x7A, 0x68, 0x62, 0x73, 0x59, 0x39, 0x48,
            0x55, 0x57, 0x73, 0x32, 0x5A, 0x70, 0x64, 0x50, 0x4E, 0x52, 0x6A, 0x63, 0x4D, 0x39, 0x37, 0x76,
            0x72, 0x47, 0x64, 0x4D, 0x62, 0x6D, 0x58, 0x68, 0x75, 0x47, 0x37, 0x56, 0x69, 0x6B, 0x4A, 0x79,
            0x66, 0x63, 0x70, 0x39, 0x59, 0x34, 0x43, 0x6B, 0x45, 0x32, 0x5A, 0x31, 0x38, 0x77, 0x70, 0x43,
            0x51, 0x79, 0x6A, 0x62, 0x32, 0x33, 0x65, 0x58, 0x4A, 0x4D, 0x33, 0x4E, 0x70, 0x62, 0x62, 0x67,
            0x4C, 0x54, 0x78, 0x64, 0x64, 0x77, 0x6E, 0x72, 0x37, 0x41, 0x54, 0x39, 0x42, 0x52, 0x47, 0x32,
            0x1A, 0xE4.toByte(), 0x1B, 0x71, 0x68, 0x29, 0xB3.toByte(), 0x6E, 0xAD.toByte(), 0xC5.toByte(), 0x28, 0x12, 0xD6.toByte(), 0xA4.toByte(), 0x4B, 0x06,
            0x7A, 0xDC.toByte(), 0x90.toByte(), 0x15, 0x99.toByte(), 0xD6.toByte(), 0xBF.toByte(), 0x72, 0xA2.toByte(), 0x30, 0x37, 0x6B, 0x5C, 0xD6.toByte(), 0x2F, 0x35,
            0x14, 0x8A.toByte(), 0xD6.toByte(), 0xFB.toByte(), 0x9F.toByte(), 0xEE.toByte(), 0x7D, 0x2D, 0xB7.toByte(), 0x37, 0xF2.toByte(), 0x0B, 0x6E, 0x00, 0xFB.toByte(), 0xA0.toByte(),
            0x3C, 0x40, 0xF3.toByte(), 0x36, 0xB2.toByte(), 0x76, 0x20, 0x0F, 0x9E.toByte(), 0xA5.toByte(), 0xA3.toByte(), 0x15, 0x60, 0x23, 0x15, 0x29,
            0xA1.toByte(), 0x91.toByte(), 0xBF.toByte(), 0xFB.toByte(), 0x12, 0x95.toByte(), 0xAA.toByte(), 0x8D.toByte(), 0x92.toByte(), 0xC6.toByte(), 0x0B, 0x8D.toByte(), 0x49, 0x99.toByte(), 0xA5.toByte(), 0xE0.toByte(),
            0x05, 0xCF.toByte(), 0xB6.toByte(), 0xAC.toByte(), 0x07, 0x54, 0x58, 0x28, 0xF9.toByte(), 0x96.toByte(), 0xD1.toByte(), 0x9A.toByte(), 0xFE.toByte(), 0x0B, 0x3C, 0xFB.toByte(),
            0x0B, 0x25, 0x7A, 0x43, 0x5A, 0x33, 0xC3.toByte(), 0x7A, 0xFC.toByte(), 0x33, 0xA3.toByte(), 0xC2.toByte(), 0x65, 0x48, 0x29, 0x8D.toByte(),
            0x2C, 0x8F.toByte(), 0x4E, 0x88.toByte(), 0xFD.toByte(), 0x44, 0xFD.toByte(), 0xD5.toByte(), 0xCA.toByte(), 0xB9.toByte(), 0x8D.toByte(), 0x62, 0x4A, 0x48, 0x20, 0x1D,
        )
        cipher.decrypt(vec, 0, vec.size, 0L)
        assertArrayEquals(ByteArray(256), vec)
    }

    @Test
    fun `qmc2 rc4 random offset chunked decrypt matches full-buffer decrypt across multiple segments`() {
        val key = ByteArray(512) { ((it * 37 + 11) and 0xFF).toByte() }
        val cipher = QmcRc4Cipher(key)
        val plain = ByteArray(25_000) { ((it * 13 + 7) and 0xFF).toByte() }
        val encrypted = plain.copyOf()
        cipher.decrypt(encrypted, 0, encrypted.size, 0L)

        // 模拟跨首段(128)和多个 5120 字节段的任意随机偏移分块读取
        val chunkSizes = intArrayOf(17, 111, 5, 5120, 333, 7000, 1, 4096, 8317)
        val restored = ByteArray(plain.size)
        var pos = 0
        var idx = 0
        while (pos < plain.size) {
            val len = minOf(chunkSizes[idx % chunkSizes.size], plain.size - pos)
            val slice = encrypted.copyOfRange(pos, pos + len)
            cipher.decrypt(slice, 0, len, pos.toLong())
            slice.copyInto(restored, destinationOffset = pos)
            pos += len
            idx++
        }
        assertArrayEquals(plain, restored)
    }

    @Test
    fun `tc tea decrypt matches canonical vector and rejects tampered trailing zeros`() {
        val key = byteArrayOf(
            0x31, 0x32, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38,
            0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48,
        )
        val goodCt = byteArrayOf(
            0x91.toByte(), 0x09, 0x51, 0x62, 0xE3.toByte(), 0xF5.toByte(), 0xB6.toByte(), 0xDC.toByte(),
            0x6B, 0x41, 0x4B, 0x50, 0xD1.toByte(), 0xA5.toByte(), 0xB8.toByte(), 0x4E,
            0xC5.toByte(), 0x0D, 0x0C, 0x1B, 0x11, 0x96.toByte(), 0xFD.toByte(), 0x3C,
        )
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), QmcTcTea.decrypt(goodCt, key))

        val tampered = goodCt.copyOf().apply { this[size - 1] = (this[size - 1].toInt() xor 0x01).toByte() }
        try {
            QmcTcTea.decrypt(tampered, key)
            fail("篡改密文应抛出 QmcKeyException")
        } catch (_: QmcKeyException) {
            // 预期行为
        }
    }

    @Test
    fun `key deriver supports V1 and EncV2 ekey and never leaks ekey in error messages`() {
        assertArrayEquals(
            byteArrayOf(0x69, 0x56, 0x46, 0x38, 0x2B, 0x20, 0x15, 0x0B),
            QmcKeyDeriver.simpleMakeKey(106, 8),
        )

        // 1. V1 短密钥（Map）
        val mapMaster = ByteArray(128) { ((it * 19 + 3) and 0xFF).toByte() }
        val v1MapEkey = encodeV1Ekey(mapMaster)
        assertArrayEquals(mapMaster, QmcKeyDeriver.deriveKey(v1MapEkey))
        assertTrue(QmcCipherFactory.fromEkey(v1MapEkey) is QmcMapCipher)

        // 2. V1 长密钥（RC4）
        val rc4Master = ByteArray(512) { ((it * 29 + 5) and 0xFF).toByte() }
        val v1Rc4Ekey = encodeV1Ekey(rc4Master)
        assertArrayEquals(rc4Master, QmcKeyDeriver.deriveKey(v1Rc4Ekey))
        assertTrue(QmcCipherFactory.fromEkey(v1Rc4Ekey) is QmcRc4Cipher)

        // 3. EncV2 双层嵌套（含尾部 \0）
        val encV2Ekey = encodeEncV2Ekey(rc4Master)
        assertArrayEquals(rc4Master, QmcKeyDeriver.deriveKey(encV2Ekey))
        val cipherFromV2 = QmcCipherFactory.fromEkey(encV2Ekey)
        assertTrue(cipherFromV2 is QmcRc4Cipher)

        // 4. 错误信息不泄露敏感 ekey 原文
        val secretSentinel = "SECRET_EKEY_DO_NOT_LEAK_123456"
        try {
            QmcKeyDeriver.deriveKey(secretSentinel)
            fail("非法 ekey 应抛异常")
        } catch (error: QmcKeyException) {
            assertFalse(error.message.orEmpty().contains(secretSentinel))
        }
    }

    companion object {
        private val ENCV2_KEY1 = byteArrayOf(
            0x33, 0x38, 0x36, 0x5A, 0x4A, 0x59, 0x21, 0x40,
            0x23, 0x2A, 0x24, 0x25, 0x5E, 0x26, 0x29, 0x28,
        )
        private val ENCV2_KEY2 = byteArrayOf(
            0x2A, 0x2A, 0x23, 0x21, 0x28, 0x23, 0x24, 0x25,
            0x26, 0x5E, 0x61, 0x31, 0x63, 0x5A, 0x2C, 0x54,
        )

        fun encodeV1Ekey(masterKey: ByteArray): String {
            require(masterKey.size >= 8)
            val header = masterKey.copyOfRange(0, 8)
            val simple = QmcKeyDeriver.simpleMakeKey(106, 8)
            val teaKey = ByteArray(16)
            for (i in 0 until 8) {
                teaKey[i * 2] = simple[i]
                teaKey[i * 2 + 1] = header[i]
            }
            val bodyCipher = tcTeaEncrypt(masterKey.copyOfRange(8, masterKey.size), teaKey)
            val combined = ByteArray(header.size + bodyCipher.size)
            header.copyInto(combined, 0)
            bodyCipher.copyInto(combined, header.size)
            return Base64.getEncoder().encodeToString(combined)
        }

        fun encodeEncV2Ekey(masterKey: ByteArray): String {
            val v1B64 = encodeV1Ekey(masterKey).toByteArray(Charsets.US_ASCII) + byteArrayOf(0x00, 0x00)
            val stage2 = tcTeaEncrypt(v1B64, ENCV2_KEY2)
            val stage1 = tcTeaEncrypt(stage2, ENCV2_KEY1)
            val prefix = "QQMusic EncV2,Key:".toByteArray(Charsets.US_ASCII)
            val full = ByteArray(prefix.size + stage1.size)
            prefix.copyInto(full, 0)
            stage1.copyInto(full, prefix.size)
            return Base64.getEncoder().encodeToString(full)
        }

        /** 仅测试使用的 TC-TEA tweaked-CBC 加密辅助方法，用于构造 V1 / EncV2 有效 ekey。 */
        private fun tcTeaEncrypt(plain: ByteArray, key: ByteArray): ByteArray {
            val salt = byteArrayOf(0xA5.toByte(), 0x6E, 0x35, 0xBC.toByte(), 0x7C, 0x31, 0x04, 0x55, 0xA0.toByte(), 0xBF.toByte())
            val padLen = (8 - ((plain.size + 10) and 7)) and 7
            val totalLen = plain.size + 10 + padLen
            val headerLen = 1 + padLen + 2
            val buf = ByteArray(totalLen)
            for (i in 0 until headerLen) buf[i] = salt[i]
            buf[0] = ((buf[0].toInt() and 0xF8) or padLen).toByte()
            val copyLen = minOf(16 - headerLen, plain.size)
            plain.copyInto(buf, destinationOffset = headerLen, startIndex = 0, endIndex = copyLen)
            plain.copyInto(buf, destinationOffset = 16, startIndex = copyLen, endIndex = plain.size)

            val k0 = readU32(key, 0)
            val k1 = readU32(key, 4)
            val k2 = readU32(key, 8)
            val k3 = readU32(key, 12)

            val out = ByteArray(totalLen)
            var iv1High = 0L
            var iv1Low = 0L
            var iv2High = 0L
            var iv2Low = 0L

            var pos = 0
            while (pos < totalLen) {
                val blockHigh = readU32(buf, pos)
                val blockLow = readU32(buf, pos + 4)
                val nextIv2High = blockHigh xor iv1High
                val nextIv2Low = blockLow xor iv1Low
                val (encryptedHigh, encryptedLow) = encryptBlock(nextIv2High, nextIv2Low, k0, k1, k2, k3)
                val cipherHigh = encryptedHigh xor iv2High
                val cipherLow = encryptedLow xor iv2Low
                writeU32(out, pos, cipherHigh)
                writeU32(out, pos + 4, cipherLow)
                iv1High = cipherHigh
                iv1Low = cipherLow
                iv2High = nextIv2High
                iv2Low = nextIv2Low
                pos += 8
            }
            return out
        }

        private fun encryptBlock(v0Init: Long, v1Init: Long, k0: Long, k1: Long, k2: Long, k3: Long): Pair<Long, Long> {
            var v0 = v0Init and 0xFFFFFFFFL
            var v1 = v1Init and 0xFFFFFFFFL
            var sum = 0L
            val delta = 0x9E3779B9L
            repeat(16) {
                sum = (sum + delta) and 0xFFFFFFFFL
                val t0 = (((v1 shl 4) + k0) xor (v1 + sum) xor ((v1 ushr 5) + k1)) and 0xFFFFFFFFL
                v0 = (v0 + t0) and 0xFFFFFFFFL
                val t1 = (((v0 shl 4) + k2) xor (v0 + sum) xor ((v0 ushr 5) + k3)) and 0xFFFFFFFFL
                v1 = (v1 + t1) and 0xFFFFFFFFL
            }
            return v0 to v1
        }

        private fun readU32(b: ByteArray, off: Int): Long =
            ((b[off].toLong() and 0xFFL) shl 24) or
                ((b[off + 1].toLong() and 0xFFL) shl 16) or
                ((b[off + 2].toLong() and 0xFFL) shl 8) or
                (b[off + 3].toLong() and 0xFFL)

        private fun writeU32(b: ByteArray, off: Int, v: Long) {
            b[off] = ((v ushr 24) and 0xFFL).toByte()
            b[off + 1] = ((v ushr 16) and 0xFFL).toByte()
            b[off + 2] = ((v ushr 8) and 0xFFL).toByte()
            b[off + 3] = (v and 0xFFL).toByte()
        }
    }
}

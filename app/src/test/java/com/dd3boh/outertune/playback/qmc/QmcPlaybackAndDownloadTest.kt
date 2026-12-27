package com.dd3boh.outertune.playback.qmc

import android.net.QmcTestUri
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.dd3boh.outertune.playback.downloadManager.AudioFormatDetector
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class QmcPlaybackAndDownloadTest {

    @Test
    fun `format detector extracts fragment and QMCv2 query ekey without touching proxy urls`() {
        assertTrue(QmcFormatDetector.isQmcV2Path("https://cdn.example/F000123.mflac?vkey=abc"))
        assertTrue(QmcFormatDetector.isQmcV2Path("https://cdn.example/O600123.mgg0?vkey=abc"))
        assertTrue(QmcFormatDetector.isQmcV2Path("https://cdn.example/C400123.mmp4?vkey=abc"))
        assertTrue(QmcFormatDetector.isQmcV1Path("https://cdn.example/song.qmcflac"))
        assertEquals(".flac", QmcFormatDetector.decryptedFallbackExtension("https://cdn.example/a.mflac"))
        assertEquals(".ogg", QmcFormatDetector.decryptedFallbackExtension("https://cdn.example/a.mgg1"))
        assertEquals(".m4a", QmcFormatDetector.decryptedFallbackExtension("https://cdn.example/a.mmp4"))

        // 1. 片段 #ekey=... 应被提取并从 URL 剥离
        val fromFragment = QmcFormatDetector.extractStreamMetadata(
            rawUrl = "https://cdn.example/F0001.mflac?vkey=123#ekey=TEST_KEY%2B1%3D",
            explicitEkey = null,
        )
        assertEquals("https://cdn.example/F0001.mflac?vkey=123", fromFragment.url)
        assertEquals("TEST_KEY+1=", fromFragment.ekey)

        // 2. QMCv2 直链 query 中携带 ekey 时允许提取
        val fromQuery = QmcFormatDetector.extractStreamMetadata(
            rawUrl = "https://cdn.example/F0001.mflac?vkey=123&ekey=QUERY_KEY",
            explicitEkey = null,
        )
        assertEquals("https://cdn.example/F0001.mflac?vkey=123&ekey=QUERY_KEY", fromQuery.url)
        assertEquals("QUERY_KEY", fromQuery.ekey)

        // 3. 第三方解密中转脚本（路径非 QMC 扩展名）绝不误提取 query 中的 ekey
        val relayProxy = QmcFormatDetector.extractStreamMetadata(
            rawUrl = "https://relay.example/decrypt.php?url=https%3A%2F%2Fcdn%2Fa.mflac&ekey=SHOULD_NOT_EXTRACT",
            explicitEkey = null,
        )
        assertNull(relayProxy.ekey)
    }

    @Test
    fun `memory key store enforces TTL expiration touch renewal and LRU eviction`() {
        var now = 1_000L
        val store = QmcMemoryKeyStore(maxEntries = 2, ttlMs = 10_000L, clockMs = { now })
        val key1 = QmcCipherTest.encodeV1Ekey(ByteArray(128) { (it + 1).toByte() })
        val key2 = QmcCipherTest.encodeV1Ekey(ByteArray(128) { (it + 2).toByte() })
        val key3 = QmcCipherTest.encodeV1Ekey(ByteArray(128) { (it + 3).toByte() })

        store.register("https://cdn.example/1.mflac", key1)
        store.register("https://cdn.example/2.mflac", key2)
        assertNotNull(store.findCipher("https://cdn.example/1.mflac"))

        // 访问 1 后插入 3，LRU 应淘汰 2，保留 1 和 3
        store.register("https://cdn.example/3.mflac", key3)
        assertNotNull(store.findCipher("https://cdn.example/1.mflac"))
        assertNull(store.findCipher("https://cdn.example/2.mflac"))
        assertNotNull(store.findCipher("https://cdn.example/3.mflac"))

        // 续期 1，推进时钟使 3 过期而 1 存活
        now += 6_000L
        assertTrue(store.touch("https://cdn.example/1.mflac"))
        now += 5_000L
        assertNotNull(store.findCipher("https://cdn.example/1.mflac"))
        assertNull(store.findCipher("https://cdn.example/3.mflac"))

        store.clear()
        assertEquals(0, store.size())
    }

    @Test
    fun `rejected qmc ekey never enters memory store or error text`() {
        val store = QmcMemoryKeyStore()
        val sentinel = "SECRET_EKEY_NOT_IN_STORE_OR_ERROR"
        val url = "https://cdn.example/bad.mflac"
        try {
            store.register(url, sentinel)
            fail("非法 ekey 应被拒绝")
        } catch (error: QmcKeyException) {
            assertFalse(error.message.orEmpty().contains(sentinel))
        }
        assertNull(store.findCipher(url))
        assertEquals(0, store.size())
    }

    @Test
    fun `decrypting input stream restores encrypted audio seamlessly`() {
        val master = ByteArray(512) { ((it * 17 + 9) and 0xFF).toByte() }
        val cipher = QmcRc4Cipher(master)
        val plain = makeFakeFlacPayload(18_000)
        val encrypted = plain.copyOf().also { cipher.decrypt(it, 0, it.size, 0L) }

        val decrypted = QmcDecryptingInputStream(ByteArrayInputStream(encrypted), cipher).use { it.readBytes() }
        assertArrayEquals(plain, decrypted)
    }

    @Test
    fun `decrypting data source supports streaming seek v1 bypass and blocks missing or wrong key`() {
        val store = QmcMemoryKeyStore()
        val master = ByteArray(512) { ((it * 41 + 13) and 0xFF).toByte() }
        val ekey = QmcCipherTest.encodeEncV2Ekey(master)
        val url = "https://cdn.example/F000STREAM.mflac?vkey=abc"
        val cipher = store.register(url, ekey)

        val plain = makeFakeFlacPayload(20_000)
        val encrypted = plain.copyOf().also { cipher.decrypt(it, 0, it.size, 0L) }

        // 1. 全量顺序流式读取（模拟在线播放写入 playerCache）
        val ds = QmcDecryptingDataSource(FakeByteDataSource(encrypted), store) { spec -> spec.key }
        ds.open(DataSpec.Builder().setUri(QmcTestUri("https://cdn.example/stream")).setKey(url).setPosition(0L).build())
        val fullOut = readAll(ds, chunkSize = 1024)
        ds.close()
        assertArrayEquals(plain, fullOut)

        // 2. 随机偏移 Seek 读取（跨首段和 5120 字节普通段边界）
        for (seekPos in listOf(100L, 128L, 5120L, 11_333L)) {
            ds.open(DataSpec.Builder().setUri(QmcTestUri("https://cdn.example/stream")).setKey(url).setPosition(seekPos).build())
            val sliceOut = readAll(ds, chunkSize = 777)
            ds.close()
            assertArrayEquals(plain.copyOfRange(seekPos.toInt(), plain.size), sliceOut)
        }

        // 3. QMCv2 缺少内存密钥时在 open() 阶段即抛出 QmcMissingKeyException，防止密文污染缓存
        try {
            ds.open(DataSpec.Builder().setUri(QmcTestUri("https://cdn.example/stream")).setKey("https://cdn.example/missing.mflac").build())
            fail("缺少密钥应抛出 QmcMissingKeyException")
        } catch (_: QmcMissingKeyException) {
            // 预期行为
        }

        // 4. QMCv1 无需 ekey，自动用静态表解密
        val v1Encrypted = plain.copyOf().also { QmcStaticCipher.decrypt(it, 0, it.size, 0L) }
        val v1Ds = QmcDecryptingDataSource(FakeByteDataSource(v1Encrypted), store) { spec -> spec.key }
        v1Ds.open(DataSpec.Builder().setUri(QmcTestUri("https://cdn.example/stream")).setKey("https://cdn.example/legacy.qmcflac").build())
        assertArrayEquals(plain, readAll(v1Ds, chunkSize = 2048))
        v1Ds.close()

        // 5. 服务端已返回明文 FLAC 却附带冗余 ekey 时自动旁路，不破坏明文
        val bypassDs = QmcDecryptingDataSource(FakeByteDataSource(plain), store) { spec -> spec.key }
        bypassDs.open(DataSpec.Builder().setUri(QmcTestUri("https://cdn.example/stream")).setKey(url).build())
        assertArrayEquals(plain, readAll(bypassDs, chunkSize = 1024))
        bypassDs.close()

        // 6. 错密钥解密出乱码时，在首块即抛 QmcKeyException 阻断污染缓存
        val wrongUrl = "https://cdn.example/wrong.mflac"
        val wrongEkey = QmcCipherTest.encodeV1Ekey(ByteArray(128) { (it + 99).toByte() })
        store.register(wrongUrl, wrongEkey)
        val wrongDs = QmcDecryptingDataSource(FakeByteDataSource(encrypted), store) { spec -> spec.key }
        wrongDs.open(DataSpec.Builder().setUri(QmcTestUri("https://cdn.example/stream")).setKey(wrongUrl).build())
        try {
            wrongDs.read(ByteArray(64), 0, 64)
            fail("错误密钥应拦截并抛 QmcKeyException")
        } catch (_: QmcKeyException) {
            // 预期行为
        } finally {
            wrongDs.close()
        }

        // 7. 本地 file:// URI 零干扰透传
        val localDs = QmcDecryptingDataSource(FakeByteDataSource(plain), store) { spec -> spec.key }
        localDs.open(DataSpec.Builder().setUri(QmcTestUri("https://cdn.example/stream")).setKey("file:///storage/emulated/0/song.flac").build())
        assertArrayEquals(plain, readAll(localDs, chunkSize = 1024))
        localDs.close()
    }

    private fun readAll(ds: DataSource, chunkSize: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(chunkSize)
        while (true) {
            val n = ds.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT || n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private class FakeByteDataSource(private val data: ByteArray) : DataSource {
        private var pos = 0
        private var opened = false

        override fun addTransferListener(transferListener: TransferListener) {}

        override fun open(dataSpec: DataSpec): Long {
            pos = dataSpec.position.toInt().coerceIn(0, data.size)
            opened = true
            return (data.size - pos).toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (!opened || pos >= data.size) return C.RESULT_END_OF_INPUT
            val take = minOf(length, data.size - pos)
            data.copyInto(buffer, destinationOffset = offset, startIndex = pos, endIndex = pos + take)
            pos += take
            return take
        }

        override fun getUri(): Uri? = null

        override fun close() {
            opened = false
        }
    }

    @Test
    fun `download decryptor strips musicex STag QTag footers and validates decrypted audio magic`() {
        val dir = Files.createTempDirectory("qmc-dl-test").toFile()
        try {
            val master = ByteArray(512) { ((it * 23 + 7) and 0xFF).toByte() }
            val ekey = QmcCipherTest.encodeEncV2Ekey(master)
            val cipher = QmcCipherFactory.fromEkey(ekey)

            // 1. .mflac + musicex\0 192 字节尾部
            val flacPlain = makeFakeFlacPayload(12_000)
            val flacEnc = flacPlain.copyOf().also { cipher.decrypt(it, 0, it.size, 0L) }
            val musicexFooter = ByteArray(192).apply {
                "musicex".toByteArray(Charsets.US_ASCII).copyInto(this, destinationOffset = 184)
                this[191] = 0
            }
            val mflacFile = File(dir, "track.mflac").apply { writeBytes(flacEnc + musicexFooter) }
            val flacOut = File(dir, "track.dec.tmp")
            val didDecryptFlac = QmcDownloadDecryptor.decryptFileIfNeeded(
                encryptedFile = mflacFile,
                outputFile = flacOut,
                requestUrl = "https://cdn.example/F000.mflac?vkey=1",
                contentType = "application/octet-stream",
                explicitCipher = cipher,
            )
            assertTrue(didDecryptFlac)
            assertArrayEquals(flacPlain, flacOut.readBytes())
            assertTrue(AudioFormatDetector.hasAudioMagic(flacOut.readBytes().copyOf(16)))
            assertEquals(".flac", AudioFormatDetector.detectExtension(flacOut.readBytes().copyOf(16), null, null, ".mp3"))

            // 2. .mmp4 + QTag 内嵌 ekey（即使未显式传入 cipher 也能从 QTag 提取并剥离尾部）
            val mp4Plain = makeFakeM4aPayload(9_000)
            val mp4Enc = mp4Plain.copyOf().also { cipher.decrypt(it, 0, it.size, 0L) }
            val qtagPayload = "$ekey,123456,2".toByteArray(Charsets.UTF_8)
            val qtagFooter = qtagPayload + intToBE(qtagPayload.size) + "QTag".toByteArray(Charsets.US_ASCII)
            val mmp4File = File(dir, "track.mmp4").apply { writeBytes(mp4Enc + qtagFooter) }
            val mp4Out = File(dir, "track.mp4.dec.tmp")
            val didDecryptMp4 = QmcDownloadDecryptor.decryptFileIfNeeded(
                encryptedFile = mmp4File,
                outputFile = mp4Out,
                requestUrl = "https://cdn.example/C400.mmp4",
                contentType = null,
                explicitCipher = null,
            )
            assertTrue(didDecryptMp4)
            assertArrayEquals(mp4Plain, mp4Out.readBytes())
            assertEquals(".m4a", AudioFormatDetector.detectExtension(mp4Out.readBytes().copyOf(16), null, null, ".mp3"))

            // 3. .mgg + STag 尾部
            val oggPlain = makeFakeOggPayload(10_500)
            val oggEnc = oggPlain.copyOf().also { cipher.decrypt(it, 0, it.size, 0L) }
            val stagPayload = "metadata-placeholder".toByteArray(Charsets.UTF_8)
            val stagFooter = stagPayload + intToBE(stagPayload.size) + "STag".toByteArray(Charsets.US_ASCII)
            val mggFile = File(dir, "track.mgg").apply { writeBytes(oggEnc + stagFooter) }
            val oggOut = File(dir, "track.ogg.dec.tmp")
            assertTrue(
                QmcDownloadDecryptor.decryptFileIfNeeded(
                    encryptedFile = mggFile,
                    outputFile = oggOut,
                    requestUrl = "https://cdn.example/O600.mgg",
                    contentType = null,
                    explicitCipher = cipher,
                )
            )
            assertArrayEquals(oggPlain, oggOut.readBytes())
            assertEquals(".ogg", AudioFormatDetector.detectExtension(oggOut.readBytes().copyOf(16), null, null, ".mp3"))

            // 4. 缺少密钥的 QMCv2（无 QTag）应抛 QmcMissingKeyException
            val noKeyFile = File(dir, "nokey.mflac").apply { writeBytes(flacEnc) }
            try {
                QmcDownloadDecryptor.decryptFileIfNeeded(
                    encryptedFile = noKeyFile,
                    outputFile = File(dir, "nokey.out"),
                    requestUrl = "https://cdn.example/F000.mflac",
                    contentType = null,
                    explicitCipher = null,
                )
                fail("缺少密钥应抛出 QmcMissingKeyException")
            } catch (_: QmcMissingKeyException) {
                // 预期行为
            }

            // 5. 上游实际返回明文 FLAC 却携带冗余 cipher 时应自动旁路，不二次破坏明文
            val plainFile = File(dir, "already-plain.flac").apply { writeBytes(flacPlain) }
            val bypassOut = File(dir, "bypass.out")
            val didDecryptPlain = QmcDownloadDecryptor.decryptFileIfNeeded(
                encryptedFile = plainFile,
                outputFile = bypassOut,
                requestUrl = "https://cdn.example/F000.flac",
                contentType = "audio/flac",
                explicitCipher = cipher,
            )
            assertFalse(didDecryptPlain)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun makeFakeFlacPayload(size: Int): ByteArray = ByteArray(size) { ((it * 7 + 3) and 0xFF).toByte() }.apply {
        this[0] = 0x66 // f
        this[1] = 0x4C // L
        this[2] = 0x61 // a
        this[3] = 0x43 // C
    }

    private fun makeFakeOggPayload(size: Int): ByteArray = ByteArray(size) { ((it * 11 + 5) and 0xFF).toByte() }.apply {
        this[0] = 0x4F // O
        this[1] = 0x67 // g
        this[2] = 0x67 // g
        this[3] = 0x53 // S
    }

    private fun makeFakeM4aPayload(size: Int): ByteArray = ByteArray(size) { ((it * 13 + 2) and 0xFF).toByte() }.apply {
        this[0] = 0x00
        this[1] = 0x00
        this[2] = 0x00
        this[3] = 0x20
        this[4] = 0x66 // f
        this[5] = 0x74 // t
        this[6] = 0x79 // y
        this[7] = 0x70 // p
        this[8] = 0x4D // M
        this[9] = 0x34 // 4
        this[10] = 0x41 // A
        this[11] = 0x20
    }

    private fun intToBE(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte(),
    )
}

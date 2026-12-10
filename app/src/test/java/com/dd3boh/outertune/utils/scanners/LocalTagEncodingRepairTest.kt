package com.dd3boh.outertune.utils.scanners

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class LocalTagEncodingRepairTest {
    private fun encodeAsFakeLatin1(text: String, sourceCharset: Charset): String {
        val rawBytes = text.toByteArray(sourceCharset)
        return String(CharArray(rawBytes.size) { (rawBytes[it].toInt() and 0xFF).toChar() })
    }

    @Test
    fun `repairs GBK bytes misdecoded as Latin-1`() {
        val gbk = Charset.forName("GB18030")
        assertEquals("石头记", LocalTagEncodingRepair.repair(encodeAsFakeLatin1("石头记", gbk)))
        assertEquals("达明一派", LocalTagEncodingRepair.repair(encodeAsFakeLatin1("达明一派", gbk)))
        assertEquals("为", LocalTagEncodingRepair.repair(encodeAsFakeLatin1("为", gbk)))
        assertEquals("迷", LocalTagEncodingRepair.repair(encodeAsFakeLatin1("迷", gbk)))
        assertEquals("Track 01 - 花样年华", LocalTagEncodingRepair.repair(encodeAsFakeLatin1("Track 01 - 花样年华", gbk)))
    }

    @Test
    fun `repairs UTF-8 bytes misdecoded as Latin-1`() {
        assertEquals("石头记", LocalTagEncodingRepair.repair(encodeAsFakeLatin1("石头记", Charsets.UTF_8)))
        assertEquals("Café", LocalTagEncodingRepair.repair(encodeAsFakeLatin1("Café", Charsets.UTF_8)))
    }

    @Test
    fun `preserves genuine Western Latin-1 and already decoded Unicode strings`() {
        for (valid in listOf("Café", "Éric", "Naïve", "Señor", "Björk", "Beyoncé", "石头记", "周杰伦 - 晴天")) {
            assertEquals(valid, LocalTagEncodingRepair.repair(valid))
            assertFalse(LocalTagEncodingRepair.needsRepair(valid))
        }
    }

    @Test
    fun `needsRepair detects mojibake and replacement char`() {
        val garbled = encodeAsFakeLatin1("石头记", Charset.forName("GBK"))
        assertTrue(LocalTagEncodingRepair.needsRepair(garbled))
        assertTrue(LocalTagEncodingRepair.needsRepair("石\uFFFD记"))
    }

    @Test
    fun `decodeLyricsBytes decodes UTF-8 BOM and GBK lrc files`() {
        val lrc = "[00:12.34]看尽了世事变幻"
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + lrc.toByteArray(Charsets.UTF_8)
        assertEquals(lrc, LocalTagEncodingRepair.decodeLyricsBytes(utf8Bom))

        val gbkBytes = lrc.toByteArray(Charset.forName("GB18030"))
        assertEquals(lrc, LocalTagEncodingRepair.decodeLyricsBytes(gbkBytes))
    }

    @Test
    fun `normalizeMediaStoreAudioMeta repairs garbled MediaStore tags`() {
        val gbk = Charset.forName("GBK")
        val meta = LocalMediaScanner.normalizeMediaStoreAudioMeta(
            fileName = "01.mp3",
            fileExtension = "mp3",
            displayName = "01.mp3",
            title = encodeAsFakeLatin1("石头记", gbk),
            artist = encodeAsFakeLatin1("达明一派", gbk),
            album = encodeAsFakeLatin1("石头记", gbk),
            mimeType = "audio/mpeg",
        )
        assertEquals("石头记", meta.title)
        assertEquals(listOf("达明一派"), meta.artists)
        assertEquals("石头记", meta.album)
    }
}

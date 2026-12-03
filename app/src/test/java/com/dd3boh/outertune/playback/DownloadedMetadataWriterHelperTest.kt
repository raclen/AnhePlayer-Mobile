package com.dd3boh.outertune.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadedMetadataWriterHelperTest {
    @Test
    fun `metadata failures are reported independently of audio success`() {
        val warning = DownloadMetadataWarning.Companion::fromWriteResults
        assertNull(warning(true, true))
        assertEquals(DownloadMetadataWarning.TAGS, warning(false, true))
        assertEquals(DownloadMetadataWarning.COVER, warning(true, false))
        assertEquals(DownloadMetadataWarning.TAGS_AND_COVER, warning(false, false))
    }

    @Test
    fun `detects valid image magic bytes and rejects non image payloads`() {
        assertEquals(
            "image/jpeg",
            DownloadedMetadataWriter.detectImageMimeType(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())),
        )
        assertEquals(
            "image/png",
            DownloadedMetadataWriter.detectImageMimeType(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)),
        )
        assertEquals(
            "image/webp",
            DownloadedMetadataWriter.detectImageMimeType("RIFF1234WEBP".toByteArray()),
        )
        assertNull(
            DownloadedMetadataWriter.detectImageMimeType("<html>403 Forbidden</html>".toByteArray()),
        )
    }

    @Test
    fun `selects platform referers for cover hosts`() {
        assertEquals("https://y.qq.com/", DownloadedMetadataWriter.refererForCoverUrl("https://y.gtimg.cn/music/photo_new/a.jpg"))
        assertEquals("https://www.kuwo.cn/", DownloadedMetadataWriter.refererForCoverUrl("https://img1.kuwo.cn/a.jpg"))
        assertEquals("https://music.163.com/", DownloadedMetadataWriter.refererForCoverUrl("https://p3.music.126.net/a.jpg"))
        assertEquals("https://www.kugou.com/", DownloadedMetadataWriter.refererForCoverUrl("https://imge.kugou.com/a.jpg"))
        assertNull(DownloadedMetadataWriter.refererForCoverUrl("https://example.com/a.jpg"))
    }
}

package com.dd3boh.outertune.playback

import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.models.MediaMetadata
import com.kyant.taglib.Picture
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadedMetadataWriterHelperTest {
    private fun coverResponse(bytes: ByteArray, contentType: String, code: Int = 200) = Response.Builder()
        .request(Request.Builder().url("https://example.com/cover.jpg").build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("test")
        .body(bytes.toResponseBody(contentType.toMediaType()))
        .build()

    @Test
    fun `reads actual image data instead of trusting the response content type`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        coverResponse(jpeg, "application/octet-stream").use {
            val cover = DownloadedMetadataWriter.readCoverResponse(it)
            assertEquals("image/jpeg", cover?.mimeType)
            assertArrayEquals(jpeg, cover?.data)
        }
        coverResponse("<html>403 Forbidden</html>".toByteArray(), "image/jpeg").use {
            assertNull(DownloadedMetadataWriter.readCoverResponse(it))
        }
        coverResponse(jpeg, "image/jpeg", 404).use {
            assertNull(DownloadedMetadataWriter.readCoverResponse(it))
        }
    }

    @Test
    fun `oversized cover is rejected without writing it into audio`() {
        coverResponse(ByteArray(10 * 1024 * 1024 + 1), "image/jpeg").use {
            assertNull(DownloadedMetadataWriter.readCoverResponse(it))
        }
    }

    private fun song() = MediaMetadata(
        id = "kg_1",
        title = "晴天",
        artists = listOf(MediaMetadata.Artist(null, "周杰伦")),
        album = MediaMetadata.Album("album", "叶惠美"),
        duration = 269,
        genre = listOf(MediaMetadata.Genre(null, "流行")),
        year = 2003,
        trackNumber = 3,
        discNumber = 1,
        source = "kg",
    )

    @Test
    fun `writes text lyrics and complete song tags without deleting original fields`() {
        val properties = hashMapOf("COMMENT" to arrayOf("original comment"))
        populateDownloadTags(properties, song(), "[00:01.00]故事的小黄花")
        assertArrayEquals(arrayOf("晴天"), properties["TITLE"])
        assertArrayEquals(arrayOf("周杰伦"), properties["ARTIST"])
        assertArrayEquals(arrayOf("叶惠美"), properties["ALBUM"])
        assertArrayEquals(arrayOf("流行"), properties["GENRE"])
        assertArrayEquals(arrayOf("2003"), properties["DATE"])
        assertArrayEquals(arrayOf("3"), properties["TRACKNUMBER"])
        assertArrayEquals(arrayOf("1"), properties["DISCNUMBER"])
        assertArrayEquals(arrayOf("[00:01.00]故事的小黄花"), properties["LYRICS"])
        assertArrayEquals(arrayOf("original comment"), properties["COMMENT"])
    }

    @Test
    fun `missing tags and lyrics do not erase existing embedded metadata`() {
        val properties = hashMapOf(
            "ARTIST" to arrayOf("原歌手"),
            "ALBUM" to arrayOf("原专辑"),
            "LYRICS" to arrayOf("原内嵌歌词"),
        )
        val missing = song().copy(artists = emptyList(), album = null, genre = null, trackNumber = 0, discNumber = -1, year = null)
        populateDownloadTags(properties, missing, LyricsEntity.LYRICS_NOT_FOUND)
        assertArrayEquals(arrayOf("原歌手"), properties["ARTIST"])
        assertArrayEquals(arrayOf("原专辑"), properties["ALBUM"])
        assertArrayEquals(arrayOf("原内嵌歌词"), properties["LYRICS"])
        assertNull(properties["TRACKNUMBER"])
        assertNull(properties["DISCNUMBER"])
    }

    @Test
    fun `metadata failures are reported independently of audio success`() {
        val warning = { tags: Boolean, cover: Boolean -> DownloadMetadataWarning.fromWriteResults(tags, cover) }
        assertNull(warning(true, true))
        assertEquals(DownloadMetadataWarning.TAGS, warning(false, true))
        assertEquals(DownloadMetadataWarning.COVER, warning(true, false))
        assertEquals(DownloadMetadataWarning.TAGS_AND_COVER, warning(false, false))
        assertEquals(DownloadMetadataWarning.COVER_NOT_FOUND, DownloadMetadataWarning.fromWriteResults(true, false, false))
        assertEquals(DownloadMetadataWarning.TAGS_AND_COVER_NOT_FOUND, DownloadMetadataWarning.fromWriteResults(false, false, false))
    }

    @Test
    fun `readback requires actual front cover bytes and preserves unrelated artwork`() {
        val oldFront = Picture(byteArrayOf(1), "old", "Front Cover", "image/jpeg")
        val back = Picture(byteArrayOf(2), "booklet", "Back Cover", "image/png")
        val cover = Picture(byteArrayOf(3, 4), "new", "Front Cover", "image/jpeg")
        val merged = mergeDownloadCover(arrayOf(oldFront, back), cover)
        assertEquals(listOf(back, cover), merged.toList())
        assertTrue(containsDownloadCover(merged, cover))
        assertFalse(containsDownloadCover(emptyArray(), cover))
        assertFalse(containsDownloadCover(arrayOf(oldFront), cover))
        assertFalse(containsDownloadCover(arrayOf(cover.copy(pictureType = "Back Cover")), cover))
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

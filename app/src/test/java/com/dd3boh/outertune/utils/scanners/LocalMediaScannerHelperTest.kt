package com.dd3boh.outertune.utils.scanners

import android.provider.MediaStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LocalMediaScannerHelperTest {

    @Test
    fun `empty scan dirs uses whole-device MediaStore selection without emulated Music or Download limit`() {
        val (selection, args) = LocalMediaScanner.buildMediaStoreScanSelection(emptyList())

        assertFalse(selection.contains("/storage/emulated/0"))
        assertFalse(selection.contains("Music"))
        assertFalse(selection.contains("Download"))
        assertEquals("(${LocalMediaScanner.BUILTIN_MEDIA_STORE_SELECTION})", selection)
        assertArrayEquals(arrayOf("%.wma"), args)
    }

    @Test
    fun `explicit scan dirs restrict MediaStore DATA path prefixes`() {
        val (selection, args) = LocalMediaScanner.buildMediaStoreScanSelection(
            listOf("/storage/usbotg/Mus/", "/storage/emulated/0/Music")
        )

        assertEquals(
            "(${LocalMediaScanner.BUILTIN_MEDIA_STORE_SELECTION}) AND (${MediaStore.Audio.Media.DATA} LIKE ? OR ${MediaStore.Audio.Media.DATA} LIKE ?)",
            selection
        )
        assertArrayEquals(
            arrayOf("%.wma", "/storage/usbotg/Mus/%", "/storage/emulated/0/Music/%"),
            args
        )
    }

    @Test
    fun `normalizeMediaStoreAudioMeta handles null and unknown Android 9 MediaStore fields`() {
        val meta = LocalMediaScanner.normalizeMediaStoreAudioMeta(
            fileName = "01.车机试音.mp3",
            fileExtension = "MP3",
            displayName = null,
            title = "  ",
            artist = "<unknown>",
            album = "<unknown>",
            mimeType = null,
        )

        assertEquals("01.车机试音.mp3", meta.displayName)
        assertEquals("01.车机试音", meta.title)
        assertEquals(emptyList<String>(), meta.artists)
        assertNull(meta.album)
        assertEquals("audio/mp3", meta.mimeType)
    }

    @Test
    fun `normalizeMediaStoreAudioMeta splits multiple artists and preserves valid tags`() {
        val meta = LocalMediaScanner.normalizeMediaStoreAudioMeta(
            fileName = "song.mp3",
            fileExtension = "mp3",
            displayName = "song.mp3",
            title = "晴天",
            artist = "周杰伦, 袁咏琳",
            album = "叶惠美",
            mimeType = "audio/mpeg",
        )

        assertEquals("song.mp3", meta.displayName)
        assertEquals("晴天", meta.title)
        assertEquals(listOf("周杰伦", "袁咏琳"), meta.artists)
        assertEquals("叶惠美", meta.album)
        assertEquals("audio/mpeg", meta.mimeType)
    }
}

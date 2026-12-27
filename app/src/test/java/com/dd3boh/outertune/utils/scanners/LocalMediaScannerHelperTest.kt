package com.dd3boh.outertune.utils.scanners

import android.provider.MediaStore
import com.dd3boh.outertune.db.entities.SongEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class LocalMediaScannerHelperTest {

    @Test
    fun `empty scan dirs uses whole-device MediaStore selection without emulated Music or Download limit`() {
        val (selection, args) = LocalMediaScanner.buildMediaStoreScanSelection(emptyList())

        assertFalse(selection.contains("/storage/emulated/0"))
        assertFalse(selection.contains("Music"))
        assertFalse(selection.contains("Download"))
        assertEquals("(${LocalMediaScanner.BUILTIN_MEDIA_STORE_SELECTION})", selection)
        assertEquals("audio/%", args.first())
        assertTrue(arrayOf("%.mp3", "%.flac", "%.wav", "%.opus", "%.wma").all { it in args })
        assertEquals(selection.count { it == '?' }, args.size)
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
            arrayOf(*LocalMediaScanner.BUILTIN_MEDIA_STORE_SELECTION_ARGS, "/storage/usbotg/Mus/%", "/storage/emulated/0/Music/%"),
            args
        )
    }

    @Test
    fun `excluded dirs are pushed into MediaStore DATA selection`() {
        val (selection, args) = LocalMediaScanner.buildMediaStoreScanSelection(
            scanDirs = emptyList(),
            excludedDirs = listOf("/storage/emulated/0/Call%Recordings", "/storage/emulated/0/Call_Recordings"),
        )

        assertTrue(selection.contains("${MediaStore.Audio.Media.DATA} != ?"))
        assertTrue(selection.contains("${MediaStore.Audio.Media.DATA} NOT LIKE ? ESCAPE '\\'"))
        assertArrayEquals(
            arrayOf(
                *LocalMediaScanner.BUILTIN_MEDIA_STORE_SELECTION_ARGS,
                "/storage/emulated/0/Call%Recordings",
                "/storage/emulated/0/Call\\%Recordings/%",
                "/storage/emulated/0/Call_Recordings",
                "/storage/emulated/0/Call\\_Recordings/%",
            ),
            args,
        )
    }

    @Test
    fun `non music classified audio is included by mime or supported extension`() {
        val (selection, _) = LocalMediaScanner.buildMediaStoreScanSelection(emptyList())
        assertTrue(selection.contains("${MediaStore.Audio.Media.MIME_TYPE} LIKE ?"))
        assertTrue(selection.contains("LOWER(${MediaStore.Audio.Media.DATA}) LIKE ?"))
    }

    @Test
    fun `audio directory discovery accepts missing or generic MIME and uppercase extensions`() {
        for (name in listOf("song.MP3", "song.FLAC", "song.WMA", "book.M4B", "song.AIFF")) {
            assertTrue(LocalMediaScanner.isSupportedAudioDocument(name, null))
            assertTrue(LocalMediaScanner.isSupportedAudioDocument(name, "application/octet-stream"))
        }
        assertTrue(LocalMediaScanner.isSupportedAudioDocument(null, "audio/mpeg"))
        assertFalse(LocalMediaScanner.isSupportedAudioDocument("list.m3u", "audio/x-mpegurl"))
        assertFalse(LocalMediaScanner.isSupportedAudioDocument("list.m3u8", "audio/mpegurl"))
        assertFalse(LocalMediaScanner.isSupportedAudioDocument("text.txt", null))
    }

    @Test
    fun `Android 7 through 10 only query basic media columns`() {
        for (sdk in listOf(24, 25, 26, 28, 29)) {
            val columns = LocalMediaScanner.mediaStoreScanProjection(sdk, true)
            assertFalse(columns.contains(MediaStore.Audio.Media.BITRATE))
            assertFalse(columns.contains(MediaStore.Audio.Media.BITS_PER_SAMPLE))
            assertFalse(columns.contains(MediaStore.Audio.Media.SAMPLERATE))
            assertTrue(columns.contains(MediaStore.Audio.Media.DATA))
        }
    }

    @Test
    fun `Android 11 and 12 do not request Android 13 extension columns`() {
        for (sdk in listOf(30, 31, 32)) {
            val columns = LocalMediaScanner.mediaStoreScanProjection(sdk, true)
            assertTrue(columns.contains(MediaStore.Audio.Media.BITRATE))
            assertFalse(columns.contains(MediaStore.Audio.Media.BITS_PER_SAMPLE))
            assertFalse(columns.contains(MediaStore.Audio.Media.SAMPLERATE))
        }
    }

    @Test
    fun `Android 13 extended audio columns require available extension`() {
        assertFalse(LocalMediaScanner.mediaStoreScanProjection(33, false).contains(MediaStore.Audio.Media.SAMPLERATE))
        val columns = LocalMediaScanner.mediaStoreScanProjection(33, true)
        assertTrue(columns.contains(MediaStore.Audio.Media.BITS_PER_SAMPLE))
        assertTrue(columns.contains(MediaStore.Audio.Media.SAMPLERATE))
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

    @Test
    fun `extractEmbeddedArtists prioritizes ARTIST then ARTISTS then ALBUMARTIST and cleans tags`() {
        val primaryWins = TagLibScanner.extractEmbeddedArtists(
            mapOf(
                "Artist" to arrayOf(" 周杰伦 , 费玉清 "),
                "ARTISTS" to arrayOf("旧标签歌手"),
                "ALBUMARTIST" to arrayOf("Various Artists"),
            )
        )
        assertEquals(listOf("周杰伦", "费玉清"), primaryWins)

        val secondaryFallback = TagLibScanner.extractEmbeddedArtists(
            mapOf(
                "ARTIST" to arrayOf("<unknown>"),
                "artists" to arrayOf("林俊杰", "林俊杰", "蔡卓妍"),
                "ALBUMARTIST" to arrayOf("合辑"),
            )
        )
        assertEquals(listOf("林俊杰", "蔡卓妍"), secondaryFallback)

        val albumArtistFallback = TagLibScanner.extractEmbeddedArtists(
            mapOf(
                "ARTIST" to arrayOf("  "),
                "ALBUMARTIST" to arrayOf("陈奕迅"),
            )
        )
        assertEquals(listOf("陈奕迅"), albumArtistFallback)
    }

    @Test
    fun `resolvePreferredLocalArtists prioritizes embedded metadata over MediaStore fallback`() {
        assertEquals(
            listOf("达明一派"),
            LocalMediaScanner.resolvePreferredLocalArtists(
                embeddedArtists = listOf("达明一派"),
                fallbackArtists = listOf("MediaStore 缓存歌手"),
            )
        )
        assertEquals(
            listOf("王菲"),
            LocalMediaScanner.resolvePreferredLocalArtists(
                embeddedArtists = listOf("<unknown>", " "),
                fallbackArtists = listOf("王菲"),
            )
        )
    }

    @Test
    fun `artistsNeedSync detects missing unknown or stale artists and preserves when target empty`() {
        assertTrue(LocalMediaScanner.artistsNeedSync(emptyList(), listOf("周杰伦")))
        assertTrue(LocalMediaScanner.artistsNeedSync(listOf("<unknown>"), listOf("周杰伦")))
        assertTrue(LocalMediaScanner.artistsNeedSync(listOf("旧缓存歌手"), listOf("周杰伦")))
        assertTrue(LocalMediaScanner.artistsNeedSync(listOf(" 周杰伦 "), listOf("周杰伦")))
        assertFalse(LocalMediaScanner.artistsNeedSync(listOf("Jay Chou"), listOf("jay chou")))
        assertFalse(LocalMediaScanner.artistsNeedSync(listOf("周杰伦"), emptyList()))
    }

    @Test
    fun `extractEmbeddedMetadata parses title album genres date year track and disc formats`() {
        val embedded = TagLibScanner.extractEmbeddedMetadata(
            mapOf(
                "title" to arrayOf("  七里香  "),
                "ARTIST" to arrayOf("周杰伦"),
                "album" to arrayOf("七里香"),
                "GENRE" to arrayOf("Pop, 华语流行, pop"),
                "DATE" to arrayOf("2004-08-03"),
                "TRACKNUMBER" to arrayOf("2/10"),
                "DISCNUMBER" to arrayOf("1/2"),
            )
        )

        assertEquals("七里香", embedded.title)
        assertEquals(listOf("周杰伦"), embedded.artists)
        assertEquals("七里香", embedded.album)
        assertEquals(listOf("Pop", "华语流行"), embedded.genres)
        assertEquals(2004, embedded.year)
        assertEquals(2004, embedded.date?.year)
        assertEquals(8, embedded.date?.monthValue)
        assertEquals(3, embedded.date?.dayOfMonth)
        assertEquals(2, embedded.trackNumber)
        assertEquals(1, embedded.discNumber)
    }

    @Test
    fun `resolvePreferredLocalMetadata prioritizes all embedded tags and falls back per missing field`() {
        val embedded = TagLibScanner.EmbeddedLocalMetadata(
            title = "晴天（内嵌标题）",
            artists = listOf("周杰伦"),
            album = "叶惠美",
            genres = listOf("华语流行"),
            year = 2003,
            trackNumber = 3,
            discNumber = null,
        )

        val preferred = LocalMediaScanner.resolvePreferredLocalMetadata(
            embedded = embedded,
            fallbackTitle = "03-qingtian",
            fallbackArtists = listOf("MediaStore 缓存歌手"),
            fallbackAlbum = "Music",
            fallbackGenres = listOf("Unknown"),
            fallbackYear = 1999,
            fallbackTrackNumber = 99,
            fallbackDiscNumber = 2,
        )

        assertEquals("晴天（内嵌标题）", preferred.title)
        assertEquals(listOf("周杰伦"), preferred.artists)
        assertEquals("叶惠美", preferred.album)
        assertEquals(listOf("华语流行"), preferred.genres)
        assertEquals(2003, preferred.year)
        assertEquals(3, preferred.trackNumber)
        assertEquals(2, preferred.discNumber)
    }

    @Test
    fun `metadataNeedsSync detects drift across title album genre year track and disc`() {
        val target = TagLibScanner.EmbeddedLocalMetadata(
            title = "晴天",
            artists = listOf("周杰伦"),
            album = "叶惠美",
            genres = listOf("华语流行"),
            year = 2003,
            trackNumber = 3,
            discNumber = 1,
        )

        assertFalse(
            LocalMediaScanner.metadataNeedsSync(
                existingTitle = "晴天",
                existingArtists = listOf("周杰伦"),
                existingAlbum = "叶惠美",
                existingGenres = listOf("华语流行"),
                existingYear = 2003,
                existingDate = null,
                existingTrackNumber = 3,
                existingDiscNumber = 1,
                target = target,
            )
        )
        assertTrue(
            LocalMediaScanner.metadataNeedsSync(
                existingTitle = "03.晴天",
                existingArtists = listOf("周杰伦"),
                existingAlbum = "叶惠美",
                existingGenres = listOf("华语流行"),
                existingYear = 2003,
                existingDate = null,
                existingTrackNumber = 3,
                existingDiscNumber = 1,
                target = target,
            )
        )
        assertTrue(
            LocalMediaScanner.metadataNeedsSync(
                existingTitle = "晴天",
                existingArtists = listOf("周杰伦"),
                existingAlbum = "Download",
                existingGenres = listOf("华语流行"),
                existingYear = 2003,
                existingDate = null,
                existingTrackNumber = 3,
                existingDiscNumber = 1,
                target = target,
            )
        )
        assertFalse(
            LocalMediaScanner.metadataNeedsSync(
                existingTitle = "晴天",
                existingArtists = listOf("周杰伦"),
                existingAlbum = "叶惠美",
                existingGenres = listOf("华语流行"),
                existingYear = 2003,
                existingDate = null,
                existingTrackNumber = 3,
                existingDiscNumber = 1,
                target = TagLibScanner.EmbeddedLocalMetadata(),
            )
        )
    }

    @Test
    fun `mergeScannedLocalSong preserves original inLibrary date added and like state on rescan`() {
        val originalAddedAt = LocalDateTime.of(2026, 12, 1, 10, 0, 0)
        val originalLikedAt = LocalDateTime.of(2026, 12, 2, 12, 0, 0)
        val rescanAt = LocalDateTime.of(2026, 12, 16, 11, 18, 0)
        val oldSong = SongEntity(
            id = "LS_OLD",
            title = "旧标题",
            inLibrary = originalAddedAt,
            isLocal = true,
            localPath = "/music/old.mp3",
            liked = true,
            likedDate = originalLikedAt,
        )
        val scannedSong = SongEntity(
            id = "LS_NEW",
            title = "新标题",
            inLibrary = rescanAt,
            isLocal = true,
            localPath = "/music/new.mp3",
            liked = false,
            likedDate = null,
        )

        val merged = LocalMediaScanner.mergeScannedLocalSong(oldSong, scannedSong)

        assertEquals("LS_OLD", merged.id)
        assertEquals("新标题", merged.title)
        assertEquals(originalAddedAt, merged.inLibrary)
        assertEquals("/music/new.mp3", merged.localPath)
        assertTrue(merged.liked)
        assertEquals(originalLikedAt, merged.likedDate)
    }

    @Test
    fun `mergeScannedLocalSong assigns new inLibrary when previously disabled song is re-added`() {
        val rescanAt = LocalDateTime.of(2026, 12, 16, 11, 18, 0)
        val disabledSong = SongEntity(
            id = "LS_DISABLED",
            title = "旧歌",
            inLibrary = null,
            isLocal = true,
            localPath = null,
        )
        val scannedSong = SongEntity(
            id = "LS_NEW",
            title = "旧歌",
            inLibrary = rescanAt,
            isLocal = true,
            localPath = "/music/restored.mp3",
        )

        val merged = LocalMediaScanner.mergeScannedLocalSong(disabledSong, scannedSong)

        assertEquals("LS_DISABLED", merged.id)
        assertEquals(rescanAt, merged.inLibrary)
        assertEquals("/music/restored.mp3", merged.localPath)
    }
}

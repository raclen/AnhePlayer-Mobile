package com.dd3boh.outertune.utils.scanners

import com.dd3boh.outertune.constants.ScannerMatchCriteria
import com.dd3boh.outertune.db.entities.ArtistEntity
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.models.SongTempData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class LocalSongScanPlanTest {
    private val download = "/Music/AnhePlayer/song [tx_1].mp3"
    private val copy = "/Music/Backup/song.mp3"
    private val paths = setOf(download, copy)
    private val added = LocalDateTime.of(2026, 5, 1, 12, 0)

    private fun track(path: String, duration: Int = 951, artist: String = "音乐人") = Song(
        SongEntity(
            id = "LS-$path", title = "示例歌曲", duration = duration,
            isLocal = true, localPath = path, inLibrary = added,
        ),
        listOf(ArtistEntity("artist", artist, isLocal = true)),
    )

    private fun plan(
        incoming: List<Song>, existing: List<Song> = emptyList(),
        readable: Set<String> = paths, downloads: Set<String> = setOf(download),
        strictNames: Boolean = false, strictPaths: Boolean = false,
    ) = planLocalSongScan(
        incoming.map { SongTempData(it, null) }, existing, readable, downloads,
        ScannerMatchCriteria.LEVEL_2, strictNames, strictPaths,
    )

    @Test
    fun `first scan prefers the registered download regardless of enumeration order`() {
        val files = listOf(track(copy), track(download))
        for (order in listOf(files, files.reversed())) {
            val item = plan(order).single()
            assertEquals(download, item.scanned.song.song.localPath)
            assertNull(item.previous)
        }
    }

    @Test
    fun `repeated incremental refresh converges on the download from either starting path`() {
        for (start in paths) {
            val original = track(start).song.copy(liked = true, likedDate = added)
            var current = original
            repeat(6) {
                val delta = paths.filterNot { it == current.localPath }.map { track(it) }
                val updates = plan(delta, listOf(track(start).copy(song = current)))
                for ((scanned, previous) in updates) {
                    current = LocalMediaScanner.mergeScannedLocalSong(requireNotNull(previous), scanned.song.song)
                }
                assertEquals(original.copy(localPath = download), current)
            }
        }
    }

    @Test
    fun `an existing readable path wins over an ordinary copy even during metadata repair`() {
        val old = track(copy)
        assertTrue(plan(listOf(track(download)), listOf(old), downloads = emptySet()).isEmpty())
        val repair = plan(listOf(track(download), old), listOf(old), downloads = emptySet()).single()
        assertEquals(copy, repair.scanned.song.song.localPath)
        assertEquals(old.song, repair.previous)
    }

    @Test
    fun `a real move can reuse the original local identity`() {
        val old = track(download)
        val move = plan(listOf(track(copy)), listOf(old), readable = setOf(copy), downloads = emptySet()).single()
        assertEquals(old.song, move.previous)
        assertEquals(copy, move.scanned.song.song.localPath)
    }

    @Test
    fun `a repaired artist cannot give the original song ID to a new download`() {
        val old = track(copy)
        val repaired = track(copy, artist = "修正后的音乐人")
        val result = plan(listOf(repaired, track(download)), listOf(old))
        assertEquals(listOf(copy, download), result.map { it.scanned.song.song.localPath })
        assertEquals(old.song, result.first().previous)
        assertNull(result.last().previous)
    }

    @Test
    fun `strict matching and independent versions do not lose their own entries`() {
        val files = listOf(track(download), track(copy))
        assertEquals(2, plan(files, strictNames = true).size)
        assertEquals(2, plan(files, strictPaths = true).size)
        assertEquals(2, plan(files, downloads = paths).size)
        assertEquals(2, plan(listOf(track(download), track(copy, duration = 285))).size)
        assertEquals(2, plan(listOf(track(download), track(copy, artist = "另一位音乐人"))).size)
        assertNull(plan(listOf(track(copy, duration = 285)), listOf(track(download))).single().previous)
    }
}

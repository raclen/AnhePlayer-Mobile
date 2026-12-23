package com.dd3boh.outertune.source.subsonic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubsonicOptimizationsTest {
    @Test
    fun `filterArtistsByQuery matches cjk and case insensitive substrings`() {
        val artists = listOf(
            SubsonicArtist(id = "1", name = "周杰伦"),
            SubsonicArtist(id = "2", name = "Jay Chou / 周杰伦"),
            SubsonicArtist(id = "3", name = "林俊杰"),
        )
        assertEquals(listOf("1", "2"), SubsonicClient.filterArtistsByQuery(artists, "杰伦").map { it.id })
        assertEquals(listOf("2"), SubsonicClient.filterArtistsByQuery(artists, "jay").map { it.id })
        assertTrue(SubsonicClient.filterArtistsByQuery(artists, "   ").isEmpty())
    }

    @Test
    fun `selectPreferredStructuredLyrics prefers synced main over translation and unsynced`() {
        val unsyncedMain = SubsonicStructuredLyrics(
            language = "eng",
            synced = false,
            kind = "main",
            lines = listOf(SubsonicLyricLine(text = "plain")),
        )
        val syncedTranslation = SubsonicStructuredLyrics(
            language = "eng",
            synced = true,
            kind = "translation",
            lines = listOf(SubsonicLyricLine(startMs = 0, text = "翻译")),
        )
        val syncedMain = SubsonicStructuredLyrics(
            language = "zho",
            synced = true,
            kind = "main",
            lines = listOf(SubsonicLyricLine(startMs = 1000, text = "主歌词")),
        )
        val chosen = SubsonicClient.selectPreferredStructuredLyrics(
            listOf(unsyncedMain, syncedTranslation, syncedMain),
        )
        assertEquals(syncedMain, chosen)
    }

    @Test
    fun `artwork failure cooldown expires after 60s and clears by server`() {
        val keyA = "srvA:cover1:300"
        val keyB = "srvB:cover2:300"
        SubsonicArtworkFetcher.clearFailedForServer("srvA")
        SubsonicArtworkFetcher.clearFailedForServer("srvB")

        SubsonicArtworkFetcher.markFailed(keyA, nowMs = 1_000L)
        SubsonicArtworkFetcher.markFailed(keyB, nowMs = 1_000L)

        assertTrue(SubsonicArtworkFetcher.isRecentlyFailed(keyA, nowMs = 30_000L))
        assertFalse(SubsonicArtworkFetcher.isRecentlyFailed(keyA, nowMs = 61_000L))

        SubsonicArtworkFetcher.clearFailedForServer("srvB")
        assertFalse(SubsonicArtworkFetcher.isRecentlyFailed(keyB, nowMs = 5_000L))
    }
}

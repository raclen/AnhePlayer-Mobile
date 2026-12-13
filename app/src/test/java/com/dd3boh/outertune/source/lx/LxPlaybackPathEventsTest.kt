package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LxPlaybackPathEventsTest {
    private val original = MediaMetadata("tx_original", "晴天", listOf(MediaMetadata.Artist(null, "周杰伦")), 240,
        genre = null, source = "tx")
    private fun candidate() = LxMusicInfo(id = "kg_match", songmid = "match", name = "晴天", singer = "周杰伦",
        source = "kg", interval = "04:00", meta = LxMusicMeta(songId = "match"))

    @Test
    fun `matching reports search resolve and loading without claiming native success`() = runBlocking {
        val events = mutableListOf<LxPlaybackFallbackStage>()
        val client = LxPlaybackFallbackClient(original, { _, _ -> listOf(candidate()) }, { "https://example.com/audio.mp3" },
            sources = listOf(LxSearchSource.KUGOU), onStage = { source, stage ->
                assertEquals("kg", source)
                events += stage
            })
        assertTrue(client.next() != null)
        assertEquals(listOf(LxPlaybackFallbackStage.SEARCHING, LxPlaybackFallbackStage.RESOLVING, LxPlaybackFallbackStage.READY), events)
    }

    @Test
    fun `search failure and no match have different events`() = runBlocking {
        val events = mutableListOf<Pair<String, LxPlaybackFallbackStage>>()
        val client = LxPlaybackFallbackClient(original, { _, source ->
            if (source == LxSearchSource.KUGOU) error("private upstream body") else emptyList()
        }, { error("must not resolve") }, sources = listOf(LxSearchSource.KUGOU, LxSearchSource.KUWO),
            onStage = { source, stage -> events += source to stage })
        assertEquals(null, client.next())
        assertTrue("kg" to LxPlaybackFallbackStage.SEARCH_FAILED in events)
        assertTrue("kw" to LxPlaybackFallbackStage.NO_MATCH in events)
        assertTrue(events.none { it.second == LxPlaybackFallbackStage.RESOLVE_FAILED })
    }

    @Test
    fun `cancelled resolution is not misreported as a platform failure`() = runBlocking {
        val events = mutableListOf<LxPlaybackFallbackStage>()
        val client = LxPlaybackFallbackClient(original, { _, _ -> listOf(candidate()) }, { throw CancellationException() },
            sources = listOf(LxSearchSource.KUGOU), onStage = { _, stage -> events += stage })
        assertTrue(runCatching { client.next() }.exceptionOrNull() is CancellationException)
        assertEquals(listOf(LxPlaybackFallbackStage.SEARCHING, LxPlaybackFallbackStage.RESOLVING), events)
    }
}

package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** 只测试恢复状态机，不包含播放器 UI 或 UI 脚手架。 */
class LxPlaybackSourceRecoveryTest {
    private val original = MediaMetadata("wy_original", "晴天", listOf(MediaMetadata.Artist(null, "周杰伦")),
        240, genre = null, source = "wy", sourceId = "original", sourceData = "original parameters")
    private val first = LxSourceItem("a", "first", "script a")
    private val second = LxSourceItem("b", "second", "script b")
    private fun candidate(platform: LxSearchSource) = LxMusicInfo("${platform.sourceId}_match", "match", "晴天", "周杰伦",
        platform.sourceId, "04:00", LxMusicMeta("match"))
    private val supported = setOf("wy", "kg", "tx", "kw", "qs")
    private val url = "https://example.com/audio.mp3"

    @Test fun `explicit trial rejection exhausts safely before using a complete source`() = runBlocking {
        val attempts = mutableListOf<Pair<String, String?>>()
        val client = LxPlaybackSourceRecoveryClient(original, listOf(first, second), { setOf("wy", "kg") },
            { _, platform -> listOf(candidate(platform)) }, { song, item ->
                attempts += item.id to song.source
                if (item == first) throw LxTrialAudioException()
                url
            }, { 0L }, 90_000L)
        assertEquals(second, client.next()?.sourceItem)
        assertEquals(listOf("a" to "kg", "b" to "wy"), attempts)
        assertEquals("original parameters", original.sourceData)
    }

    @Test fun `six second native fragments do not repeat candidates or reset the deadline`() = runBlocking {
        var clock = 0L
        val attempts = mutableListOf<Pair<String, String?>>()
        val client = LxPlaybackSourceRecoveryClient(original, listOf(first, second), { setOf("wy", "kg", "tx") },
            { _, platform -> listOf(candidate(platform)) }, { song, item ->
                attempts += item.id to song.source
                url
            }, { clock }, 90_000L)
        assertEquals("kg", client.next()?.song?.source)
        clock += 6_000L
        assertEquals(24_000L, client.timeLeftMs)
        assertEquals("tx", client.next()?.song?.source)
        clock += 6_000L
        assertEquals(second, client.next()?.sourceItem)
        assertEquals(listOf("a" to "kg", "a" to "tx", "b" to "wy"), attempts)
        clock = 90_000L
        assertNull(client.next())
        assertEquals(3, attempts.size)
    }

    @Test fun `current script exhausts every platform before next script tries original`() = runBlocking {
        val attempts = mutableListOf<Pair<String, String?>>()
        val client = LxPlaybackSourceRecoveryClient(original, listOf(first, second), { supported },
            { _, platform -> listOf(candidate(platform)) }, { song, item ->
                attempts += item.id to song.source
                if (item == first) error("failure")
                assertSame(original, song)
                url
            }, { 0L }, 90_000L)
        assertEquals(second, client.next()?.sourceItem)
        assertEquals(listOf("a" to "kg", "a" to "tx", "a" to "kw", "a" to "qs", "b" to "wy"), attempts)
    }

    @Test fun `native failure continues without repeating platform candidate and search cache crosses scripts`() = runBlocking {
        val searches = mutableListOf<String>()
        val attempts = mutableListOf<Pair<String, String?>>()
        val client = LxPlaybackSourceRecoveryClient(original, listOf(first, second), { setOf("wy", "kg", "tx") },
            { _, platform -> searches += platform.sourceId; listOf(candidate(platform)) }, { song, item ->
                attempts += item.id to song.source
                if (item == second && song.source == "wy") error("original fails")
                url
            }, { 0L }, 90_000L)
        assertEquals("kg", client.next()?.song?.source)
        assertEquals("tx", client.next()?.song?.source)
        assertEquals(second, client.next()?.sourceItem)
        assertEquals(listOf("kg", "tx"), searches)
        assertEquals(listOf("a" to "kg", "a" to "tx", "b" to "wy", "b" to "kg"), attempts)
    }

    @Test fun `unsupported platforms are not searched and fast failures may reach fifth source`() = runBlocking {
        val items = (1..5).map { LxSourceItem("$it", "$it", "script $it") }
        val loaded = mutableListOf<String>()
        val client = LxPlaybackSourceRecoveryClient(original, items, { item ->
            loaded += item.id; if (item.id == "5") setOf("wy") else emptySet()
        }, { _, _ -> fail("Unsupported platform searched"); emptyList() }, { song, _ ->
            assertSame(original, song); url
        }, { 0L }, 90_000L)
        assertEquals("5", client.next()?.sourceItem?.id)
        assertEquals(listOf("1", "2", "3", "4", "5"), loaded)
    }

    @Test fun `source deadline includes resolution and rejects late url before moving on`() = runBlocking {
        var clock = 0L
        val client = LxPlaybackSourceRecoveryClient(original, listOf(first, second), { setOf("wy", "kg") },
            { _, platform -> listOf(candidate(platform)) }, { _, item ->
                if (item == first) clock += 30_001L
                url
            }, { clock }, 90_000L)
        assertEquals(second, client.next()?.sourceItem)
        assertEquals(30_000L, client.timeLeftMs)
    }

    @Test fun `global deadline never resets on source switch`() = runBlocking {
        var clock = 0L
        val loaded = mutableListOf<String>()
        val client = LxPlaybackSourceRecoveryClient(original, listOf(first, second), { item -> loaded += item.id; supported },
            { _, platform -> listOf(candidate(platform)) }, { _, _ -> clock = 90_001L; url }, { clock }, 90_000L)
        assertNull(client.next())
        assertNull(client.next())
        assertEquals(listOf("a"), loaded)
    }

    @Test fun `time spent waiting for native playback consumes the same script window`() = runBlocking {
        var clock = 0L
        val client = LxPlaybackSourceRecoveryClient(original, listOf(first, second), { supported },
            { _, platform -> listOf(candidate(platform)) }, { _, _ -> url }, { clock }, 90_000L)
        assertEquals(first, client.next()?.sourceItem)
        clock = 30_001L
        assertEquals(second, client.next()?.sourceItem)
        assertEquals(30_000L, client.timeLeftMs)
    }

    @Test fun `a failed alternative platform does not exclude the original in a new cycle`() = runBlocking {
        val client = LxPlaybackSourceRecoveryClient(original, listOf(first), { supported },
            { _, _ -> fail("Original should resolve before searching"); emptyList() }, { song, _ ->
                assertSame(original, song); url
            }, { 0L }, 90_000L, initiallyFailedPlatform = "kg")
        assertSame(original, client.next()?.song)
    }

    @Test fun `all scripts exhausted return failure without replaying any candidate`() = runBlocking {
        val attempts = mutableListOf<String>()
        val client = LxPlaybackSourceRecoveryClient(original, listOf(first, second), { setOf("kg") },
            { _, platform -> listOf(candidate(platform)) }, { _, item -> attempts += item.id; error("failure") },
            { 0L }, 90_000L)
        assertNull(client.next()); assertNull(client.next())
        assertEquals(listOf("a", "b"), attempts)
    }

    @Test fun `parent cancellation terminates initialization without trying another script`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val loaded = mutableListOf<String>()
        val client = LxPlaybackSourceRecoveryClient(original, listOf(first, second), { item ->
            loaded += item.id; started.complete(Unit); awaitCancellation()
        }, { _, _ -> emptyList() }, { _, _ -> url }, { 0L }, 90_000L)
        val job = launch { client.next(); fail("Cancellation swallowed") }
        started.await()
        job.cancel(); job.join()
        assertEquals(listOf("a"), loaded)
    }
}

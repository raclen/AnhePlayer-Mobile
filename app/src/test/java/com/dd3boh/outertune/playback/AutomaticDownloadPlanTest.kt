package com.dd3boh.outertune.playback

import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxMusicMeta
import com.dd3boh.outertune.source.lx.LxQuality
import com.dd3boh.outertune.source.lx.LxSourceRuntime.AutomaticDownloadSource
import com.dd3boh.outertune.source.lx.LxSourceRuntime.ResolvedAudio
import com.dd3boh.outertune.source.lx.toMediaMetadata
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class AutomaticDownloadPlanTest {
    private val tiers = listOf("128k", "320k", "flac")
    private val declarations = mapOf("wy" to tiers, "kg" to listOf("128k"), "tx" to tiers)
    private val low = ResolvedAudio("https://example.invalid/low", "128k", reportedQuality = "128k")
    private val high = ResolvedAudio("https://example.invalid/high", "320k")
    private val original = track("wy").toMediaMetadata()
    private val explicitLow = listOf(LxQuality("128k", "3000000"))

    private fun track(platform: String, id: String = platform, qualities: List<LxQuality> = listOf(LxQuality("128k"))) =
        LxMusicInfo(
            id = "${platform}_$id", songmid = id, source = platform, name = "原曲", singer = "原唱",
            interval = "03:30", meta = LxMusicMeta(songId = id, qualitys = qualities),
        )

    @Test fun `unknown quality prefers 320k on the original without matching on success`() = runBlocking {
        val source = AutomaticDownloadSource(declarations) { song, quality ->
            assertSame(original, song)
            assertEquals("320k", quality)
            high
        }
        val plan = AutomaticDownloadPlan(original, source, "320k", true) { _, _ -> fail("unexpected search"); emptyList() }
        assertEquals(listOf("320k", "128k", "flac"), plan.qualities)
        assertSame(high, plan.resolve(plan.qualities.first()))
        assertNull(plan.matchedPlatform)
    }

    @Test fun `an old source with musicUrl but no quality list is distinct from an unsupported platform`() {
        val source = AutomaticDownloadSource(mapOf("wy" to emptyList(), "tx" to tiers)) { _, _ -> high }
        assertNull(source.qualitiesFor("wy"))
        assertEquals(emptyList<String>(), source.qualitiesFor("kw"))
        val plan = AutomaticDownloadPlan(original, source, "320k", true)
        assertEquals(listOf("320k", "128k", "flac", "flac24bit"), plan.qualities)
    }

    @Test fun `low response matches strict version using target identifiers and renews without repeated search`() = runBlocking {
        val calls = mutableListOf<String>()
        val source = AutomaticDownloadSource(declarations) { song, quality ->
            calls += "${song.sourceId}:$quality"
            if (song.source == "wy") low else high
        }
        val candidate = track("tx", "other")
        val plan = AutomaticDownloadPlan(original, source, "320k", true) { _, platform ->
            calls += "search:${platform.sourceId}"
            listOf(
                track("tx", "live").copy(name = "原曲 (Live)"), track("tx", "cover").copy(singer = "其他人"),
                track("tx", "short").copy(interval = "03:10"), candidate,
            )
        }
        val pending = PendingDownloadRequest(original, emptyList(), qualitySelectionKnown = false)
        pending.configureAutomaticPlan(plan)
        assertSame(high, plan.resolve(pending.currentQuality!!))
        pending.markDirectLinkRetry()
        assertSame(high, plan.resolve(pending.currentQuality!!))
        assertEquals(listOf("wy:320k", "search:tx", "other:320k", "other:320k"), calls)
        assertEquals("tx", plan.matchedPlatform)
        assertEquals("tx", pending.audioSourceForLog())
        assertSame(original, pending.song)
        assertNull(pending.requestedQuality)
    }

    @Test fun `low only catalog skips original 320 and rejects low substitutes before falling back`() = runBlocking {
        val song = track("wy", qualities = explicitLow).toMediaMetadata()
        val calls = mutableListOf<String>()
        val source = AutomaticDownloadSource(declarations) { item, quality ->
            calls += "${item.sourceId}:$quality"
            low
        }
        val plan = AutomaticDownloadPlan(song, source, "320k", true) { _, _ ->
            listOf(track("tx", "lowOnly", explicitLow), track("tx", "reportsLow"))
        }
        val pending = PendingDownloadRequest(song, emptyList(), qualitySelectionKnown = false)
        pending.configureAutomaticPlan(plan)
        assertEquals(listOf("320k", "128k"), plan.qualities)
        assertTrue(runCatching { plan.resolve(pending.currentQuality!!) }.exceptionOrNull() is IllegalStateException)
        assertTrue(pending.moveToNextQuality())
        assertSame(low, plan.resolve(pending.currentQuality!!))
        assertEquals(listOf("reportsLow:320k", "wy:128k"), calls)
        assertFalse(pending.moveToNextQuality())
    }

    @Test fun `unavailable original schedules one matched attempt before lowering`() = runBlocking {
        val source = AutomaticDownloadSource(declarations) { song, _ ->
            if (song.source == "wy") error("无法取流") else high
        }
        val plan = AutomaticDownloadPlan(original, source, "320k", true) { _, _ -> listOf(track("tx")) }
        val pending = PendingDownloadRequest(original, emptyList(), qualitySelectionKnown = false)
        pending.configureAutomaticPlan(plan)
        val failure = runCatching { plan.resolve(pending.currentQuality!!) }.exceptionOrNull()!!
        assertEquals(DownloadRetryAction.LOWER_QUALITY, downloadRetryAction(DownloadAttemptStage.RESOLVE, failure, "320k", true))
        assertTrue(pending.moveToNextQuality())
        assertEquals("320k", pending.currentQuality)
        assertSame(high, plan.resolve(pending.currentQuality!!))
        assertTrue(pending.moveToNextQuality())
        assertEquals("128k", pending.currentQuality)
        assertEquals("wy", pending.audioSourceForLog())
    }

    @Test fun `no match preserves original low address and never repeats lookup`() = runBlocking {
        var searches = 0
        val source = AutomaticDownloadSource(declarations) { song, _ ->
            if (song.source == "wy") low else high.copy(reportedQuality = "128k")
        }
        val plan = AutomaticDownloadPlan(original, source, "320k", true) { _, _ ->
            searches++
            listOf(track("tx"))
        }
        repeat(2) { assertSame(low, plan.resolve("320k")) }
        assertFalse(plan.scheduleMatch("320k"))
        assertEquals(1, searches)
        assertNull(plan.matchedPlatform)
    }

    @Test fun `unsupported original or empty intersection still allows another platform`() = runBlocking {
        val song = track("wy", qualities = explicitLow).toMediaMetadata()
        for (supported in listOf(mapOf("tx" to tiers), mapOf("wy" to listOf("flac"), "tx" to tiers))) {
            val source = AutomaticDownloadSource(supported) { item, quality ->
                assertEquals("tx", item.source)
                assertEquals("320k", quality)
                high
            }
            val plan = AutomaticDownloadPlan(song, source, "320k", true) { _, _ -> listOf(track("tx")) }
            assertEquals(listOf("320k"), plan.qualities)
            assertSame(high, plan.resolve("320k"))
        }
    }

    @Test fun `non 320 preferences and hash only downloads do not switch platforms`() = runBlocking {
        val source = AutomaticDownloadSource(declarations) { song, _ -> assertSame(original, song); low }
        for (preferred in listOf("128k", "flac", "320k")) {
            val plan = AutomaticDownloadPlan(original, source, preferred, preferred != "320k") { _, _ ->
                fail("unexpected search"); emptyList()
            }
            assertEquals(preferred, plan.qualities.first())
            assertSame(low, plan.resolve("320k"))
            assertFalse(plan.scheduleMatch("320k"))
        }
    }

    @Test fun `cancel while matching cannot fall through to retained lower quality audio`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val source = AutomaticDownloadSource(declarations) { _, _ -> low }
        val plan = AutomaticDownloadPlan(original, source, "320k", true) { _, _ ->
            started.complete(Unit)
            awaitCancellation()
        }
        val job = launch { plan.resolve("320k"); fail("cancelled download returned audio") }
        withTimeout(3000) { started.await() }
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertNull(plan.matchedPlatform)
    }
}

package com.dd3boh.outertune.playback

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class PendingDownloadRequestTest {
    private fun request() = PendingDownloadRequest(
        MediaMetadata("kg_test", "歌曲", emptyList(), 120, genre = null, source = "kg"),
        listOf("flac", "320k", "128k"),
    )

    @Test fun `cancelling during script resolution prevents late download startup`() = runBlocking {
        val pending = request()
        val response = CompletableDeferred<Unit>()
        var startedDownload = false
        val job = launch(start = CoroutineStart.LAZY) { response.await(); startedDownload = true }
        pending.startResolution(job)
        yield()
        pending.cancelResolution()
        pending.cancelResolution()
        response.complete(Unit)
        job.join()
        assertTrue(job.isCancelled)
        assertFalse(startedDownload)
    }

    @Test fun `new resolution cancels the old attempt but keeps the same LX identity`() = runBlocking {
        val pending = request()
        val response = CompletableDeferred<Unit>()
        var lateResult = false
        val old = launch(start = CoroutineStart.LAZY) { response.await(); lateResult = true }
        pending.startResolution(old)
        yield()
        var latestResult = false
        val latest = launch(start = CoroutineStart.LAZY) { latestResult = true }
        pending.startResolution(latest)
        response.complete(Unit)
        old.join(); latest.join()
        assertTrue(old.isCancelled)
        assertFalse(lateResult)
        assertTrue(latestResult)
        assertEquals("kg_test", pending.song.id)
    }

    @Test fun `quality fallback and bounded direct link retry preserve requested quality`() {
        val pending = request()
        assertEquals("flac", pending.requestedQuality)
        assertTrue(pending.moveToNextQuality())
        assertEquals("320k", pending.currentQuality)
        assertEquals("flac", pending.requestedQuality)
        assertTrue(pending.canRetryDirectLink())
        pending.markDirectLinkRetry()
        assertFalse(pending.canRetryDirectLink())
        assertTrue(pending.moveToNextQuality())
        assertEquals("128k", pending.currentQuality)
        assertFalse(pending.moveToNextQuality())
    }

    @Test fun `automatic download keeps the original source plan across fallback and link renewal`() {
        val pending = PendingDownloadRequest(request().song, emptyList(), qualitySelectionKnown = false)
        assertNull(pending.currentQuality)
        val source = LxSourceRuntime.AutomaticDownloadSource(mapOf("kg" to listOf("128k", "flac"))) { _, _ -> error("unused") }
        val plan = AutomaticDownloadPlan(pending.song, source, "flac", allowCrossPlatform = true)
        pending.configureAutomaticPlan(plan)
        assertNull(pending.requestedQuality)
        assertSame(plan, pending.automaticPlan)
        assertEquals("flac", pending.currentQuality)
        pending.markDirectLinkRetry()
        assertFalse(pending.canRetryDirectLink())
        assertEquals("flac", pending.currentQuality)
        assertTrue(pending.moveToNextQuality())
        assertEquals("128k", pending.currentQuality)
        assertFalse(pending.moveToNextQuality())
    }

    @Test fun `queued events from a cancelled or replaced request never match the active attempt`() = runBlocking {
        val pending = request()
        val first = launch(start = CoroutineStart.LAZY) { CompletableDeferred<Unit>().await() }
        pending.startResolution(first, "old-attempt")
        assertTrue(pending.matchesRequest("old-attempt"))
        val second = launch(start = CoroutineStart.LAZY) { CompletableDeferred<Unit>().await() }
        pending.startResolution(second, "new-attempt")
        // Progress、Success、Failure 的消费者都按这个代次判定，不只判断 mediaId。
        assertFalse(pending.matchesRequest("old-attempt"))
        assertTrue(pending.matchesRequest("new-attempt"))
        pending.cancelResolution()
        assertFalse(pending.matchesRequest("new-attempt"))
        assertFalse(pending.matchesRequest(""))
        first.join(); second.join()
    }

    @Test fun `storage scan failure retains completed files but never cancelled downloading states`() {
        val finishedAt = LocalDateTime.of(2026, 12, 13, 12, 0)
        val afterCancel = completedDownloadStates(mapOf(
            "kg_cancelled" to DownloadUtil.STATE_DOWNLOADING,
            "kg_finished" to finishedAt,
        ))
        assertFalse(afterCancel.containsKey("kg_cancelled"))
        assertEquals(mapOf("kg_finished" to finishedAt), afterCancel)
        assertTrue(completedDownloadStates(mapOf("kg_cancelled" to DownloadUtil.STATE_DOWNLOADING)).isEmpty())
    }
}

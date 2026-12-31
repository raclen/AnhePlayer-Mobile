package com.dd3boh.outertune.playback

import com.dd3boh.outertune.models.PlaybackPathFailure
import com.dd3boh.outertune.models.PlaybackPathStatus
import com.dd3boh.outertune.models.PlaybackPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 仅验证服务状态归属与事件，不包含 UI 测试或 UI 脚手架。 */
class PlaybackPathTrackerTest {
    @Test fun `incomplete audio replaces playing status without losing the failed platform`() {
        val tracker = tracker()
        tracker.step(first, PlaybackPlatform.NETEASE, PlaybackPathStatus.PLAYING)
        tracker.step(first, PlaybackPlatform.NETEASE, PlaybackPathStatus.FAILED, PlaybackPathFailure.INCOMPLETE)
        assertNull(tracker.state.value.currentPlatform)
        assertEquals(listOf(PlaybackPathFailure.INCOMPLETE), tracker.state.value.steps.single().failures)
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.LOADING)
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.PLAYING)
        assertEquals(first.mediaId, tracker.state.value.mediaId)
        assertEquals(listOf(PlaybackPathFailure.INCOMPLETE), tracker.state.value.steps.first().failures)
    }
    @Test fun `same platform in separate scripts has separate failures and success`() {
        val tracker = tracker()
        tracker.step(first, PlaybackPlatform.QQ, PlaybackPathStatus.FAILED, PlaybackPathFailure.RESOLVE, "a", "音源 1")
        tracker.step(first, PlaybackPlatform.QQ, PlaybackPathStatus.PLAYING, sourceId = "b", sourceLabel = "音源 2")
        assertEquals(2, tracker.state.value.steps.size)
        assertTrue(tracker.state.value.steps.last().failures.isEmpty())
        tracker.defaultSaved(first)
        assertEquals(true, tracker.state.value.defaultSourceSaved)
        tracker.defaultSaveFailed(Target(2))
        assertEquals(true, tracker.state.value.defaultSourceSaved)
    }
    private data class Target(val window: Int, val mediaId: String = "tx_song")
    private val first = Target(1)

    private fun tracker() = PlaybackPathTracker<Target>().apply {
        begin(first, first.mediaId, PlaybackPlatform.QQ)
    }

    @Test
    fun `resolved address does not claim that native playback has started`() {
        val tracker = tracker()
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.LOADING)
        assertNull(tracker.state.value.currentPlatform)
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.PLAYING)
        assertEquals(PlaybackPlatform.KUGOU, tracker.state.value.currentPlatform)
        assertEquals(PlaybackPlatform.QQ, tracker.state.value.originalPlatform)
    }

    @Test
    fun `fallback success preserves original platform failure and attempt order`() {
        val tracker = tracker()
        tracker.step(first, PlaybackPlatform.QQ, PlaybackPathStatus.FAILED, PlaybackPathFailure.MEDIA)
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.SEARCHING)
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.PLAYING)
        assertEquals(listOf(PlaybackPlatform.QQ, PlaybackPlatform.KUGOU), tracker.state.value.steps.map { it.platform })
        assertEquals(listOf(PlaybackPathFailure.MEDIA), tracker.state.value.steps.first().failures)
        assertEquals(first.mediaId, tracker.state.value.mediaId)
    }

    @Test
    fun `same platform succeeds after retry without losing prior failure`() {
        val tracker = tracker()
        repeat(2) { tracker.step(first, PlaybackPlatform.QQ, PlaybackPathStatus.FAILED, PlaybackPathFailure.RESOLVE) }
        tracker.step(first, PlaybackPlatform.QQ, PlaybackPathStatus.PLAYING)
        assertEquals(1, tracker.state.value.steps.size)
        assertEquals(listOf(PlaybackPathFailure.RESOLVE), tracker.state.value.steps.single().failures)
    }

    @Test
    fun `new native window resets duplicate song history and rejects late old events`() {
        val tracker = tracker()
        tracker.step(first, PlaybackPlatform.QQ, PlaybackPathStatus.FAILED, PlaybackPathFailure.MEDIA)
        val duplicate = Target(2)
        tracker.begin(duplicate, duplicate.mediaId, PlaybackPlatform.QQ)
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.PLAYING)
        assertTrue(tracker.state.value.steps.isEmpty())
        tracker.step(duplicate, PlaybackPlatform.QQ, PlaybackPathStatus.PLAYING)
        assertEquals(PlaybackPlatform.QQ, tracker.state.value.currentPlatform)
    }

    @Test
    fun `pause cancels pending attempts without blaming a platform`() {
        val tracker = tracker()
        tracker.step(first, PlaybackPlatform.QQ, PlaybackPathStatus.FAILED, PlaybackPathFailure.MEDIA)
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.RESOLVING)
        tracker.pause(first)
        assertEquals(PlaybackPathStatus.CANCELLED, tracker.state.value.steps.last().status)
        assertTrue(tracker.state.value.steps.last().failures.isEmpty())
        assertEquals(PlaybackPathStatus.FAILED, tracker.state.value.steps.first().status)
    }

    @Test
    fun `pause retains the actual platform and failure clears it`() {
        val tracker = tracker()
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.PLAYING)
        tracker.pause(first)
        assertEquals(PlaybackPlatform.KUGOU, tracker.state.value.currentPlatform)
        assertEquals(PlaybackPathStatus.PAUSED, tracker.state.value.steps.single().status)
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.FAILED, PlaybackPathFailure.STALL_TIMEOUT)
        assertNull(tracker.state.value.currentPlatform)
    }

    @Test
    fun `no match is distinct from playback failure and pending timeout reports its phase`() {
        val tracker = tracker()
        tracker.step(first, PlaybackPlatform.KUWO, PlaybackPathStatus.NO_MATCH)
        tracker.step(first, PlaybackPlatform.KUGOU, PlaybackPathStatus.SEARCHING)
        tracker.step(first, PlaybackPlatform.NETEASE, PlaybackPathStatus.RESOLVING)
        tracker.step(first, PlaybackPlatform.QQ, PlaybackPathStatus.LOADING)
        tracker.failPending(first)
        val steps = tracker.state.value.steps
        assertEquals(PlaybackPathStatus.NO_MATCH, steps[0].status)
        assertTrue(steps[0].failures.isEmpty())
        assertEquals(listOf(PlaybackPathFailure.SEARCH), steps[1].failures)
        assertEquals(listOf(PlaybackPathFailure.RESOLVE), steps[2].failures)
        assertEquals(listOf(PlaybackPathFailure.STARTUP_TIMEOUT), steps[3].failures)
    }

    @Test
    fun `downloaded file is a separate actual route and platform labels are allowlisted`() {
        val tracker = tracker()
        tracker.step(first, PlaybackPlatform.DOWNLOADED, PlaybackPathStatus.PLAYING)
        assertEquals(PlaybackPlatform.DOWNLOADED, tracker.state.value.currentPlatform)
        assertEquals(PlaybackPlatform.UNKNOWN, PlaybackPlatform.fromSource("https://private.invalid/?token=secret"))
        assertEquals(PlaybackPlatform.CONCEPT, PlaybackPlatform.fromSource("kg_concept"))
        assertEquals(PlaybackPlatform.LOCAL, PlaybackPlatform.fromSource("tx", isLocal = true))
        tracker.clear()
        tracker.step(first, PlaybackPlatform.QQ, PlaybackPathStatus.PLAYING)
        assertNull(tracker.state.value.mediaId)
        assertTrue(tracker.state.value.steps.isEmpty())
    }
}

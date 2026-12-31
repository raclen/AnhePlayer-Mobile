package com.dd3boh.outertune.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 仅验证播放历史会话状态机，不包含 UI 测试或 UI 脚手架。 */
class PlaybackHistoryTrackerTest {
    private data class Target(val windowUid: Int, val mediaId: String)

    @Test
    fun qualityReloadSharesEventAndAccumulatesBothNativePeriods() {
        val tracker = PlaybackHistoryTracker<Target>()
        val oldTarget = Target(1, "song_a")
        val newTarget = Target(2, "song_a")
        val previous = tracker.claimStartRecord(oldTarget, oldTarget.mediaId)!!
        val saved = tracker.sessionForContinuation(oldTarget)
        tracker.onTransition(newTarget, resetCurrentSession = false)
        tracker.continueSession(saved, newTarget)
        assertNull(tracker.claimStartRecord(newTarget, newTarget.mediaId))
        // 模拟旧加载统计/首次异步入库晚于新窗口的建立。
        previous.eventId = 42L
        val oldStats = tracker.consumeForStats(oldTarget, oldTarget.mediaId)!!
        assertEquals(60_000L, oldStats.addPlayTime(60_000L))
        oldStats.playCountIncremented = true
        val newStats = tracker.consumeForStats(newTarget, newTarget.mediaId)!!
        assertEquals(42L, newStats.eventId)
        assertEquals(true, newStats.playCountIncremented)
        assertEquals(180_000L, newStats.addPlayTime(120_000L))
    }

    @Test
    fun naturalEndBeforeDeferredQualityRetryStillReusesSameRecord() {
        val tracker = PlaybackHistoryTracker<Target>()
        val oldTarget = Target(1, "song_a")
        val newTarget = Target(2, "song_a")
        val previous = tracker.claimStartRecord(oldTarget, oldTarget.mediaId)!!
        previous.eventId = 7L
        tracker.consumeForStats(oldTarget, oldTarget.mediaId)
        tracker.continueSession(tracker.sessionForContinuation(oldTarget), newTarget)
        assertNull(tracker.claimStartRecord(newTarget, newTarget.mediaId))
        assertEquals(7L, tracker.consumeForStats(newTarget, newTarget.mediaId)?.eventId)
    }

    @Test
    fun missingContinuationDoesNotSuppressARealNewPlayback() {
        val tracker = PlaybackHistoryTracker<Target>()
        val target = Target(1, "song_a")
        tracker.continueSession(tracker.sessionForContinuation(target), target)
        assertNotNull(tracker.claimStartRecord(target, target.mediaId))
        tracker.clear()
        assertNull(tracker.sessionForContinuation(target))
    }

    @Test
    fun `pause and resume in same window does not claim duplicate start record`() {
        val tracker = PlaybackHistoryTracker<Target>()
        val target = Target(1, "song_a")

        val first = tracker.claimStartRecord(target, target.mediaId)
        assertNotNull(first)

        val second = tracker.claimStartRecord(target, target.mediaId)
        assertNull(second)
    }

    @Test
    fun `transition keeps previous session available for playback stats`() {
        val tracker = PlaybackHistoryTracker<Target>()
        val firstTarget = Target(1, "song_a")
        val secondTarget = Target(2, "song_b")

        val sessionA = tracker.claimStartRecord(firstTarget, firstTarget.mediaId)!!
        sessionA.eventId = 42L

        tracker.onTransition(currentKey = secondTarget, resetCurrentSession = true)
        val sessionB = tracker.claimStartRecord(secondTarget, secondTarget.mediaId)!!
        assertNotSame(sessionA, sessionB)

        val consumedA = tracker.consumeForStats(firstTarget, firstTarget.mediaId)
        assertSame(sessionA, consumedA)
        assertEquals(42L, consumedA?.eventId)
        assertNull(tracker.consumeForStats(firstTarget, firstTarget.mediaId))
    }

    @Test
    fun `playlist edit transition keeps active session unbroken`() {
        val tracker = PlaybackHistoryTracker<Target>()
        val target = Target(1, "song_a")

        tracker.claimStartRecord(target, target.mediaId)
        tracker.onTransition(currentKey = target, resetCurrentSession = false)

        assertNull(tracker.claimStartRecord(target, target.mediaId))
    }

    @Test
    fun `repeat one on same target tracks and consumes sessions fifo`() {
        val tracker = PlaybackHistoryTracker<Target>()
        val target = Target(1, "song_a")

        val play1 = tracker.claimStartRecord(target, target.mediaId)!!
        play1.eventId = 101L
        tracker.onTransition(currentKey = target, resetCurrentSession = true)

        val play2 = tracker.claimStartRecord(target, target.mediaId)!!
        play2.eventId = 102L
        assertNotSame(play1, play2)

        assertSame(play1, tracker.consumeForStats(target, target.mediaId))
        assertSame(play2, tracker.consumeForStats(target, target.mediaId))
        assertNull(tracker.consumeForStats(target, target.mediaId))
    }

    @Test
    fun `bounded tracker evicts oldest session when capacity exceeded`() {
        val tracker = PlaybackHistoryTracker<Target>(maxTrackedSessions = 2)
        val t1 = Target(1, "s1")
        val t2 = Target(2, "s2")
        val t3 = Target(3, "s3")

        tracker.claimStartRecord(t1, t1.mediaId)
        tracker.onTransition(t2, resetCurrentSession = true)
        tracker.claimStartRecord(t2, t2.mediaId)
        tracker.onTransition(t3, resetCurrentSession = true)
        tracker.claimStartRecord(t3, t3.mediaId)

        assertNull(tracker.consumeForStats(t1, t1.mediaId))
        assertNotNull(tracker.consumeForStats(t2, t2.mediaId))
        assertNotNull(tracker.consumeForStats(t3, t3.mediaId))
    }
}

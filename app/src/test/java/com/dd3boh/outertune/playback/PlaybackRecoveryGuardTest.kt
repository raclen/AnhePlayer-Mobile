package com.dd3boh.outertune.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRecoveryGuardTest {
    private data class Target(val window: Int, val mediaId: String)
    private val first = Target(1, "tx_song")

    @Test
    fun `an automatic transition before deferred validation retargets ownership without reviving old callbacks`() {
        val guard = PlaybackRecoveryGuard<Target>()
        val beforeTransition = guard.begin(first, 100L)
        val next = Target(2, "wy_next")
        val afterTransition = guard.begin(next, 101L)
        assertFalse(guard.canApply(beforeTransition, first, true, false, 102L))
        assertTrue(guard.canApply(afterTransition, next, true, false, 102L))
        guard.invalidate()
        assertFalse(guard.canApply(afterTransition, next, true, false, 103L))
    }

    @Test
    fun `deferred incomplete audio handling owns the observed automatic transition only`() {
        val guard = PlaybackRecoveryGuard<Target>()
        val observedNext = Target(2, "wy_next")
        val token = guard.begin(observedNext, 6_000L)
        assertTrue(guard.canApply(token, observedNext, true, false, 6_001L))
        assertFalse(guard.canApply(token, first, true, false, 6_001L))
        assertFalse(guard.canApply(token, Target(3, observedNext.mediaId), true, false, 6_001L))
        // 暂停或手动 seek 后，即使回到同一窗口，上一批事件也不能抢回播放。
        guard.invalidate()
        assertFalse(guard.canApply(token, observedNext, true, false, 6_002L))
    }

    @Test
    fun `pause or radio selection prevents applying a completed lookup`() {
        val guard = PlaybackRecoveryGuard<Target>()
        val token = guard.begin(first, 100)
        assertTrue(guard.canApply(token, first, true, false, 101))
        assertFalse(guard.canApply(token, first, false, false, 101))
        assertFalse(guard.canApply(token, first, true, true, 101))
    }

    @Test
    fun `duplicate song in another window is not the same playback target`() {
        val guard = PlaybackRecoveryGuard<Target>()
        val token = guard.begin(first, 100)
        assertFalse(guard.canApply(token, Target(2, first.mediaId), true, false, 101))
        assertFalse(guard.canApply(token, null, true, false, 101))
    }

    @Test
    fun `returning to the same target cannot revive an invalidated lookup`() {
        val guard = PlaybackRecoveryGuard<Target>()
        val old = guard.begin(first, 100)
        guard.invalidate()
        val current = guard.begin(first, 200)
        assertFalse(guard.canApply(old, first, true, false, 201))
        assertTrue(guard.canApply(current, first, true, false, 201))
    }

    @Test
    fun `native retries do not extend the total recovery budget`() {
        val guard = PlaybackRecoveryGuard<Target>(1_000)
        val token = guard.begin(first, 100)
        assertTrue(guard.canApply(token, first, true, false, 1_099))
        assertFalse(guard.canApply(token, first, true, false, 1_100))
        assertTrue(guard.owns(token, first, true, false))
    }

    @Test
    fun `server failures use recovery but other sources keep their own retry policy`() {
        assertTrue(isRecoverableLxHttpFailure(500, "tx_song"))
        assertTrue(isRecoverableLxHttpFailure(503, "wy_song"))
        assertTrue(isRecoverableLxHttpFailure(429, "kg_song"))
        assertTrue(isRecoverableLxHttpFailure(403, "kw_song"))
        assertFalse(isRecoverableLxHttpFailure(500, "kgc_song"))
        assertFalse(isRecoverableLxHttpFailure(500, "local_song"))
        assertFalse(isRecoverableLxHttpFailure(200, "tx_song"))
        assertFalse(isRecoverableLxHttpFailure(500, null))
        assertTrue(isPlaybackSourceFailure(1003))
        assertTrue(isPlaybackSourceFailure(3001))
        assertTrue(isPlaybackSourceFailure(4001))
        assertFalse(isPlaybackSourceFailure(5001))
        assertFalse(isPlaybackSourceFailure(6001))
    }

    @Test
    fun `alternative audio bypasses disk cache without changing the original media id`() {
        assertTrue(usesOnlineOnlyDataSource("tx_original", EphemeralOnlinePlayback))
        assertTrue(usesOnlineOnlyDataSource("kgc_song", null))
        assertFalse(usesOnlineOnlyDataSource("tx_original", null))
        assertFalse(usesOnlineOnlyDataSource("local_song", Any()))
    }

    @Test
    fun `fallback startup has a shorter budget but progress still confirms success`() {
        val progress = OnlinePlaybackProgress(0, 0, startupTimeoutMs = 8_000)
        assertTrue(progress.sample(7_999, 0, false) == null)
        assertTrue(progress.sample(8_000, 0, false) == OnlinePlaybackProgress.Timeout.STARTUP)
        val playing = OnlinePlaybackProgress(0, 0, startupTimeoutMs = 8_000)
        assertTrue(playing.sample(7_999, 250, true) == null)
        assertTrue(playing.hasPlayed)
        assertTrue(playing.sample(8_000, 500, true) == null)
    }

    @Test
    fun `short playback or stalled timeline cannot reset recovery history`() {
        val progress = OnlinePlaybackProgress(0, 0)
        progress.sample(500, 500, true)
        assertFalse(progress.hasStablePlayback(1_000))
        assertFalse(progress.hasStablePlayback(30_500))
        progress.sample(30_500, 30_500, true)
        assertTrue(progress.hasStablePlayback(30_500))
        progress.suspendClock(31_000)
        assertFalse(progress.hasStablePlayback(60_000))
    }
}

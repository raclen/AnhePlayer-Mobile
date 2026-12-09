package com.dd3boh.outertune.playback

import com.dd3boh.outertune.playback.OnlinePlaybackProgress.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlinePlaybackProgressTest {
    @Test
    fun readyWithoutPositionAdvanceStillTimesOut() {
        val progress = OnlinePlaybackProgress(0, 25_000)

        assertNull(progress.sample(2_000, 25_000, isPlaying = true))
        assertNull(progress.sample(17_999, 25_000, isPlaying = true))
        assertFalse(progress.hasPlayed)
        assertEquals(Timeout.STARTUP, progress.sample(18_000, 25_000, isPlaying = true))
    }

    @Test
    fun waitingAndSeekPositionAreNotPlaybackProgress() {
        val progress = OnlinePlaybackProgress(0, 0)

        assertNull(progress.sample(3_000, 8_000, isPlaying = false))
        progress.rebase(5_000, 40_000, explicitSeek = true)
        assertNull(progress.sample(5_100, 40_000, isPlaying = true))
        assertFalse(progress.hasPlayed)
        assertEquals(Timeout.STARTUP, progress.sample(23_000, 40_000, isPlaying = false))
    }

    @Test
    fun advancingClockUsesSeparateStallBudget() {
        val progress = OnlinePlaybackProgress(0, 0)

        assertNull(progress.sample(100, 100, isPlaying = true))
        assertFalse(progress.hasPlayed)
        assertNull(progress.sample(500, 500, isPlaying = true))
        assertTrue(progress.hasPlayed)
        assertNull(progress.sample(25_499, 500, isPlaying = false))
        assertEquals(Timeout.STALL, progress.sample(25_500, 500, isPlaying = false))
    }

    @Test
    fun positionJitterDoesNotExtendDeadline() {
        val progress = OnlinePlaybackProgress(0, 5_000)

        assertNull(progress.sample(8_000, 4_600, isPlaying = true))
        assertNull(progress.sample(12_000, 5_000, isPlaying = true))
        assertFalse(progress.hasPlayed)
        assertEquals(Timeout.STARTUP, progress.sample(18_000, 5_000, isPlaying = true))
    }

    @Test
    fun audioFocusSuppressionDoesNotConsumeBudgetOrFakeProgress() {
        val progress = OnlinePlaybackProgress(0, 0)
        progress.suspendClock(6_000)
        progress.suspendClock(12_000)

        assertNull(progress.sample(60_000, 500, isPlaying = false))
        progress.resumeClock(60_000, 500)
        assertNull(progress.sample(71_999, 500, isPlaying = true))
        assertEquals(Timeout.STARTUP, progress.sample(72_000, 500, isPlaying = true))
    }

    @Test
    fun refreshSharesOriginalDeadlineAndCannotRepeatAfterBriefPlayback() {
        val progress = OnlinePlaybackProgress(0, 0)

        assertTrue(progress.tryRefresh(12_000, 0))
        assertTrue(progress.refreshing)
        assertEquals(Timeout.STARTUP, progress.sample(18_000, 0, isPlaying = false))

        val newIntent = OnlinePlaybackProgress(100_000, 3_000)
        assertTrue(newIntent.tryRefresh(101_000, 3_000))
        assertNull(newIntent.sample(102_000, 3_500, isPlaying = true))
        assertFalse(newIntent.refreshing)
        assertFalse(newIntent.tryRefresh(103_000, 3_500))
    }

    @Test
    fun expiredLinksApplyOnlyToOrdinaryLxMedia() {
        for (status in listOf(401, 403, 404, 410)) assertTrue(isExpiredLxLink(status, "tx_song"))
        assertFalse(isExpiredLxLink(429, "tx_song"))
        assertFalse(isExpiredLxLink(503, "tx_song"))
        assertFalse(isExpiredLxLink(403, "kgc_song"))
        assertFalse(isExpiredLxLink(404, "local_song"))
        assertFalse(isExpiredLxLink(403, "tx"))
        assertFalse(isExpiredLxLink(403, null))
    }
}

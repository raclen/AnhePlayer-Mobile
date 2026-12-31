package com.dd3boh.outertune.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlinePlaybackCompletenessTest {
    @Test
    fun naturalEarlyEndAlsoRejectsAContainerThatReportsFullDuration() {
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(230, 230_000L, isFinal = true, endPositionMs = 6_000L))
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(230, 230_000L, isFinal = true, endPositionMs = 229_000L))
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(230, 230_000L, isFinal = false, endPositionMs = 6_000L))
    }

    @Test
    fun explicitSeekPreventsInferringEarlyEndFromPositionAgainstFullDuration() {
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(230, 230_000L, isFinal = true, endPositionMs = 6_000L, wasSeeked = true))
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(230, 6_000L, isFinal = true, endPositionMs = 6_000L, wasSeeked = true))
    }
    @Test
    fun catalogDurationFlagsClearlyTruncatedMedia() {
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(230, 6_000L))
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(230, 30_000L))
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(230, 60_000L))
    }

    @Test
    fun reliableDurationDoesNotRequireNaturalCompletion() {
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(230, 6_000L, isFinal = false))
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(230, 6_000L, isFinal = true))
    }

    @Test
    fun normalShortSongsAreNotFlagged() {
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(6, 6_000L))
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(20, 1_000L))
    }

    @Test
    fun unknownAndNegativeExpectedDurationsAreNotFlagged() {
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(0, 6_000L))
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(-230, 6_000L))
    }

    @Test
    fun nonPositiveDurationDoesNotFallbackBeforeFinalEnd() {
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(230, 0L))
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = -1L,
                isFinal = false,
                endPositionMs = 6_000L,
            ),
        )
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = TIME_UNSET_MS,
                isFinal = false,
                endPositionMs = 6_000L,
            ),
        )
    }

    @Test
    fun nonPositiveUnknownDurationFallsBackAtNaturalFinalEnd() {
        assertTrue(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = 0L,
                isFinal = true,
                endPositionMs = 6_000L,
            ),
        )
        assertTrue(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = -1L,
                isFinal = true,
                endPositionMs = 6_000L,
            ),
        )
        assertTrue(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = TIME_UNSET_MS,
                isFinal = true,
                endPositionMs = 6_000L,
            ),
        )
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = 0L,
                isFinal = true,
                endPositionMs = 229_000L,
            ),
        )
    }

    @Test
    fun illegalNegativeEndPositionNeverFallsBack() {
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = 0L,
                isFinal = true,
                endPositionMs = -1L,
            ),
        )
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = -1L,
                isFinal = true,
                endPositionMs = -1L,
            ),
        )
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = TIME_UNSET_MS,
                isFinal = true,
                endPositionMs = -1L,
            ),
        )
    }

    @Test
    fun seekDoesNotSuppressReliableDuration() {
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(230, 6_000L, wasSeeked = true))
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(230, 230_000L, wasSeeked = true))
    }

    @Test
    fun seekedOrTailPositionDoesNotTriggerFallback() {
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = 0L,
                isFinal = true,
                endPositionMs = 6_000L,
                wasSeeked = true,
            ),
        )
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = -1L,
                isFinal = true,
                endPositionMs = 6_000L,
                wasSeeked = true,
            ),
        )
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = TIME_UNSET_MS,
                isFinal = true,
                endPositionMs = 6_000L,
                wasSeeked = true,
            ),
        )
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = 0L,
                isFinal = true,
                endPositionMs = 230_000L,
                wasSeeked = true,
            ),
        )
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = 230_000L,
                isFinal = true,
                endPositionMs = 230_000L,
                wasSeeked = true,
            ),
        )
    }

    @Test
    fun dynamicOrLiveStreamsAreAlwaysExcluded() {
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(230, 6_000L, isDynamic = true))
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                230,
                durationMs = 0L,
                isFinal = true,
                endPositionMs = 6_000L,
                isDynamic = true,
            ),
        )
    }

    @Test
    fun nearFullPlaybackIsNotFlagged() {
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(230, 229_000L, isFinal = true))
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(230, 210_000L, isFinal = true))
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(230, 184_000L, isFinal = true))
    }

    @Test
    fun expectedDurationBoundaryStartsAtThirtySeconds() {
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(30, 10_000L))
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(30, 10_001L))
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(29, 1_000L))
    }

    @Test
    fun missingDurationBoundaryRequiresAtLeastTwentySeconds() {
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(50, 30_000L))
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(50, 30_001L))
    }

    @Test
    fun ratioBoundaryRequiresStrictlyBelowEightyPercent() {
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(100, 80_000L))
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(100, 79_999L))
    }

    @Test
    fun maxIntExpectedDurationUsesLongArithmetic() {
        assertTrue(OnlinePlaybackCompleteness.isIncomplete(Int.MAX_VALUE, 6_000L))
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                Int.MAX_VALUE,
                durationMs = Int.MAX_VALUE.toLong() * 1_000L,
            ),
        )
        assertFalse(OnlinePlaybackCompleteness.isIncomplete(Int.MAX_VALUE, Long.MAX_VALUE))
        assertFalse(
            OnlinePlaybackCompleteness.isIncomplete(
                Int.MAX_VALUE,
                durationMs = 0L,
                isFinal = true,
                endPositionMs = Long.MAX_VALUE,
            ),
        )
    }

    private companion object {
        // 与 Media3 C.TIME_UNSET 一致。
        const val TIME_UNSET_MS = -9_223_372_036_854_775_807L
    }
}

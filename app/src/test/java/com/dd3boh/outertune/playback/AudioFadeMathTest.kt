package com.dd3boh.outertune.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFadeMathTest {
    @Test
    fun `fadeInGain increases smoothly from initial gain to full volume`() {
        val start = AudioFadeMath.fadeInGain(0f, 0f)
        val quarter = AudioFadeMath.fadeInGain(0f, 0.25f)
        val mid = AudioFadeMath.fadeInGain(0f, 0.5f)
        val end = AudioFadeMath.fadeInGain(0f, 1f)

        assertEquals(0f, start, 0.0001f)
        assertTrue(quarter < 0.25f)
        assertTrue(mid in 0.2f..0.3f)
        assertEquals(1f, end, 0.0001f)
        assertEquals(0.4f, AudioFadeMath.fadeInGain(0.4f, 0f), 0.0001f)
        assertEquals(1f, AudioFadeMath.fadeInGain(0.4f, 1f), 0.0001f)
    }

    @Test
    fun `fadeOutGain decreases smoothly from current gain to silence`() {
        val start = AudioFadeMath.fadeOutGain(0.8f, 0f)
        val mid = AudioFadeMath.fadeOutGain(0.8f, 0.5f)
        val end = AudioFadeMath.fadeOutGain(0.8f, 1f)

        assertEquals(0.8f, start, 0.0001f)
        assertTrue(mid in 0.15f..0.25f)
        assertEquals(0f, end, 0.0001f)
    }

    @Test
    fun `sanitizeDurationMs falls back to default on non-positive values and clamps bounds`() {
        assertEquals(AudioFadeMath.DEFAULT_DURATION_MS, AudioFadeMath.sanitizeDurationMs(0))
        assertEquals(AudioFadeMath.DEFAULT_DURATION_MS, AudioFadeMath.sanitizeDurationMs(-100))
        assertEquals(100, AudioFadeMath.sanitizeDurationMs(20))
        assertEquals(500, AudioFadeMath.sanitizeDurationMs(500))
        assertEquals(5000, AudioFadeMath.sanitizeDurationMs(10000))
    }

    @Test
    fun `skipFadeOutDurationMs caps outgoing skip fade for responsiveness`() {
        assertEquals(220L, AudioFadeMath.skipFadeOutDurationMs(500))
        assertEquals(220L, AudioFadeMath.skipFadeOutDurationMs(2000))
        assertEquals(150L, AudioFadeMath.skipFadeOutDurationMs(150))
    }

    @Test
    fun `proportionalDurationMs scales remaining fade duration safely`() {
        assertEquals(250L, AudioFadeMath.proportionalDurationMs(500, 0.5f))
        assertEquals(1L, AudioFadeMath.proportionalDurationMs(500, 0f))
        assertEquals(2000L, AudioFadeMath.proportionalDurationMs(2000, 1.5f))
    }
}

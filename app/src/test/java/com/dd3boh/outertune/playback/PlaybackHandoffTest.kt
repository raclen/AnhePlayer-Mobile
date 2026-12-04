package com.dd3boh.outertune.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHandoffTest {
    @Test
    fun `only changing source stops the other player and callbacks see the new selection`() {
        val calls = mutableListOf<String>()
        lateinit var handoff: PlaybackHandoff
        handoff = PlaybackHandoff {
            assertFalse(handoff.isRadioSelected)
            calls += "stop radio"
        }
        handoff.onRadioSelected = {
            assertTrue(handoff.isRadioSelected)
            calls += "pause music"
        }

        handoff.selectMusic()
        handoff.selectRadio()
        handoff.selectRadio()
        handoff.selectMusic()
        handoff.selectMusic()

        assertEquals(listOf("pause music", "stop radio"), calls)
    }

    @Test
    fun `radio can claim playback without a running music service`() {
        var radioWasStopped = false
        val handoff = PlaybackHandoff { radioWasStopped = true }

        handoff.selectRadio()
        assertTrue(handoff.isRadioSelected)
        assertFalse(radioWasStopped)

        handoff.selectMusic()
        assertTrue(radioWasStopped)
        assertFalse(handoff.isRadioSelected)
    }
}

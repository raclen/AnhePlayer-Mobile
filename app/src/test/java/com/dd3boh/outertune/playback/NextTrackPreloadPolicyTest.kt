package com.dd3boh.outertune.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextTrackPreloadPolicyTest {
    @Test
    fun `lx, kugou concept and subsonic online songs are preloadable`() {
        listOf("kg", "wy", "tx", "kw", "qs", "mg", "kg_concept", "subsonic:server").forEach { source ->
            assertTrue(source, NextTrackPreloadPolicy.isPreloadableSource(source, isLocal = false))
        }
        assertFalse(NextTrackPreloadPolicy.isPreloadableSource("kg", isLocal = true))
        assertFalse(NextTrackPreloadPolicy.isPreloadableSource("subsonic:server", isLocal = true))
        assertFalse(NextTrackPreloadPolicy.isPreloadableSource(null, isLocal = false))
    }

    @Test
    fun `player cache audio prefetch only applies to uncached lx songs with cache enabled`() {
        assertTrue(NextTrackPreloadPolicy.shouldPrefetchAudio("kg", cacheEnabled = true, alreadyCached = false))
        assertFalse(NextTrackPreloadPolicy.shouldPrefetchAudio("kg", cacheEnabled = false, alreadyCached = false))
        assertFalse(NextTrackPreloadPolicy.shouldPrefetchAudio("kg", cacheEnabled = true, alreadyCached = true))
        assertFalse(NextTrackPreloadPolicy.shouldPrefetchAudio("kg_concept", cacheEnabled = true, alreadyCached = false))
        assertFalse(NextTrackPreloadPolicy.shouldPrefetchAudio("subsonic:server", cacheEnabled = true, alreadyCached = false))
    }

    @Test
    fun `next index skips repeat one and invalid targets`() {
        assertEquals(2, NextTrackPreloadPolicy.nextIndexForPreload(1, 4, Player.REPEAT_MODE_OFF, 2))
        assertEquals(0, NextTrackPreloadPolicy.nextIndexForPreload(3, 4, Player.REPEAT_MODE_ALL, 0))
        assertNull(NextTrackPreloadPolicy.nextIndexForPreload(1, 4, Player.REPEAT_MODE_ONE, 2))
        assertNull(NextTrackPreloadPolicy.nextIndexForPreload(1, 4, Player.REPEAT_MODE_OFF, 1))
        assertNull(NextTrackPreloadPolicy.nextIndexForPreload(3, 4, Player.REPEAT_MODE_OFF, C.INDEX_UNSET))
        assertNull(NextTrackPreloadPolicy.nextIndexForPreload(0, 1, Player.REPEAT_MODE_OFF, 1))
    }
}

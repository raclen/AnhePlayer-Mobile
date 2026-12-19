package com.dd3boh.outertune.source.subsonic

import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.PlaybackPlatform
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.source.ServerPlaybackResolutionException
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.SourceResolver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubsonicPlaybackMetadataTest {
    private val song = MediaMetadata(
        id = "subsonic:test-server:track-1",
        title = "测试曲目",
        artists = emptyList(),
        duration = 302,
        thumbnailUrl = SubsonicArtwork.reference("test-server", "al-album_1"),
        genre = null,
        source = "subsonic:test-server",
        sourceId = "track-1",
        sourceData = "m4a",
    )

    @Test
    fun `copy and Room model round trip preserve original server and artwork`() {
        val entity = song.copy(shuffleIndex = 1).toSongEntity()
        val restored = Song(song = entity, artists = emptyList()).toMediaMetadata()
        assertEquals(song.id, restored.id)
        assertEquals(song.sourceId, restored.sourceId)
        assertEquals("m4a", restored.sourceData)
        assertTrue(SourceCapabilities.matchesSubsonicIdentity(restored))
        assertFalse(SourceCapabilities.isLx(restored.source))
        assertEquals(PlaybackPlatform.MUSIC_SERVER, PlaybackPlatform.fromSource(restored.source))
        assertEquals(SubsonicArtwork("test-server", "al-album_1"), restored.thumbnailUrl?.let(SubsonicArtwork::parse))
    }

    @Test
    fun `a server media id with wrong source is rejected before invoking a script`() = runBlocking {
        val mismatched = song.copy(source = "tx")
        val failure = runCatching { SourceResolver.resolve(mismatched) }.exceptionOrNull()
        assertEquals("identity", (failure as? ServerPlaybackResolutionException)?.reason)
        assertFalse(SourceCapabilities.matchesSubsonicIdentity(song.copy(sourceId = "other-track")))
    }

    @Test
    fun `artwork reference accepts opaque ids but not network urls or query parameters`() {
        val artwork = SubsonicArtwork("test-server", "al:cover/1")
        val reference = SubsonicArtwork.reference(artwork.serverId, artwork.coverId)
        assertEquals(artwork, reference?.let(SubsonicArtwork::parse))
        assertNull(SubsonicArtwork.reference("test-server", "https://server.invalid/cover"))
        assertNull(SubsonicArtwork.reference("test-server", "cover?extra=test"))
        assertNull(SubsonicArtwork.parse("subsonic-cover:/test-server/cover?extra=test"))
        assertNull(SubsonicArtwork.parse("subsonic-cover:/test-server/https%3A%2F%2Fserver.invalid"))
    }
}

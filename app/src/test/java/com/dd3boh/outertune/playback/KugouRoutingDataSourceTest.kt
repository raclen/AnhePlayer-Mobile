package com.dd3boh.outertune.playback

import android.net.QmcTestUri
import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class KugouRoutingDataSourceTest {
    private class FakeDataSource(val name: String) : DataSource {
        var opened = 0
        var closed = 0
        var lastSpec: DataSpec? = null

        override fun addTransferListener(transferListener: TransferListener) = Unit

        override fun open(dataSpec: DataSpec): Long {
            opened++
            lastSpec = dataSpec
            return 128L
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0

        override fun getUri(): Uri? = lastSpec?.uri

        override fun close() {
            closed++
        }
    }

    @Test
    fun `local and downloaded markers bypass playback cache`() {
        assertTrue(bypassesPlaybackCache("LA_local", OfflineLocalPlayback))
        assertTrue(bypassesPlaybackCache("wy_12345", OfflineLocalPlayback))
        assertTrue(bypassesPlaybackCache("srv_123", ServerOfflinePlayback))
        assertTrue(bypassesPlaybackCache("tx_original", EphemeralOnlinePlayback))
        assertTrue(bypassesPlaybackCache("kgc_song", null))
        assertFalse(bypassesPlaybackCache("wy_12345", null))
        assertFalse(bypassesPlaybackCache("tx_original", Any()))
    }

    @Test
    fun `routing data source selects direct source for offline local playback`() {
        val cached = FakeDataSource("cached")
        val online = FakeDataSource("online")
        val server = FakeDataSource("server")
        val routing = KugouRoutingDataSource(cached, online, server)

        val localSpec = DataSpec.Builder()
            .setUri(QmcTestUri("file:///music/song.mp3"))
            .setKey("wy_12345")
            .setCustomData(OfflineLocalPlayback)
            .build()

        assertEquals(128L, routing.open(localSpec))
        routing.close()

        assertEquals(0, cached.opened)
        assertEquals(1, online.opened)
        assertEquals(0, server.opened)
        assertEquals(1, online.closed)
    }

    @Test
    fun `routing data source keeps server direct and server offline off cache`() {
        val cached = FakeDataSource("cached")
        val online = FakeDataSource("online")
        val server = FakeDataSource("server")
        val routing = KugouRoutingDataSource(cached, online, server)

        val offlineSpec = DataSpec.Builder()
            .setUri(QmcTestUri("file:///music/server.flac"))
            .setKey("srv_123")
            .setCustomData(ServerOfflinePlayback)
            .build()
        assertEquals(128L, routing.open(offlineSpec))
        routing.close()

        val locator = QmcTestUri("srv_123#play-1")
        val directSpec = DataSpec.Builder()
            .setUri(QmcTestUri("https://server.example/stream"))
            .setKey("srv_123")
            .setCustomData(ServerDirectPlayback(locator))
            .build()
        assertEquals(128L, routing.open(directSpec))
        assertSame(locator, routing.uri)
        routing.close()

        assertEquals(0, cached.opened)
        assertEquals(1, online.opened)
        assertEquals(1, server.opened)
        assertEquals(1, online.closed)
        assertEquals(1, server.closed)
    }

    @Test
    fun `routing data source keeps regular online tracks on cache source`() {
        val cached = FakeDataSource("cached")
        val online = FakeDataSource("online")
        val server = FakeDataSource("server")
        val routing = KugouRoutingDataSource(cached, online, server)

        val onlineSpec = DataSpec.Builder()
            .setUri(QmcTestUri("https://example.com/audio.mp3"))
            .setKey("wy_12345")
            .build()

        assertEquals(128L, routing.open(onlineSpec))
        routing.close()

        assertEquals(1, cached.opened)
        assertEquals(0, online.opened)
        assertEquals(0, server.opened)
        assertEquals(1, cached.closed)
    }
}

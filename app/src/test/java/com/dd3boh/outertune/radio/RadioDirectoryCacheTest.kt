package com.dd3boh.outertune.radio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class RadioDirectoryCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "radio-directory.json") }
    private var now = 1_700_000_000_000L

    private fun open() = RadioDirectoryCache(
        read = { file.takeIf { it.exists() }?.readBytes() },
        write = { file.writeBytes(it) },
        clock = { now },
    )

    @Test
    fun normalizedRequestsShareSnapshotsWithoutPersistingSearchTextOrUrls() = runBlocking {
        val first = key(" 私人测试 & radio ", country = " cn ", language = "CHINESE")
        val equivalent = key("私人测试 & radio", country = "CN", language = "chinese")
        assertEquals(first, equivalent)
        assertEquals(64, first.length)
        assertTrue(first != key("私人测试 & radio", country = "US", language = "chinese"))
        assertTrue(first != key("私人测试 & radio", country = "CN", language = "chinese", offset = 80))
        assertTrue(first != key("私人测试 & radio", country = "CN", language = "chinese", order = "random"))
        assertTrue(first != key("私人测试 & radio", country = "CN", language = "chinese", bitrate = "320"))

        open().load(first, 0, 80) { RadioStationPage(listOf(station(1)), 80, true) }
        val reopened = open().load(equivalent, 0, 80) { error("新鲜快照不应联网") }
        assertEquals(now, reopened.cachedAt)
        assertEquals(80, reopened.page.nextOffset)
        assertTrue(reopened.page.hasMore)
        val restored = reopened.page.stations.single()
        assertEquals(station(1).stationUuid, restored.stationUuid)
        assertEquals("频道 1", restored.displayTitle)
        assertTrue(restored.canAttemptPlayback)
        assertTrue(restored.playUrl.isEmpty())
        assertNull(restored.favicon)
        val persisted = file.readText()
        assertFalse(persisted.contains("私人测试"))
        assertFalse(persisted.contains("https://"))
        assertFalse(persisted.contains("never-persist"))
    }

    @Test
    fun staleSnapshotIsDeliveredBeforeNetworkAndNotOverwrittenByFailures() = runBlocking {
        val pageKey = key("分页", offset = 80)
        open().load(pageKey, 80, 80) { page(1, 80) }
        val savedAt = now
        now += RadioDirectoryCache.FRESHNESS_MS
        val before = file.readText()
        var intermediate: RadioDirectoryCache.Result? = null
        val failure = runCatching {
            open().load(pageKey, 80, 80, onCached = { intermediate = it }) {
                assertEquals(savedAt, intermediate?.cachedAt)
                throw IOException("offline")
            }
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertEquals(before, file.readText())

        val refreshed = open().load(pageKey, 80, 80, force = true) { page(2, 80) }
        assertNull(refreshed.cachedAt)
        assertEquals(station(2).stationUuid, open().load(pageKey, 80, 80) { error("miss") }.page.stations.single().stationUuid)
    }

    @Test
    fun forcedRefreshOfRestrictedResponseRemovesOnlyMatchingSnapshot() = runBlocking {
        val first = key("first")
        val second = key("second")
        val cache = open()
        cache.load(first, 0, 80) { page(1) }
        cache.load(second, 0, 80) { page(2) }
        var sawCached = false
        val online = cache.load(first, 0, 80, force = true, onCached = { sawCached = true }) {
            assertTrue(sawCached)
            page(3).copy(canCache = false)
        }
        assertEquals(station(3), online.page.stations.single())
        assertEquals(station(2).stationUuid, open().load(second, 0, 80) { error("miss") }.page.stations.single().stationUuid)
        assertTrue(runCatching { open().load(first, 0, 80) { throw IOException("offline") } }.exceptionOrNull() is IOException)
    }

    @Test
    fun expiredCorruptAndInaccessibleSnapshotsDoNotBlockOnlineBrowse() = runBlocking {
        val pageKey = key("expiry")
        open().load(pageKey, 0, 80) { page(1) }
        now += RadioDirectoryCache.RETENTION_MS + 1
        val expired = open().load(pageKey, 0, 80, onCached = { error("expired") }) { page(2) }
        assertNull(expired.cachedAt)
        file.writeText("broken-json")
        assertEquals(page(3), open().load(pageKey, 0, 80) { page(3) }.page)
        val unavailable = RadioDirectoryCache(read = { throw IOException() }, write = { throw IOException() })
        assertEquals(page(4), unavailable.load(pageKey, 0, 80) { page(4) }.page)
    }

    @Test
    fun capacityAndCancellationKeepCacheBounded() = runBlocking {
        for (index in 0..24) {
            now++
            open().load(key("capacity-$index"), 0, 80) { page(index) }
        }
        assertFalse(file.readText().contains(key("capacity-0")))
        assertNotNull(open().load(key("capacity-24"), 0, 80) { error("miss") }.cachedAt)
        val before = file.readText()
        val error = runCatching {
            open().load(key("capacity-24"), 0, 80, force = true) { throw CancellationException() }
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals(before, file.readText())
    }

    private fun key(query: String, country: String = "CN", language: String = "chinese", offset: Int = 0,
                    order: String = "clickcount", bitrate: String = "all") =
        RadioDirectoryCache.key(RadioBrowserClient.stationSearchUrl("https://de1.api.radio-browser.info",
            countryCode = country, language = language, bitrateKey = bitrate, query = query,
            limit = 80, order = order, offset = offset))

    private fun page(index: Int, offset: Int = 0) = RadioStationPage(listOf(station(index)), offset + 1, false)

    private fun station(index: Int) = RadioStation(
        stationUuid = "11111111-2222-3333-4444-${index.toString().padStart(12, '0')}",
        name = "频道 $index",
        url = "https://example.com/live?token=never-persist",
        urlResolved = "https://example.com/hls?token=never-persist",
        homepage = "https://example.com/home",
        favicon = "https://example.com/image.png",
        hls = 1,
    )
}

package com.dd3boh.outertune.radio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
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
        val first = key(" 私人测试 & radio ")
        val equivalent = key("私人测试 & radio")
        assertEquals(first, equivalent)
        assertEquals(64, first.length)
        assertTrue(first != key("私人测试 & radio", offset = 80))
        assertTrue(RadioDirectoryCache.key(DomesticRadioClient.listUrl(0)) !=
            RadioDirectoryCache.key(DomesticRadioClient.listUrl(RadioCategory.NEWS.id)))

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
    fun globalDirectoryCacheNormalizesLegacyDuplicateSnapshotsWithoutChangingRawCursor() = runBlocking {
        val pageKey = key("legacy-global")
        val first = globalStation("960e57c5-0601-11e8-ae97-52543be04c81", "LOVE 972")
        val duplicate = globalStation("9617a958-0601-11e8-ae97-52543be04c81", "Love 972 Radio")
        val another = globalStation("8b90726c-f093-4a3d-83cf-3ca85722de48", "Class 95")

        // 先按旧版路径写入重复目录，再从同一缓存入口恢复。
        open().load(pageKey, 0, 3) {
            RadioStationPage(listOf(first, duplicate, another), nextOffset = 3, hasMore = true)
        }
        val restored = open().load(
            key = pageKey,
            offset = 0,
            limit = 3,
            normalizeStations = RadioStationDeduplicator::deduplicate,
        ) { error("旧缓存仍新鲜，不应联网") }

        assertEquals(listOf(first.stationUuid, another.stationUuid), restored.page.stations.map(RadioStation::stationUuid))
        assertEquals(3, restored.page.nextOffset)
        assertTrue(restored.page.hasMore)
    }

    @Test
    fun globalDirectoryCacheNormalizesFetchedPageAndKeepsRawPagination() = runBlocking {
        val first = globalStation("960e57c5-0601-11e8-ae97-52543be04c81", "LOVE 972", "California")
        val duplicate = globalStation("9617a958-0601-11e8-ae97-52543be04c81", "Love 972 Radio", "California")
        val another = globalStation("8b90726c-f093-4a3d-83cf-3ca85722de48", "Class 95", "California")

        val result = open().load(
            key = key("network-global"),
            offset = 0,
            limit = 3,
            normalizeStations = RadioStationDeduplicator::deduplicate,
        ) {
            RadioStationPage(listOf(first, duplicate, another), nextOffset = 3, hasMore = true)
        }

        assertEquals(listOf(first.stationUuid, another.stationUuid), result.page.stations.map(RadioStation::stationUuid))
        assertEquals("California", result.page.stations.first().state)
        assertEquals(3, result.page.nextOffset)
        assertTrue(result.page.hasMore)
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

    private fun key(query: String, offset: Int = 0) = RadioDirectoryCache.key(
        "https://example.com/directory".toHttpUrl().newBuilder()
            .addQueryParameter("query", query.trim()).addQueryParameter("offset", offset.toString()).build(),
    )

    private fun page(index: Int, offset: Int = 0) = RadioStationPage(listOf(station(index)), offset + 1, false)

    private fun station(index: Int) = RadioStation(
        stationUuid = "wyfm:${index + 1}",
        name = "频道 $index",
        url = "https://example.com/live?token=never-persist",
        urlResolved = "https://example.com/hls?token=never-persist",
        homepage = "https://example.com/home",
        favicon = "https://example.com/image.png",
        hls = 1,
    )

    private fun globalStation(uuid: String, name: String, state: String? = null) = RadioStation(
        stationUuid = uuid,
        name = name,
        country = "Singapore",
        countryCode = "SG",
        state = state,
    )
}

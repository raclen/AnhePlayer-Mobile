package com.dd3boh.outertune.radio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DomesticRadioTest {
    @Test
    fun directoryHandlesNullRegionsAndUsesRawCursorAfterFiltering() {
        val page = DomesticRadioClient.parseDirectory("""{"code":200,"data":{"hasMore":true,"list":[
            {"id":7,"name":"上海动感101","regionName":"上海","source":"QT","score":721},
            {"id":7,"name":"重复","regionName":"上海","source":"QT","score":721},
            {"id":619,"name":"鄂尔多斯蒙语综合广播","regionName":null,"source":"QT","score":806},
            {"id":31,"name":"非传统电台","regionName":null,"source":"RADIO_GPT","score":38}
        ]}}""")
        assertEquals(listOf("wyfm:7", "wyfm:619"), page.stations.map(RadioStation::stationUuid))
        assertEquals("内蒙古", page.stations.last().country)
        assertTrue(page.stations.all { it.playUrl.isEmpty() && DomesticRadioCatalog.canPlay(it) })
        assertEquals(4, page.count)
        assertEquals(DomesticRadioClient.Cursor(31, 38), page.next)
    }

    @Test
    fun malformedOrUnauthorizedDirectoryCannotPassForAnEmptyList() {
        for (body in listOf("""{"code":500}""", """{"code":200,"data":{"hasMore":true,"list":[]}}""")) {
            assertTrue(runCatching { DomesticRadioClient.parseDirectory(body) }.exceptionOrNull() is IOException)
        }
        assertNull(DomesticRadioClient.parseDirectory("""{"code":200,"data":{"hasMore":false,"list":[]}}""").next)
    }

    @Test
    fun streamRequiresMatchingStationAndTrustedHttpsProvider() {
        fun body(url: String) = """{"code":200,"data":{"id":7,"playUrl":"$url"}}"""
        val valid = "https://ls-open.qingting.fm/live/example.m3u8?sign=short-lived"
        assertEquals(valid, DomesticRadioClient.parseStream(body(valid), "7"))
        assertTrue(runCatching { DomesticRadioClient.parseStream(body(valid), "8") }.exceptionOrNull() is IOException)
        for (invalid in listOf("http://lhttp.qtfm.cn/audio", "https://fakeqtfm.cn/audio", "https://user@lhttp.qtfm.cn/audio",
            "https://lhttp.qtfm.cn:8888/audio", "https://lhttp.qtfm.cn.example.com/audio")) {
            assertTrue(runCatching { DomesticRadioClient.parseStream(body(invalid), "7") }.exceptionOrNull() is IOException)
        }
    }

    @Test
    fun categoryAndRegionIntersectAndUnsupportedCategoryDoesNotReturnAllStations() {
        val music = DomesticRadioCatalog.list(RadioCategory.MUSIC, emptyList())
        assertEquals(listOf("wyfm:7"), DomesticRadioCatalog.filter(music, "上海", " 动感 101 ").map(RadioStation::stationUuid))
        assertTrue(DomesticRadioCatalog.filter(music, "广东", "上海").isEmpty())
        assertEquals(listOf("广东珠江经济台"), DomesticRadioCatalog.list(RadioCategory.DIALECT, emptyList()).map(RadioStation::displayTitle))
        assertFalse(RadioCategory.usesOnlineDirectory(RadioCategory.BILINGUAL.id))
        assertFalse(RadioCategory.usesOnlineDirectory(RadioCategory.DIALECT.id))
        assertEquals(13, RadioCategory.entries.size)
    }

    @Test
    fun builtInNetworkDirectoryPreservesOrderAndFiltersLocally() {
        val network = DomesticRadioCatalog.NETWORK_REGION
        val stations = DomesticRadioCatalog.networkStations()
        val ids = stations.map(RadioStation::stationUuid)
        assertEquals(20, stations.size)
        assertEquals(stations.size, ids.distinct().size)
        assertEquals(listOf("qtfm:20500149", "qtfm:4804", "qtfm:4915", "qtfm:15318569"), ids.take(4))
        assertEquals("qtfm:20500215", ids[13])
        assertEquals("qtfm:20026", ids[18])
        assertTrue(stations.all { it.country == network && it.playUrl.isEmpty() && it.favicon == null && DomesticRadioCatalog.canPlay(it) })
        assertEquals(listOf("qtfm:20500172", "qtfm:20500169", "qtfm:5022379"),
            DomesticRadioCatalog.networkStations(RadioCategory.GENERAL).map(RadioStation::stationUuid))
        assertEquals(listOf("qtfm:20500170"), DomesticRadioCatalog.networkStations(RadioCategory.ECONOMY).map(RadioStation::stationUuid))
        assertEquals(listOf("qtfm:5022405"), DomesticRadioCatalog.filter(stations, network, "asiafm 亚洲音乐台").map(RadioStation::stationUuid))
        val music = DomesticRadioCatalog.networkStations(RadioCategory.MUSIC)
        assertEquals(listOf(stations[13]), DomesticRadioCatalog.filter(music, network, "891 线上音乐台"))
        assertEquals(listOf(stations[18]), DomesticRadioCatalog.filter(music, network, "郁南音乐台"))
        assertTrue(DomesticRadioCatalog.networkStations(RadioCategory.DIALECT).isEmpty())
        for (categoryId in listOf(0) + RadioCategory.entries.map(RadioCategory::id)) {
            assertNull(DomesticRadioCatalog.onlineDirectoryId(categoryId, network, favorites = false))
        }
        assertEquals(0, DomesticRadioCatalog.onlineDirectoryId(0, "全国", favorites = false))
        assertEquals(RadioCategory.MUSIC.id, DomesticRadioCatalog.onlineDirectoryId(RadioCategory.MUSIC.id, "广东", favorites = false))
        assertNull(DomesticRadioCatalog.onlineDirectoryId(0, "全国", favorites = true))
    }

    @Test
    fun qingtingIdsRestoreAndResolveIndependentlyOfDirectoryMembership() = runBlocking {
        val directory = DomesticRadioCatalog.networkStations()
        val first = directory.first()
        assertEquals("两广之声音乐台", first.displayTitle)
        assertEquals("https://lhttp.qtfm.cn/live/20500149/64k.mp3", DomesticRadioClient.resolveStream(first.stationUuid))
        val outside = first.copy(stationUuid = "qtfm:999999999999999999", name = "目录外的旧收藏")
        assertFalse(directory.any { it.stationUuid == outside.stationUuid })
        for ((id, station) in listOf("20500215" to directory[13], "20026" to directory[18], "999999999999999999" to outside)) {
            val favorite = RadioFavorites.toggleDomestic(null, station)
            assertFalse(favorite.contains("://"))
            assertEquals(station, RadioFavorites.restoreDomestic(favorite).single())
            assertEquals(station, RadioRecentHistory.restore(RadioRecentHistory.record(null, station, 1)).single().station)
            assertEquals("https://lhttp.qtfm.cn/live/$id/64k.mp3", DomesticRadioClient.resolveStream(station.stationUuid))
        }
        assertFalse(DomesticRadioCatalog.isStationId("qtfm:01"))
        assertNull(DomesticRadioCatalog.neteaseId(first.stationUuid))
    }

    @Test
    fun domesticHistoryAndFavoritesStoreOnlyMetadata() {
        val station = RadioStation("wyfm:7", "上海动感101", "https://lhttp.qtfm.cn/live/1?token=private", country = "上海")
        val second = RadioStation("cn:cnr-music", "音乐之声", country = "央广")
        val favorite = RadioFavorites.toggleDomestic(null, station)
        assertFalse(favorite.contains("https://"))
        val restored = RadioFavorites.restoreDomestic(favorite).single()
        assertTrue(DomesticRadioCatalog.canPlay(restored))
        assertTrue(restored.playUrl.isEmpty())
        assertTrue(RadioFavorites.restoreDomestic(RadioFavorites.toggleDomestic(favorite, restored)).isEmpty())

        val encoded = RadioRecentHistory.record(RadioRecentHistory.record(RadioRecentHistory.record(null, station, 1), second, 2), station, 3)!!
        assertFalse(encoded.contains("https://"))
        assertEquals(listOf(3L, 2L), RadioRecentHistory.restore(encoded).map(RadioRecentHistory.Entry::playedAt))
        assertFalse(DomesticRadioCatalog.canPlay(RadioStation("legacy", "海外电台", "https://example.com/live", countryCode = "US")))
        assertTrue(DomesticRadioCatalog.canPlay(RadioStation("legacy", "国内电台", "https://example.com/live", countryCode = "CN")))
    }
}

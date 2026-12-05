package com.dd3boh.outertune.radio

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

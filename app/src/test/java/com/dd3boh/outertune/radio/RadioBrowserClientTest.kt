package com.dd3boh.outertune.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class RadioBrowserClientTest {
    private val validUuid1 = "960e57c5-0601-11e8-ae97-52543be04c81"
    private val validUuid2 = "9617a958-0601-11e8-ae97-52543be04c81"

    @Test
    fun constantsDefaultsAndFormattingMatchRequirements() {
        assertEquals("all", RadioConstants.DEFAULT_BITRATE)
        assertEquals("全部", RadioConstants.getBitrateLabel(RadioConstants.DEFAULT_BITRATE))
        assertEquals(null to null, RadioConstants.getBitrateRange("all"))
        assertEquals(128 to null, RadioConstants.getBitrateRange("128"))
        assertEquals(320 to 320, RadioConstants.getBitrateRange("320"))
        assertEquals(11, RadioConstants.GENRE_FILTERS.size)
        assertEquals("pop", RadioConstants.DEFAULT_GENRE_TAG)
        assertEquals(RadioConstants.DEFAULT_GENRE_TAG, GlobalDirectoryState().selectedGenreTag)
        assertEquals("流行", RadioConstants.GENRE_FILTERS.first().label)
        assertEquals(RadioConstants.DEFAULT_GENRE_TAG, RadioConstants.GENRE_FILTERS.first().tag)
        assertEquals("综合", RadioConstants.GENRE_FILTERS.last().label)
        assertEquals("mixed", RadioConstants.GENRE_FILTERS.last().tag)
        assertFalse(RadioConstants.GENRE_FILTERS.any { it.label == "全部" })
        assertEquals(RadioConstants.GENRE_FILTERS.size, RadioConstants.GENRE_FILTERS.map { it.tag }.distinct().size)
        assertEquals(RadioMode.DOMESTIC, RadioMode.fromKey("unknown"))
        assertEquals(RadioMode.INTERNATIONAL, RadioMode.fromKey("international"))

        val station = RadioStation(
            stationUuid = validUuid1,
            name = "RTHK 1",
            country = "Hong Kong",
            countryCode = "HK",
            language = "cantonese,chinese",
            codec = "AAC",
            bitrate = 128,
        )
        val subtitle = RadioConstants.formatGlobalSubtitle(station)
        assertEquals("中国香港 · 粤语 / 中文", subtitle)
        assertFalse(subtitle.contains("128"))
        assertFalse(subtitle.contains("AAC"))
    }

    @Test
    fun directoryRefreshKeepsVisibleStationsWithoutReusingOldPagination() {
        val station = RadioStation(stationUuid = validUuid1, name = "Previous country station")
        val previous = GlobalDirectoryState(stations = listOf(station), loaded = true, hasMore = true, nextOffset = 40)
        assertTrue(previous.canLoadMore)

        val refreshing = previous.startRefresh()
        assertEquals(previous.stations, refreshing.stations)
        assertEquals(0, refreshing.nextOffset)
        assertFalse(refreshing.hasMore)
        assertFalse(refreshing.canLoadMore)
        assertFalse(refreshing.copy(loading = false, failed = true).canLoadMore)
        assertFalse(refreshing.copy(loading = false, failed = true, hasMore = true, cached = true).canLoadMore)
        assertTrue(previous.copy(failed = true, loadMoreFailed = true).canLoadMore)
    }

    @Test
    fun countrySelectionCombinesWithDefaultGenreAndSearch() {
        for (countryCode in listOf("cn", "hk", "tw", "us", "de", "")) {
            val url = RadioBrowserClient.stationSearchUrl(
                countryCode = countryCode,
                language = "english",
                bitrateKey = "128",
                tag = RadioConstants.DEFAULT_GENRE_TAG,
                query = "radio",
            )
            assertEquals(countryCode.uppercase().takeIf { it.isNotEmpty() }, url.queryParameter("countrycode"))
            assertEquals("pop", url.queryParameter("tag"))
            assertEquals("radio", url.queryParameter("name"))
            assertEquals("english", url.queryParameter("language"))
            assertEquals("128", url.queryParameter("bitrateMin"))
        }
        assertTrue(RadioConstants.COUNTRY_OPTIONS.any { it.first.isEmpty() })
        assertTrue(RadioConstants.COUNTRY_OPTIONS.any { it.first == "CN" })
    }

    @Test
    fun stationSearchUrlIncludesModeFiltersAndGenreTag() {
        val url = RadioBrowserClient.stationSearchUrl(
            baseUrl = "https://de1.api.radio-browser.info",
            countryCode = "cn",
            language = "chinese",
            bitrateKey = "192",
            tag = "jazz",
            query = "  jazz fm  ",
            limit = 40,
            offset = 40,
        )
        assertEquals("CN", url.queryParameter("countrycode"))
        assertEquals("chinese", url.queryParameter("language"))
        assertEquals("192", url.queryParameter("bitrateMin"))
        assertNull(url.queryParameter("bitrateMax"))
        assertEquals("jazz", url.queryParameter("tag"))
        assertEquals("jazz fm", url.queryParameter("name"))
        assertEquals("40", url.queryParameter("offset"))
    }

    @Test
    fun parseStationPageUsesRawCountForPagingAndRejectsUnsafeStreams() {
        val body = """
            [
              {"stationuuid":"$validUuid1","name":"Valid Stream","url_resolved":"https://stream.example.com/live.mp3","country":"United Kingdom","countrycode":"GB","language":"english","codec":"MP3","bitrate":128,"lastcheckok":1},
              {"stationuuid":"$validUuid2","name":"Broken Stream","url_resolved":"https://stream.example.com/broken.mp3","lastcheckok":0},
              {"stationuuid":"not-a-uuid","name":"Invalid UUID","url_resolved":"https://stream.example.com/bad.mp3","lastcheckok":1}
            ]
        """.trimIndent()
        val page = RadioBrowserClient.parseStationPage(body, offset = 0, limit = 3)
        assertEquals(listOf(validUuid1), page.stations.map(RadioStation::stationUuid))
        assertEquals(3, page.nextOffset)
        assertTrue(page.hasMore)

        assertTrue(
            runCatching {
                RadioBrowserClient.parseStationPage("""[{"stationuuid":"invalid"}]""", 0, 40)
            }.exceptionOrNull() is IOException,
        )
    }

    @Test
    fun globalRecentHistoryIsIsolatedFromDomesticAndKeepsNoStreamUrls() {
        val global = RadioStation(
            stationUuid = validUuid1,
            name = "BBC World Service",
            urlResolved = "https://stream.example.com/bbc.mp3?token=secret",
            country = "United Kingdom",
            countryCode = "GB",
            language = "english",
            codec = "MP3",
            bitrate = 128,
        )
        val domestic = RadioStation("qtfm:4804", "怀集音乐之声", country = DomesticRadioCatalog.NETWORK_REGION)

        assertNull(RadioRecentHistory.recordGlobal(null, domestic, 100L))
        val encoded = checkNotNull(RadioRecentHistory.recordGlobal(null, global, 200L))
        assertFalse(encoded.contains("https://"))
        val restored = RadioRecentHistory.restoreGlobal(encoded).single().station
        assertEquals(validUuid1, restored.stationUuid)
        assertTrue(restored.playUrl.isEmpty())
        assertTrue(RadioBrowserClient.canPlayGlobal(restored))
        assertFalse(DomesticRadioCatalog.canPlay(restored))
    }
}

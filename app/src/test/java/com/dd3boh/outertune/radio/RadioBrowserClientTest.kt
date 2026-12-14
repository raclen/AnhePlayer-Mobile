package com.dd3boh.outertune.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
        assertEquals(12, RadioConstants.GENRE_FILTERS.size)
        assertEquals("pop", RadioConstants.DEFAULT_GENRE_TAG)
        assertEquals(4, RadioConstants.RECENT_CARD_LIMIT)
        assertNull(GlobalDirectoryState().request)
        assertEquals(RadioGenreFilter("流行", "pop"), RadioConstants.GENRE_FILTERS.first())
        assertEquals(
            RadioGenreFilter("综合", "mixed"),
            RadioConstants.GENRE_FILTERS[RadioConstants.GENRE_FILTERS.lastIndex - 1],
        )
        assertEquals(RadioGenreFilter("全部", null), RadioConstants.GENRE_FILTERS.last())
        assertEquals("地方特色", RadioConstants.GENRE_FILTERS.single { it.tag == "world" }.label)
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
        val request = GlobalRadioDirectoryRequest.create("SG", query = "love 972")
        val previous = GlobalDirectoryState(
            stations = listOf(station),
            loaded = true,
            hasMore = true,
            nextOffset = 40,
            request = request,
        )
        assertTrue(previous.canLoadMore)

        val refreshing = previous.startRefresh()
        assertEquals(previous.stations, refreshing.stations)
        assertEquals(request, refreshing.request)
        assertEquals(0, refreshing.nextOffset)
        assertFalse(refreshing.hasMore)
        assertFalse(refreshing.canLoadMore)
        assertFalse(refreshing.copy(loading = false, failed = true).canLoadMore)
        assertFalse(refreshing.copy(loading = false, failed = true, hasMore = true, cached = true).canLoadMore)
        assertTrue(previous.copy(failed = true, loadMoreFailed = true).canLoadMore)
    }

    @Test
    fun globalDirectorySearchUsesCountryAndNameOnly() {
        val request = GlobalRadioDirectoryRequest.create(" sg ", genreTag = "pop", query = "  love 972  ")

        assertEquals("SG", request.countryCode)
        assertEquals("love 972", request.query)
        assertNull(request.genreTag)

        val url = request.stationSearchUrl()
        val expectedParameters = mapOf(
            "countrycode" to "SG",
            "name" to "love 972",
            "hidebroken" to "true",
            "limit" to RadioBrowserClient.DEFAULT_PAGE_SIZE.toString(),
            "offset" to "0",
            "order" to "clickcount",
            "reverse" to "true",
        )
        assertEquals("/json/stations/search", url.encodedPath)
        assertEquals(expectedParameters.keys, url.queryParameterNames)
        for ((name, value) in expectedParameters) {
            assertEquals(name, listOf(value), url.queryParameterValues(name))
        }
    }

    @Test
    fun globalDirectorySearchNormalizesCountriesAndEncodesKeywords() {
        val keyword = "新闻 + Rock & Roll / FM?"
        val countries = mapOf(" cn " to "CN", "hk" to "HK", "tw" to "TW", "us" to "US", "de" to "DE", "" to null)
        for ((input, expectedCountry) in countries) {
            val request = GlobalRadioDirectoryRequest.create(input, query = "  $keyword  ")
            val url = request.stationSearchUrl()

            assertEquals(expectedCountry.orEmpty(), request.countryCode)
            assertEquals(expectedCountry, url.queryParameter("countrycode"))
            assertEquals(listOf(keyword), url.queryParameterValues("name"))
        }
        assertTrue(RadioConstants.COUNTRY_OPTIONS.any { it.first.isEmpty() })
        assertTrue(RadioConstants.COUNTRY_OPTIONS.any { it.first == "CN" })
    }

    @Test
    fun globalDirectorySearchTrimsBeforeLimitingKeywordTo120Characters() {
        val expected = "电台".repeat(60)
        val request = GlobalRadioDirectoryRequest.create("CN", query = "  ${expected}超出长度  ")

        assertEquals(expected, request.query)
        assertEquals(expected, request.stationSearchUrl().queryParameter("name"))
    }

    @Test
    fun globalDirectoryGenreBrowseUsesCountryAndKnownTagOnly() {
        val request = GlobalRadioDirectoryRequest.create(" sg ", genreTag = "jazz", query = "  ")
        val url = request.stationSearchUrl()

        assertEquals("jazz", request.genreTag)
        assertEquals("", request.query)
        assertEquals("SG", url.queryParameter("countrycode"))
        assertEquals("jazz", url.queryParameter("tag"))
        assertEquals(
            setOf("countrycode", "tag", "hidebroken", "limit", "offset", "order", "reverse"),
            url.queryParameterNames,
        )
    }

    @Test
    fun globalDirectoryAllAndUnknownGenreDoNotAddATagFilter() {
        val all = GlobalRadioDirectoryRequest.create("CN", genreTag = null)
        val unknown = GlobalRadioDirectoryRequest.create("CN", genreTag = "unknown-genre")
        val browseUrl = all.stationSearchUrl()

        assertNull(all.genreTag)
        assertEquals(all, unknown)
        assertEquals(browseUrl, unknown.stationSearchUrl())
        assertEquals("CN", browseUrl.queryParameter("countrycode"))
        assertNull(browseUrl.queryParameter("tag"))
        assertNull(browseUrl.queryParameter("name"))

        val searchUrl = GlobalRadioDirectoryRequest.create("CN", genreTag = null, query = "相声").stationSearchUrl()
        assertEquals("CN", searchUrl.queryParameter("countrycode"))
        assertEquals("相声", searchUrl.queryParameter("name"))
        assertNull(searchUrl.queryParameter("tag"))
    }

    @Test
    fun globalDirectoryPaginationChangesOnlyOffsetForSearchAndGenreBrowse() {
        val requests = listOf(
            GlobalRadioDirectoryRequest.create("SG", genreTag = "pop", query = "love 972"),
            GlobalRadioDirectoryRequest.create("CN", genreTag = "jazz"),
        )
        val nextOffset = RadioBrowserClient.DEFAULT_PAGE_SIZE
        for (request in requests) {
            val firstPage = request.stationSearchUrl()
            val nextPage = request.stationSearchUrl(offset = nextOffset)

            assertEquals(listOf("0"), firstPage.queryParameterValues("offset"))
            assertEquals(listOf(nextOffset.toString()), nextPage.queryParameterValues("offset"))
            assertEquals(
                firstPage.newBuilder().removeAllQueryParameters("offset").build(),
                nextPage.newBuilder().removeAllQueryParameters("offset").build(),
            )
        }
    }

    @Test
    fun globalDirectoryCacheKeysDistinguishCountryQueryAndGenre() {
        fun key(request: GlobalRadioDirectoryRequest) = RadioDirectoryCache.key(request.stationSearchUrl())

        val searchKey = key(GlobalRadioDirectoryRequest.create("SG", query = "love 972"))
        assertEquals(
            searchKey,
            key(GlobalRadioDirectoryRequest.create(" sg ", genreTag = "pop", query = "  love 972  ")),
        )
        assertNotEquals(searchKey, key(GlobalRadioDirectoryRequest.create("CN", query = "love 972")))
        assertNotEquals(searchKey, key(GlobalRadioDirectoryRequest.create("SG", query = "class 95")))

        val jazzKey = key(GlobalRadioDirectoryRequest.create("SG", genreTag = "jazz"))
        assertNotEquals(jazzKey, key(GlobalRadioDirectoryRequest.create("SG", genreTag = "pop")))
        assertNotEquals(jazzKey, key(GlobalRadioDirectoryRequest.create("SG")))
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
    fun parseStationPageDeduplicatesBeforeDisplayButUsesRawPageSizeForPagination() {
        val body = """
            [
              {"stationuuid":"$validUuid1","name":"LOVE 972","url_resolved":"https://stream.example.com/aac","country":"Singapore","countrycode":"SG","lastcheckok":1},
              {"stationuuid":"$validUuid2","name":"Love 972 Radio","url_resolved":"https://stream.example.com/mp3","country":"Singapore","countrycode":"SG","lastcheckok":1},
              {"stationuuid":"8b90726c-f093-4a3d-83cf-3ca85722de48","name":"Class 95","url_resolved":"https://stream.example.com/class95","country":"Singapore","countrycode":"SG","lastcheckok":1}
            ]
        """.trimIndent()

        val page = RadioBrowserClient.parseStationPage(body, offset = 80, limit = 3)

        assertEquals(listOf(validUuid1, "8b90726c-f093-4a3d-83cf-3ca85722de48"),
            page.stations.map(RadioStation::stationUuid))
        assertEquals(83, page.nextOffset)
        assertTrue(page.hasMore)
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

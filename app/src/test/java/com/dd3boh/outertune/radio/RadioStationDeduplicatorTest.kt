package com.dd3boh.outertune.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioStationDeduplicatorTest {
    @Test
    fun duplicateUuidKeepsTheFirstStationWithoutChangingItsIdentity() {
        val first = station(UUID_1, "Original name", "https://one.example/live", "SG")
        val repeatedUuid = station(UUID_1.uppercase(), "Renamed station", "https://two.example/live", "US")

        val result = RadioStationDeduplicator.deduplicate(listOf(first, repeatedUuid))

        assertEquals(listOf(UUID_1), result.map(RadioStation::stationUuid))
        assertSame(first, result.single())
    }

    @Test
    fun sameStreamWithSchemeHostAndRotatingTokenDifferencesIsDeduplicated() {
        val first = station(
            UUID_1,
            "First listing",
            "http://STREAM.example.com:80/live.mp3?token=old&format=aac",
            "SG",
        )
        val mirror = station(
            UUID_2,
            "Second listing",
            "https://stream.example.com/live.mp3?format=aac&token=rotated",
            "MY",
        )

        assertEquals(listOf(first), RadioStationDeduplicator.deduplicate(listOf(first, mirror)))
    }

    @Test
    fun sameCountryChannelNameWithFormatAndGenericRadioSuffixDifferencesIsDeduplicated() {
        val aac = station(UUID_1, "LOVE 972", "https://stream.example/aac", "SG")
        val mp3 = station(UUID_2, "Love 972 Radio", "https://stream.example/mp3", "SG")

        assertEquals(listOf(aac), RadioStationDeduplicator.deduplicate(listOf(aac, mp3)))
    }

    @Test
    fun liveLove972ListingsWithDifferentUuidsHostsAndStreamFormatsCollapse() {
        // 2026-12-14 Radio Browser 的新加坡 LOVE 972 查询实测返回了以下四种目录记录。
        val stations = listOf(
            station(
                "8153ae5a-0cb6-4ed2-b54d-6e24ca5be5b6",
                "LOVE 972",
                "https://playerservices.streamtheworld.com/api/livestream-redirect/LOVE972FM_PREM.aac",
                "SG",
            ),
            station(
                "fff132f1-0b79-11e9-a80b-52543be04c81",
                "Love 972 Radio",
                "http://playerservices.streamtheworld.com/api/livestream-redirect/LOVE972FMAAC.aac",
                "SG",
            ),
            station(
                "8b90726c-f093-4a3d-83cf-3ca85722de48",
                "LOVE 972",
                "https://28333.live.streamtheworld.com/LOVE972FM_PREM.aac",
                "SG",
            ),
            station(
                "281266d0-b8e9-4eec-b044-8ceefc03721b",
                "Love 972",
                "http://22903.live.streamtheworld.com/LOVE972FMAAC.aac",
                "SG",
            ),
        )

        assertEquals(listOf(stations.first()), RadioStationDeduplicator.deduplicate(stations))
    }

    @Test
    fun sameNameInDifferentCountriesOrRegionsIsNotMerged() {
        val mainland = station(UUID_1, "City Radio", "https://cn.example/live", "CN")
        val hongKong = station(UUID_2, "City Radio", "https://hk.example/live", "HK")
        val unitedStates = station(UUID_3, "City Radio", "https://us.example/live", "US")

        assertEquals(
            listOf(mainland, hongKong, unitedStates),
            RadioStationDeduplicator.deduplicate(listOf(mainland, hongKong, unitedStates)),
        )
    }

    @Test
    fun sameNameInSameCountryButDifferentStatesIsNotMerged() {
        val california = station(UUID_1, "City Radio", "https://ca.example/live", "US", "California")
        val texas = station(UUID_2, "City Radio", "https://tx.example/live", "US", "Texas")

        assertEquals(listOf(california, texas), RadioStationDeduplicator.deduplicate(listOf(california, texas)))
    }

    @Test
    fun sameNameAndStateWithDifferentFormatIsDeduplicated() {
        val aac = station(UUID_1, "City Radio", "https://one.example/aac", "US", "California")
        val mp3 = station(UUID_2, "City Radio", "https://two.example/mp3", "US", "California")

        assertEquals(listOf(aac), RadioStationDeduplicator.deduplicate(listOf(aac, mp3)))
    }

    @Test
    fun stateIsOptionalInSerializedStationAndDefaultsToNull() {
        val station = RadioStation(
            stationUuid = UUID_1,
            name = "City Radio",
            urlResolved = "https://one.example/live",
            country = "United States",
            countryCode = "US",
        )

        kotlinx.serialization.json.Json { encodeDefaults = false }
            .encodeToString(RadioStation.serializer(), station)
            .let { assertTrue(!it.contains("\"state\"")) }
    }

    @Test
    fun missingStateUsesCountryAndDoesNotMergeWithAnExplicitDifferentState() {
        val unknownState = station(UUID_1, "City Radio", "https://one.example/live", "US")
        val california = station(UUID_2, "City Radio", "https://two.example/live", "US", "California")
        val unknownStateAgain = station(UUID_3, "City Radio Radio", "https://three.example/live", "US")

        assertEquals(
            listOf(unknownState, california),
            RadioStationDeduplicator.deduplicate(listOf(unknownState, california, unknownStateAgain)),
        )
    }

    @Test
    fun sameNameWithoutKnownRegionIsNotEnoughEvidenceToMerge() {
        val first = station(UUID_1, "City Radio", "https://one.example/live", null)
        val second = station(UUID_2, "City Radio", "https://two.example/live", null)

        assertEquals(listOf(first, second), RadioStationDeduplicator.deduplicate(listOf(first, second)))
    }

    @Test
    fun duplicateChannelAcrossPagesIsRemovedWhenTheDirectoryListsAreMerged() {
        val firstPage = listOf(station(UUID_1, "LOVE 972", "https://one.example/aac", "SG"))
        val secondPage = listOf(
            station(UUID_2, "Love 972 Radio", "https://two.example/mp3", "SG"),
            station(UUID_3, "Class 95", "https://three.example/aac", "SG"),
        )

        val merged = RadioStationDeduplicator.deduplicate(firstPage + secondPage)

        assertEquals(listOf(UUID_1, UUID_3), merged.map(RadioStation::stationUuid))
    }

    private fun station(
        uuid: String,
        name: String,
        url: String,
        countryCode: String?,
        state: String? = null,
    ) = RadioStation(
        stationUuid = uuid,
        name = name,
        urlResolved = url,
        country = countryCode,
        countryCode = countryCode,
        state = state,
    )

    private companion object {
        const val UUID_1 = "8153ae5a-0cb6-4ed2-b54d-6e24ca5be5b6"
        const val UUID_2 = "fff132f1-0b79-11e9-a80b-52543be04c81"
        const val UUID_3 = "8b90726c-f093-4a3d-83cf-3ca85722de48"
    }
}

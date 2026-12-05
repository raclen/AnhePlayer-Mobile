package com.dd3boh.outertune.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class RadioRecentHistoryTest {
    private val legacyStation = RadioStation(
        stationUuid = "8eeda90c-af13-4985-86fe-13761141d527",
        name = "旧国内电台",
        url = "https://example.com/live.mp3?sign=temporary",
        favicon = "https://example.com/artwork.png",
        countryCode = "CN",
    )

    @Test
    fun latestPlaybackMovesStationToFrontEvenIfSystemClockMovedBack() {
        val first = station(1)
        val second = station(2)
        val previous = RadioRecentHistory.record(RadioRecentHistory.record(null, first, 100), second, 100)
        assertEquals(listOf(second.stationUuid, first.stationUuid), ids(previous))

        val replayed = RadioRecentHistory.record(previous, first, 90)
        assertEquals(listOf(first.stationUuid, second.stationUuid), ids(replayed))
        assertEquals(listOf(90L, 100L), RadioRecentHistory.restore(replayed).map { it.playedAt })
    }

    @Test
    fun legacyHistoryKeepsNoAddressesAndReplaysOnlyFromAnEligibleFavorite() {
        val encoded = checkNotNull(RadioRecentHistory.record(null, legacyStation, 100))
        assertFalse(encoded.contains("https://"))
        val restored = RadioRecentHistory.restore(encoded).single().station
        assertEquals(legacyStation.stationUuid, restored.stationUuid)
        assertEquals(legacyStation.displayTitle, restored.displayTitle)
        assertEquals("", restored.playUrl)

        assertEquals(legacyStation, RadioRecentHistory.resolveForPlayback(restored, listOf(legacyStation)))
        assertNull(RadioRecentHistory.resolveForPlayback(restored, emptyList()))
        assertNull(RadioRecentHistory.resolveForPlayback(restored, listOf(legacyStation.copy(countryCode = "US"))))
        assertNull(RadioRecentHistory.record(null, legacyStation.copy(url = "http://example.com/live.mp3"), 100))
        assertEquals(station(1), RadioRecentHistory.resolveForPlayback(station(1), emptyList()))
    }

    @Test
    fun historyRetainsOnlyTheLastTwentyStations() {
        val encoded = (1..21).fold<Int, String?>(null) { history, id ->
            RadioRecentHistory.record(history, station(id), id.toLong())
        }
        assertEquals((21 downTo 2).map { station(it).stationUuid }, ids(encoded))
    }

    private fun ids(encoded: String?) = RadioRecentHistory.restore(encoded).map { it.station.stationUuid }

    private fun station(id: Int) = RadioStation("wyfm:$id", "电台 $id", requiresStreamLookup = true)
}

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
    fun historyRetainsOnlyTheLastTenStations() {
        val encoded = (1..12).fold<Int, String?>(null) { history, id ->
            RadioRecentHistory.record(history, station(id), id.toLong())
        }
        assertEquals((12 downTo 3).map { station(it).stationUuid }, ids(encoded))
    }

    @Test
    fun globalHistoryRetainsOnlyTheLastTenStations() {
        val encoded = (1..12).fold<Int, String?>(null) { history, id ->
            RadioRecentHistory.recordGlobal(history, globalStation(id), id.toLong())
        }
        assertEquals((12 downTo 3).map { globalStation(it).stationUuid }, globalIds(encoded))
    }

    @Test
    fun removingOneEntryKeepsTheOtherEntriesAndPlayedAt() {
        val encoded = RadioRecentHistory.record(
            RadioRecentHistory.record(RadioRecentHistory.record(null, station(1), 100), station(2), 200),
            station(3),
            300,
        )
        val removed = RadioRecentHistory.remove(encoded, station(2).stationUuid)
        assertEquals(listOf(station(3).stationUuid, station(1).stationUuid), ids(removed))
        assertEquals(listOf(300L, 100L), RadioRecentHistory.restore(removed).map { it.playedAt })
    }

    @Test
    fun removingMissingEntryLeavesHistoryUnchanged() {
        val encoded = checkNotNull(
            RadioRecentHistory.record(RadioRecentHistory.record(null, station(1), 100), station(2), 200)
        )
        assertEquals(encoded, RadioRecentHistory.remove(encoded, station(3).stationUuid))
        assertNull(RadioRecentHistory.remove(null, station(3).stationUuid))
    }

    @Test
    fun removingLastEntryClearsTheStoredValue() {
        val encoded = checkNotNull(RadioRecentHistory.record(null, station(1), 100))
        assertNull(RadioRecentHistory.remove(encoded, station(1).stationUuid))
    }

    @Test
    fun globalRemovalDoesNotChangeDomesticHistory() {
        val domestic = checkNotNull(RadioRecentHistory.record(null, station(1), 100))
        val global = checkNotNull(
            RadioRecentHistory.recordGlobal(
                RadioRecentHistory.recordGlobal(null, globalStation(1), 200),
                globalStation(2),
                300,
            )
        )
        val removed = RadioRecentHistory.removeGlobal(global, globalStation(1).stationUuid)
        assertEquals(listOf(globalStation(2).stationUuid), globalIds(removed))
        assertEquals(domestic, RadioRecentHistory.removeGlobal(domestic, station(1).stationUuid))
        assertEquals(listOf(station(1).stationUuid), ids(domestic))
    }

    private fun ids(encoded: String?) = RadioRecentHistory.restore(encoded).map { it.station.stationUuid }

    private fun globalIds(encoded: String?) = RadioRecentHistory.restoreGlobal(encoded).map { it.station.stationUuid }

    private fun station(id: Int) = RadioStation("wyfm:$id", "电台 $id", requiresStreamLookup = true)

    private fun globalStation(id: Int) = RadioStation(
        stationUuid = String.format("960e57c5-0601-11e8-ae97-%012d", id),
        name = "Global $id",
        requiresStreamLookup = true,
        lastCheckOk = 1,
    )
}

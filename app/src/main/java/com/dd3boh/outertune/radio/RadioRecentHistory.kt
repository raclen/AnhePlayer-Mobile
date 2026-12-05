package com.dd3boh.outertune.radio

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal object RadioRecentHistory {
    private const val MAX_ENTRIES = 20
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class Entry(val station: RadioStation, val playedAt: Long)

    fun restore(encoded: String?): List<Entry> = try {
        if (encoded.isNullOrBlank()) emptyList() else json.decodeFromString<List<Entry>>(encoded)
            .filter { DomesticRadioCatalog.isStationId(it.station.stationUuid) && it.playedAt > 0 }
            .map { it.copy(station = DomesticRadioCatalog.snapshot(it.station)) }
            .sortedByDescending(Entry::playedAt).distinctBy { it.station.stationUuid }.take(MAX_ENTRIES)
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    fun record(encoded: String?, station: RadioStation, playedAt: Long): String? {
        if (!DomesticRadioCatalog.isStationId(station.stationUuid)) return encoded
        val snapshot = DomesticRadioCatalog.snapshot(station)
        val entries = (listOf(Entry(snapshot, playedAt)) + restore(encoded)).sortedByDescending(Entry::playedAt)
            .distinctBy { it.station.stationUuid }.take(MAX_ENTRIES)
        return json.encodeToString(entries)
    }
}

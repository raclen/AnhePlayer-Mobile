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
            .mapNotNull { entry ->
                val station = snapshot(entry.station) ?: return@mapNotNull null
                if (entry.playedAt > 0) entry.copy(station = station) else null
            }
            .distinctBy { it.station.stationUuid }.take(MAX_ENTRIES)
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    fun record(encoded: String?, station: RadioStation, playedAt: Long): String? {
        if (playedAt <= 0) return encoded
        if (!DomesticRadioCatalog.isStationId(station.stationUuid) && !DomesticRadioCatalog.canPlay(station)) return encoded
        val snapshot = snapshot(station) ?: return encoded
        // 按实际起播顺序置顶，不用墙上时钟重新排序，避免校时后刚听的电台被旧记录压住。
        val entries = (listOf(Entry(snapshot, playedAt)) + restore(encoded).filterNot {
            it.station.stationUuid == snapshot.stationUuid
        }).take(MAX_ENTRIES)
        return json.encodeToString(entries)
    }

    fun resolveForPlayback(station: RadioStation, favorites: List<RadioStation>): RadioStation? {
        if (DomesticRadioCatalog.isStationId(station.stationUuid)) return station
        // 旧收藏没有可重新解析的目录 ID，只读取收藏中已有的地址，不把地址复制进历史。
        return favorites.firstOrNull { it.stationUuid == station.stationUuid && DomesticRadioCatalog.canPlay(it) }
    }

    private fun snapshot(station: RadioStation): RadioStation? = when {
        DomesticRadioCatalog.isStationId(station.stationUuid) -> DomesticRadioCatalog.snapshot(station)
        station.stationUuid.isRadioStationUuid() -> RadioStation(station.stationUuid, station.displayTitle.take(160))
        else -> null
    }
}

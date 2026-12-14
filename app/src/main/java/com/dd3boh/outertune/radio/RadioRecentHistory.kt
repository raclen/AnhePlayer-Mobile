package com.dd3boh.outertune.radio

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal object RadioRecentHistory {
    internal const val MAX_ENTRIES = 10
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

    fun restoreGlobal(encoded: String?): List<Entry> = try {
        if (encoded.isNullOrBlank()) emptyList() else json.decodeFromString<List<Entry>>(encoded)
            .mapNotNull { entry ->
                val station = snapshotGlobal(entry.station) ?: return@mapNotNull null
                if (entry.playedAt > 0) entry.copy(station = station) else null
            }
            .distinctBy { it.station.stationUuid }.take(MAX_ENTRIES)
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    fun recordGlobal(encoded: String?, station: RadioStation, playedAt: Long): String? {
        if (playedAt <= 0 || !RadioBrowserClient.canPlayGlobal(station)) return encoded
        val snapshot = snapshotGlobal(station) ?: return encoded
        val entries = (listOf(Entry(snapshot, playedAt)) + restoreGlobal(encoded).filterNot {
            it.station.stationUuid == snapshot.stationUuid
        }).take(MAX_ENTRIES)
        return json.encodeToString(entries)
    }

    fun remove(encoded: String?, stationUuid: String): String? =
        removeEntry(restore(encoded), encoded, stationUuid)

    fun removeGlobal(encoded: String?, stationUuid: String): String? =
        removeEntry(restoreGlobal(encoded), encoded, stationUuid)

    fun resolveGlobalForPlayback(station: RadioStation, favorites: List<RadioStation>): RadioStation? {
        if (!station.stationUuid.isRadioStationUuid()) return null
        val matchedFavorite = favorites.firstOrNull {
            it.stationUuid == station.stationUuid && RadioBrowserClient.canPlayGlobal(it)
        }
        return matchedFavorite ?: station.copy(requiresStreamLookup = true, lastCheckOk = 1)
    }

    private fun removeEntry(entries: List<Entry>, encoded: String?, stationUuid: String): String? {
        val remaining = entries.filterNot { it.station.stationUuid == stationUuid }
        return when {
            remaining.size == entries.size -> encoded
            remaining.isEmpty() -> null
            // 只删除目标记录，其余记录的展示快照与播放时间保持不变。
            else -> json.encodeToString(remaining)
        }
    }

    private fun snapshot(station: RadioStation): RadioStation? = when {
        DomesticRadioCatalog.isStationId(station.stationUuid) -> DomesticRadioCatalog.snapshot(station)
        station.stationUuid.isRadioStationUuid() -> RadioStation(station.stationUuid, station.displayTitle.take(160))
        else -> null
    }

    private fun snapshotGlobal(station: RadioStation): RadioStation? =
        if (!station.stationUuid.isRadioStationUuid()) null
        else RadioStation(
            stationUuid = station.stationUuid,
            name = station.displayTitle.take(160),
            tags = station.tags?.take(512),
            country = station.country?.take(48),
            countryCode = station.countryCode?.take(2),
            language = station.language?.take(60),
            codec = station.codec?.take(20),
            bitrate = station.bitrate.coerceIn(0, 10_000),
            requiresStreamLookup = true,
        )
}

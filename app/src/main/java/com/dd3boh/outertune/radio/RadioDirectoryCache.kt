package com.dd3boh.outertune.radio

import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal class RadioDirectoryCache(
    private val read: () -> ByteArray?,
    private val write: (ByteArray) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class Result(val page: RadioStationPage, val cachedAt: Long? = null)

    @Serializable
    private data class Snapshot(
        val key: String,
        val savedAt: Long,
        val stations: List<DirectoryStation>,
        val nextOffset: Int,
        val hasMore: Boolean,
    ) {
        fun matchesPage(offset: Int, limit: Int): Boolean =
            nextOffset >= offset && nextOffset - offset <= limit &&
                (!hasMore || nextOffset - offset == limit) && stations.size <= nextOffset - offset

        fun toResult() = Result(RadioStationPage(stations.map(DirectoryStation::toStation), nextOffset, hasMore), savedAt)
    }

    /** 只序列化目录展示字段，不共用包含 URL 的播放、收藏模型。 */
    @Serializable
    private data class DirectoryStation(
        val uuid: String,
        val name: String,
        val country: String?,
        val countryCode: String?,
        val language: String?,
        val tags: String?,
        val codec: String?,
        val bitrate: Int,
        val state: String? = null,
    ) {
        constructor(station: RadioStation) : this(
            station.stationUuid, station.displayTitle.take(160), station.country?.take(48),
            station.countryCode?.take(2), station.language?.take(60), station.tags?.take(512),
            station.codec?.take(20), station.bitrate.coerceIn(0, 10_000), station.state?.take(64),
        )

        fun toStation() = RadioStation(
            stationUuid = uuid, name = name, country = country, countryCode = countryCode,
            language = language, tags = tags, codec = codec, bitrate = bitrate,
            requiresStreamLookup = true, state = state,
        )
    }

    suspend fun load(
        key: String,
        offset: Int,
        limit: Int,
        force: Boolean = false,
        onCached: (Result) -> Unit = {},
        normalizeStations: (List<RadioStation>) -> List<RadioStation> = { it },
        fetch: suspend () -> RadioStationPage,
    ): Result {
        val cached = withContext(Dispatchers.IO) {
            diskMutex.withLock {
                readSnapshots(clock()).firstOrNull { it.key == key && it.matchesPage(offset, limit) }
            }
        }
        if (cached != null) {
            val age = clock() - cached.savedAt
            if (age in 0..RETENTION_MS) {
                val cachedResult = cached.toResult()
                val result = cachedResult.copy(
                    page = cachedResult.page.copy(stations = normalizeStations(cachedResult.page.stations)),
                )
                if (!force && age < FRESHNESS_MS) return result
                onCached(result)
            }
        }

        val fetched = fetch()
        val page = fetched.copy(stations = normalizeStations(fetched.stations))
        withContext(Dispatchers.IO) {
            diskMutex.withLock { update(key, page) }
        }
        return Result(page)
    }

    private fun readSnapshots(now: Long): List<Snapshot> = try {
        val bytes = read()
        if (bytes == null || bytes.size > MAX_BYTES) emptyList()
        else Json.decodeFromString<List<Snapshot>>(bytes.decodeToString())
            .take(MAX_ENTRIES)
            .filter { snapshot ->
                now - snapshot.savedAt in 0..RETENTION_MS && snapshot.key.matches(keyPattern) &&
                    snapshot.stations.all { isDirectoryStationId(it.uuid) } &&
                    snapshot.stations.distinctBy { it.uuid }.size == snapshot.stations.size
            }
    } catch (_: IOException) {
        emptyList()
    } catch (_: IllegalArgumentException) {
        emptyList()
    } catch (_: SecurityException) {
        emptyList()
    }

    private fun update(key: String, page: RadioStationPage) {
        val now = clock()
        val snapshots = readSnapshots(now)
        if (!page.canCache && snapshots.none { it.key == key }) return
        val current = if (page.canCache) {
            Snapshot(key, now, page.stations.filter { isDirectoryStationId(it.stationUuid) }
                .map(::DirectoryStation), page.nextOffset, page.hasMore)
        } else null
        val retained = (listOfNotNull(current) + snapshots.filterNot { it.key == key })
            .sortedByDescending(Snapshot::savedAt)
            .take(MAX_ENTRIES)
        var remaining = MAX_BYTES - 2
        val encoded = buildList {
            for (snapshot in retained) {
                val entry = Json.encodeToString(snapshot)
                val size = entry.encodeToByteArray().size + if (isEmpty()) 0 else 1
                if (size > remaining) continue
                remaining -= size
                add(entry)
            }
        }
        try {
            write(encoded.joinToString(",", "[", "]").encodeToByteArray())
        } catch (_: IOException) {
            // 缓存写入失败不影响本次在线结果。
        } catch (_: SecurityException) {
            // 存储不可访问时仍可联网浏览。
        }
    }

    companion object {
        const val FRESHNESS_MS = 15 * 60 * 1000L
        const val RETENTION_MS = 7 * 24 * 60 * 60 * 1000L
        private const val MAX_ENTRIES = 24
        private const val MAX_BYTES = 4 * 1024 * 1024
        private val diskMutex = Mutex()
        private val keyPattern = Regex("[0-9a-f]{64}")

        private fun isDirectoryStationId(id: String) = DomesticRadioCatalog.isStationId(id) || id.isRadioStationUuid()

        fun key(url: HttpUrl): String = MessageDigest.getInstance("SHA-256")
            .digest("${url.encodedPath}?${url.encodedQuery.orEmpty()}".encodeToByteArray())
            .joinToString("") { "%02x".format(it) }

        fun inDirectory(directory: File): RadioDirectoryCache {
            val file = AtomicFile(File(directory, "radio-directory-v1.json"))
            return RadioDirectoryCache(
                read = { file.openRead().use { if (it.channel.size() <= MAX_BYTES) it.readBytes() else null } },
                write = { bytes ->
                    val output = file.startWrite()
                    try {
                        output.write(bytes)
                        file.finishWrite(output)
                    } catch (e: Exception) {
                        file.failWrite(output)
                        throw e
                    }
                },
            )
        }
    }
}

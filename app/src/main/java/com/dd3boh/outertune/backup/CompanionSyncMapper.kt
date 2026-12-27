package com.dd3boh.outertune.backup

import com.dd3boh.outertune.radio.RadioStation
import com.dd3boh.outertune.source.lx.LxSourceSelection
import com.dd3boh.outertune.source.playlist.FavoriteOnlinePlaylist
import com.dd3boh.outertune.source.playlist.OnlinePlaylistFavorites
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URI
import java.text.Normalizer
import java.util.Locale

internal enum class CompanionSection(val wireName: String) {
    DOMESTIC_RADIO("domesticRadio"),
    ONLINE_PLAYLISTS("onlinePlaylists"),
    LX_SOURCES("lxSources"),
}

internal data class SyncEntry(
    val key: String,
    val fingerprint: String,
    val value: JsonObject,
)

internal data class ParsedSection(
    val entries: List<SyncEntry>,
    // 当前版本不认识或无法校验的条目原样保留，不参与合并和本机导入。
    val passthrough: List<JsonObject>,
)

internal data class LxPayload(
    val key: String,
    val name: String,
    val script: String,
    val version: String?,
    val url: String?,
    val addedAt: Long,
)

internal data class MergeOutcome(
    val entries: List<SyncEntry>,
    val conflicts: Int,
)

/**
 * WebDAV 扩展同步文件的纯逻辑。歌单仍使用原备份文件，这里只承载 Android 与桌面端
 * 都能增量合并的分区。格式变更必须同时更新两端实现和共用样例。
 */
internal object CompanionSyncMapper {
    const val MAX_DOCUMENT_BYTES = 16 * 1024 * 1024
    const val MAX_RADIO_ITEMS = 500
    const val MAX_ONLINE_PLAYLIST_ITEMS = 500
    const val MAX_LX_SOURCE_ITEMS = 20
    const val MAX_LX_SCRIPT_CHARS = 2 * 1024 * 1024

    private const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true }

    fun emptyDocument(): CompanionDocument = CompanionDocument(
        buildJsonObject {
            put("version", VERSION)
            put("updatedAt", System.currentTimeMillis())
            put("sections", buildJsonObject {})
        },
    )

    fun merge(
        local: List<SyncEntry>,
        remote: List<SyncEntry>,
        base: Map<String, String>?,
    ): MergeOutcome {
        val localByKey = local.associateBy(SyncEntry::key)
        val remoteByKey = remote.associateBy(SyncEntry::key)
        val keys = buildSet {
            addAll(localByKey.keys)
            addAll(remoteByKey.keys)
            addAll(base?.keys.orEmpty())
        }
        var conflicts = 0
        val merged = mutableListOf<SyncEntry>()
        for (key in keys) {
            val localEntry = localByKey[key]
            val remoteEntry = remoteByKey[key]
            val baseFingerprint = base?.get(key)
            val localFingerprint = localEntry?.fingerprint
            val remoteFingerprint = remoteEntry?.fingerprint

            if (baseFingerprint == null) {
                when {
                    localEntry != null && remoteEntry != null -> {
                        if (localFingerprint == remoteFingerprint) {
                            merged += localEntry
                        } else {
                            merged += localEntry
                            conflicts++
                        }
                    }
                    localEntry != null -> merged += localEntry
                    remoteEntry != null -> merged += remoteEntry
                }
                continue
            }

            val localChanged = localFingerprint != baseFingerprint
            val remoteChanged = remoteFingerprint != baseFingerprint
            when {
                !localChanged && !remoteChanged -> if (localEntry != null) merged += localEntry
                localChanged && !remoteChanged -> if (localEntry != null) merged += localEntry
                !localChanged && remoteChanged -> if (remoteEntry != null) merged += remoteEntry
                localFingerprint == remoteFingerprint -> if (localEntry != null) merged += localEntry
                else -> {
                    // 两边改成不同内容，或一边删除一边修改：保留仍存在的内容，不静默丢失。
                    val kept = localEntry ?: remoteEntry
                    if (kept != null) merged += kept
                    conflicts++
                }
            }
        }
        return MergeOutcome(merged.sortedBy(SyncEntry::key), conflicts)
    }

    fun radioRecord(station: RadioStation): JsonObject? {
        val id = station.stationUuid.trim()
        if (id.isEmpty()) return null
        val name = station.displayTitle.trim().take(160).ifBlank { id }
        val country = station.countryCode?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 }
            ?: station.country?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 }
            ?: "CN"
        return buildJsonObject {
            put("id", id)
            put("name", name)
            put("country", country)
        }
    }

    fun parseRadio(items: List<JsonObject>, isSupported: (String) -> Boolean): ParsedSection {
        val entries = mutableListOf<SyncEntry>()
        val passthrough = mutableListOf<JsonObject>()
        for (item in items) {
            val entry = sanitizeRadio(item, isSupported)
            if (entry == null) passthrough += item else entries += entry
        }
        return ParsedSection(entries.distinctBy(SyncEntry::key), passthrough)
    }

    private fun sanitizeRadio(item: JsonObject, isSupported: (String) -> Boolean): SyncEntry? {
        val id = item.string("id")?.trim()?.takeIf(String::isNotBlank) ?: return null
        if (!isSupported(id)) return null
        val name = item.string("name")?.trim()?.take(160)?.takeIf(String::isNotBlank) ?: return null
        val country = item.string("country")?.trim()?.uppercase(Locale.ROOT)
            ?.takeIf { it.length == 2 } ?: "CN"
        val clean = buildJsonObject {
            put("id", id)
            put("name", name)
            put("country", country)
        }
        return SyncEntry(id, stableHash("$id\u0000$name\u0000$country"), clean)
    }

    fun radioStation(entry: SyncEntry): RadioStation? {
        val item = entry.value
        val id = item.string("id")?.trim()?.takeIf(String::isNotBlank) ?: return null
        val name = item.string("name")?.trim()?.take(160)?.takeIf(String::isNotBlank) ?: return null
        val country = item.string("country")?.trim()?.uppercase(Locale.ROOT)
            ?.takeIf { it.length == 2 } ?: "CN"
        // 只重建目录展示字段，播放地址由当前版本目录重新解析。
        return RadioStation(
            stationUuid = id,
            name = name,
            country = country,
            countryCode = country,
            requiresStreamLookup = true,
        )
    }

    fun playlistRecord(item: FavoriteOnlinePlaylist): JsonObject? {
        val clean = OnlinePlaylistFavorites.sanitize(item) ?: return null
        return buildJsonObject {
            put("sourceId", clean.sourceId)
            put("playlistId", clean.playlistId)
            put("name", clean.name)
            clean.coverUrl?.let { put("coverUrl", it) }
            put("subtitle", clean.subtitle)
            clean.songCount?.let { put("songCount", it) }
            put("bookmarkedAt", clean.bookmarkedAt)
        }
    }

    fun parseOnlinePlaylists(items: List<JsonObject>): ParsedSection {
        val entries = mutableListOf<SyncEntry>()
        val passthrough = mutableListOf<JsonObject>()
        for (item in items) {
            val parsed = FavoriteOnlinePlaylist(
                sourceId = item.string("sourceId").orEmpty(),
                playlistId = item.string("playlistId").orEmpty(),
                name = item.string("name").orEmpty(),
                coverUrl = item.string("coverUrl"),
                subtitle = item.string("subtitle").orEmpty(),
                songCount = item.primitive("songCount")?.intOrNull,
                bookmarkedAt = item.primitive("bookmarkedAt")?.longOrNull ?: 0L,
            )
            val clean = OnlinePlaylistFavorites.sanitize(parsed)
            if (clean == null) {
                passthrough += item
                continue
            }
            val record = playlistRecord(clean) ?: continue
            val key = OnlinePlaylistFavorites.favoriteKey(clean.sourceId, clean.playlistId)
            val fingerprint = stableHash(
                listOf(
                    clean.sourceId,
                    clean.playlistId,
                    clean.name,
                    clean.coverUrl.orEmpty(),
                    clean.subtitle,
                    clean.songCount?.toString().orEmpty(),
                    clean.bookmarkedAt.toString(),
                ).joinToString("\u0000"),
            )
            entries += SyncEntry(key, fingerprint, record)
        }
        return ParsedSection(entries.distinctBy(SyncEntry::key), passthrough)
    }

    fun onlinePlaylist(entry: SyncEntry): FavoriteOnlinePlaylist? =
        parseOnlinePlaylists(listOf(entry.value)).entries.firstOrNull()?.let { parsed ->
            val item = entry.value
            OnlinePlaylistFavorites.sanitize(
                FavoriteOnlinePlaylist(
                    sourceId = item.string("sourceId").orEmpty(),
                    playlistId = item.string("playlistId").orEmpty(),
                    name = item.string("name").orEmpty(),
                    coverUrl = item.string("coverUrl"),
                    subtitle = item.string("subtitle").orEmpty(),
                    songCount = item.primitive("songCount")?.intOrNull,
                    bookmarkedAt = item.primitive("bookmarkedAt")?.longOrNull ?: 0L,
                ),
            )
        }

    fun lxRecord(
        name: String,
        script: String,
        version: String?,
        url: String?,
        addedAt: Long,
    ): JsonObject? {
        val cleanName = name.trim().take(200).takeIf(String::isNotBlank) ?: return null
        if (script.isBlank() || script.length > MAX_LX_SCRIPT_CHARS) return null
        val cleanVersion = version?.trim()?.take(100)?.takeIf(String::isNotBlank)
        val cleanUrl = cleanUpdateUrl(url)
        return buildJsonObject {
            put("name", cleanName)
            put("script", script)
            cleanVersion?.let { put("version", it) }
            cleanUrl?.let { put("url", it) }
            put("addedAt", addedAt.coerceAtLeast(0L))
        }
    }

    fun parseLxSources(items: List<JsonObject>): ParsedSection {
        val entries = mutableListOf<SyncEntry>()
        val passthrough = mutableListOf<JsonObject>()
        for (item in items) {
            val name = item.string("name")?.trim()?.take(200)?.takeIf(String::isNotBlank)
            val script = item.string("script")
            if (name == null || script.isNullOrEmpty() || script.length > MAX_LX_SCRIPT_CHARS) {
                passthrough += item
                continue
            }
            val version = item.string("version")?.trim()?.take(100)?.takeIf(String::isNotBlank)
            val url = cleanUpdateUrl(item.string("url"))
            val addedAt = (item.primitive("addedAt")?.longOrNull ?: 0L).coerceAtLeast(0L)
            val record = lxRecord(name, script, version, url, addedAt) ?: run {
                passthrough += item
                null
            } ?: continue
            val key = lxIdentityKey(name, version, url, script)
            val fingerprint = lxFingerprint(script)
            entries += SyncEntry(key, fingerprint, record)
        }
        return ParsedSection(entries.distinctBy(SyncEntry::key), passthrough)
    }

    fun lxIdentityKey(name: String, version: String?, url: String?, script: String): String {
        val baseName = normalizeText(LxSourceSelection.baseSourceName(name, version.orEmpty()))
        if (baseName.isNotEmpty() && baseName != "自定义音源") return "name:${stableHash(baseName)}"
        val cleanUrl = cleanUpdateUrl(url)
        if (cleanUrl != null) return "url:${stableHash(cleanUrl)}"
        return "hash:${stableHash(script)}"
    }

    // 只按脚本内容判断变化：名称、版本和更新地址随脚本导出，但桌面端无法单独改写，
    // 不把纯展示字段记入基线，避免两端反复把同一脚本判成冲突。
    fun lxFingerprint(script: String): String = stableHash(script)

    fun lxPayload(entry: SyncEntry): LxPayload? {
        val parsed = parseLxSources(listOf(entry.value)).entries.firstOrNull() ?: return null
        val item = entry.value
        val name = item.string("name")?.trim()?.take(200) ?: return null
        val script = item.string("script") ?: return null
        return LxPayload(
            key = parsed.key,
            name = name,
            script = script,
            version = item.string("version")?.trim()?.take(100)?.takeIf(String::isNotBlank),
            url = cleanUpdateUrl(item.string("url")),
            addedAt = (item.primitive("addedAt")?.longOrNull ?: 0L).coerceAtLeast(0L),
        )
    }

    private fun cleanUpdateUrl(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= 2048 } ?: return null
        return value.takeIf {
            runCatching {
                val uri = URI(it)
                val scheme = uri.scheme?.lowercase(Locale.ROOT)
                // 仅接受无凭据的 HTTPS 更新地址，避免把明文链接或账号信息写入同步数据。
                scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null
            }.getOrDefault(false)
        }
    }

    private fun normalizeText(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ROOT)

    fun stableHash(raw: String): String = PlaylistBackupMapper.hashText(raw)

    fun entriesToItems(entries: List<SyncEntry>, passthrough: List<JsonObject> = emptyList()): List<JsonObject> =
        entries.map(SyncEntry::value) + passthrough

    private fun JsonObject.primitive(name: String): JsonPrimitive? = this[name] as? JsonPrimitive

    private fun JsonObject.string(name: String): String? =
        primitive(name)?.takeIf { it.isString }?.contentOrNull
}

/**
 * 仅负责更新本客户端拥有的分区，根节点与其它分区保持原样。这样关闭某类同步、
 * 或另一端写入本端还不认识的数据时，都不会被本端重写。
 */
internal class CompanionDocument internal constructor(
    private val root: JsonObject,
) {
    val sections: JsonObject
        get() = root["sections"]?.jsonObject ?: JsonObject(emptyMap())

    fun sectionItems(section: CompanionSection): List<JsonObject>? {
        val sectionObject = sections[section.wireName] ?: return null
        if (sectionObject !is JsonObject) throw IllegalArgumentException("同步文件分区格式无效")
        val items = sectionObject["items"] ?: return emptyList()
        if (items !is JsonArray) throw IllegalArgumentException("同步文件分区格式无效")
        return items.map { it as? JsonObject ?: throw IllegalArgumentException("同步文件条目格式无效") }
    }

    fun withSections(replacements: Map<CompanionSection, List<JsonObject>>): CompanionDocument {
        if (replacements.isEmpty()) return this
        val nextSections = buildJsonObject {
            sections.forEach { (name, value) -> if (replacements.keys.none { it.wireName == name }) put(name, value) }
            replacements.forEach { (section, items) ->
                put(
                    section.wireName,
                    buildJsonObject {
                        put("items", JsonArray(items))
                    },
                )
            }
        }
        val nextRoot = JsonObject(
            root.toMutableMap().apply {
                put("version", JsonPrimitive(1))
                put("updatedAt", JsonPrimitive(System.currentTimeMillis()))
                put("sections", nextSections)
            },
        )
        return CompanionDocument(nextRoot)
    }

    fun encode(): String {
        val encoded = Json.encodeToString(JsonObject.serializer(), root)
        require(encoded.toByteArray(Charsets.UTF_8).size <= CompanionSyncMapper.MAX_DOCUMENT_BYTES) {
            "同步数据超过大小限制，请减少洛雪音源数量"
        }
        return encoded
    }

    companion object {
        fun parse(raw: String): CompanionDocument? {
            if (raw.isBlank()) return null
            require(raw.toByteArray(Charsets.UTF_8).size <= CompanionSyncMapper.MAX_DOCUMENT_BYTES) {
                "远程同步数据超过大小限制"
            }
            val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                ?: throw IllegalArgumentException("同步数据文件格式无效")
            val version = (root["version"] as? JsonPrimitive)?.intOrNull
                ?: throw IllegalArgumentException("同步数据文件格式无效")
            if (version > 1) throw IllegalStateException("同步数据来自更新版本，请先升级应用")
            if (version != 1) throw IllegalArgumentException("同步数据文件格式无效")
            root["sections"]?.let {
                if (it !is JsonObject) throw IllegalArgumentException("同步数据文件格式无效")
            }
            return CompanionDocument(root)
        }
    }
}

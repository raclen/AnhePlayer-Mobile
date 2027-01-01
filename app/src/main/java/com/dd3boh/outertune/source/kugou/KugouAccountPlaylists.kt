package com.dd3boh.outertune.source.kugou

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.security.MessageDigest

data class KugouAccountPlaylist(
    val listId: String,
    /** 曲目内容所属的全局歌单 ID：收藏歌单为原作者歌单，自建歌单与 [ownGlobalId] 相同。 */
    val globalId: String,
    /** 本行回显的全局歌单 ID（本人账号内的副本）；收藏歌单的副本通常没有曲目。 */
    val ownGlobalId: String = "",
    val creatorId: String,
    val title: String,
    val coverUrl: String?,
    val songCount: Long?,
    val isDefault: Boolean,
    val isCollected: Boolean = false,
)

data class KugouAccountPage<T>(
    val items: List<T>,
    val rawCount: Int,
    val total: Long?,
    val fingerprint: String,
)

// 分页只认原始行数，过滤专辑与列表去重不会提前结束，也不影响下一页页码。
data class KugouAccountPagination(
    val page: Int = 0,
    val rawCount: Long = 0,
    val hasMore: Boolean = true,
    private val fingerprints: Set<String> = emptySet(),
) {
    fun requireNextPage(): Int {
        check(hasMore) { "歌单已加载完" }
        check(page < MAX_PAGES) { "达到安全加载上限，尚未完整加载，请分批浏览" }
        return page + 1
    }

    fun advance(result: KugouAccountPage<*>): KugouAccountPagination {
        requireNextPage()
        check(result.rawCount in 0..KugouAccountPlaylistProtocol.PAGE_SIZE) { "酷狗歌单分页数量异常，请刷新后重试" }
        check(result.rawCount == 0 || result.fingerprint !in fingerprints) { "酷狗分页未前进，请刷新后重试" }
        val consumed = rawCount + result.rawCount
        // 上游总数可能滞后或包含已失效曲目；短页与空页直接结束分页，满页时结合总数判断是否继续。
        val more = result.rawCount == KugouAccountPlaylistProtocol.PAGE_SIZE &&
            (result.total == null || result.total == 0L || consumed < result.total)
        return copy(page = page + 1, rawCount = consumed, hasMore = more,
            fingerprints = fingerprints + result.fingerprint)
    }

    companion object { const val MAX_PAGES = 200 }
}

internal object KugouAccountPlaylistProtocol {
    const val PAGE_SIZE = 30
    const val ROUTER = "cloudlist.service.kugou.com"
    const val LIST_PATH = "/v8/get_all_list"
    const val SONGS_PATH = "/v4/get_list_all_file"
    const val COLLECTED_SONGS_PATH = "/pubsongs/v2/get_other_list_file_nofilt"
    const val DETAIL_PATH = "/v3/get_list_info"
    const val DETAIL_ROUTER = "pubsongs.kugou.com"
    val accountQuery = mapOf("plat" to "1")
    private val listRowKeys = arrayOf("info", "lists", "list", "data", "Lists")
    private val songRowKeys = arrayOf("songs", "info", "list", "lists", "data", "song_list", "songlist")

    fun listBody(session: KugouSession, page: Int): JsonObject {
        require(page in 1..KugouAccountPagination.MAX_PAGES && session.loggedIn)
        return buildJsonObject {
            put("userid", session.userId); put("token", session.token)
            // total_ver 是客户端同步基线，0 才是全量；不能沿用其他客户端的历史版本号。
            put("total_ver", 0); put("type", 2); put("page", page); put("pagesize", PAGE_SIZE)
        }
    }

    fun songsBody(session: KugouSession, listId: String, page: Int): JsonObject {
        require(page in 1..KugouAccountPagination.MAX_PAGES && session.loggedIn && listId.isNotBlank())
        return buildJsonObject {
            put("listid", listId); put("userid", session.userId); put("token", session.token)
            put("area_code", 1); put("show_relate_goods", 0); put("allplatform", 1)
            put("show_cover", 1); put("type", 0); put("page", page); put("pagesize", PAGE_SIZE)
        }
    }

    fun collectedSongsQuery(globalId: String, page: Int): Map<String, String> {
        require(page in 1..KugouAccountPagination.MAX_PAGES && globalId.isNotBlank())
        return mapOf(
            "area_code" to "1",
            "begin_idx" to ((page - 1) * PAGE_SIZE).toString(),
            "plat" to "1",
            "type" to "1",
            "mode" to "1",
            "personal_switch" to "1",
            "extend_fields" to "abtags,hot_cmt,popularization",
            "pagesize" to PAGE_SIZE.toString(),
            "global_collection_id" to globalId,
        )
    }

    /** 歌单详情（批量）请求体：按 global_collection_id 查询，返回每张歌单的曲目总数。 */
    fun detailBody(session: KugouSession, globalIds: List<String>): JsonObject {
        require(globalIds.isNotEmpty() && globalIds.size <= PAGE_SIZE && globalIds.all { it.isNotBlank() } && session.loggedIn)
        return buildJsonObject {
            put("data", buildJsonArray {
                globalIds.forEach { globalId ->
                    add(buildJsonObject {
                        put("global_collection_id", globalId)
                        put("userid", 0)
                        put("specialid", 0)
                    })
                }
            })
            put("userid", session.userId)
            put("token", session.token)
        }
    }

    /** 歌单详情返回的曲目总数，按 global_collection_id 映射；缺失或损坏的行忽略，不影响列表本身。 */
    fun detailCounts(body: JsonObject): Map<String, Long> {
        if (body.number("status") != 1L) invalid()
        val root = body["data"] ?: return emptyMap()
        val rows: List<JsonObject> = when (root) {
            is JsonArray -> root.map { it as? JsonObject ?: invalid() }
            is JsonObject -> listRowKeys.firstNotNullOfOrNull { root[it] as? JsonArray }?.map { it as? JsonObject ?: invalid() }
                ?: listOf(root)
            else -> invalid()
        }
        return buildMap {
            rows.forEach { row ->
                val gid = row.text("global_collection_id", "list_create_gid", "gid").takeIf(String::isNotBlank) ?: return@forEach
                val count = songCountOf(row) ?: return@forEach
                if (count > 0L) put(gid, count)
            }
        }
    }

    // 各计数字段分别读取后取最大值：单个字段为 0 或缺失不能覆盖其他字段给出的真实数量。
    // audio_total 是 kugou_sdk 歌单详情里 count 的别名。
    private fun songCountOf(row: JsonObject): Long? = listOf("songcount", "song_count", "count", "m_count", "audio_total")
        .mapNotNull { row.number(it) }
        .maxOrNull()
        ?.takeIf { it >= 0 }

    fun playlists(body: JsonObject, userId: String): KugouAccountPage<KugouAccountPlaylist> {
        val data = data(body, *listRowKeys)
        // 部分账号响应不回显 userid；请求已使用当前会话凭据，只有明确回显其他账号时才拒绝。
        listOfNotNull(body["data"] as? JsonObject, data as? JsonObject).forEach { container ->
            container.text("userid", "user_id", "uid")
                .takeIf(String::isNotBlank)?.let { if (it != userId) invalid() }
        }
        val rows = rows(data, *listRowKeys)
        val items = rows.mapNotNull { row ->
            // 明确的收藏专辑不作为歌单；缺少 GID 本身不能证明是专辑（默认歌单也可能没有 GID）。
            val authors = row["authors"]
            if ((authors != null && authors != JsonNull) || (row.number("musiclib_id") ?: 0) > 0) return@mapNotNull null
            val id = row.text("listid", "list_id", "id").takeIf(String::isNotBlank) ?: invalid()
            val title = row.text("name", "list_name", "specialname").takeIf(String::isNotBlank) ?: invalid()
            val creatorId = row.text("list_create_userid", "create_userid", "userid")
            val createListId = row.text("list_create_listid", "create_listid", "from_listid")
            val listType = row.number("type", "list_type")
            // 收藏歌单在本人账号里只是指向原作者歌单的副本，自身 gid 取不到曲目；
            // 必须优先用 list_create_gid，自建歌单两者相同，缺失时再回退本行 gid。
            val ownGid = row.text("global_collection_id", "globalCollectionId", "gid")
            val createGid = row.text("list_create_gid", "create_gid")
            val isCollected = listType == 1L ||
                (creatorId.isNotBlank() && creatorId != "0" && creatorId != userId) ||
                (createListId.isNotBlank() && createListId != "0" && createListId != id) ||
                // 两个 gid 同时存在却不一致，说明本行是他人歌单的副本。
                (ownGid.isNotBlank() && createGid.isNotBlank() && createGid != ownGid)
            KugouAccountPlaylist(
                listId = id,
                globalId = if (isCollected) createGid.ifBlank { ownGid } else ownGid.ifBlank { createGid },
                ownGlobalId = ownGid,
                creatorId = creatorId, title = title,
                coverUrl = row.text("pic", "sizable_cover", "flexible_cover", "cover", "imgurl").replace("{size}", "480")
                    .replace("http://", "https://").takeIf { it.startsWith("https://") },
                // 收藏歌单的 count 只统计本人副本、常为 0，真实数量可能在 songcount / m_count 等其他字段；
                // 逐字段取最大值，全部缺失时保持未知（随后由歌单详情接口补全）。
                songCount = songCountOf(row),
                isDefault = (row.number("is_def") ?: 0) > 0,
                isCollected = isCollected,
            )
        }.distinctBy { it.listId }
        return page(items, rows, total(data, "list_count", "listCount", "count"),
            rows.map { it.text("listid", "list_id", "id") })
    }

    fun songs(body: JsonObject): KugouAccountTrackPage {
        val data = data(body, *songRowKeys)
        val total = total(data, "count", "total", "total_count")
            ?: (data as? JsonObject)?.get("list_info")?.let { total(it, "count", "total", "total_count") }
        val rows = songRows(data, total)
        // 空对象视为损坏响应；有业务字段但缺少有效音频 hash 的失效/本地占位条目安全跳过，避免炸掉整页。
        if (rows.any { it.isEmpty() }) invalid()
        val songs = rows.mapNotNull { row ->
            val song = KugouParser.song(row) ?: return@mapNotNull null
            // 位置属于歌单中的这一次出现，不写入歌曲元数据；同一首歌可有多个位置。
            KugouAccountTrack(song, row.text("sort").trim().toLongOrNull()?.takeIf { it >= 0 })
        }
        return page(songs, rows, total,
            rows.mapIndexed { index, row -> "${row.text("fileid")}:${row.text("sort")}:${KugouParser.songHash(row) ?: "row-$index"}" })
    }

    private fun data(body: JsonObject, vararg rowKeys: String): JsonElement {
        if (body.number("status") != 1L) invalid()
        val root = body["data"] ?: invalid()
        fun hasRows(value: JsonElement): Boolean = value is JsonArray ||
            (value as? JsonObject)?.any { (key, child) -> key in rowKeys && child is JsonArray } == true
        if (hasRows(root)) return root
        val nested = (root as? JsonObject)?.get("data")
        if (nested != null && (hasRows(nested) || (nested is JsonObject && nested.containsKey("count")))) return nested
        return root
    }
    private fun rows(data: JsonElement, vararg keys: String): List<JsonObject> {
        val values = when (data) {
            is JsonArray -> data
            is JsonObject -> keys.firstNotNullOfOrNull { data[it] as? JsonArray } ?: invalid()
            else -> invalid()
        }
        return values.map { it as? JsonObject ?: invalid() }
    }
    private fun songRows(data: JsonElement, total: Long?): List<JsonObject> {
        if (data == JsonNull) return emptyList()
        if (data is JsonArray) return data.map { it as? JsonObject ?: invalid() }
        if (data !is JsonObject) invalid()
        songRowKeys.firstNotNullOfOrNull { data[it] as? JsonArray }?.let { array ->
            return array.map { it as? JsonObject ?: invalid() }
        }
        // 非 null、非数组的同名字段说明数据结构异常；空歌单常见返回 count=0 且数组缺失或为 null。
        val hasMalformedField = songRowKeys.any { key ->
            val value = data[key]
            value != null && value != JsonNull
        }
        if (hasMalformedField || (total != null && total > 0L)) invalid()
        return emptyList()
    }
    private fun total(data: JsonElement, vararg keys: String): Long? {
        val container = data as? JsonObject ?: return null
        val value = keys.firstNotNullOfOrNull { container[it]?.takeUnless { it == JsonNull } } ?: return null
        // 缺失总数可以按页长推断；明确返回的损坏总数不能静默当成缺失。
        return (value as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { it >= 0 } ?: invalid()
    }
    private fun <T> page(items: List<T>, rows: List<JsonObject>, total: Long?, ids: List<String>): KugouAccountPage<T> {
        if (rows.size > PAGE_SIZE) invalid()
        return KugouAccountPage(items, rows.size, total, fingerprint(ids))
    }
    private fun fingerprint(ids: List<String>): String = MessageDigest.getInstance("SHA-256")
        .digest(ids.joinToString("\u0000").toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun invalid(): Nothing = throw IOException("酷狗账号歌单响应结构异常，请稍后重试")
}

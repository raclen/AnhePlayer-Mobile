package com.dd3boh.outertune.source.kugou

import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.security.MessageDigest

data class KugouAccountPlaylist(
    val listId: String,
    val globalId: String,
    val creatorId: String,
    val title: String,
    val coverUrl: String?,
    val songCount: Long?,
    val isDefault: Boolean,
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
        check(result.total == null || result.total >= result.rawCount) { "酷狗歌单总数异常，请刷新后重试" }
        check(result.rawCount == 0 || result.fingerprint !in fingerprints) { "酷狗分页未前进，请刷新后重试" }
        val consumed = rawCount + result.rawCount
        // 新版接口有时省略总数；满页继续请求，短页或空页结束。
        val more = result.total?.let { consumed < it } ?: (result.rawCount == KugouAccountPlaylistProtocol.PAGE_SIZE)
        check(!more || result.rawCount == KugouAccountPlaylistProtocol.PAGE_SIZE) { "酷狗歌单分页不完整，请重试" }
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
    val accountQuery = mapOf("plat" to "1")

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

    fun playlists(body: JsonObject, userId: String): KugouAccountPage<KugouAccountPlaylist> {
        val data = data(body, "info", "lists", "list", "data", "Lists")
        // 部分账号响应不回显 userid；请求已使用当前会话凭据，只有明确回显其他账号时才拒绝。
        listOfNotNull(body["data"] as? JsonObject, data as? JsonObject).forEach { container ->
            container.text("userid", "user_id", "uid")
                .takeIf(String::isNotBlank)?.let { if (it != userId) invalid() }
        }
        val rows = rows(data, "info", "lists", "list", "data", "Lists")
        val items = rows.mapNotNull { row ->
            // 明确的收藏专辑不作为歌单；缺少 GID 本身不能证明是专辑（默认歌单也可能没有 GID）。
            val authors = row["authors"]
            if ((authors != null && authors != JsonNull) || (row.number("musiclib_id") ?: 0) > 0) return@mapNotNull null
            val id = row.text("listid", "list_id", "id").takeIf(String::isNotBlank) ?: invalid()
            val title = row.text("name", "list_name", "specialname").takeIf(String::isNotBlank) ?: invalid()
            KugouAccountPlaylist(
                listId = id, globalId = row.text("global_collection_id", "globalCollectionId", "gid", "list_create_gid"),
                creatorId = row.text("list_create_userid", "create_userid", "userid"), title = title,
                coverUrl = row.text("pic", "sizable_cover", "flexible_cover", "cover", "imgurl").replace("{size}", "480")
                    .replace("http://", "https://").takeIf { it.startsWith("https://") },
                songCount = row.number("count", "m_count")?.takeIf { it >= 0 },
                isDefault = (row.number("is_def") ?: 0) > 0,
            )
        }.distinctBy { it.listId }
        return page(items, rows, total(data, "list_count", "listCount", "count"),
            rows.map { it.text("listid", "list_id", "id") })
    }

    fun songs(body: JsonObject): KugouAccountPage<MediaMetadata> {
        val data = data(body, "songs", "info", "list", "lists", "data")
        // kugou_sdk 0.2.9 PlaylistTracks::from_value 的明确数组别名。
        // 只兼容字段名；不照搬其缺字段返回空数组的 soft 行为。
        val rows = rows(data, "songs", "info", "list", "lists", "data")
        // 逐条转换，不按歌曲 ID 去重；损坏的非空页不能伪装成空歌单或悄悄漏掉条目。
        val songs = rows.map { KugouParser.song(it) ?: invalid() }
        return page(songs, rows, total(data, "count"),
            rows.mapIndexed { index, row -> "${row.text("fileid")}:${songs[index].id}" })
    }

    private fun data(body: JsonObject, vararg rowKeys: String): JsonElement {
        if (body.number("status") != 1L) invalid()
        val root = body["data"] ?: invalid()
        fun hasRows(value: JsonElement): Boolean = value is JsonArray ||
            (value as? JsonObject)?.any { (key, child) -> key in rowKeys && child is JsonArray } == true
        if (hasRows(root)) return root
        val nested = (root as? JsonObject)?.get("data")
        return nested?.takeIf(::hasRows) ?: root
    }
    private fun rows(data: JsonElement, vararg keys: String): List<JsonObject> {
        val values = when (data) {
            is JsonArray -> data
            is JsonObject -> keys.firstNotNullOfOrNull { data[it] as? JsonArray } ?: invalid()
            else -> invalid()
        }
        return values.map { it as? JsonObject ?: invalid() }
    }
    private fun total(data: JsonElement, vararg keys: String): Long? {
        val container = data as? JsonObject ?: return null
        val value = keys.firstNotNullOfOrNull { container[it]?.takeUnless { it == JsonNull } } ?: return null
        // 缺失总数可以按页长推断；明确返回的损坏总数不能静默当成缺失。
        return (value as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { it >= 0 } ?: invalid()
    }
    private fun <T> page(items: List<T>, rows: List<JsonObject>, total: Long?, ids: List<String>): KugouAccountPage<T> {
        if (rows.size > PAGE_SIZE || (total != null && total < rows.size)) invalid()
        return KugouAccountPage(items, rows.size, total, fingerprint(ids))
    }
    private fun fingerprint(ids: List<String>): String = MessageDigest.getInstance("SHA-256")
        .digest(ids.joinToString("\u0000").toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun invalid(): Nothing = throw IOException("酷狗账号歌单响应结构异常，请稍后重试")
}

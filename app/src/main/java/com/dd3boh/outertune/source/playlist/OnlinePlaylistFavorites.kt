package com.dd3boh.outertune.source.playlist

import com.dd3boh.outertune.source.lx.LxPlaylistClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 收藏的公开在线歌单条目快照。
 * 只保存公开歌单的目录展示与路由信息，不保存任何账号凭据或曲目明细。
 */
@Serializable
data class FavoriteOnlinePlaylist(
    val sourceId: String,
    val playlistId: String,
    val name: String,
    val coverUrl: String? = null,
    val subtitle: String = "",
    val songCount: Int? = null,
    val bookmarkedAt: Long = System.currentTimeMillis(),
) {
    val key: String get() = OnlinePlaylistFavorites.favoriteKey(sourceId, playlistId)

    val source: LxSearchSource?
        get() = LxSearchSource.entries.firstOrNull { it.sourceId == sourceId }
}

/**
 * 公开在线歌单收藏存储辅助类，负责序列化、校验、去重及增删改。
 */
internal object OnlinePlaylistFavorites {
    private val json = Json { ignoreUnknownKeys = true }

    fun favoriteKey(sourceId: String, playlistId: String): String =
        "${sourceId.trim()}:${playlistId.trim()}"

    fun restore(encoded: String?): List<FavoriteOnlinePlaylist> {
        val raw = decode(encoded)
        if (raw.isEmpty()) return emptyList()
        return raw.mapNotNull(::sanitize)
            .sortedByDescending { it.bookmarkedAt }
            .distinctBy { it.key }
    }

    fun isFavorite(encoded: String?, sourceId: String, playlistId: String): Boolean {
        val key = favoriteKey(sourceId, playlistId)
        return restore(encoded).any { it.key == key }
    }

    fun toggle(encoded: String?, target: FavoriteOnlinePlaylist): Pair<String, Boolean> {
        val clean = sanitize(target) ?: return (encoded.orEmpty() to false)
        val current = restore(encoded)
        val exists = current.any { it.key == clean.key }
        val next = if (exists) {
            current.filterNot { it.key == clean.key }
        } else {
            listOf(clean) + current.filterNot { it.key == clean.key }
        }
        return json.encodeToString(next) to !exists
    }

    fun remove(encoded: String?, sourceId: String, playlistId: String): String {
        val key = favoriteKey(sourceId, playlistId)
        val next = restore(encoded).filterNot { it.key == key }
        return json.encodeToString(next)
    }

    fun upsert(encoded: String?, target: FavoriteOnlinePlaylist): String {
        val clean = sanitize(target) ?: return encoded.orEmpty()
        val current = restore(encoded).filterNot { it.key == clean.key }
        val next = (listOf(clean) + current)
            .sortedByDescending { it.bookmarkedAt }
        return json.encodeToString(next)
    }

    /**
     * 当已收藏歌单在详情页补齐封面或完整曲目总数时同步更新快照；若无变化则返回 null 避免多余写盘。
     */
    fun updateMetadataIfChanged(
        encoded: String?,
        sourceId: String,
        playlistId: String,
        coverUrl: String? = null,
        songCount: Int? = null,
    ): String? {
        val current = restore(encoded)
        val key = favoriteKey(sourceId, playlistId)
        val index = current.indexOfFirst { it.key == key }
        if (index < 0) return null
        val old = current[index]
        val nextCover = old.coverUrl ?: sanitizeCoverUrl(coverUrl)
        val nextCount = songCount?.takeIf { it > 0 } ?: old.songCount
        if (nextCover == old.coverUrl && nextCount == old.songCount) return null
        val updated = current.toMutableList().apply {
            this[index] = old.copy(coverUrl = nextCover, songCount = nextCount)
        }
        return json.encodeToString(updated)
    }

    fun replace(encoded: String?, items: List<FavoriteOnlinePlaylist>): String {
        val next = items.mapNotNull(::sanitize)
            .sortedByDescending { it.bookmarkedAt }
            .distinctBy { it.key }
        return json.encodeToString(next)
    }

    internal fun sanitize(item: FavoriteOnlinePlaylist): FavoriteOnlinePlaylist? {
        val source = LxSearchSource.entries.firstOrNull { it.sourceId == item.sourceId.trim() }
            ?: return null
        if (!LxPlaylistClient.supports(source)) return null
        val cleanId = item.playlistId.trim()
        val cleanName = item.name.trim()
        if (cleanId.isBlank() || cleanName.isBlank()) return null
        return FavoriteOnlinePlaylist(
            sourceId = source.sourceId,
            playlistId = cleanId,
            name = cleanName,
            coverUrl = sanitizeCoverUrl(item.coverUrl),
            subtitle = item.subtitle.trim().take(120),
            songCount = item.songCount?.takeIf { it > 0 },
            bookmarkedAt = item.bookmarkedAt.coerceAtLeast(0L),
        )
    }

    private fun sanitizeCoverUrl(url: String?): String? =
        url?.trim()?.takeIf { it.startsWith("https://") && it.length <= 2048 }

    private fun decode(encoded: String?): List<FavoriteOnlinePlaylist> = try {
        if (encoded.isNullOrBlank()) emptyList()
        else json.decodeFromString<List<FavoriteOnlinePlaylist>>(encoded)
    } catch (_: IllegalArgumentException) {
        emptyList()
    }
}

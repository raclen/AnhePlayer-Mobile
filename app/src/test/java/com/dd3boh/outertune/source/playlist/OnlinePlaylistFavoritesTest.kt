package com.dd3boh.outertune.source.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 公开在线歌单收藏序列化、去重与元数据更新测试，不涉及 UI。 */
class OnlinePlaylistFavoritesTest {
    @Test
    fun toggleAddsAndRemovesFavoritePlaylist() {
        val item = FavoriteOnlinePlaylist(
            sourceId = "wy",
            playlistId = "123456",
            name = "华语精选",
            coverUrl = "https://example.com/cover.jpg",
            subtitle = "创建者：云音乐",
            songCount = 40,
            bookmarkedAt = 100L,
        )

        val (encoded, added) = OnlinePlaylistFavorites.toggle(null, item)
        assertTrue(added)
        assertTrue(OnlinePlaylistFavorites.isFavorite(encoded, "wy", "123456"))

        val restored = OnlinePlaylistFavorites.restore(encoded)
        assertEquals(listOf(item), restored)

        val (removedEncoded, stillAdded) = OnlinePlaylistFavorites.toggle(encoded, item)
        assertFalse(stillAdded)
        assertFalse(OnlinePlaylistFavorites.isFavorite(removedEncoded, "wy", "123456"))
        assertTrue(OnlinePlaylistFavorites.restore(removedEncoded).isEmpty())
    }

    @Test
    fun restoreFiltersInvalidEntriesAndSortsByBookmarkedAtDesc() {
        val older = FavoriteOnlinePlaylist("tx", "111", "旧收藏", bookmarkedAt = 10L)
        val newer = FavoriteOnlinePlaylist("kg", "222", "新收藏", bookmarkedAt = 20L)
        val unsupported = FavoriteOnlinePlaylist("qs", "333", "不支持的平台", bookmarkedAt = 30L)
        val blankId = FavoriteOnlinePlaylist("kw", "   ", "空ID", bookmarkedAt = 40L)
        val blankName = FavoriteOnlinePlaylist("kw", "444", "", bookmarkedAt = 50L)

        var encoded: String? = null
        encoded = OnlinePlaylistFavorites.upsert(encoded, older)
        encoded = OnlinePlaylistFavorites.upsert(encoded, newer)
        // 手动拼接未校验项验证 restore 兜底过滤
        val dirtyJson = encoded.dropLast(1) + """,""" +
            """{"sourceId":"${unsupported.sourceId}","playlistId":"${unsupported.playlistId}","name":"${unsupported.name}","bookmarkedAt":30},""" +
            """{"sourceId":"${blankId.sourceId}","playlistId":"${blankId.playlistId}","name":"${blankId.name}","bookmarkedAt":40},""" +
            """{"sourceId":"${blankName.sourceId}","playlistId":"${blankName.playlistId}","name":"${blankName.name}","bookmarkedAt":50}]"""

        val restored = OnlinePlaylistFavorites.restore(dirtyJson)
        assertEquals(listOf("kg:222", "tx:111"), restored.map { it.key })
    }

    @Test
    fun restoreHandlesCorruptJsonAndSanitizesCoverAndSubtitle() {
        assertTrue(OnlinePlaylistFavorites.restore("{not-valid-json").isEmpty())

        val longSubtitle = "a".repeat(200)
        val (encoded, added) = OnlinePlaylistFavorites.toggle(
            null,
            FavoriteOnlinePlaylist(
                sourceId = "kw",
                playlistId = "999",
                name = " 歌单名 ",
                coverUrl = "http://insecure.example.com/a.jpg",
                subtitle = longSubtitle,
                songCount = 0,
                bookmarkedAt = 50L,
            ),
        )
        assertTrue(added)
        val item = OnlinePlaylistFavorites.restore(encoded).single()
        assertEquals("歌单名", item.name)
        assertNull(item.coverUrl)
        assertEquals(120, item.subtitle.length)
        assertNull(item.songCount)
    }

    @Test
    fun removeAndUpsertSupportUndoWorkflow() {
        val first = FavoriteOnlinePlaylist("wy", "10", "歌单A", bookmarkedAt = 100L)
        val second = FavoriteOnlinePlaylist("tx", "20", "歌单B", bookmarkedAt = 200L)
        val encoded = OnlinePlaylistFavorites.upsert(OnlinePlaylistFavorites.upsert(null, first), second)

        val afterRemove = OnlinePlaylistFavorites.remove(encoded, "wy", "10")
        assertEquals(listOf("tx:20"), OnlinePlaylistFavorites.restore(afterRemove).map { it.key })

        val afterRestore = OnlinePlaylistFavorites.upsert(afterRemove, first)
        assertEquals(listOf("tx:20", "wy:10"), OnlinePlaylistFavorites.restore(afterRestore).map { it.key })
    }

    @Test
    fun updateMetadataIfChangedOnlyUpdatesWhenMissingCoverOrNewCount() {
        val initial = FavoriteOnlinePlaylist(
            sourceId = "wy",
            playlistId = "777",
            name = "待补全歌单",
            coverUrl = null,
            songCount = null,
            bookmarkedAt = 100L,
        )
        val (encoded, _) = OnlinePlaylistFavorites.toggle(null, initial)

        // 没有新信息时不返回更新
        assertNull(OnlinePlaylistFavorites.updateMetadataIfChanged(encoded, "wy", "777", null, null))

        // 补齐封面与曲目数
        val updated = OnlinePlaylistFavorites.updateMetadataIfChanged(
            encoded = encoded,
            sourceId = "wy",
            playlistId = "777",
            coverUrl = "https://example.com/new.jpg",
            songCount = 35,
        )
        assertNotNull(updated)
        val item = OnlinePlaylistFavorites.restore(updated).single()
        assertEquals("https://example.com/new.jpg", item.coverUrl)
        assertEquals(35, item.songCount)

        // 相同信息再次调用不重复写盘
        assertNull(
            OnlinePlaylistFavorites.updateMetadataIfChanged(
                encoded = updated,
                sourceId = "wy",
                playlistId = "777",
                coverUrl = "https://example.com/other.jpg",
                songCount = 35,
            )
        )
    }
}

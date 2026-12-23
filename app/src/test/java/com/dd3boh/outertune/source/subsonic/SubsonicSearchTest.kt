package com.dd3boh.outertune.source.subsonic

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.SearchArtist
import com.dd3boh.outertune.source.SearchPlatform
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 验证音乐服务器多台聚合与平台能力声明，不访问真实服务器。 */
class SubsonicSearchTest {
    private fun server(id: String) = SubsonicServerAccount(
        id = id,
        name = id,
        baseUrl = "https://music.invalid",
        username = "test",
        secret = "fixture",
    )

    private fun song(id: String) = MediaMetadata(
        id = id,
        title = id,
        artists = emptyList(),
        duration = 180,
        thumbnailUrl = null,
        genre = null,
        source = "subsonic:test",
        sourceId = id,
    )

    @Test
    fun `aggregate isolates server failures and deduplicates by identity`() = runBlocking {
        val servers = listOf(server("a"), server("b"))
        val page = SubsonicSearch.aggregate(servers, "晴天", 1, { it.id }) { account, _, _, _ ->
            if (account.id == "a") throw IllegalStateException("broken")
            List(15) { index -> song("subsonic:b:$index") }
        }
        assertEquals(15, page.items.size)
        assertTrue(page.hasMore)

        val failure = runCatching {
            SubsonicSearch.aggregate<MediaMetadata>(servers, "晴天", 1, { it.id }) { _, _, _, _ ->
                throw IllegalStateException("broken")
            }
        }.exceptionOrNull()
        assertEquals(SubsonicSearch.SEARCH_FAILED_MESSAGE, failure?.message)
    }

    @Test
    fun `aggregate stops paging when no server returned a full page`() = runBlocking {
        val page = SubsonicSearch.aggregate(listOf(server("a")), "晴天", 1, { it.id }) { _, _, _, _ ->
            listOf(song("subsonic:a:1"))
        }
        assertFalse(page.hasMore)
    }

    @Test
    fun `music server supports playlists artists and favorites while public platforms differ`() {
        val serverPlatform = SearchPlatform.musicServer(server("a"))
        assertTrue(serverPlatform.supportsPlaylists)
        assertTrue(serverPlatform.supportsArtists)
        assertTrue(serverPlatform.supportsFavorites)
        assertFalse(SearchPlatform.KUGOU.supportsFavorites)
        assertTrue(SearchPlatform.KUGOU.supportsArtists)
        assertFalse(SearchPlatform.QISHUI.supportsPlaylists)
        assertTrue(SearchPlatform.QISHUI.supportsArtists)
    }

    @Test
    fun `artist search maps subsonic artist with artwork reference and route`() {
        val artist = SearchArtist(
            id = "subsonic:a:ar-1",
            name = "周杰伦",
            thumbnailUrl = SubsonicArtwork.reference("a", "ar-1"),
            routeSource = "subsonic:a",
            artistId = "ar-1",
            albumCount = 3,
        )
        assertEquals("ar-1", SubsonicArtwork.parse(artist.thumbnailUrl!!)?.coverId)
        assertEquals("subsonic:a", artist.routeSource)
    }

    @Test
    fun `search page cache reuses fresh results skips failures and honors invalidation`() = runBlocking {
        var now = 1_000L
        val cache = SubsonicSearchPageCache(nowMillis = { now })
        var loads = 0

        val first = cache.getOrLoad(listOf("a"), SubsonicSearchKind.SONGS, "晴天", 1) {
            loads++
            SubsonicSearchPage(listOf(song("subsonic:a:1")), hasMore = false)
        }
        val cached = cache.getOrLoad(listOf("a"), SubsonicSearchKind.SONGS, "晴天", 1) {
            loads++
            SubsonicSearchPage(listOf(song("subsonic:a:2")), hasMore = false)
        }
        assertEquals(1, loads)
        assertEquals(first, cached)

        // 失败请求不写入缓存
        val error = runCatching {
            cache.getOrLoad<MediaMetadata>(listOf("a"), SubsonicSearchKind.FAVORITES, "晴天", 1) {
                throw IllegalStateException("offline")
            }
        }.exceptionOrNull()
        assertEquals("offline", error?.message)

        val fav = cache.getOrLoad(listOf("a"), SubsonicSearchKind.FAVORITES, "晴天", 1) {
            loads++
            SubsonicSearchPage(listOf(song("subsonic:a:fav")), hasMore = false)
        }
        assertEquals(2, loads)
        assertEquals("subsonic:a:fav", fav.items.single().id)

        // 失效收藏缓存不影响歌曲缓存
        cache.invalidateFavorites("a")
        cache.getOrLoad<MediaMetadata>(listOf("a"), SubsonicSearchKind.SONGS, "晴天", 1) {
            loads++
            SubsonicSearchPage(emptyList(), hasMore = false)
        }
        assertEquals(2, loads)
        cache.getOrLoad(listOf("a"), SubsonicSearchKind.FAVORITES, "晴天", 1) {
            loads++
            SubsonicSearchPage(listOf(song("subsonic:a:fav-2")), hasMore = false)
        }
        assertEquals(3, loads)

        // 过期后重新加载
        now += 300_001L
        cache.getOrLoad(listOf("a"), SubsonicSearchKind.SONGS, "晴天", 1) {
            loads++
            SubsonicSearchPage(listOf(song("subsonic:a:fresh")), hasMore = false)
        }
        assertEquals(4, loads)

        // 服务器配置变更时清空对应服务器缓存
        cache.invalidateServer("a")
        cache.getOrLoad(listOf("a"), SubsonicSearchKind.SONGS, "晴天", 1) {
            loads++
            SubsonicSearchPage(listOf(song("subsonic:a:reloaded")), hasMore = false)
        }
        assertEquals(5, loads)
    }

    @Test
    fun `cover art size buckets scale list thumbnails without requesting raw originals`() {
        assertEquals(300, SubsonicArtworkFetcher.resolveCoverArtSizePx(168, 168))
        assertEquals(300, SubsonicArtworkFetcher.resolveCoverArtSizePx(224, 224))
        assertEquals(600, SubsonicArtworkFetcher.resolveCoverArtSizePx(480, 480))
        assertEquals(600, SubsonicArtworkFetcher.resolveCoverArtSizePx(null, null))
        assertEquals(1000, SubsonicArtworkFetcher.resolveCoverArtSizePx(1080, 1080))

        val client = SubsonicClient(server("a"))
        assertEquals(
            listOf("id" to "al-1", "size" to "300"),
            client.coverArtParams("al-1", 300),
        )
        assertEquals(
            listOf("id" to "al-1"),
            client.coverArtParams("al-1", null),
        )
    }
}

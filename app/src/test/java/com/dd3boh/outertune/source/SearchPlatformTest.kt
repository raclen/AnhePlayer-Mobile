package com.dd3boh.outertune.source

import com.dd3boh.outertune.source.subsonic.SubsonicServerAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPlatformTest {
    @Test
    fun `configured server names appear after public platforms with one platform per server`() {
        val servers = listOf(
            server("home", "家中 NAS"),
            server("studio", "工作室"),
        )

        val platforms = SearchPlatform.entries(servers)

        assertEquals(
            listOf("酷狗", "网易云", "QQ 音乐", "酷我", "汽水"),
            platforms.take(5).map { it.displayName },
        )
        assertEquals(SearchPlatform.KUGOU, platforms.first())
        assertEquals(listOf("家中 NAS", "工作室"), platforms.drop(5).map { it.displayName })
        assertEquals(listOf("music_server:home", "music_server:studio"), platforms.drop(5).map { it.platformId })
    }

    @Test
    fun `legacy music server selection resolves to the first configured server`() {
        val platform = SearchPlatform.fromId("music_server", listOf(server("home", "家中 NAS")))

        assertEquals("家中 NAS", platform?.displayName)
        assertEquals("home", platform?.subsonicServerId)
    }

    @Test
    fun `search route source takes precedence over remembered source`() {
        assertEquals(SearchPlatform.NETEASE, SearchPlatform.resolveInitial("wy", "kg"))
    }

    @Test
    fun `remembered search source is used when route source is absent`() {
        assertEquals(SearchPlatform.NETEASE, SearchPlatform.resolveInitial(null, "wy"))
    }

    @Test
    fun `search source falls back to first platform when saved values are unavailable`() {
        assertEquals(SearchPlatform.KUGOU, SearchPlatform.resolveInitial("removed", "also-removed"))
    }

    @Test
    fun `unconfigured servers do not add a search platform`() {
        val platforms = SearchPlatform.entries(emptyList())

        assertEquals(
            listOf("酷狗", "网易云", "QQ 音乐", "酷我", "汽水"),
            platforms.map { it.displayName },
        )
        assertTrue(platforms.none { it.isMusicServer })
        assertNull(SearchPlatform.fromId("music_server", emptyList()))
        assertNull(SearchPlatform.fromId("music_server:removed", listOf(server("home", "家中 NAS"))))
    }

    @Test
    fun `search types support route parsing and per-platform capabilities`() {
        assertEquals(com.dd3boh.outertune.viewmodels.OnlineSearchType.SONGS, com.dd3boh.outertune.viewmodels.OnlineSearchType.fromRoute(null))
        assertEquals(com.dd3boh.outertune.viewmodels.OnlineSearchType.PLAYLISTS, com.dd3boh.outertune.viewmodels.OnlineSearchType.fromRoute("playlists"))
        assertEquals(com.dd3boh.outertune.viewmodels.OnlineSearchType.ARTISTS, com.dd3boh.outertune.viewmodels.OnlineSearchType.fromRoute("artists"))
        assertEquals(com.dd3boh.outertune.viewmodels.OnlineSearchType.FAVORITES, com.dd3boh.outertune.viewmodels.OnlineSearchType.fromRoute("favorites"))
        assertTrue(SearchPlatform.musicServer(server("home", "家中 NAS")).supportsPlaylists)
        assertTrue(SearchPlatform.musicServer(server("home", "家中 NAS")).supportsFavorites)
    }

    private fun server(id: String, name: String) = SubsonicServerAccount(
        id = id,
        name = name,
        baseUrl = "https://music.invalid",
        username = "test",
        secret = "fixture",
    )
}

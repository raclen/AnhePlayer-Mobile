package com.dd3boh.outertune.source

import com.dd3boh.outertune.source.subsonic.SubsonicServerAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPlatformTest {
    @Test
    fun `configured server names appear first with one platform per server`() {
        val servers = listOf(
            server("home", "家中 NAS"),
            server("studio", "工作室"),
        )

        val platforms = SearchPlatform.entries(servers)

        assertEquals(listOf("家中 NAS", "工作室"), platforms.take(2).map { it.displayName })
        assertEquals(listOf("music_server:home", "music_server:studio"), platforms.take(2).map { it.platformId })
        assertEquals(SearchPlatform.KUGOU, platforms[2])
    }

    @Test
    fun `legacy music server selection resolves to the first configured server`() {
        val platform = SearchPlatform.fromId("music_server", listOf(server("home", "家中 NAS")))

        assertEquals("家中 NAS", platform?.displayName)
        assertEquals("home", platform?.subsonicServerId)
    }

    @Test
    fun `unconfigured server entry remains available`() {
        val platform = SearchPlatform.entries(emptyList()).first()

        assertEquals("音乐服务器", platform.displayName)
        assertTrue(platform.isMusicServer)
    }

    private fun server(id: String, name: String) = SubsonicServerAccount(
        id = id,
        name = name,
        baseUrl = "https://music.invalid",
        username = "test",
        secret = "fixture",
    )
}

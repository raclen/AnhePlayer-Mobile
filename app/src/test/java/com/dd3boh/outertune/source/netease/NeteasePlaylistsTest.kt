package com.dd3boh.outertune.source.netease

import com.dd3boh.outertune.source.lx.LxSearchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class NeteasePlaylistsTest {
    @Test
    fun accountRowsAreParsedAndExtraLikedPlaylistDoesNotSkipAnOffset() {
        val otherRows = (2..51).joinToString(",") { """{"id":$it,"name":"歌单 $it"}""" }
        val page = NeteasePlaylists.userPage(
            """{"code":200,"more":true,"playlist":[{"id":1,"name":"我喜欢的音乐","coverImgUrl":"http://cover.example/p.jpg","trackCount":8},$otherRows]}""",
            offset = 0,
        )
        assertEquals(51, page.items.size)
        assertEquals(50, page.nextOffset)
        assertEquals("1", page.items.first().id)
        assertEquals(LxSearchSource.NETEASE, page.items.first().source)
        assertEquals("https://cover.example/p.jpg", page.items.first().thumbnailUrl)
        assertNull(NeteasePlaylists.userPage("""{"code":200,"more":false,"playlist":[]}""", 50).nextOffset)
    }

    @Test
    fun songBatchPreservesOrderRepeatedSongsAndLargeIds() {
        val id = "9907199254740993"
        val detail = NeteasePlaylists.trackIds(
            """{"code":200,"playlist":{"id":81,"name":"示例歌单","trackCount":3,"trackIds":[{"id":$id},{"id":3},{"id":$id}]}}""", "81",
        )
        val page = NeteasePlaylists.songs(
            """{"code":200,"songs":[{"id":3,"name":"第二首"},{"id":$id,"name":"第一首"}]}""", detail.ids, hasMore = true,
        )
        assertEquals("示例歌单", detail.title)
        assertEquals(listOf("wy_$id", "wy_3", "wy_$id"), page.items.map { it.id })
        assertTrue(page.hasMore)
    }

    @Test
    fun missingDataIsNotAnEmptyPlaylistAndOnlyExplicitRejectionExpiresLogin() {
        assertThrows(IOException::class.java) { NeteasePlaylists.userPage("""{"code":200,"more":true,"playlist":[]}""", 0) }
        assertThrows(IOException::class.java) {
            NeteasePlaylists.trackIds("""{"code":200,"playlist":{"id":81,"trackCount":2,"trackIds":[{"id":3}]}}""", "81")
        }
        assertThrows(IOException::class.java) { NeteasePlaylists.songs("""{"code":200,"songs":[]}""", listOf("3"), false) }
        assertThrows(NeteaseLoginExpired::class.java) { NeteasePlaylists.userPage("""{"code":301}""", 0) }
    }
}

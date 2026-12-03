package com.dd3boh.outertune.source.playlist

import com.dd3boh.outertune.source.lx.LxPlaylistHttpResponse
import com.dd3boh.outertune.source.lx.lxJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class QqPlaylistImportTest {
    @Test
    fun readsAllPagesInOrderAndKeepsOnlyPlaybackIdentifiers() = runBlocking {
        val link = "https://i2.y.qq.com/n3/other/pages/details/playlist.html?id=$ID"
        assertEquals(PlaylistPlatform.QQ, PlaylistImporter.detectPlatform(link))
        assertEquals(ID.toString(), PlaylistImporter.parsePlaylistId(link, PlaylistPlatform.QQ))
        val offsets = mutableListOf<Int>()
        val result = QqPlaylistImport.load(ID.toString()) { id, offset, size ->
            assertEquals(ID, id)
            assertEquals(200, size)
            offsets += offset
            when (offset) {
                0 -> page("$first,null,$first", total = 4, more = 1)
                3 -> page("""{"id":22,"mid":"SongB","title":"歌曲二"}""", total = 4, more = 0)
                else -> error("错误的原始偏移量")
            }
        }
        assertEquals(listOf(0, 3), offsets)
        assertEquals("测试歌单", result.title)
        assertEquals(1, result.skipped)
        assertEquals(listOf("tx_SongA", "tx_SongA", "tx_SongB"), result.songs.map { it.id })
        assertEquals("SongA", result.songs.first().sourceId)
        assertEquals("tx", result.songs.first().source)
        val sourceData = checkNotNull(result.songs.first().sourceData)
        val payload = lxJson.parseToJsonElement(sourceData).jsonObject
        assertEquals("SongA", payload.getValue("songmid").jsonPrimitive.content)
        assertEquals("21", payload.getValue("songId").jsonPrimitive.content)
        assertEquals("MediaA", payload.getValue("strMediaMid").jsonPrimitive.content)
        val meta = payload.getValue("meta").jsonObject
        assertEquals("21", meta.getValue("id").jsonPrimitive.content)
        assertEquals("AlbumA", meta.getValue("albumMid").jsonPrimitive.content)
        assertFalse(sourceData.contains("not-persisted"))
    }

    @Test
    fun distinguishesEmptyAndInaccessibleFromAbnormalOrIncompleteResponses() = runBlocking {
        assertError("没有可导入的歌曲") { _, _, _ -> page("", total = 0, more = 0) }
        assertError("不可读取") { _, _, _ ->
            LxPlaylistHttpResponse(200, """{"code":0,"req_0":{"code":0,"data":{"code":-100006}}}""")
        }
        assertError("接口响应异常") { _, _, _ -> LxPlaylistHttpResponse(200, "not-json") }
        assertError("接口响应异常") { _, _, _ -> LxPlaylistHttpResponse(503, "") }
        assertError("接口响应异常") { _, _, _ -> page(first, total = 1, more = 0, id = ID + 1) }
        assertError("曲目不完整") { _, offset, _ ->
            if (offset == 0) page(first, total = 2, more = 1) else page("", total = 2, more = 1)
        }
    }

    @Test
    fun doesNotTurnCancellationIntoNetworkError() = runBlocking {
        val result = runCatching { QqPlaylistImport.load(ID.toString()) { _, _, _ -> throw CancellationException() } }
        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    private suspend fun assertError(message: String, fetch: suspend (Long, Int, Int) -> LxPlaylistHttpResponse) {
        val error = runCatching { QqPlaylistImport.load(ID.toString(), fetch) }.exceptionOrNull()
        assertTrue("期望 $message，实际 ${error?.message}", error is IOException && error.message.orEmpty().contains(message))
    }

    private fun page(rows: String, total: Int, more: Int, id: Long = ID) = LxPlaylistHttpResponse(200, """
        {"code":0,"req_0":{"code":0,"data":{"code":0,"subcode":0,
            "dirinfo":{"id":$id,"title":"测试歌单"},"total_song_num":$total,"hasmore":$more,"songlist":[$rows]}}}
    """.trimIndent())

    private companion object {
        const val ID = 12_345_678_901L
        const val first = """{"id":21,"mid":"SongA","title":"歌曲一","interval":91,
            "singer":[{"name":"歌手"}],"album":{"id":7,"mid":"AlbumA","name":"专辑"},
            "file":{"media_mid":"MediaA"},"url":"https://fixture.invalid/not-persisted"}"""
    }
}

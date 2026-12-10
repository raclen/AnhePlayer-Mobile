package com.dd3boh.outertune.source.qq

import com.dd3boh.outertune.source.lx.toMediaMetadata
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class QqAccountResponsesTest {
    @Test
    fun verifiedAccountMustMatchTheWebSessionAndBusinessCode() {
        val data = QqAccountResponses.musicuData(json("""{"code":0,"req_0":{"code":0,"data":{"creator":{"uin":"o00054321","nick":"示例","headpic":"//cover.example/p.jpg"}}}}"""))
        assertEquals(QqProfile("54321", "示例", "https://cover.example/p.jpg"), QqAccountResponses.profile(data, "54321"))
        assertThrows(IOException::class.java) { QqAccountResponses.profile(data, "54322") }
        assertThrows(QqLoginExpired::class.java) {
            QqAccountResponses.musicuData(json("""{"code":0,"req_0":{"code":1000,"data":{"tracks":[]}}}"""))
        }
        assertThrows(IOException::class.java) { QqAccountResponses.musicuData(json("""{"code":0,"req_0":{"code":500003}}""")) }
    }

    @Test
    fun createdAndCollectedUseTheirOwnRowsAndUpstreamOffsets() {
        val created = QqAccountResponses.playlists(json("""{"totoal":33,"disslist":[{"tid":"7123","diss_name":"自建","song_cnt":5},{"tid":"7123","diss_name":"重复"}]}"""), false, 30, "自己")
        assertEquals(listOf("7123"), created.items.map { it.id })
        assertEquals("自己", created.items.single().creator)
        assertEquals(32, created.nextOffset)
        val collected = QqAccountResponses.playlists(json("""{"totaldiss":1,"cdlist":[{"dissid":1123,"dissname":"收藏","creator":{"name":"创作者"}}]}"""), true, 0, "自己")
        assertEquals("创作者", collected.items.single().creator)
        assertNull(collected.nextOffset)
        assertThrows(IOException::class.java) { QqAccountResponses.playlists(json("""{"v_playlist":[]}"""), true, 0, "自己") }
    }

    @Test
    fun privateTracksPreservePlayableMetadataWithoutCredentialsOrDedupingSavedRows() {
        val track = """{"id":123,"mid":"001AbCdefG1234","name":"试听样例","file":{"media_mid":"001AbCdefG1234","size_128mp3":100},"album":{"mid":"002AbCdefG1234"},"qqmusic_key":"not-to-retain"}"""
        val data = json("""{"code":0,"dirinfo":{"id":1123,"title":"我的歌单"},"hasmore":1,"songlist":[$track,$track]}""")
        val result = QqAccountResponses.playlistSongs(data, "1123", 0)
        assertEquals("我的歌单", result.title)
        assertEquals(listOf("tx_001AbCdefG1234", "tx_001AbCdefG1234"), result.songs.items.map { it.id })
        assertTrue(result.songs.hasMore)
        val metadata = result.songs.items.first().toMediaMetadata()
        assertEquals("tx", metadata.source)
        assertEquals("001AbCdefG1234", metadata.sourceId)
        assertFalse(metadata.sourceData.orEmpty().contains("not-to-retain"))
        assertThrows(IOException::class.java) { QqAccountResponses.playlistSongs(data, "1124", 0) }
    }

    private fun json(body: String) = Json.parseToJsonElement(body).jsonObject
}

package com.dd3boh.outertune.source.lx

import kotlinx.serialization.json.JsonObject
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LxMetadataClientTest {
    private fun obj(raw: String): JsonObject = lxJson.parseToJsonElement(raw) as JsonObject

    @Test
    fun `parses kuwo lyrics list and cover`() {
        val root = obj(
            """
            {
              "data": {
                "songinfo": { "pic": "http://img1.kwcdn.kuwo.cn/star/albumcover/500/1/2/3.jpg" },
                "lrclist": [
                  { "lineLyric": "第一句 &amp; 测试", "time": "1.25" },
                  { "lineLyric": "第二句", "time": "65.5" }
                ]
              }
            }
            """.trimIndent(),
        )
        assertEquals("[00:01.25]第一句 & 测试\n[01:05.50]第二句", LxMetadataClient.parseKuwoLyrics(root))
        assertEquals("https://img1.kuwo.cn/star/albumcover/500/1/2/3.jpg", LxMetadataClient.parseKuwoCover(root))
    }

    @Test
    fun `parses netease lyrics and album cover`() {
        val lyricRoot = obj("""{"code":200,"lrc":{"lyric":"[00:10.00]晴天"}}""")
        val detailRoot = obj("""{"code":200,"songs":[{"album":{"picUrl":"http://p1.music.126.net/abc/123.jpg"}}]}""")
        assertEquals("[00:10.00]晴天", LxMetadataClient.parseNeteaseLyrics(lyricRoot))
        assertEquals("https://p1.music.126.net/abc/123.jpg", LxMetadataClient.parseNeteaseCover(detailRoot))
    }

    @Test
    fun `parses qq plain or base64 lyrics with html entities and cover`() {
        val encoded = "[00:00.00]It&apos;s fine".encodeUtf8().base64()
        val qqLyricRoot = obj("""{"code":0,"lyric":"$encoded"}""")
        val qqCoverRoot = obj("""{"code":0,"data":[{"album":{"mid":"001ABC"}}]}""")
        assertEquals("[00:00.00]It's fine", LxMetadataClient.parseQqLyrics(qqLyricRoot))
        assertEquals(
            "https://y.gtimg.cn/music/photo_new/T002R500x500M000001ABC.jpg",
            LxMetadataClient.parseQqCover(qqCoverRoot),
        )
    }

    @Test
    fun `parses kugou candidate content and cover`() {
        val searchRoot = obj(
            """{"status":200,"errcode":200,"candidates":[{"id":"123","accesskey":"abc"}]}""",
        )
        val candidate = LxMetadataClient.parseKugouCandidate(searchRoot)
        assertEquals("123", (candidate?.get("id"))?.toString()?.trim('"'))

        val lrcBase64 = "\uFEFF[00:05.00]酷狗歌词".encodeUtf8().base64()
        val downloadRoot = obj("""{"status":200,"error_code":0,"content":"$lrcBase64"}""")
        assertEquals("[00:05.00]酷狗歌词", LxMetadataClient.decodeKugouLyricContent(downloadRoot))

        val coverRoot = obj("""{"imgUrl":"http://imge.kugou.com/stdmusic/{size}/cover.jpg"}""")
        assertEquals("https://imge.kugou.com/stdmusic/480/cover.jpg", LxMetadataClient.parseKugouCover(coverRoot))

        assertNull(LxMetadataClient.parseKugouCandidate(obj("""{"status":404,"errcode":404,"candidates":[]}""")))
    }
}

package com.dd3boh.outertune.source.tag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicTagSearchClientTest {

    @Test
    fun `parseNeteaseCloudSearch extracts title artist album year track disc and cover`() {
        val body = """
            {
              "code": 200,
              "result": {
                "songCount": 42,
                "songs": [
                  {
                    "id": 180345,
                    "name": "般若波罗蜜多心经",
                    "no": 2,
                    "cd": "01",
                    "dt": 245000,
                    "publishTime": 1427385600000,
                    "ar": [
                      {"name": "般禅梵唱妙音组"},
                      {"name": "慧普法师"}
                    ],
                    "al": {
                      "name": "般若波罗蜜多心经(汉)",
                      "picUrl": "http://p1.music.126.net/abc123==/109951165532690962.jpg"
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val page = PublicTagSearchClient.parseNeteaseCloudSearch(body, page = 1)
        assertTrue(page.hasMore)
        assertEquals(1, page.items.size)
        val item = page.items.first()
        assertEquals(TagSearchSource.NETEASE, item.source)
        assertEquals("般若波罗蜜多心经", item.title)
        assertEquals("般禅梵唱妙音组 / 慧普法师", item.artist)
        assertEquals("般若波罗蜜多心经(汉)", item.album)
        assertEquals("2015", item.year)
        assertEquals("2", item.trackNumber)
        assertEquals("01", item.discNumber)
        assertEquals("https://p1.music.126.net/abc123==/109951165532690962.jpg?param=200y200", item.thumbnailUrl)
        assertEquals("https://p1.music.126.net/abc123==/109951165532690962.jpg", item.detailCoverUrl)
        assertTrue(item.supportsLyrics)
    }

    @Test
    fun `parseNeteaseSongDetail enriches albumArtist and genre`() {
        val fallback = ResolvedTagDetail(
            title = "心经",
            artist = "群星",
            album = "心经",
            sourceBadge = "163",
        )
        val body = """
            {
              "songs": [
                {
                  "name": "般若波罗蜜多心经",
                  "no": 5,
                  "disc": "2",
                  "artists": [{"name": "王菲"}],
                  "album": {
                    "name": "佛音精选",
                    "publishTime": 1167609600000,
                    "picUrl": "http://p2.music.126.net/xyz/999.jpg",
                    "tags": "佛教音乐",
                    "artists": [{"name": "王菲"}]
                  }
                }
              ]
            }
        """.trimIndent()

        val detail = PublicTagSearchClient.parseNeteaseSongDetail(body, fallback)!!
        assertEquals("般若波罗蜜多心经", detail.title)
        assertEquals("王菲", detail.artist)
        assertEquals("佛音精选", detail.album)
        assertEquals("2007", detail.year)
        assertEquals("5", detail.trackNumber)
        assertEquals("2", detail.discNumber)
        assertEquals("佛教音乐", detail.genre)
        assertEquals("王菲", detail.albumArtist)
        assertEquals("https://p2.music.126.net/xyz/999.jpg", detail.coverUrl)
    }

    @Test
    fun `parseQqSearch and detail extract albumMid cover year track and disc`() {
        val searchBody = """
            {
              "code": 0,
              "data": {
                "song": {
                  "totalnum": 5,
                  "list": [
                    {
                      "mid": "001234abcd",
                      "title": "心经",
                      "interval": 210,
                      "time_public": "2007-05-01",
                      "index_album": 3,
                      "index_cd": 1,
                      "singer": [{"name": "佛光山梵呗赞颂团"}],
                      "album": {"name": "千佛礼赞", "mid": "00albumMid99"}
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val page = PublicTagSearchClient.parseQqSearch(searchBody, page = 1)
        assertFalse(page.hasMore)
        val item = page.items.single()
        assertEquals("2007", item.year)
        assertEquals("3", item.trackNumber)
        assertEquals("1", item.discNumber)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R800x800M00000albumMid99.jpg", item.detailCoverUrl)
    }

    @Test
    fun `parseItunesSearch extracts genre albumArtist year and 1200 cover`() {
        val body = """
            {
              "resultCount": 1,
              "results": [
                {
                  "trackId": 998877,
                  "trackName": "心经",
                  "artistName": "黄慧音",
                  "collectionName": "无刹不现身",
                  "collectionArtistName": "黄慧音",
                  "primaryGenreName": "Meditation",
                  "releaseDate": "2020-04-12T07:00:00Z",
                  "trackNumber": 7,
                  "discNumber": 1,
                  "trackTimeMillis": 280000,
                  "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/Music112/cover.jpg/100x100bb.jpg"
                }
              ]
            }
        """.trimIndent()

        val page = PublicTagSearchClient.parseItunesSearch(body, page = 1)
        val item = page.items.single()
        assertEquals(TagSearchSource.ITUNES, item.source)
        assertEquals("Meditation", item.genre)
        assertEquals("黄慧音", item.albumArtist)
        assertEquals("2020", item.year)
        assertEquals("7", item.trackNumber)
        assertEquals("1", item.discNumber)
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/Music112/cover.jpg/1200x1200bb.jpg", item.detailCoverUrl)
        assertFalse(item.supportsLyrics)
    }

    @Test
    fun `parseKugouSearch replaces size token and normalizes https`() {
        val body = """
            {
              "status": 1,
              "data": {
                "total": 20,
                "info": [
                  {
                    "hash": "bab09b9afa1f",
                    "songname": "般若波罗蜜多心经",
                    "singername": "佛教音乐坊",
                    "album_name": "般若波罗蜜多心经",
                    "duration": 300,
                    "trans_param": {
                      "union_cover": "http://imge.kugou.com/stdmusic/{size}/20210101.jpg"
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val page = PublicTagSearchClient.parseKugouSearch(body, page = 1)
        assertTrue(page.hasMore)
        val item = page.items.single()
        assertEquals("https://imge.kugou.com/stdmusic/150/20210101.jpg", item.thumbnailUrl)
        assertEquals("https://imge.kugou.com/stdmusic/480/20210101.jpg", item.detailCoverUrl)
    }
}

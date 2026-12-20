package com.dd3boh.outertune.source.lx

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 只验证公开歌手搜索与歌手曲目协议解析，不访问外网或构造 UI。 */
class ArtistSearchTest {
    private fun ok(body: String) = LxPlaylistHttpResponse(200, body)

    private fun searchBody(source: LxSearchSource, total: Long = 31): String = when (source) {
        LxSearchSource.KUGOU -> """{"status":1,"errcode":0,"data":[{"singername":"周杰伦","singerid":3520,"pic":"https://cdn.example/artist.jpg"}]}"""
        LxSearchSource.NETEASE -> """{"code":200,"result":{"artistCount":$total,"artists":[{"id":6452,"name":"周杰伦","picUrl":"https://p1.music.126.net/cover.jpg","musicSize":591,"albumSize":46}]}}"""
        LxSearchSource.QQ -> """{"code":0,"data":{"singer":{"totalnum":$total,"list":[{"singerMID":"0025NhlN2yWrP4","singerName":"周杰伦","singerPic":"https://y.gtimg.cn/music/photo_new/T001R150x150M0000025NhlN2yWrP4_11.jpg","songNum":1012,"albumNum":43}]}}}"""
        LxSearchSource.KUWO -> """{"TOTAL":"$total","BASEPICPATH":"http://img1.kuwo.cn/star/starheads/","abslist":[{"ARTIST":"周杰伦","ARTISTID":"336","PICPATH":"240/s4s56/58/291211030.jpg","SONGNUM":"1705","ALBUMNUM":"45"}]}"""
        else -> error("汽水歌手搜索走 QishuiSearchClient")
    }

    @Test
    fun `parses artist search protocols for public platforms`() = runBlocking {
        listOf(LxSearchSource.KUGOU, LxSearchSource.NETEASE, LxSearchSource.QQ, LxSearchSource.KUWO).forEach { source ->
            val api = LxArtistApi { _, _, _ -> ok(searchBody(source)) }
            val page = api.search("周杰伦", source, 1).getOrThrow()
            val artist = page.items.single()
            assertEquals("周杰伦", artist.name)
            if (source != LxSearchSource.KUGOU) assertTrue(artist.thumbnailUrl!!.startsWith("https://"))
            else assertEquals("https://cdn.example/artist.jpg", artist.thumbnailUrl)
            assertEquals(source.sourceId, artist.routeSource)
            assertTrue(artist.artistId.isNotBlank())
            if (source != LxSearchSource.KUGOU) assertTrue(page.hasMore)
        }
    }

    @Test
    fun `artist paging uses real page parameters and stops at final page`() = runBlocking {
        val calls = mutableListOf<Map<String, String>>()
        val api = LxArtistApi { _, parameters, _ ->
            calls += parameters
            ok(searchBody(LxSearchSource.NETEASE, total = 31))
        }
        api.search("周杰伦", LxSearchSource.NETEASE, 1).getOrThrow()
        api.search("周杰伦", LxSearchSource.NETEASE, 2).getOrThrow()
        assertEquals("100", calls[0]["type"])
        assertEquals("0", calls[0]["offset"])
        assertEquals("15", calls[1]["offset"])

        val finalPage = LxArtistApi { _, _, _ -> ok(searchBody(LxSearchSource.NETEASE, total = 15)) }
            .search("周杰伦", LxSearchSource.NETEASE, 1).getOrThrow()
        assertFalse(finalPage.hasMore)
    }

    @Test
    fun `invalid artist payload fails without leaking upstream body`() = runBlocking {
        val failure = LxArtistApi { _, _, _ -> ok("""{"code":200,"result":{"artistCount":1,"artists":[{"name":"缺少ID"}]}}""") }
            .search("周杰伦", LxSearchSource.NETEASE, 1)
        assertTrue(failure.isFailure)
        assertTrue(failure.exceptionOrNull()!!.message!!.startsWith("网易云"))
    }

    @Test
    fun `qishui artist search parses catalog and cursor`() {
        val body = """{"err_no":0,"data":{"result_groups":[{"id":"artists","has_more":true,"next_cursor":"20","data":[{"entity":{"artist":{"base_info":{"id":"6681166129722824706","name":"周杰伦","full_display_name":"周杰伦","count_tracks":23,"count_albums":0,"url_avatar":{"uri":"test/avatar","template_prefix":"tplv-b829550vbb"}}}}}]}]}}"""
        val page = QishuiSearchClient.parseArtists(body)
        val artist = page.items.single()
        assertEquals("qs_6681166129722824706", artist.id)
        assertEquals("周杰伦", artist.name)
        assertEquals("qs", artist.routeSource)
        assertEquals("6681166129722824706", artist.artistId)
        assertEquals(23, artist.songCount)
        assertNotNull(artist.thumbnailUrl)
        assertTrue(page.hasMore)
    }

    @Test
    fun `artist songs parse netease kugou and kuwo protocols`() = runBlocking {
        val netease = LxArtistSongsApi(
            request = { _, parameters, _ ->
                assertEquals("6452", parameters["id"])
                ok("""{"code":200,"more":true,"songs":[{"id":1,"name":"晴天","ar":[{"name":"周杰伦"}],"al":{"id":2,"name":"叶惠美"},"dt":269000}]}""")
            },
        ).songs(LxSearchSource.NETEASE, "6452", "周杰伦", 1).getOrThrow()
        assertEquals("wy_1", netease.items.single().id)
        assertTrue(netease.hasMore)

        val kugou = LxArtistSongsApi(
            request = { _, parameters, _ ->
                assertEquals("3520", parameters["singerid"])
                ok("""{"status":1,"data":{"total":1905,"info":[{"hash":"ABC","filename":"周杰伦 - 晴天","duration":269,"album_name":"叶惠美"}]}}""")
            },
        ).songs(LxSearchSource.KUGOU, "3520", "周杰伦", 1).getOrThrow()
        assertEquals("kg_ABC", kugou.items.single().id)
        assertEquals("晴天", kugou.items.single().name)
        assertEquals("周杰伦", kugou.items.single().singer)
        assertTrue(kugou.hasMore)

        val kuwo = LxArtistSongsApi(
            request = { _, _, _ ->
                ok("""{"TOTAL":"3600","abslist":[{"MUSICRID":"MUSIC_1","SONGNAME":"晴天","ARTIST":"周杰伦","ARTISTID":"336","ALBUM":"叶惠美","DURATION":"269"},{"MUSICRID":"MUSIC_2","SONGNAME":"别的歌","ARTIST":"别人","ARTISTID":"999","DURATION":"100"}]}""")
            },
        ).songs(LxSearchSource.KUWO, "336", "周杰伦", 1).getOrThrow()
        assertEquals("kw_1", kuwo.items.single().id)
        assertTrue(kuwo.hasMore)
    }

    @Test
    fun `qq artist songs use singer mid and total count`() = runBlocking {
        var body = ""
        val api = LxArtistSongsApi(
            request = { _, _, _ -> error("QQ 应走 POST") },
            postRequest = { _, payload, _ ->
                body = payload
                ok("""{"code":0,"req_0":{"code":0,"data":{"totalNum":1012,"songList":[{"songInfo":{"mid":"0027oMO61wWi55","name":"发如雪","title":"发如雪","singer":[{"name":"周杰伦"}],"album":{"mid":"0024bjiL2aocxT","name":"十一月的萧邦"},"interval":299,"file":{"media_mid":"002A6j2q1tdUUP","size_128mp3":50,"size_320mp3":100}}}]}}}""")
            },
        )
        val page = api.songs(LxSearchSource.QQ, "0025NhlN2yWrP4", "周杰伦", 1).getOrThrow()
        assertTrue(body.contains("0025NhlN2yWrP4"))
        assertTrue(body.contains("GetSingerSongList"))
        assertEquals("tx_0027oMO61wWi55", page.items.single().id)
        assertTrue(page.hasMore)
    }
}

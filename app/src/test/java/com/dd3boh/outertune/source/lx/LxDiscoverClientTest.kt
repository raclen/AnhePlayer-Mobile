package com.dd3boh.outertune.source.lx

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.URLEncoder

/** 验证免登录排行榜与热门歌单公开协议，确认全部走洛雪来源而非概念版账号接口。 */
class LxDiscoverClientTest {
    private data class Call(val url: String, val parameters: Map<String, String>, val referer: String)

    private fun ok(body: String) = LxPlaylistHttpResponse(200, body)

    private fun qqTopSongs(version: Int) = ok(
        """{"code":0,"total_song_num":100,"songlist":[{"data":{"songmid":"top-$version","songname":"榜歌 $version","singer":[{"name":"歌手"}],"interval":210}}]}""",
    )

    @Test
    fun expandsLongRulesFromTheOpenedCatalogAndKeepsTheSummaryOffline() = runBlocking {
        val full = "按首次完整播放的涨幅排序。".repeat(42) + "每周汇总。"
        val summary = toplistRouteSummary(full)
        assertEquals(360, summary.length)
        assertTrue(summary.endsWith("…"))
        val source = LxSearchSource.KUGOU
        var calls = 0
        val api = LxDiscoverApi { _, _, _ ->
            calls++
            ok("""{"data":{"info":[{"rankid":8,"rankname":"飙升榜","intro":"$full"}]}}""")
        }
        assertEquals("每日更新", api.expandedToplistDescription(source, "8", "每日更新"))
        assertEquals(0, calls)
        api.topLists(source).getOrThrow()
        assertEquals(full, api.expandedToplistDescription(source, "8", summary))
        assertEquals(summary, api.expandedToplistDescription(source, "9", summary))
        assertEquals(1, calls)
        val offline = LxDiscoverApi { _, _, _ -> throw IOException("offline") }
        assertEquals(summary, offline.expandedToplistDescription(source, "8", summary))
    }

    @Test
    fun refreshBypassesCacheAndInvalidatesOnlyMatchingToplistPagesAfterSuccess() = runBlocking {
        var version = 1
        var failing = false
        var calls = 0
        val api = LxDiscoverApi { _, _, _ ->
            calls++
            if (failing) throw IOException("offline")
            qqTopSongs(version)
        }
        val source = LxSearchSource.QQ
        val original = api.topListSongs("4", source).getOrThrow()
        api.topListSongs("4", source, 2).getOrThrow()
        val other = api.topListSongs("5", source, 2).getOrThrow()
        failing = true
        assertTrue(api.topListSongs("4", source, forceRefresh = true).isFailure)
        failing = false
        assertEquals(original, api.topListSongs("4", source).getOrThrow())
        api.topListSongs("4", source, 2).getOrThrow()
        assertEquals(4, calls)

        version = 2
        val refreshed = api.topListSongs("4", source, forceRefresh = true).getOrThrow()
        assertEquals("榜歌 2", refreshed.items.single().name)
        assertEquals(refreshed, api.topListSongs("4", source).getOrThrow())
        assertEquals("榜歌 2", api.topListSongs("4", source, 2).getOrThrow().items.single().name)
        assertEquals(other, api.topListSongs("5", source, 2).getOrThrow())
        assertEquals(6, calls)
    }

    @Test
    fun lateToplistPageCannotRepopulateCacheAfterRefresh() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var version = 1
        var pageTwoCalls = 0
        val api = LxDiscoverApi { _, parameters, _ ->
            val capturedVersion = version
            if (parameters["song_begin"] == "$PLAYLIST_LIMIT" && ++pageTwoCalls == 1) {
                entered.complete(Unit)
                release.await()
            }
            qqTopSongs(capturedVersion)
        }
        val source = LxSearchSource.QQ
        api.topListSongs("4", source).getOrThrow()
        val oldPage = async { api.topListSongs("4", source, 2).getOrThrow() }
        entered.await()
        version = 2
        api.topListSongs("4", source, forceRefresh = true).getOrThrow()
        release.complete(Unit)
        assertEquals("榜歌 1", oldPage.await().items.single().name)
        assertEquals("榜歌 2", api.topListSongs("4", source, 2).getOrThrow().items.single().name)
        assertEquals(2, pageTwoCalls)
    }

    @Test
    fun delegatesNeteaseRefreshFlagToPublicPlaylistApi() = runBlocking {
        val flags = mutableListOf<Boolean>()
        val api = LxDiscoverApi(playlistSongs = { id, source, page, refreshing ->
            assertEquals("19723756", id)
            assertEquals(LxSearchSource.NETEASE, source)
            assertEquals(1, page)
            flags += refreshing
            Result.success(LxPage(emptyList(), false))
        }) { _, _, _ -> error("网易榜单不使用独立排行榜请求") }
        api.topListSongs("19723756", LxSearchSource.NETEASE).getOrThrow()
        api.topListSongs("19723756", LxSearchSource.NETEASE, forceRefresh = true).getOrThrow()
        assertEquals(listOf(false, true), flags)
    }

    @Test
    fun advertisesPcAlignedPublicDiscoveryPlatforms() {
        assertEquals(
            listOf(LxSearchSource.KUGOU, LxSearchSource.NETEASE, LxSearchSource.QQ, LxSearchSource.KUWO),
            LxDiscoverClient.supportedSources,
        )
        assertTrue(LxDiscoverClient.supports(LxSearchSource.KUGOU))
        assertTrue(LxDiscoverClient.supports(LxSearchSource.NETEASE))
        assertTrue(LxDiscoverClient.supports(LxSearchSource.QQ))
        assertTrue(LxDiscoverClient.supports(LxSearchSource.KUWO))
        assertFalse(LxDiscoverClient.supports(LxSearchSource.QISHUI))
    }

    @Test
    fun parsesKuwoTopListsSongsAndRecommendSheets() = runBlocking {
        val api = LxDiscoverApi { url, _, referer ->
            when {
                url.startsWith("https://qukudata.kuwo.cn") -> ok(
                    """{"child":[
                        {"id":"534804","name":"青少年专属飙升榜","source":"1","sourceid":"340","pic":"http://img2.kwcdn.kuwo.cn/a.png","info":"更新于2024"},
                        {"id":"1","name":"专区节点","source":"27","sourceid":"999"}
                    ]}""",
                )
                url.startsWith("https://wbd.kuwo.cn") -> {
                    assertEquals("https://www.kuwo.cn/", referer)
                    assertTrue(url.contains("sign="))
                    val body = """{"code":200,"data":{"total":300,"name":"酷我飙升榜","musiclist":[
                        {"id":676158501,"name":"戏外独白","artist":"小阿禾","album":"戏外独白","duration":208,"pic":"http://img1.kuwo.cn/star/a.jpg"}
                    ]}}"""
                    ok(URLEncoder.encode(KuwoWbdCrypto.encrypt(body), "UTF-8"))
                }
                url.endsWith("getTagList") -> ok(
                    """{"code":200,"data":[{"name":"流行","data":[
                        {"id":"173","name":"轻音乐","digest":"10000"},
                        {"id":"211","name":"经典老歌专区","digest":"43"}
                    ]}]}""",
                )
                url.endsWith("getRcmTagList") -> ok(
                    """{"code":200,"data":[{"data":[{"id":"2189","name":"短视频","digest":"10000"}]}]}""",
                )
                url.endsWith("getRcmPlayList") -> ok(
                    """{"code":200,"data":{"total":100,"data":[
                        {"id":"3704399205","name":"车载劲爆DJ","img":"http://img1.kuwo.cn/a.jpg","uname":"Ry","total":"181"}
                    ]}}""",
                )
                else -> ok(
                    """{"code":200,"data":{"total":100,"data":[
                        {"id":"3704399206","name":"轻音乐歌单","img":"http://img1.kuwo.cn/b.jpg","uname":"酷我","total":"20"}
                    ]}}""",
                )
            }
        }

        val topList = api.topLists(LxSearchSource.KUWO).getOrThrow().single()
        assertEquals("340", topList.id)
        assertEquals("青少年专属飙升榜", topList.name)
        assertEquals("https://img2.kuwo.cn/a.png", topList.thumbnailUrl)

        val songs = api.topListSongs("93", LxSearchSource.KUWO, 1).getOrThrow()
        assertEquals("kw_676158501", songs.items.single().id)
        assertTrue(songs.hasMore)

        val tags = api.recommendTags(LxSearchSource.KUWO).getOrThrow()
        assertEquals(listOf("短视频"), tags.pinned.map { it.name })
        assertEquals(listOf("轻音乐"), tags.groups.single().tags.map { it.name })

        val hotSheets = api.recommendPlaylists(LxSearchSource.KUWO, "", "", 1).getOrThrow()
        assertEquals("3704399205", hotSheets.items.single().id)
        val tagSheets = api.recommendPlaylists(LxSearchSource.KUWO, "173", "轻音乐", 1).getOrThrow()
        assertEquals("3704399206", tagSheets.items.single().id)
    }

    @Test
    fun parsesTopListsAcrossAllSupportedPlatformsWithoutAccountParams() = runBlocking {
        val calls = mutableListOf<Call>()
        val api = LxDiscoverApi { url, params, referer ->
            calls += Call(url, params, referer)
            when {
                url.contains("mobiles.kugou.com") -> ok(
                    """{"data":{"info":[{"rankid":8888,"rankname":"酷狗TOP500","intro":"每日更新","update_frequency":"每天","imgurl":"http://imge.kugou.com/mcommon/{size}/cover.png"}]}}""",
                )
                url.contains("music.163.com") -> ok(
                    """{"code":200,"list":[{"id":19723756,"name":"飙升榜","description":"热度飙升","updateFrequency":"每天更新","coverImgUrl":"http://p1.music.126.net/cover.jpg","trackCount":100,"tracks":[{"first":"歌1","second":"人1"}]}]}""",
                )
                else -> ok(
                    """{"code":0,"data":{"topList":[{"id":4,"topTitle":"流行指数榜","picUrl":"http://y.gtimg.cn/top.jpg","songList":[{"songname":"歌A","singername":"人A"}]}]}}""",
                )
            }
        }

        val kg = api.topLists(LxSearchSource.KUGOU).getOrThrow().single()
        assertEquals("8888", kg.id)
        assertEquals("酷狗TOP500", kg.name)
        assertEquals("https://imge.kugou.com/mcommon/480/cover.png", kg.thumbnailUrl)

        val wy = api.topLists(LxSearchSource.NETEASE).getOrThrow().single()
        assertEquals("19723756", wy.id)
        assertEquals("飙升榜", wy.name)
        assertEquals(100, wy.songCount)
        assertEquals(listOf("歌1 - 人1"), wy.previewSongs)

        val tx = api.topLists(LxSearchSource.QQ).getOrThrow().single()
        assertEquals("4", tx.id)
        assertEquals("流行指数榜", tx.name)
        assertEquals(listOf("歌A - 人A"), tx.previewSongs)

        assertTrue(calls.all { it.url.startsWith("https://") })
        assertTrue(calls.all { call -> call.parameters.none { (k, v) -> k.contains("token", ignoreCase = true) && v.isNotBlank() } })
    }

    @Test
    fun loadsTopListSongsAsLxSourcesRatherThanConceptAccountRoute() = runBlocking {
        val hash = "3E54C9C01C9DFC5C68F743368F353733"
        val api = LxDiscoverApi(
            playlistSongs = { id, source, page, forceRefresh ->
                assertEquals("19723756", id)
                assertEquals(LxSearchSource.NETEASE, source)
                assertEquals(2, page)
                assertFalse(forceRefresh)
                Result.success(
                    LxPage(
                        listOf(
                            LxMusicInfo(
                                id = "wy_100", songmid = "100", name = "网易榜歌", singer = "歌手",
                                source = "wy", meta = LxMusicMeta(songId = "100"),
                            ),
                        ),
                        hasMore = true,
                    ),
                )
            },
        ) { url, params, _ ->
            when {
                url.endsWith("/rank/song") -> {
                    assertEquals("8888", params["rankid"])
                    ok("""{"data":{"total":50,"info":[{"hash":"$hash","songname":"酷狗榜歌","authors":[{"author_name":"酷狗歌手"}],"duration":200}]}}""")
                }
                else -> {
                    assertEquals("4", params["topid"])
                    ok("""{"code":0,"total_song_num":100,"songlist":[{"data":{"songmid":"qq-top","songname":"QQ榜歌","singer":[{"name":"QQ歌手"}],"interval":210,"albummid":"alb1"}}]}""")
                }
            }
        }

        val kgSong = api.topListSongs("8888", LxSearchSource.KUGOU, 1).getOrThrow().items.single()
        assertEquals("kg", kgSong.source)
        assertEquals("kg_$hash", kgSong.id)
        assertFalse(kgSong.id.startsWith("kgc_"))
        assertFalse(kgSong.toMediaMetadata().sourceData!!.contains("kg_concept"))

        val wyPage = api.topListSongs("19723756", LxSearchSource.NETEASE, 2).getOrThrow()
        assertEquals("wy_100", wyPage.items.single().id)
        assertTrue(wyPage.hasMore)

        val qqPage = api.topListSongs("4", LxSearchSource.QQ, 1).getOrThrow()
        assertEquals("tx_qq-top", qqPage.items.single().id)
        assertTrue(qqPage.hasMore)
    }

    @Test
    fun parsesRecommendTagsAndPlaylistsAcrossSupportedPlatforms() = runBlocking {
        val api = LxDiscoverApi(
            playlistSearch = { keyword, source, page ->
                assertEquals("流行", keyword)
                assertEquals(LxSearchSource.KUGOU, source)
                assertEquals(2, page)
                Result.success(LxPage(listOf(LxPlaylistInfo("99", "酷狗流行", LxSearchSource.KUGOU)), false))
            },
        ) { url, params, _ ->
            when {
                url.endsWith("/tag/list") -> ok(
                    """{"data":{"info":[{"name":"语种","children":[{"special_tag_id":10,"name":"华语","is_hot":1},{"id":11,"name":"欧美","is_hot":0}]}]}}""",
                )
                url.endsWith("/playlist/hottags") -> ok(
                    """{"code":200,"tags":[{"name":"华语"},{"name":"流行"}]}""",
                )
                url.endsWith("/fcg_get_diss_tag_conf.fcg") -> ok(
                    """{"code":0,"data":{"categories":[{"categoryGroupName":"热门","items":[{"categoryId":10000000,"categoryName":"全部"},{"categoryId":6,"categoryName":"华语"}]}]}}""",
                )
                url.endsWith("/playlist/list") -> {
                    assertEquals("流行", params["cat"])
                    assertEquals("15", params["offset"])
                    ok("""{"code":200,"total":30,"more":false,"playlists":[{"id":1234,"name":"网易热单","trackCount":20,"coverImgUrl":"http://p1.music.126.net/a.jpg"}]}""")
                }
                else -> {
                    assertEquals("6", params["categoryId"])
                    assertEquals("0", params["sin"])
                    assertEquals("14", params["ein"])
                    ok("""{"code":0,"data":{"sum":50,"list":[{"dissid":"5678","dissname":"QQ热单","song_count":30,"imgurl":"//y.qq.com/b.jpg"}]}}""")
                }
            }
        }

        val kgTags = api.recommendTags(LxSearchSource.KUGOU).getOrThrow()
        assertEquals(listOf("华语"), kgTags.pinned.map { it.name })
        assertEquals(2, kgTags.groups.single().tags.size)

        val wyTags = api.recommendTags(LxSearchSource.NETEASE).getOrThrow()
        assertEquals(listOf("华语", "流行"), wyTags.pinned.map { it.name })

        val qqTags = api.recommendTags(LxSearchSource.QQ).getOrThrow()
        assertEquals(listOf("华语"), qqTags.pinned.map { it.name })

        val kgSheets = api.recommendPlaylists(LxSearchSource.KUGOU, "10", "流行", 2).getOrThrow()
        assertEquals("99", kgSheets.items.single().id)
        assertFalse(kgSheets.hasMore)

        val wySheets = api.recommendPlaylists(LxSearchSource.NETEASE, "流行", "流行", 2).getOrThrow()
        assertEquals("1234", wySheets.items.single().id)
        assertFalse(wySheets.hasMore)

        val qqSheets = api.recommendPlaylists(LxSearchSource.QQ, "6", "华语", 1).getOrThrow()
        assertEquals("5678", qqSheets.items.single().id)
        assertTrue(qqSheets.hasMore)
    }

    @Test
    fun rejectsUnsupportedInputsAndSanitizesFailuresAndCachesForFiveMinutes() = runBlocking {
        var now = 1_000L
        var calls = 0
        val api = LxDiscoverApi(now = { now }) { _, _, _ ->
            calls++
            ok("""{"code":200,"list":[{"id":1,"name":"榜单"}]}""")
        }
        assertTrue(api.topLists(LxSearchSource.QISHUI).isFailure)
        assertTrue(api.topListSongs("bad_id", LxSearchSource.KUGOU, 1).isFailure)
        assertTrue(api.recommendPlaylists(LxSearchSource.QISHUI).isFailure)
        assertEquals(0, calls)

        api.topLists(LxSearchSource.NETEASE).getOrThrow()
        api.topLists(LxSearchSource.NETEASE).getOrThrow()
        assertEquals(1, calls)
        now += 300_000L
        api.topLists(LxSearchSource.NETEASE).getOrThrow()
        assertEquals(2, calls)

        val failing = LxDiscoverApi { _, _, _ -> throw IOException("https://private.example/?token=secret") }
        val error = failing.topLists(LxSearchSource.QQ).exceptionOrNull()!!
        assertFalse(error.message!!.contains("secret"))
        assertFalse(error.message!!.contains("https://"))
        assertNull(error.cause)

        val cancelled = LxDiscoverApi { _, _, _ -> throw CancellationException("已取消") }
        try {
            cancelled.topLists(LxSearchSource.QQ)
            fail("取消必须继续传播")
        } catch (expected: CancellationException) {
            assertEquals("已取消", expected.message)
        }
    }
}

package com.dd3boh.outertune.source.qishui

import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.qishuiSearchTrack
import com.dd3boh.outertune.source.lx.qishuiText
import com.dd3boh.outertune.source.lx.toMediaMetadata
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 验证汽水账号登录、资料和歌单协议；不涉及 UI 或真实网络。 */
class QishuiAccountProtocolTest {
    private fun json(body: String): JsonObject = lxJson.parseToJsonElement(body).jsonObject

    @Test
    fun normalizesMobileForPassportSms() {
        assertEquals("+86 13800138000", QishuiAccountApi.normalizeMobile("138 0013 8000"))
        assertEquals("+86 13800138000", QishuiAccountApi.normalizeMobile("86 13800138000"))
        assertNull(QishuiAccountApi.normalizeMobile("12345"))
        assertNull(QishuiAccountApi.normalizeMobile("861380013800"))
    }

    @Test
    fun parsesCarProfileAndPlaylists() {
        val profile = QishuiAccountResponses.profileFromCar(
            json("""{"my_info":{"id":"42","nickname":"风宝","is_vip":true,"avatar_url":"https://cdn.example/a.jpg"}}"""),
        )
        assertEquals("42", profile.uid)
        assertEquals("风宝", profile.nickname)
        assertTrue(profile.isVip)
        val playlist = QishuiAccountResponses.carPlaylist(
            json(
                """{"base_info":{"id":"p1","title":"我的歌单"},
                "relation_info":{"owner":{"nickname":"风宝"}},
                "display_info":{"url_cover":{"urls":["https://p3-luna.douyinpic.com/img/"],"uri":"cover"}},
                "resource_cnt":{"track_cnt":12}}""",
            ),
        )
        assertEquals("p1", playlist?.id)
        assertEquals("我的歌单", playlist?.name)
        assertEquals(12, playlist?.songCount)
        assertEquals("风宝", playlist?.creator)
        assertEquals(LxSearchSource.QISHUI, playlist?.source)
    }

    @Test
    fun encodesSmsFieldXor5() {
        assertEquals("3731", QishuiAccountApi.xor5Hex("24"))
        assertEquals("3d332534363d", QishuiAccountApi.xor5Hex("86 138"))
    }

    @Test
    fun parsesProfileFromDirectAndNestedResponses() {
        val direct = QishuiAccountResponses.profile(
            json(
                """{"status_code":0,"my_info":{"id":7146240707408168993,"nickname":"风宝",
                "douyin_id":"anhe","is_vip":true,"avatar_larger":{"url_list":["https://cdn.example/a.jpg"]}}}""",
            ),
        )
        assertEquals("7146240707408168993", direct.uid)
        assertEquals("风宝", direct.nickname)
        assertEquals("anhe", direct.douyinId)
        assertEquals("https://cdn.example/a.jpg", direct.avatarUrl)
        assertTrue(direct.isVip)
        val nested = QishuiAccountResponses.profile(
            json("""{"status_code":0,"data":{"my_info":{"uid":"42","name":"账号"}}}"""),
        )
        assertEquals("42", nested.uid)
        assertEquals("账号", nested.nickname)
        assertThrows(QishuiProtocolException::class.java) {
            QishuiAccountResponses.profile(json("""{"status_code":0,"my_info":{"nickname":"没有 ID"}}"""))
        }
    }

    @Test
    fun parsesCreatedAndCollectedPlaylists() {
        val created = QishuiAccountResponses.playlists(
            json(
                """{"status_code":0,"total_num":1,"playlists":[
                {"id":7146240707408168993,"title":"我创建的",
                 "url_cover":{"uri":"p/cover","urls":["https://p3-luna.douyinpic.com/img/"],"template_prefix":"tpl"},
                 "count_tracks":12,"owner":{"nickname":"风宝"}},
                {"id":"0","title":"无效"}]}""",
            ),
        )
        val item = created.items.single()
        assertEquals("7146240707408168993", item.id)
        assertEquals("我创建的", item.name)
        assertEquals(LxSearchSource.QISHUI, item.source)
        assertEquals(12, item.songCount)
        assertEquals("风宝", item.creator)
        assertEquals("https://p3-luna.douyinpic.com/img/p/cover~tpl-resize:960:960.png", item.thumbnailUrl)
        assertEquals(1, created.total)
        assertThrows(QishuiProtocolException::class.java) {
            QishuiAccountResponses.playlists(json("""{"status_code":0,"playlists":[{"id":"0"}]}"""))
        }

        val collected = QishuiAccountResponses.collectedPlaylists(
            json(
                """{"status_code":0,"total_num":2,"mixed_collections":[
                {"item_type":"playlist","playlist":{"id":"p2","title":"收藏歌单"}},
                {"item_type":"track","track":{"id":"t1","name":"歌曲"}},
                {"item_type":"playlist","playlist":{"id":"p2","title":"重复"}}]}""",
            ),
        )
        assertEquals(listOf("p2"), collected.items.map { it.id })
        assertEquals("收藏歌单", collected.items.single().name)
    }

    @Test
    fun mapsLunaPlaylistTracksWithoutPlaybackCredentials() {
        val result = QishuiAccountResponses.playlistTracks(
            json(
                """{"status_code":0,"has_more":true,"next_cursor":"3",
                "playlist":{"id":"p1","title":"我的歌单"},
                "media_resources":[{"entity":{"track_wrapper":{"track":{
                    "id":7146240707408168993,"name":"歌曲","duration":202052,"vid":"v123",
                    "artists":[{"id":"a1","name":"歌手"}],
                    "album":{"id":"al1","name":"专辑","url_cover":"https://cdn.example/cover.jpg"},
                    "bit_rates":[{"br":320000,"size":8000000,"quality":"higher","url":"https://secret.example/audio"}],
                    "preview":{"vid":"preview-vid","bit_rates":[]},
                    "player_info":{"token":"private-player-token"}
                }}}}]}""",
            ),
        )
        assertEquals("我的歌单", result.title)
        assertTrue(result.songs.hasMore)
        assertEquals("3", result.nextCursor)
        val song = result.songs.items.single()
        assertEquals("qs_7146240707408168993", song.id)
        assertEquals("7146240707408168993", song.songmid)
        assertEquals("qs", song.source)
        assertEquals("歌手", song.singer)
        assertEquals(202, song.toMediaMetadata().duration)
        val raw = song.raw!!
        assertTrue(raw["id"]!!.jsonPrimitive.isString)
        assertEquals("7146240707408168993", raw.qishuiText("id"))
        assertEquals("v123", raw.qishuiText("vid"))
        assertEquals(
            "higher",
            (raw["bit_rates"] as kotlinx.serialization.json.JsonArray).single().jsonObject.qishuiText("quality"),
        )
        assertFalse(raw.toString().contains("private-player-token"))
        assertFalse(raw.toString().contains("preview-vid"))
        assertFalse(raw.toString().contains("secret.example"))
    }

    @Test
    fun mapsSearchShapedTracksInsidePlaylists() {
        val result = QishuiAccountResponses.playlistTracks(
            json(
                """{"status_code":0,"has_more":false,"media_resources":[
                {"entity":{"track_wrapper":{"track":{"base_info":{"id":"1","name":"搜索歌曲"},
                "related_info":{"artist_links":[{"name":"歌手"}]}}}}}],
                "playlist":{"title":"歌单"}}""",
            ),
        )
        assertFalse(result.songs.hasMore)
        assertNull(result.nextCursor)
        assertEquals("qs_1", result.songs.items.single().id)
    }

    @Test
    fun extractsDirectoryVidAndBitRatesFromPlayerInfoWithoutPlaybackCredentials() {
        // 车机目录把 vid 与整曲档位放在 player_info 中；只能保留目录字段，不得复制播放地址或凭据。
        val result = QishuiAccountResponses.playlistTracks(
            json(
                """{"status_code":0,"has_more":false,"media_resources":[
                {"entity":{"track_wrapper":{"track":{
                    "id":"6928594721585498114","name":"Confident","duration":248147,
                    "artists":[{"id":"a1","name":"Justin Bieber"}],
                    "player_info":{
                        "vid":"v07ad6ac0000c0n6nprl9hqhpqqv0bm0",
                        "full":{
                            "vid":"v07ad6ac0000c0n6nprl9hqhpqqv0bm0",
                            "bit_rates":[{"br":881092,"quality":"lossless","size":19044927},{"br":132231,"quality":"higher","size":2858176,"extra":"drop"}],
                            "video_model_info":{"url_player_info":"https://secret.example/playlist","video_model":"{\"video_list\":[{\"main_url\":\"https://secret.example/audio\"}]}"}
                        },
                        "preview":{"vid":"preview-vid","bit_rates":[{"br":68235,"quality":"medium","size":1474910}]}
                    }
                }}}}]}""",
            ),
        )
        val raw = result.songs.items.single().raw!!
        assertEquals("v07ad6ac0000c0n6nprl9hqhpqqv0bm0", raw.qishuiText("vid"))
        val bitRates = raw["bit_rates"] as kotlinx.serialization.json.JsonArray
        assertEquals(2, bitRates.size)
        val first = bitRates.first().jsonObject
        assertEquals("lossless", first.qishuiText("quality"))
        assertEquals(19044927L, first["size"]!!.jsonPrimitive.long)
        assertFalse(first.containsKey("extra"))
        val serialized = raw.toString()
        assertFalse(serialized.contains("player_info"))
        assertFalse(serialized.contains("secret.example"))
        assertFalse(serialized.contains("preview-vid"))
    }

    @Test
    fun searchShapedTracksKeepDirectoryVidAndBitRatesFromPlayerInfo() {
        val track = json(
            """{"base_info":{"id":"7146240707408168993","name":"晴天","duration_ms":202052},
            "related_info":{"artist_links":[{"name":"周杰伦"}]},
            "player_info":{"vid":"v02ad6g10000dc29it7og65ipmqhq560",
                "full":{"bit_rates":[{"br":132231,"quality":"higher","size":2858176}]}}
            }""".trimIndent(),
        )
        val info = qishuiSearchTrack(track)
        val raw = info.raw!!
        assertEquals("v02ad6g10000dc29it7og65ipmqhq560", raw.qishuiText("vid"))
        assertEquals(1, (raw["bit_rates"] as kotlinx.serialization.json.JsonArray).size)
        assertFalse(raw.toString().contains("player_info"))
    }

    @Test
    fun readsCarPlaylistPagesThroughThePublicDirectoryAndPreservesTheOpaqueCursor() = runBlocking {
        val metadata = QishuiAccountResponses.carPlaylistMetadata(
            json(
                """{"base_info":{"id":9007199254740993011,"owner_id":9007199254740993022,"title":"测试歌单","type":2,"is_private":false},
                "relation_info":{"owner":{"id":"secondary"}},"resource_cnt":{"track_cnt":3}}""",
            ),
        )!!
        val requests = mutableListOf<JsonObject>()
        val first = readQishuiCarPlaylistPage(metadata, null) { body ->
            requests += body
            json(
                """{"has_more":true,"next_cursor":"page/+002=","media_entities":[
                {"track_entity":{"base_info":{"id":9007199254740993033,"name":"歌曲","duration_ms":202052},
                    "related_info":{"artist_links":[{"name":"歌手"}]},"player_info":{"token":"fixture-only"}}},
                {"entity":{"media":{"track_entity":{"base_info":{"id":"2","name":"次曲"}}}}}],
                "playlist":{"base_info":{"title":"测试歌单"}}}""",
            )
        }
        assertEquals("测试歌单", first.title)
        assertEquals(listOf("9007199254740993033", "2"), first.songs.items.map { it.songmid })
        assertEquals("歌手", first.songs.items.first().singer)
        assertFalse(first.songs.items.first().raw.toString().contains("fixture-only"))
        assertEquals("page/+002=", first.nextCursor)
        assertTrue(first.songs.hasMore)

        val last = readQishuiCarPlaylistPage(metadata, first.nextCursor) { body ->
            requests += body
            json("""{"has_more":false,"media_entities":[{"entity":{"track":{"id":"3","name":"末曲"}}}]}""")
        }
        assertEquals("qs_3", last.songs.items.single().id)
        assertNull(last.nextCursor)
        assertEquals("0", requests.first().qishuiText("cursor"))
        assertEquals("page/+002=", requests.last().qishuiText("cursor"))
        assertEquals("9007199254740993011", requests.first().qishuiText("playlist_id"))
        assertTrue(requests.first()["playlist_id"]!!.jsonPrimitive.isString)
        assertEquals("9007199254740993022", requests.first().qishuiText("owner_id"))
        assertEquals(JsonNull, requests.first()["type"])
    }

    @Test
    fun likedAndPrivateListsKeepTheirDirectoryParametersAndOwnerFallback() = runBlocking {
        val entries = listOf("\"is_private\":true,\"type\":2", "\"type\":2", "\"is_private\":false,\"type\":1")
        for ((index, fields) in entries.withIndex()) {
            val playlist = QishuiAccountResponses.carPlaylistMetadata(
                json("""{"base_info":{"id":"99","title":"我的歌单",$fields},"relation_info":{"owner":{"id":"owner-one"}}}"""),
            )!!
            val response = readQishuiCarPlaylistPage(playlist, null) { body ->
                assertEquals("owner-one", body.qishuiText("owner_id"))
                if (index == 2) {
                    assertEquals("1", body.qishuiText("type"))
                    assertEquals("", body.qishuiText("cursor"))
                } else {
                    assertEquals(JsonNull, body["type"])
                    assertEquals("0", body.qishuiText("cursor"))
                }
                json("""{"media_entities":[],"has_more":false}""")
            }
            assertTrue(response.songs.items.isEmpty())
        }
        val defaultOwner = QishuiAccountResponses.carPlaylistMetadata(json("""{"base_info":{"id":"99","title":"我的歌单"}}"""), "current-owner")
        assertEquals("current-owner", defaultOwner?.ownerId)
        val publicWithoutOwner = QishuiAccountResponses.carPlaylistMetadata(
            json("""{"base_info":{"id":"99","title":"公开歌单","type":2,"is_private":false}}"""), "current-owner",
        )
        assertNull(publicWithoutOwner!!.ownerId)
        assertTrue(publicWithoutOwner.isExplicitlyPublic)
        val privateList = QishuiAccountResponses.carPlaylistMetadata(
            json("""{"base_info":{"id":"98","title":"私密歌单","type":2,"is_private":true}}"""), "current-owner",
        )
        assertFalse(privateList!!.isExplicitlyPublic)
    }

    @Test
    fun nonEmptyOrStuckCarResponsesDoNotMasqueradeAsAnEmptyPlaylist() {
        listOf(
            """{"media_entities":[{"unexpected":{}}],"has_more":false}""",
            """{"media_entities":[],"has_more":true,"next_cursor":"later"}""",
            """{"media_entities":[{"track":{"id":"5","name":"歌曲"}}],"has_more":true,"next_cursor":"0"}""",
            """{"playlist":{"resource_cnt":{"track_cnt":3}},"media_entities":[],"has_more":false}""",
            """{"playlist":{},"has_more":false}""",
        ).forEach { body ->
            assertThrows(QishuiProtocolException::class.java) {
                parseQishuiPlaylistPage(json(body), "0", car = true)
            }
        }
        val actualEmpty = parseQishuiPlaylistPage(
            json("""{"playlist":{"resource_cnt":{"track_cnt":0}},"media_entities":[],"has_more":false}"""),
            "0", car = true, expectedCount = 3,
        )
        assertTrue(actualEmpty.songs.items.isEmpty())
        assertFalse(actualEmpty.songs.hasMore)
    }

    @Test
    fun keepsPassportPlaylistDetailsOnThePcOriginAndRejectsMalformedLists() {
        val url = QishuiAccountApi.passportPlaylistUrl("9007199254740993011", "next/+004&").toHttpUrl()
        assertEquals("api.qishui.com", url.host)
        assertEquals("/luna/pc/playlist/detail", url.encodedPath)
        assertEquals("9007199254740993011", url.queryParameter("playlist_id"))
        assertEquals("next/+004&", url.queryParameter("cursor"))
        assertThrows(QishuiProtocolException::class.java) {
            QishuiAccountResponses.playlistTracks(json("""{"status_info":{},"media_resources":[{"entity":{}}]}"""))
        }
    }

    @Test
    fun cookieJarKeepsSessionAndBuildsSafeHeader() {
        val url = "https://api.qishui.com/passport/web/check_qrconnect/".toHttpUrl()
        fun cookie(name: String, value: String, expiresAt: Long = Long.MAX_VALUE) = Cookie.Builder()
            .name(name).value(value).domain("qishui.com").path("/").secure().expiresAt(expiresAt).build()
        val jar = QishuiCookieJar()
        jar.saveFromResponse(url, listOf(cookie("sessionid", "abc123"), cookie("passport_csrf_token", "csrf")))
        assertEquals("abc123", jar.sessionId())
        assertTrue(jar.hasSessionCookie())
        val header = jar.headerFor(url)
        assertTrue(header.contains("sessionid=abc123"))
        assertTrue(header.contains("passport_csrf_token=csrf"))
        jar.saveFromResponse(url, listOf(cookie("sessionid", "abc123", expiresAt = 0)))
        assertNull(jar.sessionId())
        assertFalse(jar.hasSessionCookie())
        assertEquals("abc123", qishuiSessionId("sessionid=abc123; sid_guard=guard"))
        assertNull(qishuiSessionId("passport_csrf_token=csrf"))
    }
}

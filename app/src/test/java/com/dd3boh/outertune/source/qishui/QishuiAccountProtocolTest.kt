package com.dd3boh.outertune.source.qishui

import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.qishuiText
import com.dd3boh.outertune.source.lx.toMediaMetadata
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    fun buildsOfficialScanPageUrlAndNormalizesMobile() {
        val scan = QishuiAccountApi.buildScanUrl("a b+c")
        assertTrue(scan.startsWith("https://bff-pc.qishui.com/light/invoke/scan_login?"))
        assertTrue(scan.contains("token=a%20b%2Bc"))
        assertTrue(scan.contains("os=Windows"))
        assertTrue(scan.contains("computer_name=AnhePlayer"))
        assertEquals("+86 13800138000", QishuiAccountApi.normalizeMobile("138 0013 8000"))
        assertEquals("+86 13800138000", QishuiAccountApi.normalizeMobile("86 13800138000"))
        assertNull(QishuiAccountApi.normalizeMobile("12345"))
        assertNull(QishuiAccountApi.normalizeMobile("861380013800"))
    }

    @Test
    fun keepsOfficialQrPayloadAndEncodesSmsFields() {
        val official = "https://bff-pc.qishui.com/ucenter_web/app/sdk-next?device_platform=PC&qr_source_aid=386088&token=abc"
        assertEquals(official, QishuiAccountApi.officialScanUrl(official))
        assertNull(QishuiAccountApi.officialScanUrl("https://evil.example/scan?token=abc"))
        assertNull(QishuiAccountApi.officialScanUrl("http://bff-pc.qishui.com/scan?token=abc"))
        assertNull(QishuiAccountApi.officialScanUrl("https://bff-pc.qishui.com/scan"))
        assertEquals("3731", QishuiAccountApi.xor5Hex("24"))
        assertEquals("3d332534363d", QishuiAccountApi.xor5Hex("86 138"))
    }

    @Test
    fun decidesQrStatesWithoutEchoingUpstreamText() {
        fun state(body: String) = QishuiAccountApi.decideQrStatus(json(body))
        assertEquals(QishuiQrStatus.WAITING, state("""{"status":"new"}""").status)
        assertEquals(QishuiQrStatus.SCANNED, state("""{"status":"2"}""").status)
        assertEquals(QishuiQrStatus.CONFIRMED, state("""{"status":"3"}""").status)
        assertEquals(QishuiQrStatus.EXPIRED, state("""{"status":"expired"}""").status)
        assertTrue(state("""{"status":"refused"}""").message.contains("拒绝"))
        assertEquals(QishuiQrStatus.FAILED, state("""{"status":"error","error_code":5}""").status)
        val mfa = state("""{"status":"new","error_code":2046}""")
        assertEquals(QishuiQrStatus.SCANNED, mfa.status)
        assertTrue(mfa.message.contains("二次验证"))
        val throttled = state("""{"status":"new","error_code":7}""")
        assertEquals(QishuiQrStatus.WAITING, throttled.status)
        assertTrue(throttled.throttled)
        val failed = state("""{"status":"failed","description":"private-token"}""")
        assertFalse(failed.message.contains("private-token"))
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

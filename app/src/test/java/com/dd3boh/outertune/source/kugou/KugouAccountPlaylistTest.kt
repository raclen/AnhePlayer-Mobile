package com.dd3boh.outertune.source.kugou

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class KugouAccountPlaylistTest {
    private val session = KugouSession(guid = "test-device-a", dfid = "test-dfid-a", userId = "9007199254740993001",
        token = "test-token-a", accountScope = "test-scope-a")
    private val songHash = "0123456789abcdef0123456789abcdef"

    @Test fun `cloudlist requests use one snapshot for body query headers and exact signature`() {
        val newSession = session.copy(userId = "test-user-b", token = "test-token-b", guid = "test-device-b", dfid = "test-dfid-b")
        val api = KugouApi { newSession }
        listOf(
            Triple(KugouAccountPlaylistProtocol.LIST_PATH, KugouAccountPlaylistProtocol.listBody(session, 1), KugouAccountPlaylistProtocol.accountQuery),
            Triple(KugouAccountPlaylistProtocol.SONGS_PATH, KugouAccountPlaylistProtocol.songsBody(session, "9007199254740993002", 2), KugouAccountPlaylistProtocol.accountQuery),
        ).forEach { (path, body, query) ->
            val serialized = body.toString()
            val request = api.buildRequest(path, query, serialized, post = true,
                router = KugouAccountPlaylistProtocol.ROUTER, sessionOverride = session)
            assertEquals("https", request.url.scheme)
            assertEquals("gateway.kugou.com", request.url.host)
            assertEquals(path, request.url.encodedPath)
            assertEquals("cloudlist.service.kugou.com", request.header("x-router"))
            assertEquals("POST", request.method)
            assertEquals(serialized, Buffer().also { request.body!!.writeTo(it) }.readUtf8())
            assertEquals(session.userId, request.url.queryParameter("userid"))
            assertEquals(session.token, request.url.queryParameter("token"))
            assertEquals(session.dfid, request.header("dfid"))
            assertEquals(session.mid, request.header("mid"))
            assertEquals("30", body.text("pagesize"))
            assertEquals("1", request.url.queryParameter("plat"))
            assertEquals(session.userId, body.text("userid"))
            assertEquals(session.token, body.text("token"))
            val params = request.url.queryParameterNames.filter { it != "signature" }.associateWith { request.url.queryParameter(it)!! }
            assertEquals(KugouCrypto.signature(params, serialized), request.url.queryParameter("signature"))
            assertFalse(serialized.contains(newSession.token))
        }
        assertEquals("9007199254740993002", KugouAccountPlaylistProtocol.songsBody(session, "9007199254740993002", 2).text("listid"))
        assertEquals("0", KugouAccountPlaylistProtocol.listBody(session, 1).text("total_ver"))
        assertEquals("2", KugouAccountPlaylistProtocol.listBody(session, 1).text("type"))
        assertEquals("/v8/get_all_list", KugouAccountPlaylistProtocol.LIST_PATH)
        assertEquals("/v4/get_list_all_file", KugouAccountPlaylistProtocol.SONGS_PATH)
    }

    @Test fun `account list keeps all playlist kinds with string ids and excludes collected albums`() {
        val body = response(buildJsonObject {
            put("userid", session.userId); put("list_count", 4)
            put("info", buildJsonArray {
                add(buildJsonObject {
                    put("listid", 9007199254740993002L); put("list_create_gid", "gid-created")
                    put("name", "自建"); put("count", 2); put("list_create_userid", session.userId)
                    put("pic", "http://example.test/{size}/cover.jpg")
                })
                add(buildJsonObject { put("listid", "2"); put("global_collection_id", "gid-collected"); put("name", "收藏"); put("list_create_userid", "other-user") })
                add(buildJsonObject { put("listid", "3"); put("name", "默认"); put("is_def", 2) })
                add(buildJsonObject { put("listid", "4"); put("name", "收藏专辑"); put("authors", buildJsonArray {}) })
            })
        })
        val result = KugouAccountPlaylistProtocol.playlists(body, session.userId)
        assertEquals(4, result.rawCount)
        assertEquals(4L, result.total)
        assertEquals(listOf("9007199254740993002", "2", "3"), result.items.map { it.listId })
        assertEquals("gid-created", result.items[0].globalId)
        assertFalse(result.items[0].isCollected)
        assertEquals("https://example.test/480/cover.jpg", result.items[0].coverUrl)
        assertEquals("gid-collected", result.items[1].globalId)
        assertEquals("gid-collected", result.items[1].ownGlobalId)
        assertTrue(result.items[1].isCollected)
        assertTrue(result.items[2].isDefault)
        assertFalse(result.items[2].isCollected)
    }

    @Test fun `collected playlist prefers creator gid over the empty local copy`() {
        // 收藏行的自身 gid 是本人账号内的副本，曲目属于 list_create_gid 指向的原作者歌单。
        val body = response(buildJsonObject {
            put("userid", session.userId)
            put("info", buildJsonArray {
                add(buildJsonObject {
                    put("listid", "3"); put("name", "示例收藏歌单"); put("count", 93)
                    put("type", 1); put("global_collection_id", "collection_3_${session.userId}_3_0")
                    put("list_create_userid", "20002"); put("list_create_listid", "11")
                    put("list_create_gid", "collection_3_20002_11_0")
                })
            })
        })
        val playlist = KugouAccountPlaylistProtocol.playlists(body, session.userId).items.single()
        assertEquals("collection_3_20002_11_0", playlist.globalId)
        assertEquals("collection_3_${session.userId}_3_0", playlist.ownGlobalId)
        assertTrue(playlist.isCollected)
        assertEquals("collection_3_20002_11_0", KugouAccountPlaylistProtocol.collectedSongsQuery(playlist.globalId, 1)["global_collection_id"])

        // 缺少 type 与外部创建者字段时，两个 gid 不一致同样足以判定为收藏副本。
        val gidOnly = KugouAccountPlaylistProtocol.playlists(response(buildJsonObject {
            put("userid", session.userId)
            put("info", buildJsonArray { add(buildJsonObject {
                put("listid", "5"); put("name", "未知来源")
                put("global_collection_id", "collection_3_${session.userId}_5_0")
                put("list_create_gid", "collection_3_20002_11_0")
            }) })
        }), session.userId).items.single()
        assertTrue(gidOnly.isCollected)
        assertEquals("collection_3_20002_11_0", gidOnly.globalId)

        // 自建歌单两者一致，不会被改成 creator gid。
        val created = KugouAccountPlaylistProtocol.playlists(response(buildJsonObject {
            put("userid", session.userId)
            put("info", buildJsonArray { add(buildJsonObject {
                put("listid", "9"); put("name", "自建"); put("type", 0)
                put("global_collection_id", "collection_3_${session.userId}_9_0")
                put("list_create_userid", session.userId); put("list_create_listid", "9")
                put("list_create_gid", "collection_3_${session.userId}_9_0")
            }) })
        }), session.userId).items.single()
        assertFalse(created.isCollected)
        assertEquals("collection_3_${session.userId}_9_0", created.globalId)
    }

    @Test fun `collected playlist count prefers songcount over the local copy count`() {
        // 收藏歌单本人副本的 count 常为 0，songcount 才是原歌单真实曲目数。
        val rows = response(buildJsonObject {
            put("userid", session.userId)
            put("info", buildJsonArray {
                add(buildJsonObject {
                    put("listid", "3"); put("name", "收藏"); put("type", 1); put("count", 0); put("songcount", 93)
                })
                add(buildJsonObject { put("listid", "4"); put("name", "只有 count"); put("type", 0); put("count", 12) })
                add(buildJsonObject { put("listid", "5"); put("name", "无数量") })
            })
        })
        val items = KugouAccountPlaylistProtocol.playlists(rows, session.userId).items
        assertEquals(93L, items[0].songCount)
        assertEquals(12L, items[1].songCount)
        assertNull(items[2].songCount)
    }

    @Test fun `playlist count takes the max across count aliases and never lets zero win`() {
        // 单字段为 0 或缺失不能覆盖其它字段给出的真实数量；m_count 与 count 同时存在时取更大值。
        val rows = response(buildJsonObject {
            put("userid", session.userId)
            put("info", buildJsonArray {
                add(buildJsonObject {
                    put("listid", "1"); put("name", "收藏 A"); put("type", 1); put("count", 0); put("m_count", 85)
                })
                add(buildJsonObject {
                    put("listid", "2"); put("name", "收藏 B"); put("type", 1); put("count", 93); put("m_count", 85)
                })
                add(buildJsonObject {
                    put("listid", "3"); put("name", "收藏 C"); put("type", 1); put("count", "0"); put("songcount", "0")
                })
            })
        })
        val items = KugouAccountPlaylistProtocol.playlists(rows, session.userId).items
        assertEquals(85L, items[0].songCount)
        assertEquals(93L, items[1].songCount)
        assertEquals(0L, items[2].songCount)
    }

    @Test fun `playlist detail batch query carries session and parses counts by global id`() {
        val gids = listOf("collection_3_20002_11_0", "collection_3_20002_12_0")
        val body = KugouAccountPlaylistProtocol.detailBody(session, gids)
        val request = KugouApi { session }.buildRequest(
            path = KugouAccountPlaylistProtocol.DETAIL_PATH,
            query = emptyMap(),
            body = body.toString(),
            post = true,
            router = KugouAccountPlaylistProtocol.DETAIL_ROUTER,
            sessionOverride = session,
        )
        assertEquals("/v3/get_list_info", request.url.encodedPath)
        assertEquals("pubsongs.kugou.com", request.header("x-router"))
        val rows = body["data"] as kotlinx.serialization.json.JsonArray
        assertEquals(2, rows.size)
        assertEquals("collection_3_20002_11_0", (rows[0] as JsonObject).text("global_collection_id"))
        assertEquals("0", (rows[0] as JsonObject).text("userid"))
        assertEquals(session.userId, body.text("userid"))
        assertEquals(session.token, body.text("token"))

        val counts = KugouAccountPlaylistProtocol.detailCounts(response(buildJsonArray {
            add(buildJsonObject { put("global_collection_id", gids[0]); put("count", 93) })
            add(buildJsonObject { put("global_collection_id", gids[1]); put("count", "41") })
            add(buildJsonObject { put("global_collection_id", "collection_3_x_1_0"); put("count", 0) })
        }))
        assertEquals(mapOf(gids[0] to 93L, gids[1] to 41L), counts)
        // 单对象与嵌套数组两种响应形态都兼容，空对象返回空映射。
        assertEquals(mapOf(gids[0] to 93L), KugouAccountPlaylistProtocol.detailCounts(
            response(buildJsonObject { put("global_collection_id", gids[0]); put("count", 93) })
        ))
        assertTrue(KugouAccountPlaylistProtocol.detailCounts(response(buildJsonObject {})).isEmpty())
    }

    @Test fun `collected playlist tracks query uses globalId with current session and reads list_info count`() {
        val query = KugouAccountPlaylistProtocol.collectedSongsQuery("collection_3_999_1_0", 2)
        val request = KugouApi { session }.buildRequest(
            path = KugouAccountPlaylistProtocol.COLLECTED_SONGS_PATH,
            query = query,
            body = "",
            post = false,
            sessionOverride = session,
        )
        assertEquals("/pubsongs/v2/get_other_list_file_nofilt", request.url.encodedPath)
        assertNull(request.header("x-router"))
        assertEquals("collection_3_999_1_0", request.url.queryParameter("global_collection_id"))
        assertEquals("30", request.url.queryParameter("begin_idx"))
        assertEquals("30", request.url.queryParameter("pagesize"))
        assertEquals(session.userId, request.url.queryParameter("userid"))
        assertEquals(session.token, request.url.queryParameter("token"))

        val body = response(buildJsonObject {
            put("list_info", buildJsonObject { put("name", "经典儿歌"); put("count", 41) })
            put("songs", buildJsonArray { add(song("1", songHash)) })
        })
        val page = KugouAccountPlaylistProtocol.songs(body)
        assertEquals(41L, page.total)
        assertEquals(listOf("kgc_$songHash"), page.items.inPlaylistOrder().map { it.id })
    }

    @Test fun `valid empty list differs from malformed list and wrong account`() {
        val empty = response(buildJsonObject { put("userid", session.userId); put("list_count", 0); put("info", buildJsonArray {}) })
        assertTrue(KugouAccountPlaylistProtocol.playlists(empty, session.userId).items.isEmpty())
        listOf(
            """{"status":1,"data":{"userid":"${session.userId}","list_count":0}}""",
            """{"status":0,"data":{"list_count":0,"info":[]}}""",
            """{"status":1,"data":{"userid":"other-user","list_count":0,"info":[]}}""",
            """{"status":1,"data":{"userid":"${session.userId}","list_count":1,"info":[{}]}}""",
        ).forEach { raw ->
            expectIOException { KugouAccountPlaylistProtocol.playlists(kugouJson.parseToJsonElement(raw) as JsonObject, session.userId) }
        }
    }

    @Test fun `account list supports documented row total and playlist field aliases`() {
        // 公开 SDK 协议形状的合成用例，不是真实账号响应。
        listOf("info", "lists", "list", "data", "Lists").forEachIndexed { index, key ->
            val idKey = listOf("listid", "list_id", "id")[index % 3]
            val titleKey = listOf("name", "list_name", "specialname")[index % 3]
            val countKey = listOf("list_count", "listCount", "count")[index % 3]
            val body = response(buildJsonObject {
                put("info", JsonNull); put(countKey, "1")
                put(key, buildJsonArray { add(buildJsonObject {
                    put(idKey, "9007199254740993002"); put(titleKey, "测试歌单")
                    put("gid", "global-id"); put("create_userid", "creator-id"); put("m_count", "2")
                    put("flexible_cover", "http://example.test/{size}/cover.jpg")
                }) })
            })
            val result = KugouAccountPlaylistProtocol.playlists(body, session.userId)
            assertEquals(1L, result.total)
            assertEquals(1, result.rawCount)
            val playlist = result.items.single()
            assertEquals("9007199254740993002", playlist.listId)
            assertEquals("测试歌单", playlist.title)
            assertEquals("global-id", playlist.globalId)
            assertEquals("creator-id", playlist.creatorId)
            assertEquals(2L, playlist.songCount)
            assertEquals("https://example.test/480/cover.jpg", playlist.coverUrl)
        }
    }

    @Test fun `account lists allow absent totals direct arrays and one nested data wrapper`() {
        val rows = buildJsonArray { add(buildJsonObject { put("listid", "1"); put("name", "测试歌单") }) }
        listOf<JsonElement>(rows, buildJsonObject { put("info", rows) },
            buildJsonObject { put("data", buildJsonObject { put("lists", rows) }) }).forEach { data ->
            val result = KugouAccountPlaylistProtocol.playlists(response(data), session.userId)
            assertEquals("1", result.items.single().listId)
            assertNull(result.total)
        }
        val empty = response(buildJsonObject { put("userid", session.userId); put("info", buildJsonArray {}) })
        assertTrue(KugouAccountPlaylistProtocol.playlists(empty, session.userId).items.isEmpty())
        listOf("userid", "user_id", "uid").forEach { key ->
            expectIOException {
                KugouAccountPlaylistProtocol.playlists(response(buildJsonObject {
                    put(key, "other-user"); put("data", buildJsonObject { put("info", rows) })
                }), session.userId)
            }
        }
    }

    @Test fun `songs keep repeated entries and sequence without credentials in metadata`() {
        val body = response(buildJsonObject {
            put("count", 3)
            put("songs", buildJsonArray {
                add(song("1", songHash)); add(song("2", "abcdef0123456789abcdef0123456789")); add(song("3", songHash))
            })
        })
        val result = KugouAccountPlaylistProtocol.songs(body)
        assertEquals(3, result.items.size)
        val ordered = result.items.inPlaylistOrder()
        assertEquals(listOf("kgc_$songHash", "kgc_abcdef0123456789abcdef0123456789", "kgc_$songHash"), ordered.map { it.id })
        ordered.forEach {
            assertEquals("kg_concept", it.source)
            assertEquals(180, it.duration)
            assertFalse(it.sourceData.orEmpty().contains(session.userId))
            assertFalse(it.sourceData.orEmpty().contains(session.token))
            assertFalse(it.sourceData.orEmpty().contains("https://private.test"))
        }
        expectIOException {
            KugouAccountPlaylistProtocol.songs(kugouJson.parseToJsonElement("""{"status":1,"data":{"count":1,"songs":[{}]}}""") as JsonObject)
        }
        expectIOException {
            KugouAccountPlaylistProtocol.songs(kugouJson.parseToJsonElement("""{"status":1,"data":{"count":1}}""") as JsonObject)
        }
    }

    @Test fun `tracks support documented info count and other array aliases without soft empty fallback`() {
        // 依据 kugou_sdk 0.2.9 src/playlist/types.rs 的数组键契约构造测试，不是真实账号响应样本。
        listOf("info", "list", "lists", "data", "song_list", "songlist").forEach { key ->
            val body = response(buildJsonObject {
                put("count", 2)
                put(key, buildJsonArray { add(song("1", songHash)); add(song("2", songHash)) })
            })
            val result = KugouAccountPlaylistProtocol.songs(body)
            assertEquals(2L, result.total)
            assertEquals(2, result.rawCount)
            assertEquals(listOf("kgc_$songHash", "kgc_$songHash"), result.items.inPlaylistOrder().map { it.id })
            val empty = response(buildJsonObject { put("count", 0); put(key, buildJsonArray {}) })
            assertTrue(KugouAccountPlaylistProtocol.songs(empty).items.isEmpty())
        }
        listOf(
            """{"status":1,"data":{"count":1,"info":null}}""",
            """{"status":1,"data":{"count":0,"info":{}}}""",
            """{"status":1,"data":{"count":1,"info":[null]}}""",
        ).forEach { raw -> expectIOException { KugouAccountPlaylistProtocol.songs(kugouJson.parseToJsonElement(raw) as JsonObject) } }
    }

    @Test fun `empty track responses and unresolvable tracks do not break valid playlist items`() {
        listOf(
            """{"status":1,"data":{"count":0}}""",
            """{"status":1,"data":{"count":0,"info":null}}""",
            """{"status":1,"data":{"count":0,"songs":null}}""",
            """{"status":1,"data":{}}""",
            """{"status":1,"data":null}""",
        ).forEach { raw ->
            val result = KugouAccountPlaylistProtocol.songs(kugouJson.parseToJsonElement(raw) as JsonObject)
            assertTrue(result.items.isEmpty())
            assertEquals(0, result.rawCount)
        }

        val mixed = response(buildJsonObject {
            put("count", 3)
            put("info", buildJsonArray {
                add(buildJsonObject { put("fileid", "1"); put("name", "本地未匹配占位歌曲") })
                add(buildJsonObject { put("fileid", "2"); put("HQFileHash", "fedcba9876543210fedcba9876543210"); put("name", "歌手 - 仅高音质哈希") })
                add(song("3", songHash))
            })
        })
        val page = KugouAccountPlaylistProtocol.songs(mixed)
        assertEquals(3, page.rawCount)
        assertEquals(listOf("kgc_fedcba9876543210fedcba9876543210", "kgc_$songHash"), page.items.inPlaylistOrder().map { it.id })
    }

    @Test fun `tracks accept absent totals direct arrays and valid aliases after null or non array fields`() {
        val rows = buildJsonArray { add(song("1", songHash)); add(song("2", songHash)) }
        listOf<JsonElement>(
            rows,
            buildJsonObject { put("songs", JsonNull); put("info", rows) },
            buildJsonObject { put("songs", buildJsonObject {}); put("info", rows) },
            buildJsonObject { put("data", buildJsonObject { put("songs", rows) }) },
        ).forEach { data ->
            val result = KugouAccountPlaylistProtocol.songs(response(data))
            assertNull(result.total)
            assertEquals(listOf("kgc_$songHash", "kgc_$songHash"), result.items.inPlaylistOrder().map { it.id })
        }
        val empty = response(buildJsonObject { put("info", buildJsonArray {}) })
        assertTrue(KugouAccountPlaylistProtocol.songs(empty).items.isEmpty())
    }

    @Test fun `explicit malformed totals and malformed arrays still fail instead of becoming empty pages`() {
        listOf("-1", "\"invalid\"", "{}", "[]", "true").forEach { count ->
            expectIOException { KugouAccountPlaylistProtocol.playlists(kugouJson.parseToJsonElement(
                """{"status":1,"data":{"list_count":$count,"info":[]}}""") as JsonObject, session.userId) }
            expectIOException { KugouAccountPlaylistProtocol.songs(kugouJson.parseToJsonElement(
                """{"status":1,"data":{"count":$count,"songs":[]}}""") as JsonObject) }
        }
        listOf("null", "{}", "1", "[null]").forEach { rows ->
            expectIOException { KugouAccountPlaylistProtocol.playlists(kugouJson.parseToJsonElement(
                """{"status":1,"data":{"info":$rows}}""") as JsonObject, session.userId) }
        }
    }

    @Test fun `pagination with unknown totals continues full pages and ends on short or empty page`() {
        val full = KugouAccountPage<String>(emptyList(), 30, null, "page-1")
        val first = KugouAccountPagination().advance(full)
        assertTrue(first.hasMore)
        assertEquals(2, first.requireNextPage())
        assertFalse(first.advance(KugouAccountPage<String>(emptyList(), 1, null, "page-2")).hasMore)
        assertFalse(first.advance(KugouAccountPage<String>(emptyList(), 0, null, "empty")).hasMore)
        assertFalse(KugouAccountPagination().advance(KugouAccountPage<String>(emptyList(), 0, null, "empty")).hasMore)
        expectIllegalState { first.advance(full) }
    }

    @Test fun `pagination advances through filtered empty page using raw count and retries unchanged page`() {
        val emptyFilteredPage = KugouAccountPage<KugouAccountPlaylist>(emptyList(), 30, 31, "page-1")
        val first = KugouAccountPagination().advance(emptyFilteredPage)
        assertEquals(1, first.page)
        assertEquals(30L, first.rawCount)
        assertTrue(first.hasMore)
        assertEquals(2, first.requireNextPage())
        // 失败不更新原状态；重试仍请求第 2 页。
        assertEquals(2, first.requireNextPage())
        val second = first.advance(KugouAccountPage<KugouAccountPlaylist>(emptyList(), 1, 31, "page-2"))
        assertEquals(31L, second.rawCount)
        assertFalse(second.hasMore)
    }

    @Test fun `pagination finishes cleanly on short pages or lagging totals while rejecting stalled full pages`() {
        val page = KugouAccountPage<String>(emptyList(), 30, 6001, "repeated")
        val first = KugouAccountPagination().advance(page)
        expectIllegalState { first.advance(page) }
        assertFalse(first.advance(KugouAccountPage<String>(emptyList(), 0, 40, "empty")).hasMore)
        assertFalse(KugouAccountPagination().advance(KugouAccountPage<String>(emptyList(), 1, 31, "short")).hasMore)
        assertFalse(KugouAccountPagination().advance(KugouAccountPage<String>(emptyList(), 2, 0, "lagging")).hasMore)
        var pagination = KugouAccountPagination()
        repeat(200) { index -> pagination = pagination.advance(KugouAccountPage<String>(emptyList(), 30, 6001, "page-$index")) }
        assertTrue(pagination.hasMore)
        expectIllegalState { pagination.requireNextPage() }
    }

    @Test fun `scope migrates once survives serialization and renewal but explicit login can replace it`() {
        val legacy = kugouJson.decodeFromString<KugouSession>("""{"userId":"test-user","token":"test-token"}""")
        assertEquals("", legacy.accountScope)
        val migrated = legacy.withAccountScope()
        assertTrue(migrated.accountScope.isNotBlank())
        assertEquals(migrated.accountScope, migrated.withAccountScope().accountScope)
        assertEquals(migrated.accountScope, migrated.copy(token = "test-renewed-token").accountScope)
        val restored = kugouJson.decodeFromString<KugouSession>(kugouJson.encodeToString(KugouSession.serializer(), migrated)).withAccountScope()
        assertEquals(migrated.accountScope, restored.accountScope)
        val relogin = migrated.withNewLoginScope()
        assertNotEquals(migrated.accountScope, relogin.accountScope)
        assertEquals("", KugouSession().withAccountScope().accountScope)
    }

    @Test fun `expired scope stays invalid after process restore and A B A logins use distinct scopes`() {
        val a = session.withNewLoginScope()
        val state = KugouAccountState(status = KugouAccountStatus.SIGNED_IN, userId = a.userId, accountScope = a.accountScope)
        assertTrue(state.matchesAccountScope(a.accountScope))
        assertFalse(state.copy(status = KugouAccountStatus.SIGNED_OUT).matchesAccountScope(a.accountScope))
        assertFalse(state.copy(status = KugouAccountStatus.EXPIRED).matchesAccountScope(a.accountScope))
        val expired = a.withExpiredScope()
        assertNotEquals(a.accountScope, expired.accountScope)
        val restored = kugouJson.decodeFromString<KugouSession>(kugouJson.encodeToString(KugouSession.serializer(), expired))
        assertTrue(restored.accountExpired)
        assertFalse(state.copy(accountScope = restored.accountScope).matchesAccountScope(a.accountScope))
        val b = a.copy(userId = "other-user").withNewLoginScope()
        val aAgain = b.copy(userId = a.userId).withNewLoginScope()
        assertNotEquals(a.accountScope, aAgain.accountScope)
        assertNotEquals(b.accountScope, aAgain.accountScope)
        assertFalse(state.copy(accountScope = aAgain.accountScope).matchesAccountScope(a.accountScope))
        val renewed = a.copy(token = "test-renewed-token")
        assertTrue(state.copy(accountScope = renewed.accountScope).matchesAccountScope(a.accountScope))
    }

    private fun song(fileId: String, hash: String): JsonObject = buildJsonObject {
        put("fileid", fileId); put("hash", hash); put("name", "歌手 - 歌名"); put("timelen", 180000)
        put("userid", session.userId); put("token", session.token); put("url", "https://private.test/audio")
    }
    private fun response(data: JsonElement) = buildJsonObject { put("status", 1); put("data", data) }
    private fun expectIOException(action: () -> Unit) {
        try { action(); fail("异常响应不能作为空歌单成功返回") } catch (_: IOException) { }
    }
    private fun expectIllegalState(action: () -> Unit) {
        try { action(); fail("异常分页必须停止") } catch (_: IllegalStateException) { }
    }
}

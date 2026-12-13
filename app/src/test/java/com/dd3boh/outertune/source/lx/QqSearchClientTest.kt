package com.dd3boh.outertune.source.lx

import io.ktor.http.HttpMethod
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class QqSearchClientTest {
    private val signedSong = """{
        "mid":"SongA","id":9007199254740993,"title":"夜曲","interval":226,
        "singer":[{"name":"周杰伦"}],"album":{"mid":"Album-A","id":88,"name":"十一月的萧邦"},
        "file":{"media_mid":"FileA","size_128mp3":12,"size_320mp3":30,"size_flac":120}
    }"""
    private val legacySong = """{
        "songmid":"legacy-mid","songid":"56","songname":"旧版歌曲","singer":[{"name":"歌手"}],
        "strMediaMid":"LegacyFile","albummid":"Legacy-Album","albumid":"77","size320":90
    }"""

    @Test
    fun signsFixedUpstreamVectors() {
        // 由固定提交的上游 zzcSign 和 Node SHA-1/Base64 得出。向量包含需从 Base64 移除的字符。
        assertEquals("zzcf0e03e5gx4qeiq5cfgdyqwu7sdqfsb5fro3aa45053", qqSearchSignature(""))
        assertEquals("zzc163db6e8l6noj1uu5ylcp8kabaw6rnxos4b998e04e", qqSearchSignature("abc"))
        assertEquals("zzc7a37174q7yvorlvavwqqlfcupfnfncnapc125347cc", qqSearchSignature("QQ/夜曲🎵"))
    }

    @Test
    fun signsTheExactUtf8JsonAndPreservesOriginalSongFields() = runBlocking {
        val query = "夜曲\"\\🎵\n"
        val requests = mutableListOf<QqSearchRequest>()
        val api = QqSearchApi(searchId = { "0123456789ABCDEF0123456789ABCDEF00042" }) { request ->
            requests += request
            json(signedResponse(listOf(signedSong, signedSong, "{}", "null"), "31"))
        }

        val page = api.searchPage(query, 2)
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("QQMusic 14090508(android 12)", request.userAgent)
        assertEquals(
            "https://u.y.qq.com/cgi-bin/musics.fcg?sign=zzc44e3ed3nk7wea7or1rxrpk4ugfo4vtmce5603b23",
            request.url,
        )
        val body = lxJson.parseToJsonElement(request.body!!).jsonObject
        val comm = body.getValue("comm").jsonObject
        val param = body.getValue("req").jsonObject.getValue("param").jsonObject
        assertEquals("0", comm.getValue("uin").jsonPrimitive.content)
        assertEquals("", comm.getValue("psrf_qqaccess_token").jsonPrimitive.content)
        assertEquals("15", param.getValue("num_per_page").jsonPrimitive.content)
        assertEquals(query, param.getValue("query").jsonPrimitive.content)

        assertTrue(page.hasMore)
        val song = page.items.single()
        assertEquals("tx_SongA", song.id)
        assertEquals("SongA", song.songmid)
        assertEquals("SongA", song.mid)
        assertEquals("9007199254740993", song.songId)
        assertEquals(song.songId, song.meta.id)
        assertEquals("FileA", song.strMediaMid)
        assertEquals(song.strMediaMid, song.meta.strMediaMid)
        assertEquals("Album-A", song.albumMid)
        assertEquals(song.albumMid, song.meta.albumMid)
        assertEquals("88", song.meta.albumId)
        assertEquals("十一月的萧邦", song.meta.albumName)
        assertEquals("周杰伦", song.singer)
        assertEquals(226, song.interval.toDurationSeconds())
        assertEquals(listOf("128k", "320k", "flac"), song.meta.qualitys.map { it.type })
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M000Album-A.jpg", song.meta.picUrl)
    }

    @Test
    fun usesTheRawFifteenRowPageSizeWhenTotalIsMissing() = runBlocking {
        val api = QqSearchApi { json(signedResponse(List(14) { signedSong } + "{}", "null")) }
        val page = api.searchPage("夜曲", 1)
        assertTrue(page.hasMore)
        assertEquals(1, page.items.size)
    }

    @Test
    fun successfulEmptyResponsesNeverFallBack() = runBlocking {
        val responses = listOf(
            signedResponse(emptyList(), "0"),
            signedResponse(emptyList(), "30"),
            """{"code":"0","req":{"code":"0","data":{"meta":{"sum":0},"body":{"song":{}}}}}""",
            """{"code":0,"req":{"code":0,"data":{"meta":{"sum":0},"body":{}}}}""",
            signedResponse(listOf("{}"), "1"),
        )
        for (body in responses) {
            val api = QqSearchApi { request ->
                assertEquals(HttpMethod.Post, request.method)
                json(body)
            }
            val page = api.searchPage("无结果", 2)
            assertTrue(page.items.isEmpty())
            assertFalse(page.hasMore)
        }
    }

    @Test
    fun validatesHttpBusinessCodesSchemaAndSizeBeforeLegacyGet() = runBlocking {
        val valid = signedResponse(listOf(signedSong), "1")
        val primaryFailures = listOf(
            json(valid, 503),
            json(valid.replaceFirst("\"code\":0", "\"code\":1001")),
            json(valid.replace("\"req\":{\"code\":0", "\"req\":{\"code\":1002")),
            json("""{"code":0,"req":{"data":{}}}"""),
            json("""{"code":0,"req":{"code":0,"data":{"meta":{"sum":2},"body":{"song":{}}}}}"""),
            json("""{"code":0,"req":{"code":0,"data":{"meta":{"sum":0},"body":{"song":[]}}}}"""),
            json("{broken"),
            QqSearchResponse(200, byteArrayOf(0xC0.toByte(), 0xAF.toByte())),
            json(valid.padEnd(QQ_SEARCH_MAX_BODY_BYTES.toInt() + 1, ' ')),
        )
        val query = "夜曲 / e&+=🎵"
        for (failure in primaryFailures) {
            val requests = mutableListOf<QqSearchRequest>()
            val api = QqSearchApi { request ->
                requests += request
                if (request.method == HttpMethod.Post) failure else json(legacyResponse(legacySong, 16))
            }
            val page = api.searchPage(query, 2)
            assertEquals(listOf(HttpMethod.Post, HttpMethod.Get), requests.map { it.method })
            val legacy = requests.last()
            assertNull(legacy.body)
            val url = Url(legacy.url)
            assertEquals("https", url.protocol.name)
            assertEquals("c.y.qq.com", url.host)
            assertEquals(setOf("p", "n", "w", "format", "new_json"), url.parameters.names())
            assertEquals("2", url.parameters["p"])
            assertEquals("15", url.parameters["n"])
            assertEquals(query, url.parameters["w"])
            assertEquals("json", url.parameters["format"])
            assertEquals("1", url.parameters["new_json"])
            assertFalse(page.hasMore)
            val song = page.items.single()
            assertEquals("tx_legacy-mid", song.id)
            assertEquals("56", song.songId)
            assertEquals("LegacyFile", song.strMediaMid)
            assertEquals("Legacy-Album", song.albumMid)
        }
    }

    @Test
    fun failedFallbackDoesNotExposeTransportOrResponseContents() = runBlocking {
        val methods = mutableListOf<HttpMethod>()
        val api = QqSearchApi { request ->
            methods += request.method
            if (request.method == HttpMethod.Post) throw IOException("private URL https://example.com?sign=secret")
            json(legacyResponse(legacySong, 16).replaceFirst("\"code\":0", "\"code\":17"))
        }
        val error = runCatching { api.searchPage("私密查询", 1) }.exceptionOrNull()!!
        assertEquals(listOf(HttpMethod.Post, HttpMethod.Get), methods)
        assertEquals("QQ 音乐搜索失败，请稍后重试", error.message)
        assertNull(error.cause)
        assertTrue(error.suppressed.isEmpty())
    }

    @Test
    fun propagatesCancellationFromEitherTransportAttempt() = runBlocking {
        for (attempt in listOf(HttpMethod.Post, HttpMethod.Get)) {
            val methods = mutableListOf<HttpMethod>()
            val cancelled = CancellationException("cancelled")
            val api = QqSearchApi { request ->
                methods += request.method
                if (request.method == attempt) throw cancelled
                json("{}", 503)
            }
            val actual = runCatching { api.searchPage("夜曲", 1) }.exceptionOrNull()
            // Gradle 开启协程堆栈恢复时可能复制异常，原异常仍在 cause 链内。
            assertTrue(actual is CancellationException)
            assertTrue(generateSequence(actual) { it.cause }.any { it === cancelled })
            assertEquals(if (attempt == HttpMethod.Post) listOf(HttpMethod.Post) else listOf(HttpMethod.Post, HttpMethod.Get), methods)
        }
    }

    @Test
    fun cancellingAnInflightPrimaryDoesNotAttemptLegacyGet() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val methods = mutableListOf<HttpMethod>()
        val api = QqSearchApi { request ->
            methods += request.method
            entered.complete(Unit)
            awaitCancellation()
        }
        val job = async { api.searchPage("夜曲", 1) }
        entered.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(listOf(HttpMethod.Post), methods)
    }

    @Test
    fun locallyTimedOutPrimaryFallsBackButTwoTimeoutsReturnSafeFailure() = runBlocking {
        for (legacySucceeds in listOf(true, false)) {
            val methods = mutableListOf<HttpMethod>()
            val api = QqSearchApi(requestTimeoutMillis = 200) { request ->
                methods += request.method
                if (legacySucceeds && request.method == HttpMethod.Get) json(legacyResponse(legacySong, 1))
                else awaitCancellation()
            }
            val result = runCatching { api.searchPage("夜曲", 1) }
            assertEquals(listOf(HttpMethod.Post, HttpMethod.Get), methods)
            if (legacySucceeds) assertEquals("tx_legacy-mid", result.getOrThrow().items.single().id)
            else assertEquals("QQ 音乐搜索失败，请稍后重试", result.exceptionOrNull()?.message)
        }
    }

    private fun json(body: String, status: Int = 200) = QqSearchResponse(status, body.encodeToByteArray())

    private fun signedResponse(rows: List<String>, total: String) =
        """{"code":0,"req":{"code":0,"data":{"meta":{"sum":$total},"body":{"song":{"list":[${rows.joinToString(",")}]}}}}}"""

    private fun legacyResponse(song: String, total: Long) =
        """{"code":0,"data":{"song":{"totalnum":$total,"list":[$song]}}}"""
}

package com.dd3boh.outertune.source.subsonic

import androidx.media3.common.C
import com.dd3boh.outertune.playback.serverStreamRetryDelay
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubsonicStreamResponseTest {
    @Test
    fun `HTML success is not passed to the player and can retry once`() {
        val failure = failure(200, "text/html", "<html>private-gateway-page</html>")
        assertEquals(ServerStreamFailure.HTML, failure.failure)
        assertEquals(200, failure.httpCode)
        assertNull(failure.subsonicCode)
        assertFalse(failure.toString().contains("private-gateway-page"))
        assertEquals(0L, serverStreamRetryDelay(failure, 1))
        assertEquals(C.TIME_UNSET, serverStreamRetryDelay(failure, 2))
    }

    @Test
    fun `Subsonic auth errors in JSON and legacy XML never retry`() {
        val json = failure(200, "application/json", """{"subsonic-response":{"status":"failed","error":{"code":40,"message":"private-message"}}}""")
        val xml = failure(200, "text/xml", """<?xml version="1.0"?><subsonic-response><error code="50" message="private-message" /></subsonic-response>""")
        assertEquals(40, json.subsonicCode)
        assertEquals(50, xml.subsonicCode)
        assertFalse(json.toString().contains("private-message"))
        assertEquals(C.TIME_UNSET, serverStreamRetryDelay(json, 1))
        assertEquals(C.TIME_UNSET, serverStreamRetryDelay(xml, 1))
    }

    @Test
    fun `HTTP auth and rate limiting are not retried but a gateway error can be`() {
        assertFalse(failure(403, "text/html", "forbidden").canRetry)
        assertFalse(failure(429, "text/plain", "rate limit").canRetry)
        assertTrue(failure(502, "text/html", "bad gateway").canRetry)
    }

    @Test
    fun `original bytes and Range header pass through unchanged`() {
        val audio = byteArrayOf(0, 0, 0, 12, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())
        val client = OkHttpClient.Builder().addInterceptor(SubsonicStreamResponse).addInterceptor { chain ->
            assertEquals("bytes=32-", chain.request().header("Range"))
            response(chain.request(), 206, "audio/mp4", audio)
        }.build()
        val request = request().newBuilder().header("Range", "bytes=32-").build()
        client.newCall(request).execute().use { assertArrayEquals(audio, it.body.bytes()) }
    }

    @Test
    fun `reopening signs the same raw track without reusing the token parameters`() {
        val client = SubsonicClient(SubsonicServerAccount("server", "Test", "https://music.invalid", "test", "fixture"))
        val first = client.streamUrl("track-1").toHttpUrl()
        val next = client.streamUrl("track-1").toHttpUrl()
        for (url in listOf(first, next)) {
            assertEquals("/rest/stream.view", url.encodedPath)
            assertEquals("track-1", url.queryParameter("id"))
            assertEquals("raw", url.queryParameter("format"))
            assertEquals("json", url.queryParameter("f"))
        }
        assertNotEquals(first.queryParameter("s"), next.queryParameter("s"))
    }

    private fun failure(status: Int, mime: String, body: String): ServerStreamException {
        val client = OkHttpClient.Builder().addInterceptor(SubsonicStreamResponse).addInterceptor { chain ->
            response(chain.request(), status, mime, body.encodeToByteArray())
        }.build()
        return runCatching { client.newCall(request()).execute().close() }.exceptionOrNull() as ServerStreamException
    }

    private fun request(): Request = Request.Builder().url("https://music.invalid/rest/stream.view").build()

    private fun response(request: Request, status: Int, mime: String, body: ByteArray): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
            .body(body.toResponseBody(mime.toMediaType())).build()
}

package com.dd3boh.outertune.playback.downloadManager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test

class DownloadRequestTest {
    @Test
    fun `invalid download url does not leak ekey into error text`() {
        val sentinel = "SECRET_EKEY_SHOULD_NOT_LEAK"
        val rawUrl = "not-a-url?ekey=$sentinel"
        try {
            buildDownloadRequest(rawUrl, "test-agent")
            fail("非法 URL 应被拒绝")
        } catch (error: DownloadInvalidContentException) {
            assertFalse(error.message.orEmpty().contains(sentinel))
            assertFalse(error.message.orEmpty().contains("ekey"))
            assertFalse(error.message.orEmpty().contains("cdn.example"))
            assertFalse(error.toString().contains(sentinel))
        }
    }

    @Test
    fun `valid qmc url keeps its query ekey in memory for cdn request`() {
        val sentinel = "QUERY_EKEY_KEEP_IN_MEMORY"
        val request = buildDownloadRequest("https://cdn.example/F0001.mflac?vkey=1&ekey=$sentinel", "test-agent")
        assertEquals(sentinel, request.url.queryParameter("ekey"))
        assertEquals("1", request.url.queryParameter("vkey"))
    }
}

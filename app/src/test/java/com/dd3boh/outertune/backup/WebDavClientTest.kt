package com.dd3boh.outertune.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** 仅验证 WebDAV 传输安全配置与条件写头构造，不访问网络。 */
class WebDavClientTest {
    @Test
    fun `only valid https base urls are accepted`() {
        assertEquals(
            "https://dav.example.com/dav",
            WebDavClient.validateBaseUrl("  https://dav.example.com/dav/  "),
        )
        for (invalid in listOf(
            "",
            "http://dav.example.com/dav",
            "ftp://dav.example.com/dav",
            "https://",
            "https://bad host/dav",
            "https://user:pass@dav.example.com/dav",
            "https://dav.example.com/dav?token=1",
            "https://dav.example.com/dav#fragment",
        )) {
            try {
                WebDavClient.validateBaseUrl(invalid)
                fail("应拒绝非法或非 HTTPS 地址：$invalid")
            } catch (_: IllegalArgumentException) {
                // 预期行为
            }
        }
    }

    @Test
    fun `redirects are disabled for all webdav requests`() {
        assertFalse(WebDavClient.httpClient.followRedirects)
        assertFalse(WebDavClient.httpClient.followSslRedirects)
    }

    @Test
    fun `strong etag validation rejects weak missing or malformed values`() {
        assertEquals("\"abc123\"", WebDavClient.parseStrongEtag(" \"abc123\" "))
        assertNull(WebDavClient.parseStrongEtag(null))
        assertNull(WebDavClient.parseStrongEtag(""))
        assertNull(WebDavClient.parseStrongEtag("abc123"))
        assertNull(WebDavClient.parseStrongEtag("W/\"abc123\""))
        assertNull(WebDavClient.parseStrongEtag("w/\"abc123\""))
        assertNull(WebDavClient.parseStrongEtag("\"abc\"def\""))
        assertNull(WebDavClient.parseStrongEtag("\"abc\r\nX-Test: 1\""))
    }

    @Test
    fun `conditional writes use create only for missing file and strong etag for updates`() {
        assertEquals(mapOf("If-None-Match" to "*"), WebDavClient.conditionalWriteHeaders(WebDavFile.Missing))
        assertEquals(
            mapOf("If-Match" to "\"etag-1\""),
            WebDavClient.conditionalWriteHeaders(WebDavFile(content = "{}", strongEtag = "\"etag-1\"")),
        )

        for (remote in listOf(
            WebDavFile(content = "{}", strongEtag = null),
            WebDavFile(content = "{}", strongEtag = "W/\"weak\""),
        )) {
            try {
                WebDavClient.conditionalWriteHeaders(remote)
                fail("已有远端文件缺少强 ETag 时不得无条件覆盖")
            } catch (error: IOException) {
                assertTrue(error.message.orEmpty().contains("强 ETag"))
            }
        }
    }
}

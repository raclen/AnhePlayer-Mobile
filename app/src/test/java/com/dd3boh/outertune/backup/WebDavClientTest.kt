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
        assertEquals(
            "abc_123-XYZ",
            WebDavClient.parseStrongEtag(" abc_123-XYZ ", "dav.jianguoyun.com"),
        )
        assertEquals(
            "\"abc123\"",
            WebDavClient.parseStrongEtag("\"abc123\"", "dav.jianguoyun.com"),
        )
        for (host in listOf(null, "other.example.com", "dav.jianguoyun.com.evil.test", "sub.dav.jianguoyun.com")) {
            assertNull(WebDavClient.parseStrongEtag("abc123", host))
        }
        for (invalid in listOf("*", "abc+123", "abc=123", "W/abc123", "abc/123", "abc123\r\nX-Test: 1")) {
            assertNull(WebDavClient.parseStrongEtag(invalid, "dav.jianguoyun.com"))
        }
    }

    @Test
    fun `conditional writes use create only for missing file and strong etag for updates`() {
        assertEquals(mapOf("If-None-Match" to "*"), WebDavClient.conditionalWriteHeaders(WebDavFile.Missing))
        assertEquals(
            mapOf("If-Match" to "\"etag-1\""),
            WebDavClient.conditionalWriteHeaders(WebDavFile(content = "{}", strongEtag = "\"etag-1\"")),
        )
        assertEquals(
            mapOf("If-Match" to "abc_123-XYZ"),
            WebDavClient.conditionalWriteHeaders(
                WebDavFile(content = "{}", strongEtag = "abc_123-XYZ"),
                "dav.jianguoyun.com",
            ),
        )

        for (remote in listOf(
            WebDavFile(content = "{}", strongEtag = null),
            WebDavFile(content = "{}", strongEtag = "W/\"weak\""),
            WebDavFile(content = "{}", strongEtag = "*"),
        )) {
            try {
                WebDavClient.conditionalWriteHeaders(remote)
                fail("已有远端文件缺少强 ETag 时不得无条件覆盖")
            } catch (error: IOException) {
                assertTrue(error.message.orEmpty().contains("强 ETag"))
            }
        }
        for (etag in listOf("abc_123-XYZ", "*", "W/\"weak\"", null)) {
            try {
                WebDavClient.conditionalWriteHeaders(
                    WebDavFile(content = "{}", strongEtag = etag),
                    "other.example.com",
                )
                fail("非坚果云主机不得放宽 ETag 校验")
            } catch (error: IOException) {
                assertTrue(error.message.orEmpty().contains("强 ETag"))
            }
        }
    }
}

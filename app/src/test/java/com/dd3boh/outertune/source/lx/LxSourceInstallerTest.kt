package com.dd3boh.outertune.source.lx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LxSourceInstallerTest {
    @Test
    fun acceptsExtensionlessAndJsSourceUrls() {
        assertEquals(
            "https://m-api.ceseet.me/script",
            LxSourceInstaller.validateDownloadUrl("  https://m-api.ceseet.me/script  "),
        )
        assertEquals(
            "https://example.com/source.js?version=2",
            LxSourceInstaller.validateDownloadUrl("https://example.com/source.js?version=2"),
        )
    }

    @Test
    fun rejectsNonWebAndMalformedUrls() {
        for (url in listOf("", "file:///source.js", "ftp://example.com/source", "https://user@example.com/source")) {
            assertTrue(runCatching { LxSourceInstaller.validateDownloadUrl(url) }.isFailure)
        }
    }

    @Test
    fun detectsHtmlResponsesWithoutRejectingJavascriptContent() {
        assertTrue(LxSourceInstaller.isHtmlResponse("text/html; charset=utf-8", "// script-looking response"))
        assertTrue(LxSourceInstaller.isHtmlResponse(null, "\uFEFF  <!doctype html><html></html>"))
        assertFalse(LxSourceInstaller.isHtmlResponse("application/javascript; charset=utf-8", "/* @name test */\nconst source = {};"))
        assertFalse(LxSourceInstaller.isHtmlResponse("text/plain", "// direct script endpoint"))
    }
}

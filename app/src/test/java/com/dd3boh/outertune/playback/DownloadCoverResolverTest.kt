package com.dd3boh.outertune.playback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DownloadCoverResolverTest {
    @Test
    fun `usable original cover avoids all other lookups`() = runBlocking {
        val result = resolveDownloadCover(
            coverSources = listOf({ "https://kugou.com/cover.jpg" }, { error("unnecessary lookup") }),
            loadCover = { "original image" },
            matchCover = { error("unnecessary cross-platform search") },
        )
        assertEquals("original image", result)
    }

    @Test
    fun `missing kugou cover falls back to a netease image`() = runBlocking {
        val result = resolveDownloadCover(
            coverSources = listOf({ null }, { throw IOException("source unavailable") }),
            loadCover = { if (it == "https://music.126.net/cover.jpg") "netease image" else null },
            matchCover = { load -> load("https://music.126.net/cover.jpg") },
        )
        assertEquals("netease image", result)
    }

    @Test
    fun `broken and duplicate urls do not block a usable cross-platform candidate`() = runBlocking {
        val loaded = mutableListOf<String>()
        val result = resolveDownloadCover(
            coverSources = listOf({ "https://kugou.com/broken.jpg" }, { "https://kugou.com/broken.jpg" }),
            loadCover = {
                loaded += it
                when (it) {
                    "https://kugou.com/broken.jpg" -> throw IOException("404")
                    "https://qq.com/not-image.jpg" -> null
                    else -> "netease image"
                }
            },
            matchCover = { load ->
                load("https://kugou.com/broken.jpg")
                    ?: load("https://qq.com/not-image.jpg")
                    ?: load("https://music.126.net/cover.jpg")
            },
        )
        assertEquals("netease image", result)
        assertEquals(
            listOf("https://kugou.com/broken.jpg", "https://qq.com/not-image.jpg", "https://music.126.net/cover.jpg"),
            loaded,
        )
    }

    @Test
    fun `slow original lookup has a bounded wait before fallback`() = runBlocking {
        val result = resolveDownloadCover(
            coverSources = listOf({ delay(10_000); "https://kugou.com/slow.jpg" }),
            loadCover = { "fallback image" },
            matchCover = { load -> load("https://music.126.net/cover.jpg") },
            sourceTimeoutMillis = 20L,
        )
        assertEquals("fallback image", result)
    }

    @Test
    fun `no image remains absent so caller can report not found separately from write failure`() = runBlocking {
        assertNull(resolveDownloadCover<String>(listOf({ "file:///cover.jpg" }), { error("invalid URL") }, { null }))
    }

    @Test
    fun `download cancellation is not swallowed as a missing cover`() = runBlocking {
        var cancelled = false
        try {
            resolveDownloadCover<String>(
                listOf({ "https://kugou.com/cover.jpg" }),
                { throw CancellationException("download cancelled") },
                { error("must not search after cancellation") },
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }
}

package com.dd3boh.outertune.source.kugou

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/** 仅用合成取流响应验证降档，不联网、不涉及 UI 或真实账号。 */
class KugouPlaybackSelectionTest {
    private fun stream(access: KugouPlaybackAccess) = KugouResolvedStream(
        urls = listOf("https://audio.example.test/synthetic"),
        expiresAt = Long.MAX_VALUE,
        access = access,
    )

    @Test fun previewHighQualityAcceptsStandardUnknownWithoutClaimingFullAccess() = runBlocking {
        val calls = mutableListOf<String>()
        val preview = stream(KugouPlaybackAccess.PREVIEW)
        val standard = stream(KugouPlaybackAccess.UNKNOWN)
        val result = KugouPlaybackProtocol.resolveWithFallback("flac", true) { quality ->
            calls += quality
            if (quality == "flac") preview else standard
        }
        assertEquals(listOf("flac", "128k"), calls)
        assertEquals("128k", result.quality)
        assertSame(standard, result.stream)
        assertEquals(KugouPlaybackAccess.UNKNOWN, result.stream.access)
    }

    @Test fun standardPreviewIsReturnedOnceWithoutLooping() = runBlocking {
        val calls = mutableListOf<String>()
        val result = KugouPlaybackProtocol.resolveWithFallback("320k", true) {
            calls += it
            stream(KugouPlaybackAccess.PREVIEW)
        }
        assertEquals(listOf("320k", "128k"), calls)
        assertEquals("128k", result.quality)
        assertEquals(KugouPlaybackAccess.PREVIEW, result.stream.access)
        assertEquals(KugouPlaybackProtocol.IncompleteAction.REPORT, KugouPlaybackProtocol.incompleteAction(result.quality))
    }

    @Test fun fullAndUnknownStreamsKeepTheirOriginalQuality() = runBlocking {
        for (access in listOf(KugouPlaybackAccess.FULL, KugouPlaybackAccess.UNKNOWN)) {
            val calls = mutableListOf<String>()
            val original = stream(access)
            val result = KugouPlaybackProtocol.resolveWithFallback("320k", true) {
                calls += it
                original
            }
            assertEquals(listOf("320k"), calls)
            assertEquals("320k", result.quality)
            assertSame(original, result.stream)
        }
    }

    @Test fun pinnedFileCannotChangeEncodingEvenIfRefreshedUrlReportsPreview() = runBlocking {
        val calls = mutableListOf<String>()
        val result = KugouPlaybackProtocol.resolveWithFallback("flac", false) {
            calls += it
            stream(KugouPlaybackAccess.PREVIEW)
        }
        assertEquals(listOf("flac"), calls)
        assertEquals("flac", result.quality)
    }

    @Test fun standardRequestsNeverTryAnotherQuality() = runBlocking {
        val calls = mutableListOf<String>()
        val result = KugouPlaybackProtocol.resolveWithFallback("128k", true) {
            calls += it
            stream(KugouPlaybackAccess.PREVIEW)
        }
        assertEquals(listOf("128k"), calls)
        assertEquals("128k", result.quality)
    }

    @Test fun networkErrorsAndCancellationAreNotMisclassifiedAsPermissionOrRetried() = runBlocking {
        for (failure in listOf(IOException("synthetic-network"), CancellationException("synthetic-cancel"))) {
            val calls = mutableListOf<String>()
            val result = runCatching {
                KugouPlaybackProtocol.resolveWithFallback("flac", true) {
                    calls += it
                    throw failure
                }
            }
            assertSame(failure, result.exceptionOrNull())
            assertEquals(listOf("flac"), calls)
        }
    }
}

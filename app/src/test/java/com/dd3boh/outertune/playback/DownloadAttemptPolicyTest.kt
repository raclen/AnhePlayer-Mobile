package com.dd3boh.outertune.playback

import com.dd3boh.outertune.playback.downloadManager.DownloadHttpException
import com.dd3boh.outertune.playback.downloadManager.DownloadInvalidContentException
import com.dd3boh.outertune.playback.downloadManager.DownloadStorageException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.SocketTimeoutException

class DownloadAttemptPolicyTest {
    @Test fun `automatic quality only tries declared supported tiers in descending order`() {
        assertEquals(listOf("flac", "320k", "128k"), automaticDownloadQualities(listOf("128k", "flac", "flac", "320k", "extra")))
        assertEquals(listOf("flac"), automaticDownloadQualities(listOf("flac")))
        assertEquals(listOf("128k"), automaticDownloadQualities(listOf("128k")))
    }

    @Test fun `legacy script without a quality declaration tries at most four standard tiers`() {
        val order = listOf("flac24bit", "flac", "320k", "128k")
        assertEquals(order, automaticDownloadQualities(null))
        assertEquals(order, automaticDownloadQualities(emptyList()))
    }

    @Test fun `quality resolution failure can fall back but configuration failure and timeout stop`() {
        val stage = DownloadAttemptStage.RESOLVE
        assertEquals(DownloadRetryAction.LOWER_QUALITY, downloadRetryAction(stage, IllegalStateException("洛雪音源解析失败"), "flac", true))
        assertEquals(DownloadRetryAction.STOP, downloadRetryAction(stage, IllegalStateException("Source not supported: kg"), "flac", true))
        assertEquals(DownloadRetryAction.STOP, downloadRetryAction(stage, IllegalStateException("洛雪音源初始化失败"), null, true))
        assertEquals(DownloadRetryAction.STOP, downloadRetryAction(stage, SocketTimeoutException(), "flac", true))
    }

    @Test fun `transfer retries the same expired link first and can fall back on an unavailable tier`() {
        val stage = DownloadAttemptStage.TRANSFER
        for (status in listOf(401, 403, 410)) {
            assertEquals(DownloadRetryAction.REFRESH_LINK, downloadRetryAction(stage, DownloadHttpException(status), "flac", true))
        }
        assertEquals(DownloadRetryAction.LOWER_QUALITY, downloadRetryAction(stage, DownloadHttpException(404), "flac", true))
        assertEquals(DownloadRetryAction.STOP, downloadRetryAction(stage, DownloadHttpException(404), null, true))
        assertEquals(DownloadRetryAction.STOP, downloadRetryAction(stage, DownloadHttpException(503), "flac", true))
        val invalid = DownloadInvalidContentException("not audio")
        assertEquals(DownloadRetryAction.LOWER_QUALITY, downloadRetryAction(stage, invalid, "flac", true))
        assertEquals(DownloadRetryAction.STOP, downloadRetryAction(stage, invalid, "flac", false))
    }

    @Test fun `storage preflight stops and diagnostics discard untrusted source and exception details`() {
        val error = DownloadStorageException(cause = SecurityException("private-path"))
        assertEquals(DownloadRetryAction.STOP, downloadRetryAction(DownloadAttemptStage.TRANSFER, error, "flac", true))
        assertEquals(DownloadRetryAction.STOP, downloadRetryAction(DownloadAttemptStage.PREPARE, IllegalStateException(), "flac", true))
        assertEquals("storage", downloadDiagnosticReason(error))
        assertEquals("failed", downloadDiagnosticReason(IllegalStateException("private-message")))
        assertEquals("subsonic", downloadDiagnosticSource("subsonic:private-id"))
        assertEquals("unknown", downloadDiagnosticSource("private-source"))
        assertNull(canonicalDownloadQuality("private-grade"))
    }
}

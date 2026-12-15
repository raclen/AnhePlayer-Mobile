package com.dd3boh.outertune.viewmodels

import com.dd3boh.outertune.ManualLocalRefreshResult
import com.dd3boh.outertune.ManualLocalRefreshStatus
import com.dd3boh.outertune.executeLocalSongsRefresh
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSongsRefreshCoordinatorTest {
    @Test
    fun repeatedRefreshWhileRunningIsIgnoredAndResetsAfterCompletion() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val coordinator = LocalSongsRefreshCoordinator(scope, Dispatchers.Unconfined) { includeLocal ->
            calls++
            assertTrue(includeLocal)
            gate.await()
            ManualLocalRefreshResult(ManualLocalRefreshStatus.COMPLETED, scannedLocalMedia = true)
        }

        assertTrue(coordinator.refresh(includeLocalMedia = true))
        assertTrue(coordinator.isRefreshing.value)
        assertFalse(coordinator.refresh(includeLocalMedia = true))
        assertEquals(1, calls)

        gate.complete(Unit)
        val result = coordinator.results.first()
        assertEquals(ManualLocalRefreshStatus.COMPLETED, result.status)
        assertTrue(result.scannedLocalMedia)
        assertFalse(coordinator.isRefreshing.value)

        // 完成后允许再次触发刷新
        assertTrue(coordinator.refresh(includeLocalMedia = true))
        assertEquals(2, calls)
        assertFalse(coordinator.isRefreshing.value)
        scope.cancel()
    }

    @Test
    fun missingPermissionShortCircuitsWithoutScanning() = runBlocking {
        var downloadsScanned = false
        var localScanned = false
        var updatedCalled = false

        val result = executeLocalSongsRefresh(
            includeLocalMedia = true,
            localLibEnable = true,
            hasAudioPermission = false,
            scanDownloads = { downloadsScanned = true },
            scanLocalMedia = {
                localScanned = true
                true
            },
            onLocalLibraryUpdated = { updatedCalled = true },
            onError = { error("unexpected error: ${it.message}") },
        )

        assertEquals(ManualLocalRefreshStatus.MISSING_PERMISSION, result.status)
        assertFalse(downloadsScanned)
        assertFalse(localScanned)
        assertFalse(updatedCalled)
    }

    @Test
    fun downloadedOnlyRefreshSkipsLocalScannerAndKeepsLocalCooldown() = runBlocking {
        var downloadsScanned = false
        var localScanned = false
        var updatedCalled = false

        val result = executeLocalSongsRefresh(
            includeLocalMedia = false,
            localLibEnable = true,
            hasAudioPermission = false,
            scanDownloads = { downloadsScanned = true },
            scanLocalMedia = {
                localScanned = true
                true
            },
            onLocalLibraryUpdated = { updatedCalled = true },
            onError = { error("unexpected error: ${it.message}") },
        )

        assertEquals(ManualLocalRefreshStatus.COMPLETED, result.status)
        assertFalse(result.scannedLocalMedia)
        assertTrue(downloadsScanned)
        assertFalse(localScanned)
        assertFalse(updatedCalled)
    }

    @Test
    fun scannerFailureReturnsFailedResultAndCancellationPropagates() = runBlocking {
        var recordedError: Throwable? = null
        val failedResult = executeLocalSongsRefresh(
            includeLocalMedia = true,
            localLibEnable = true,
            hasAudioPermission = true,
            scanDownloads = {},
            scanLocalMedia = { throw IllegalStateException("媒体索引读取失败") },
            onLocalLibraryUpdated = {},
            onError = { recordedError = it },
        )

        assertEquals(ManualLocalRefreshStatus.FAILED, failedResult.status)
        assertEquals("媒体索引读取失败", failedResult.errorMessage)
        assertTrue(recordedError is IllegalStateException)

        var cancelled = false
        try {
            executeLocalSongsRefresh(
                includeLocalMedia = true,
                localLibEnable = true,
                hasAudioPermission = true,
                scanDownloads = {},
                scanLocalMedia = { throw CancellationException("cancelled") },
                onLocalLibraryUpdated = {},
                onError = { error("cancellation should not be reported") },
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }
}

package com.dd3boh.outertune.playback.downloadManager

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class DownloadTaskRegistryTest {
    @Test
    fun `late cleanup from replaced request cannot remove current request maps`() {
        val registry = DownloadTaskRegistry()
        val old = DownloadTaskState("kg_song", "old-request")
        val oldJob = CoroutineScope(Dispatchers.Unconfined).launch(start = CoroutineStart.LAZY) {}
        registry.install(old, oldJob)
        var oldCallCancelled = false
        val oldCall = DownloadCallHandle { oldCallCancelled = true }
        assertTrue(registry.attachCall(old, oldCall))

        val current = DownloadTaskState("kg_song", "new-request")
        val currentJob = CoroutineScope(Dispatchers.Unconfined).launch(start = CoroutineStart.LAZY) {}
        registry.install(current, currentJob)
        val currentCall = DownloadCallHandle {}
        assertTrue(registry.attachCall(current, currentCall))

        assertTrue(oldJob.isCancelled)
        assertTrue(oldCallCancelled)
        registry.finish(old, oldJob)

        assertTrue(registry.isCurrent(current))
        assertTrue(registry.isRegistered(current))
        assertSame(currentCall, current.call)
    }

    @Test
    fun `lazy job registration is visible before a synchronously completing job starts`() {
        val registry = DownloadTaskRegistry()
        val task = DownloadTaskState("kg_song", "request")
        var bodyStarted = false
        val job = CoroutineScope(Dispatchers.Unconfined).launch(start = CoroutineStart.LAZY) {
            bodyStarted = true
        }

        registry.install(task, job)
        assertTrue(registry.isRegistered(task))
        registry.start(task)

        assertTrue(bodyStarted)
        assertFalse(registry.isCurrent(task))
        assertFalse(registry.isRegistered(task))
    }

    @Test
    fun `cancel detaches the request and cancels its registered HTTP call`() {
        val registry = DownloadTaskRegistry()
        val task = DownloadTaskState("kg_song", "request")
        val job = CoroutineScope(Dispatchers.Unconfined).launch(start = CoroutineStart.LAZY) {}
        registry.install(task, job)
        var callCancelled = false
        assertTrue(registry.attachCall(task, DownloadCallHandle { callCancelled = true }))

        registry.cancel(task.mediaId)

        assertTrue(callCancelled)
        assertTrue(job.isCancelled)
        assertFalse(registry.isCurrent(task))
        assertFalse(registry.attachCall(task, DownloadCallHandle {}))
    }

    @Test
    fun `stale or cancelled request cannot publish an event`() {
        val registry = DownloadTaskRegistry()
        val task = DownloadTaskState("kg_song", "old-request")
        val job = CoroutineScope(Dispatchers.Unconfined).launch(start = CoroutineStart.LAZY) {}
        registry.install(task, job)
        var published = false

        registry.cancel(task.mediaId)
        val accepted = registry.publishIfCurrent(task) { published = true }

        assertFalse(accepted)
        assertFalse(published)
    }

    @Test
    fun `cancellable stream stops copying as soon as its task is cancelled`() {
        val task = DownloadTaskState("kg_song", "request")
        task.installJob(Job())
        val source = object : ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val count = super.read(buffer, offset, length)
                task.cancel()
                return count
            }
        }
        var progressCalls = 0
        val stream = CancellableCountingInputStream(source, task, 4) { _, _ -> progressCalls++ }

        try {
            stream.read(ByteArray(4))
            throw AssertionError("取消后的读取应失败")
        } catch (_: CancellationException) {
            assertEquals(0, progressCalls)
        }
    }
}

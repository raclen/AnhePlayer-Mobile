package com.dd3boh.outertune.playback.wma

import com.dd3boh.wma.WmaException
import com.dd3boh.wma.WmaFailure
import com.dd3boh.wma.WmaPreparer
import com.dd3boh.wma.WmaProbeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class WmaPlaybackCacheTest {
    @get:Rule val storage = TemporaryFolder()

    private class FakePreparer : WmaPreparer {
        val calls = AtomicInteger()
        var beforeReturning: () -> Unit = {}

        override fun prepareWav(input: File, output: File, maxBytes: Long, cancel: (() -> Boolean)?): WmaProbeInfo {
            calls.incrementAndGet()
            check(output.createNewFile())
            output.writeBytes(ByteArray(1024))
            beforeReturning()
            return probe(input)
        }

        override fun probe(input: File): WmaProbeInfo = WmaProbeInfo(1000, 44100, 2, 16, 2)
    }

    private fun source(name: String): File = storage.newFile(name).apply { writeBytes(ByteArray(64)) }

    private fun WmaPlaybackCache.acquire(file: File): WmaPlaybackCache.Lease = acquire(FileWmaInput(file)) { false }

    @Test fun `unchanged source reuses a published wav even after a restart`() {
        val preparer = FakePreparer()
        val directory = storage.newFolder()
        val file = source("song.WMA")
        val first = WmaPlaybackCache(preparer, directory).acquire(file).use { it.file }
        val second = WmaPlaybackCache(preparer, directory).acquire(file).use { it.file }
        assertEquals(first, second)
        assertEquals(1, preparer.calls.get())
    }

    @Test fun `overlapping requests for the same source convert only once`() {
        val started = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val preparer = FakePreparer().apply { beforeReturning = { started.countDown(); check(proceed.await(5, TimeUnit.SECONDS)) } }
        val cache = WmaPlaybackCache(preparer, storage.newFolder())
        val file = source("song.wma")
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit<File> { cache.acquire(file).use { it.file } }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val second = executor.submit<File> { cache.acquire(file).use { it.file } }
            proceed.countDown()
            assertEquals(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS))
            assertEquals(1, preparer.calls.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun `eviction protects a real open lease and does not exceed the cache cap`() {
        val cache = WmaPlaybackCache(FakePreparer(), storage.newFolder(), maxBytes = 2048)
        val a = source("a.wma")
        val b = source("b.wma")
        val c = source("c.wma")
        val pinned = cache.acquire(a)
        val released = cache.acquire(b).use { it.file }
        cache.acquire(c).use { assertTrue(it.file.isFile) }
        assertTrue(pinned.file.exists())
        assertFalse(released.exists())
        cache.acquire(c).use {
            val error = assertThrows(WmaException::class.java) { cache.acquire(b) }
            assertEquals(WmaFailure.TOO_LARGE, error.failure)
        }
        pinned.close()
    }

    @Test fun `source modifications do not replace the wav currently being read`() {
        val preparer = FakePreparer()
        val cache = WmaPlaybackCache(preparer, storage.newFolder())
        val input = source("changing.wma")
        cache.acquire(input).use { first ->
            input.appendBytes(byteArrayOf(1))
            cache.acquire(input).use { second ->
                assertNotEquals(first.file, second.file)
                assertTrue(first.file.exists() && second.file.exists())
            }
        }
        assertEquals(2, preparer.calls.get())
    }

    @Test fun `cancellation and failed conversion leave no partial files`() {
        val directory = storage.newFolder()
        val file = source("song.wma")
        val preparer = FakePreparer()
        val cache = WmaPlaybackCache(preparer, directory)
        var cancelled = false
        preparer.beforeReturning = { cancelled = true }
        val cancel = assertThrows(WmaException::class.java) { cache.acquire(FileWmaInput(file)) { cancelled } }
        assertEquals(WmaFailure.CANCELLED, cancel.failure)
        preparer.beforeReturning = { throw WmaException(WmaFailure.PROTECTED) }
        val failure = assertThrows(WmaException::class.java) { cache.acquire(file) }
        assertEquals(WmaFailure.PROTECTED, failure.failure)
        assertTrue(directory.listFiles().orEmpty().isEmpty())
    }

    @Test fun `source changed during decoding is not published`() {
        val directory = storage.newFolder()
        val file = source("song.wma")
        val preparer = FakePreparer().apply { beforeReturning = { file.appendBytes(byteArrayOf(1)) } }
        val cache = WmaPlaybackCache(preparer, directory)
        assertEquals(WmaFailure.IO, assertThrows(WmaException::class.java) { cache.acquire(file) }.failure)
        assertTrue(directory.listFiles().orEmpty().isEmpty())
    }

    @Test fun `wma name check ignores case but does not accept asf or wmv`() {
        assertTrue(isWmaName("Song.WMA"))
        assertFalse(isWmaName("song.asf"))
        assertFalse(isWmaName("song.wmv"))
    }
}

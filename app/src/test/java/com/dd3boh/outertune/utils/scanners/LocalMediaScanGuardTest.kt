package com.dd3boh.outertune.utils.scanners

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalMediaScanGuardTest {
    @get:Rule val storage = TemporaryFolder()

    @Test fun `deleted files and empty scan allow reconciliation`() {
        val guard = LocalMediaScanGuard()
        val deleted = storage.newFile("deleted.mp3")
        assertTrue(deleted.delete())
        assertNull(guard.readableSize(deleted) { false })
        guard.requireComplete()
        assertEquals(0, guard.unreadableCount)
        LocalMediaScanGuard().requireComplete()
    }

    @Test fun `valid music remains readable while denied files block reconciliation`() {
        val guard = LocalMediaScanGuard()
        val song = storage.newFile("song.mp3").apply { writeBytes(ByteArray(4096)) }
        assertEquals(4096L, guard.readableSize(song))
        val denied = object : File(storage.root, "denied.mp3") {
            override fun exists() = true
            override fun isDirectory() = false
            override fun isFile() = true
            override fun canRead() = false
        }
        assertNull(guard.readableSize(denied))
        assertIncomplete(guard)
        assertEquals(1, guard.unreadableCount)
    }

    @Test fun `hidden and zero byte files are excluded rather than permission failures`() {
        val guard = LocalMediaScanGuard()
        val hidden = storage.newFile(".trashed-song.mp3").apply { writeBytes(ByteArray(64)) }
        assertNull(guard.readableSize(hidden) { error("excluded files must not be probed") })
        assertNull(guard.readableSize(storage.newFile("empty.mp3")))
        guard.requireComplete()
    }

    @Test fun `invisible path with readable media URI is not a deleted file`() {
        val guard = LocalMediaScanGuard()
        val invisible = File(storage.root, "scoped-storage.mp3")
        assertNull(guard.readableSize(invisible) { true })
        assertIncomplete(guard)
    }

    @Test fun `permission loss while probing a media URI preserves library`() {
        val guard = LocalMediaScanGuard()
        assertNull(guard.readableSize(File(storage.root, "song.mp3")) { throw SecurityException("private path") })
        assertIncomplete(guard)
    }

    @Test fun `missing indexed path blocks a false empty success`() {
        val guard = LocalMediaScanGuard()
        guard.recordUnreadable()
        assertIncomplete(guard)
    }

    @Test fun `unsupported media provider probes do not abort scanning other readable songs`() {
        for (failure in listOf(IllegalArgumentException("invalid URI"), UnsupportedOperationException("unsupported"))) {
            val guard = LocalMediaScanGuard()
            assertNull(guard.readableSize(File(storage.root, "invisible.mp3")) { throw failure })
            val song = storage.newFile("${failure.javaClass.simpleName}.mp3").apply { writeBytes(ByteArray(64)) }
            assertEquals(64L, guard.readableSize(song))
            assertIncomplete(guard)
        }
    }

    private fun assertIncomplete(guard: LocalMediaScanGuard) {
        try {
            guard.requireComplete()
            fail("incomplete scan must not reconcile existing songs")
        } catch (e: LocalMediaScanAccessException) {
            assertTrue(e.message.orEmpty().contains("已保留现有曲库"))
            assertTrue(!e.message.orEmpty().contains(storage.root.path))
        }
    }
}

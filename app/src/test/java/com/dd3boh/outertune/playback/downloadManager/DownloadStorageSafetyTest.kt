package com.dd3boh.outertune.playback.downloadManager

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DownloadStorageSafetyTest {
    @Test
    fun `lost permission becomes actionable storage failure`() {
        val original = SecurityException("provider private details")
        val error = assertThrows(DownloadStorageException::class.java) {
            withDownloadStorageAccess { throw original }
        }
        assertSame(original, error.cause)
        assertEquals(DownloadStorageException.PERMISSION_MESSAGE, error.message)
        assertTrue(error.message!!.contains("重新选择目录授权"))
        assertTrue(error.message!!.contains("车机内部存储"))
        assertFalse(error.message!!.contains("provider private details"))
    }

    @Test
    fun `provider errors and read only or removed storage stay separate from quality failures`() {
        for (original in listOf(
            IllegalStateException("provider died"),
            IllegalArgumentException("invalid document"),
            IOException("Read-only file system"),
            IOException("No such device"),
        )) {
            val error = assertThrows(DownloadStorageException::class.java) {
                withDownloadStorageAccess { throw original }
            }
            assertSame(original, error.cause)
            assertTrue(error is IOException)
            assertEquals(DownloadStorageException.UNAVAILABLE_MESSAGE, error.message)
        }
    }

    @Test
    fun `legacy permission guidance is preserved by nested storage boundaries`() {
        val original = DownloadStorageException(DownloadStorageException.LEGACY_PERMISSION_MESSAGE)
        val error = assertThrows(DownloadStorageException::class.java) {
            withDownloadStorageAccess { withDownloadStorageAccess { throw original } }
        }
        assertSame(original, error)
        assertTrue(error.message!!.contains("不会自动更改保存位置"))
    }

    @Test
    fun `successful write keeps file and does not clean up`() {
        var written = false
        var cleaned = false
        val file = Any()
        val saved = writeDownloadFile(file, cleanup = { cleaned = true }) {
            assertSame(file, it)
            written = true
        }
        assertSame(file, saved)
        assertTrue(written)
        assertFalse(cleaned)
    }

    @Test
    fun `removed drive during write attempts cleanup without masking original error`() {
        val original = IOException("drive removed during output write")
        var cleanupAttempted = false
        val error = assertThrows(DownloadStorageException::class.java) {
            writeDownloadFile(Any(), cleanup = {
                cleanupAttempted = true
                throw IllegalStateException("provider died during deletion")
            }) { throw original }
        }
        assertTrue(cleanupAttempted)
        assertSame(original, error.cause)
    }

    @Test
    fun `failed publication is not reported as successful write`() {
        val original = DownloadStorageException()
        var cleaned = false
        val error = assertThrows(DownloadStorageException::class.java) {
            writeDownloadFile(Any(), cleanup = { cleaned = true }) {
                // MediaStore update 返回 0 或 SAF 打不开输出流。
                throw original
            }
        }
        assertSame(original, error)
        assertTrue(cleaned)
    }

    @Test
    fun `cancellation survives storage and cleanup boundaries`() {
        val cancelled = CancellationException("cancelled")
        val error = assertThrows(CancellationException::class.java) {
            writeDownloadFile(Any(), cleanup = { throw SecurityException("permission lost") }) {
                throw cancelled
            }
        }
        assertSame(cancelled, error)
    }

    @Test
    fun `empty scan with existing records cannot clear downloads`() {
        assertFalse(canReconcileDownloadScan(emptySet(), setOf("old-song")))
    }

    @Test
    fun `normal nonempty and first empty scans keep existing reconciliation behavior`() {
        assertTrue(canReconcileDownloadScan(setOf("song"), setOf("song", "deleted-song")))
        assertTrue(canReconcileDownloadScan(emptySet(), emptySet()))
    }

    @Test
    fun `partial scan exception is not converted to an empty successful result`() {
        val original = IllegalStateException("second directory unavailable")
        val error = assertThrows(DownloadStorageException::class.java) {
            withDownloadStorageAccess {
                mutableMapOf("first-song" to "uri").apply { throw original }
            }
        }
        assertSame(original, error.cause)
    }

    @Test
    fun `cyclic provider directory fails instead of recursing forever`() {
        val guard = DownloadScanGuard()
        assertTrue(guard.enterDirectory("root", 0))
        assertTrue(guard.enterDirectory("child", 1))
        assertThrows(DownloadStorageException::class.java) { guard.enterDirectory("root", 2) }
    }

    @Test
    fun `completed duplicate directory is skipped without rescanning`() {
        val guard = DownloadScanGuard()
        assertTrue(guard.enterDirectory("root", 0))
        guard.leaveDirectory("root")
        assertFalse(guard.enterDirectory("root", 0))
    }

    @Test
    fun `repeated provider row is an incomplete scan`() {
        val guard = DownloadScanGuard()
        guard.recordEntry("root", "child")
        assertThrows(DownloadStorageException::class.java) { guard.recordEntry("root", "child") }
    }

    @Test
    fun `bad provider traversal is bounded by depth directory and entry limits`() {
        assertThrows(DownloadStorageException::class.java) {
            DownloadScanGuard(maxDepth = 1).enterDirectory("deep", 2)
        }
        val directories = DownloadScanGuard(maxDirectories = 1)
        directories.enterDirectory("root", 0)
        assertThrows(DownloadStorageException::class.java) { directories.enterDirectory("child", 1) }
        val entries = DownloadScanGuard(maxEntries = 1)
        entries.recordEntry("root", "first")
        assertThrows(DownloadStorageException::class.java) { entries.recordEntry("root", "second") }
    }
}

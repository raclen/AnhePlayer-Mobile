package com.dd3boh.outertune.utils.scanners

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalAudioFileTest {
    @get:Rule val storage = TemporaryFolder()

    @Test fun `stale index drops a deleted file and then an entire directory`() {
        val dir = storage.newFolder("Music", "AnhePlay")
        val first = File(dir, "first.mp3").apply { writeBytes(ByteArray(4096)) }
        val second = File(dir, "second.flac").apply { writeBytes(ByteArray(8192)) }
        val indexed = listOf(first, second)
        fun scan() = indexed.mapNotNull { it.scanSizeBytes() }

        assertEquals(listOf(4096L, 8192L), scan())
        assertTrue(first.delete())
        assertNull(first.readableSizeBytes())
        assertEquals(listOf(8192L), scan())
        assertTrue(dir.deleteRecursively())
        assertTrue(scan().isEmpty())
        assertTrue(scan().isEmpty())
    }

    @Test fun `trash directories zero byte files and directory paths are not songs`() {
        val trash = storage.newFolder("Music", ".Trash")
        val recycled = File(trash, "song.mp3").apply { writeBytes(ByteArray(4096)) }
        val pending = storage.newFile(".trashed-123-song.mp3").apply { writeBytes(ByteArray(4096)) }
        assertNull(recycled.scanSizeBytes())
        assertNull(pending.scanSizeBytes())
        assertNull(trash.scanSizeBytes())
        assertNull(storage.newFile("empty.mp3").scanSizeBytes())
    }

    @Test fun `size comes from the file including an actual file of 268 bytes`() {
        val song = storage.newFile("song.mp3").apply { writeBytes(ByteArray(268)) }
        assertEquals(268L, song.scanSizeBytes())
        song.appendBytes(ByteArray(1024))
        assertEquals(1292L, song.readableSizeBytes())
        assertEquals(1292L, song.scanSizeBytes())
    }

    @Test fun `scan access reports readable missing and denied files separately`() {
        val song = storage.newFile("song.mp3").apply { writeBytes(ByteArray(268)) }
        assertEquals(LocalAudioScanAccess.Readable(268L), song.scanAccess())

        val deleted = storage.newFile("deleted.mp3").apply { writeBytes(ByteArray(32)) }
        assertTrue(deleted.delete())
        assertEquals(LocalAudioScanAccess.Missing, deleted.scanAccess())

        val denied = fakeFile("denied.mp3", readable = false, sizeBytes = 4096L)
        assertEquals(LocalAudioScanAccess.Unreadable, denied.scanAccess())
    }

    @Test fun `scan access keeps non song paths excluded`() {
        val empty = storage.newFile("empty.mp3")
        val directory = storage.newFolder("Album")
        val hidden = File(storage.newFolder(".Trash"), "song.mp3")
            .apply { writeBytes(ByteArray(128)) }
        val pending = storage.newFile(".trashed-123-song.mp3")
            .apply { writeBytes(ByteArray(128)) }

        assertEquals(LocalAudioScanAccess.Excluded, File("relative.mp3").scanAccess())
        assertEquals(LocalAudioScanAccess.Excluded, empty.scanAccess())
        assertEquals(LocalAudioScanAccess.Excluded, directory.scanAccess())
        assertEquals(LocalAudioScanAccess.Excluded, hidden.scanAccess())
        assertEquals(LocalAudioScanAccess.Excluded, pending.scanAccess())
    }

    @Test fun `scan access calls a deleted directory missing when its ancestor is readable`() {
        val dir = storage.newFolder("DeletedAlbum")
        val song = File(dir, "song.mp3").apply { writeBytes(ByteArray(256)) }

        assertTrue(dir.deleteRecursively())
        assertEquals(LocalAudioScanAccess.Missing, song.scanAccess())
        assertTrue(song.scanSizeBytes() == null)
    }

    @Test fun `scan access does not treat inaccessible or unknown parents as deletion`() {
        val lockedParent = fakeFile(
            "locked",
            directory = true,
            regularFile = false,
            readable = false,
        )
        val child = fakeFile(
            "locked/song.mp3",
            exists = false,
            parent = lockedParent,
        )
        val unknown = fakeFile("unknown/song.mp3", exists = false, parent = null)
        val special = fakeFile("special.mp3", regularFile = false, sizeBytes = 4096L)

        assertEquals(LocalAudioScanAccess.Unreadable, child.scanAccess())
        assertEquals(LocalAudioScanAccess.Unreadable, unknown.scanAccess())
        assertEquals(LocalAudioScanAccess.Unreadable, special.scanAccess())
    }

    @Test fun `scan access maps security exceptions to unreadable`() {
        val denied = fakeFile("security.mp3", securityFailure = true, sizeBytes = 4096L)
        assertEquals(LocalAudioScanAccess.Unreadable, denied.scanAccess())
    }

    private fun fakeFile(
        relativePath: String,
        exists: Boolean = true,
        directory: Boolean = false,
        regularFile: Boolean = !directory,
        readable: Boolean = true,
        sizeBytes: Long = 0L,
        parent: File? = File(storage.root, relativePath).parentFile,
        securityFailure: Boolean = false,
    ): File = FakeFile(
        path = File(storage.root, relativePath).absolutePath,
        existing = exists,
        directoryFlag = directory,
        regularFileFlag = regularFile,
        readable = readable,
        sizeBytes = sizeBytes,
        parent = parent,
        securityFailure = securityFailure,
    )

    private class FakeFile(
        path: String,
        private val existing: Boolean,
        private val directoryFlag: Boolean,
        private val regularFileFlag: Boolean,
        private val readable: Boolean,
        private val sizeBytes: Long,
        private val parent: File?,
        private val securityFailure: Boolean,
    ) : File(path) {
        override fun exists(): Boolean {
            if (securityFailure) throw SecurityException("denied")
            return existing
        }

        override fun isDirectory(): Boolean = directoryFlag
        override fun isFile(): Boolean = regularFileFlag
        override fun canRead(): Boolean = readable
        override fun length(): Long = sizeBytes
        override fun getParentFile(): File? = parent
    }
}

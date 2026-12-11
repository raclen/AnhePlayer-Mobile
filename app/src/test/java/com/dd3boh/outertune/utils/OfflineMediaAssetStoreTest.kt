package com.dd3boh.outertune.utils

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class OfflineMediaAssetStoreTest {
    @Test
    fun `saveLyricsToDir persists and resolves by localPath even if songId changes`() {
        val dir = Files.createTempDirectory("offline_lyrics_test").toFile()
        try {
            val lrc = "[00:10.00]测试离线歌词"
            val path = "/storage/usb/Music/石头记.mp3"
            val saved = OfflineMediaAssetStore.saveLyricsToDir(dir, "LS_old", path, lrc)
            assertNotNull(saved)
            assertTrue(saved!!.exists())

            assertEquals(lrc, OfflineMediaAssetStore.readLyricsFromDir(dir, "LS_new_after_rescan", path))

            OfflineMediaAssetStore.deleteLyricsFromDir(dir, "LS_old", path)
            assertNull(OfflineMediaAssetStore.readLyricsFromDir(dir, "LS_old", path))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `saveCoverBytesToDir detects format and replaces older extension cleanly`() {
        val dir = Files.createTempDirectory("offline_covers_test").toFile()
        try {
            val path = "/storage/usb/Music/石头记.mp3"
            val jpgBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
            val pngBytes = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 9, 8, 7
            )

            val savedJpg = OfflineMediaAssetStore.saveCoverBytesToDir(dir, "LS1", path, jpgBytes)
            assertNotNull(savedJpg)
            assertTrue(savedJpg!!.name.endsWith(".jpg"))

            val savedPng = OfflineMediaAssetStore.saveCoverBytesToDir(dir, "LS1", path, pngBytes)
            assertNotNull(savedPng)
            assertTrue(savedPng!!.name.endsWith(".png"))
            assertFalse(savedJpg.exists())

            val found = OfflineMediaAssetStore.findCoverFileInDir(dir, "LS_new", path)
            assertNotNull(found)
            assertArrayEquals(pngBytes, found!!.readBytes())

            OfflineMediaAssetStore.deleteCoverFromDir(dir, "LS1", path)
            assertNull(OfflineMediaAssetStore.findCoverFileInDir(dir, "LS1", path))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `unavailable private directory returns a save failure instead of throwing`() {
        val blockedDir = Files.createTempFile("offline_blocked", ".tmp").toFile()
        try {
            val cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
            assertNull(OfflineMediaAssetStore.saveCoverBytesToDir(blockedDir, "song", null, cover))
            assertNull(OfflineMediaAssetStore.saveLyricsToDir(blockedDir, "song", null, "[00:00.00]歌词"))
        } finally {
            blockedDir.delete()
        }
    }

    @Test
    fun `failed cover replacement preserves the previous cover and leaves no staging file`() {
        val dir = Files.createTempDirectory("offline_cover_rollback").toFile()
        try {
            val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
            val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            val original = OfflineMediaAssetStore.saveCoverBytesToDir(dir, "song", null, jpg)!!
            val blockedTarget = File(dir, "${original.nameWithoutExtension}.png")
            assertTrue(blockedTarget.mkdir())

            assertNull(OfflineMediaAssetStore.saveCoverBytesToDir(dir, "song", null, png))
            assertArrayEquals(jpg, OfflineMediaAssetStore.findCoverFileInDir(dir, "song", null)?.readBytes())
            assertEquals(setOf(original.name, blockedTarget.name), dir.list().orEmpty().toSet())
        } finally {
            dir.deleteRecursively()
        }
    }
}

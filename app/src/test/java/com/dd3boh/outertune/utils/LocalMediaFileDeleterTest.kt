package com.dd3boh.outertune.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LocalMediaFileDeleterTest {
    @Test
    fun `deleteDirectFileIfRemoved deletes existing regular file`() {
        val dir = Files.createTempDirectory("local_delete_test").toFile()
        try {
            val audio = File(dir, "sample.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            assertTrue(audio.exists())

            assertTrue(LocalMediaFileDeleter.deleteDirectFileIfRemoved(audio))
            assertFalse(audio.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `deleteDirectFileIfRemoved treats missing file as already removed`() {
        val dir = Files.createTempDirectory("local_delete_missing_test").toFile()
        try {
            val missing = File(dir, "missing.flac")
            assertTrue(LocalMediaFileDeleter.deleteDirectFileIfRemoved(missing))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `deleteDirectFileIfRemoved refuses to delete a directory`() {
        val dir = Files.createTempDirectory("local_delete_dir_test").toFile()
        try {
            val nested = File(dir, "album").apply { mkdir() }
            assertFalse(LocalMediaFileDeleter.deleteDirectFileIfRemoved(nested))
            assertTrue(nested.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}

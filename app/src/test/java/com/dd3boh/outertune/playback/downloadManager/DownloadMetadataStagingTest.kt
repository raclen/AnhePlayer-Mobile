package com.dd3boh.outertune.playback.downloadManager

import com.dd3boh.outertune.playback.DownloadMetadataWarning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class DownloadMetadataStagingTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val audio = byteArrayOf(1, 2, 3)

    @Test
    fun `keeps original bytes when tag writing partially fails`() = runBlocking {
        val original = temporaryFolder.newFile("audio.mp3").apply { writeBytes(audio) }
        val result = stageDownloadMetadata(original, ".mp3") { copy ->
            assertNotEquals(original, copy)
            copy.writeBytes(byteArrayOf(99))
            DownloadMetadataWarning.COVER
        }
        assertEquals(DownloadMetadataWarning.COVER, result.warning)
        assertEquals(original, result.file)
        assertArrayEquals(audio, result.file.readBytes())
        assertEquals(listOf(original), temporaryFolder.root.listFiles()?.toList())
    }

    @Test
    fun `publishes the tagged copy only after every metadata write succeeds`() = runBlocking {
        val original = temporaryFolder.newFile("audio.flac").apply { writeBytes(audio) }
        val tagged = audio + byteArrayOf(42)
        val result = stageDownloadMetadata(original, ".flac") { copy ->
            assertEquals("flac", copy.extension)
            copy.writeBytes(tagged)
            null
        }
        assertNull(result.warning)
        assertNotEquals(original, result.file)
        assertArrayEquals(tagged, result.file.readBytes())
        assertArrayEquals(audio, original.readBytes())
    }

    @Test
    fun `cleans up the copy when preparation fails or is cancelled`() = runBlocking {
        val original = temporaryFolder.newFile("audio.mp3").apply { writeBytes(audio) }
        val result = stageDownloadMetadata(original, ".mp3") { throw IOException("failed") }
        assertEquals(StagedDownload(original, DownloadMetadataWarning.PREPARATION), result)

        var cancelled = false
        try {
            stageDownloadMetadata(original, ".mp3") { throw CancellationException("cancelled") }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertArrayEquals(audio, original.readBytes())
        assertEquals(listOf(original), temporaryFolder.root.listFiles()?.toList())
    }
}

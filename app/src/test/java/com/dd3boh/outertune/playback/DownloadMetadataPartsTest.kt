package com.dd3boh.outertune.playback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class DownloadMetadataPartsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun original() = folder.newFile("song.mp3").apply { writeText("audio") }

    private fun assertFiles(original: File, result: File) {
        assertEquals("audio", original.readText())
        assertEquals(setOf(original, result), folder.root.listFiles()!!.toSet())
    }

    @Test
    fun `failed text mutation is discarded while verified cover is published`() = runBlocking {
        val original = original()
        val result = stageDownloadMetadataParts(original, true, { false }, {
            it.writeText("corrupted text write")
            false
        }, {
            assertEquals("audio", it.readText())
            it.appendText("+cover")
            true
        })
        assertEquals(DownloadMetadataWarning.TAGS, result.warning)
        assertEquals("audio+cover", result.file.readText())
        assertFiles(original, result.file)
    }

    @Test
    fun `failed cover verification discards only cover mutation and keeps tags`() = runBlocking {
        val original = original()
        val result = stageDownloadMetadataParts(original, true, { false }, {
            it.appendText("+tags")
            true
        }, {
            assertEquals("audio+tags", it.readText())
            it.writeText("corrupted cover write")
            false
        })
        assertEquals(DownloadMetadataWarning.COVER, result.warning)
        assertEquals("audio+tags", result.file.readText())
        assertFiles(original, result.file)
    }

    @Test
    fun `missing remote and embedded cover reports not found while keeping text tags`() = runBlocking {
        val original = original()
        val result = stageDownloadMetadataParts(original, false, { false }, {
            it.appendText("+tags")
            true
        }, { error("must not write unavailable cover") })
        assertEquals(DownloadMetadataWarning.COVER_NOT_FOUND, result.warning)
        assertEquals("audio+tags", result.file.readText())
        assertFiles(original, result.file)
    }

    @Test
    fun `existing embedded cover counts as available without a network image`() = runBlocking {
        val original = original()
        val result = stageDownloadMetadataParts(original, false, { true }, { true }, { error("no image") })
        assertNull(result.warning)
        assertFiles(original, result.file)
    }

    @Test
    fun `successful text and cover are both kept with no intermediate files`() = runBlocking {
        val original = original()
        val result = stageDownloadMetadataParts(original, true, { false }, {
            it.appendText("+tags")
            true
        }, {
            it.appendText("+cover")
            true
        })
        assertNull(result.warning)
        assertEquals("audio+tags+cover", result.file.readText())
        assertFiles(original, result.file)
    }

    @Test
    fun `exceptions in both writes retain original audio and report both failures`() = runBlocking {
        val original = original()
        val result = stageDownloadMetadataParts(original, true, { false }, {
            it.writeText("partial tags")
            throw IOException("text failure")
        }, {
            it.writeText("partial cover")
            throw IOException("cover failure")
        })
        assertEquals(DownloadMetadataWarning.TAGS_AND_COVER, result.warning)
        assertEquals(original, result.file)
        assertFiles(original, result.file)
    }

    @Test
    fun `missing cover and failed tags have a distinct result`() = runBlocking {
        val original = original()
        val result = stageDownloadMetadataParts(original, false, { false }, { false }, { error("no image") })
        assertEquals(DownloadMetadataWarning.TAGS_AND_COVER_NOT_FOUND, result.warning)
        assertEquals(original, result.file)
        assertFiles(original, result.file)
    }

    @Test
    fun `cancellation after text success cleans all copies and preserves original`() = runBlocking {
        val original = original()
        var cancelled = false
        try {
            stageDownloadMetadataParts(original, true, { false }, {
                it.appendText("+tags")
                true
            }, {
                it.writeText("partial cover")
                throw CancellationException("cancelled")
            })
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertFiles(original, original)
    }
}

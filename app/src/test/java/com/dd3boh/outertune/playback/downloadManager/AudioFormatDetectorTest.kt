package com.dd3boh.outertune.playback.downloadManager

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioFormatDetectorTest {
    @Test
    fun `detects flac by magic even when fallback is mp3`() {
        val flacHeader = byteArrayOf(0x66, 0x4C, 0x61, 0x43, 0x00, 0x00, 0x00, 0x22)
        val ext = AudioFormatDetector.detectExtension(
            headerBytes = flacHeader,
            contentType = "application/octet-stream",
            requestUrl = "https://cdn.example/stream?id=1",
            fallbackExtension = ".mp3",
        )
        assertEquals(".flac", ext)
    }

    @Test
    fun `detects m4a ftyp box even when fallback is mp3`() {
        val m4aHeader = byteArrayOf(
            0x00, 0x00, 0x00, 0x20,
            0x66, 0x74, 0x79, 0x70, // ftyp
            0x4D, 0x34, 0x41, 0x20, // M4A
        )
        val ext = AudioFormatDetector.detectExtension(
            headerBytes = m4aHeader,
            contentType = null,
            requestUrl = null,
            fallbackExtension = ".mp3",
        )
        assertEquals(".m4a", ext)
    }

    @Test
    fun `detects mp3 by id3 or mpeg frame sync even when fallback is flac`() {
        val id3Header = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0x00)
        assertEquals(
            ".mp3",
            AudioFormatDetector.detectExtension(id3Header, null, null, ".flac"),
        )
        val mpegSync = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00)
        assertEquals(
            ".mp3",
            AudioFormatDetector.detectExtension(mpegSync, null, null, ".flac"),
        )
    }

    @Test
    fun `detects adts aac separately from mp3`() {
        val aacSync = byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x50, 0x80.toByte())
        assertEquals(
            ".aac",
            AudioFormatDetector.detectExtension(aacSync, null, null, ".mp3"),
        )
    }

    @Test
    fun `falls back to content type and url extension before fallback`() {
        assertEquals(
            ".m4a",
            AudioFormatDetector.detectExtension(ByteArray(0), "audio/mp4; charset=utf-8", null, ".mp3"),
        )
        assertEquals(
            ".ogg",
            AudioFormatDetector.detectExtension(ByteArray(0), null, "https://cdn.example/a/b.opus?token=1", ".mp3"),
        )
        assertEquals(
            ".mp3",
            AudioFormatDetector.detectExtension(ByteArray(0), null, "https://cdn.example/stream", "mp3"),
        )
    }

    @Test
    fun `maps extensions to expected mime types`() {
        assertEquals("audio/flac", AudioFormatDetector.mimeTypeForExtension(".flac"))
        assertEquals("audio/mpeg", AudioFormatDetector.mimeTypeForExtension("mp3"))
        assertEquals("audio/mp4", AudioFormatDetector.mimeTypeForExtension(".m4a"))
        assertEquals("audio/ogg", AudioFormatDetector.mimeTypeForExtension(".ogg"))
    }
}

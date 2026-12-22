package com.dd3boh.outertune.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackAudioDetailsTest {
    // app 已启用 unitTests.isReturnDefaultValues，直接构造真实 Format，不用 UI 或 Android mock。
    @Test
    fun `default input format leaves unavailable audio details unknown`() {
        assertEquals(AudioStreamDetails(), Format.Builder().build().toAudioStreamDetails())
    }

    @Test
    fun `sample audio MIME and average bitrate take priority over container and peak`() {
        val format = Format.Builder()
            .setContainerMimeType(MimeTypes.AUDIO_MP4)
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setAverageBitrate(192_000)
            .setPeakBitrate(320_000)
            .setSampleRate(48_000)
            .build()

        assertEquals(320_000, format.bitrate)
        assertEquals(
            AudioStreamDetails(
                mimeType = MimeTypes.AUDIO_AAC,
                codec = "AAC",
                bitrate = 192_000,
                sampleRate = 48_000,
            ),
            format.toAudioStreamDetails(),
        )
    }

    @Test
    fun `nonpositive bitrate and sample rate are not actual values`() {
        for (unknown in listOf(Format.NO_VALUE, 0, Int.MIN_VALUE)) {
            val details = Format.Builder()
                .setAverageBitrate(unknown)
                .setPeakBitrate(unknown)
                .setSampleRate(unknown)
                .build().toAudioStreamDetails()
            assertNull(details.bitrate)
            assertNull(details.sampleRate)
        }
    }

    @Test
    fun `peak bitrate is a fallback only when average is unavailable`() {
        for (unknown in listOf(Format.NO_VALUE, 0, Int.MIN_VALUE)) {
            assertEquals(
                256_000,
                Format.Builder().setAverageBitrate(unknown).setPeakBitrate(256_000)
                    .build().toAudioStreamDetails().bitrate,
            )
            assertEquals(
                128_000,
                Format.Builder().setAverageBitrate(128_000).setPeakBitrate(unknown)
                    .build().toAudioStreamDetails().bitrate,
            )
        }
    }

    @Test
    fun `explicit codec is preserved and blank codec falls back to MIME`() {
        assertEquals(
            "mp4a.40.2",
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setCodecs(" mp4a.40.2 ")
                .build().toAudioStreamDetails().codec,
        )
        for (codec in listOf(null, "", " \t ")) {
            assertEquals(
                "FLAC",
                Format.Builder().setSampleMimeType(MimeTypes.AUDIO_FLAC).setCodecs(codec)
                    .build().toAudioStreamDetails().codec,
            )
        }
    }

    @Test
    fun `known sample MIME types have friendly codec names`() {
        val codecs = mapOf(
            MimeTypes.AUDIO_MPEG to "MP3",
            MimeTypes.AUDIO_MPEG_L1 to "MP1",
            MimeTypes.AUDIO_MPEG_L2 to "MP2",
            MimeTypes.AUDIO_AAC to "AAC",
            MimeTypes.AUDIO_FLAC to "FLAC",
            MimeTypes.AUDIO_ALAC to "ALAC",
            MimeTypes.AUDIO_RAW to "PCM",
            MimeTypes.AUDIO_OPUS to "Opus",
            MimeTypes.AUDIO_VORBIS to "Vorbis",
            MimeTypes.AUDIO_AC3 to "AC-3",
        )
        for ((mime, codec) in codecs) {
            val details = Format.Builder().setSampleMimeType(mime).build().toAudioStreamDetails()
            assertEquals(mime, details.mimeType)
            assertEquals(codec, details.codec)
        }
    }

    @Test
    fun `MIME aliases and surrounding whitespace are normalized`() {
        for ((mime, expected) in listOf(
            "AUDIO/MP3" to MimeTypes.AUDIO_MPEG,
            "audio/x-flac" to MimeTypes.AUDIO_FLAC,
            " audio/FLAC " to MimeTypes.AUDIO_FLAC,
        )) {
            assertEquals(
                expected,
                Format.Builder().setSampleMimeType(mime).build().toAudioStreamDetails().mimeType,
            )
        }
    }

    @Test
    fun `missing or nonaudio sample MIME falls back only to an audio container`() {
        for (mime in listOf(null, "", " \t ", MimeTypes.VIDEO_H264, "audio/")) {
            val details = Format.Builder().setSampleMimeType(mime)
                .setContainerMimeType(MimeTypes.AUDIO_FLAC).build().toAudioStreamDetails()
            assertEquals(MimeTypes.AUDIO_FLAC, details.mimeType)
            assertEquals("FLAC", details.codec)
        }
        val details = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264)
            .setContainerMimeType("application/octet-stream").build().toAudioStreamDetails()
        assertNull(details.mimeType)
        assertNull(details.codec)
    }

    @Test
    fun `unknown audio MIME and ambiguous containers do not invent a codec`() {
        for (mime in listOf("audio/custom", MimeTypes.AUDIO_MP4, MimeTypes.AUDIO_OGG, MimeTypes.AUDIO_WAV)) {
            val details = Format.Builder().setContainerMimeType(mime).build().toAudioStreamDetails()
            assertEquals(mime, details.mimeType)
            assertNull(details.codec)
            assertNull(details.bitsPerSample)
        }
    }

    @Test
    fun `PCM bit depth uses input encoding constants including endian and floating formats`() {
        val depths = mapOf(
            C.ENCODING_PCM_8BIT to 8,
            C.ENCODING_PCM_16BIT to 16,
            C.ENCODING_PCM_16BIT_BIG_ENDIAN to 16,
            C.ENCODING_PCM_20BIT to 20,
            C.ENCODING_PCM_20BIT_BIG_ENDIAN to 20,
            C.ENCODING_PCM_24BIT to 24,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN to 24,
            C.ENCODING_PCM_32BIT to 32,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN to 32,
            C.ENCODING_PCM_FLOAT to 32,
            C.ENCODING_PCM_DOUBLE to 64,
        )
        for ((encoding, depth) in depths) {
            val details = Format.Builder().setContainerMimeType(MimeTypes.AUDIO_WAV)
                .setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(encoding)
                .build().toAudioStreamDetails()
            assertEquals(MimeTypes.AUDIO_RAW, details.mimeType)
            assertEquals("PCM", details.codec)
            assertEquals(depth, details.bitsPerSample)
        }
    }

    @Test
    fun `FLAC and ALAC retain the bit depth reported by the extractor`() {
        for (mime in listOf(MimeTypes.AUDIO_FLAC, MimeTypes.AUDIO_ALAC)) {
            for ((encoding, depth) in listOf(C.ENCODING_PCM_16BIT to 16, C.ENCODING_PCM_24BIT to 24)) {
                assertEquals(
                    depth,
                    Format.Builder().setSampleMimeType(mime).setPcmEncoding(encoding)
                        .build().toAudioStreamDetails().bitsPerSample,
                )
            }
        }
    }

    @Test
    fun `missing or unsupported source encoding never guesses a bit depth`() {
        for (mime in listOf(MimeTypes.AUDIO_RAW, MimeTypes.AUDIO_FLAC, MimeTypes.AUDIO_ALAC)) {
            for (encoding in listOf(Format.NO_VALUE, C.ENCODING_INVALID, C.ENCODING_MP3)) {
                assertNull(
                    Format.Builder().setSampleMimeType(mime).setPcmEncoding(encoding)
                        .build().toAudioStreamDetails().bitsPerSample,
                )
            }
        }
    }

    @Test
    fun `lossy audio never treats a PCM encoding as source precision`() {
        for (mime in listOf(MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_OPUS)) {
            assertNull(
                Format.Builder().setSampleMimeType(mime).setPcmEncoding(C.ENCODING_PCM_16BIT)
                    .build().toAudioStreamDetails().bitsPerSample,
            )
        }
    }

    @Test
    fun `ReplayGain metadata is not measured loudness and format does not claim resource size`() {
        val details = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_FLAC)
            .setMetadata(Metadata(
                VorbisComment("REPLAYGAIN_TRACK_GAIN", "-7.25 dB"),
                VorbisComment("REPLAYGAIN_ALBUM_GAIN", "-6.00 dB"),
                VorbisComment("REPLAYGAIN_TRACK_PEAK", "0.98"),
            )).build().toAudioStreamDetails()
        assertNull(details.loudnessDb)
        assertNull(details.sizeBytes)
    }

    @Test
    fun `playback snapshot keeps media identity and independent resource details`() {
        val details = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_FLAC)
            .build().toAudioStreamDetails()
        val snapshot = PlaybackAudioDetails("track-a", details.copy(sizeBytes = 1_000L))
        assertEquals("track-a", snapshot.mediaId)
        assertEquals(1_000L, snapshot.details.sizeBytes)
        assertNull(details.sizeBytes)
    }

    @Test
    fun `valid partial Content-Range uses total rather than segment length`() {
        val headers = mapOf("cOnTeNt-RaNgE" to listOf("bytes 100-149/1000"), "CONTENT-LENGTH" to listOf("50"))
        assertEquals(1_000L, resourceSize(headers, position = 100L, requestedLength = 50L, openedLength = 50L))
        assertEquals(1_000L, resourceSize(mapOf("Content-Range" to listOf("bytes 0-99/1000")),
            requestedLength = 100L, openedLength = 100L))
    }

    @Test
    fun `valid Content-Range takes priority without trusting Content-Length`() {
        assertEquals(1_000L, resourceSize(mapOf(
            "Content-Range" to listOf(" BYTES\t0-999/1000 "),
            "Content-Length" to listOf("invalid"),
        )))
    }

    @Test
    fun `unknown total and unsatisfied Content-Range cannot fall back to any length`() {
        for (range in listOf("bytes 0-99/*", "bytes */1000", "bytes */*")) {
            assertNull(resourceSize(mapOf("Content-Range" to listOf(range), "Content-Length" to listOf("100")),
                openedLength = 100L))
        }
    }

    @Test
    fun `malformed and impossible Content-Range bounds remain unknown`() {
        val ranges = listOf(
            "", "invalid", "items 0-99/1000", "bytes -1-99/1000", "bytes 100-99/1000",
            "bytes 0-1000/1000", "bytes 0-0/0", "bytes 0-99/-1000", "bytes 0-99/1000 trailing",
            "bytes 0-99/1000, bytes 100-199/1000", "bytes +0-99/1000", "bytes 0-99/1e3",
        )
        for (range in ranges) {
            assertNull(range, resourceSize(mapOf("Content-Range" to listOf(range), "Content-Length" to listOf("100")),
                openedLength = 100L))
        }
    }

    @Test
    fun `Content-Range must begin at the requested nonnegative position`() {
        val headers = mapOf("Content-Range" to listOf("bytes 100-199/1000"))
        assertNull(resourceSize(headers))
        assertNull(resourceSize(headers, position = 101L))
        assertNull(resourceSize(headers, position = -1L))
        assertEquals(1_000L, resourceSize(headers, position = 100L))
    }

    @Test
    fun `range numbers cannot overflow Long and valid maximum total needs no addition`() {
        for (range in listOf(
            "bytes 9223372036854775808-9223372036854775808/9223372036854775809",
            "bytes 0-9223372036854775808/9223372036854775809",
            "bytes 0-99/9223372036854775808",
        )) {
            assertNull(resourceSize(mapOf("Content-Range" to listOf(range), "Content-Length" to listOf("100")),
                openedLength = 100L))
        }
        val lastByte = Long.MAX_VALUE - 1
        assertEquals(Long.MAX_VALUE, resourceSize(
            mapOf("Content-Range" to listOf("bytes $lastByte-$lastByte/${Long.MAX_VALUE}")),
            position = lastByte,
            openedLength = 1L,
        ))
    }

    @Test
    fun `empty and multiple Content-Range headers never permit full length fallback`() {
        val headers = listOf(
            mapOf("Content-Range" to emptyList()),
            mapOf("Content-Range" to listOf("bytes 0-99/1000", "bytes 0-99/1000")),
            mapOf("Content-Range" to listOf("bytes 0-99/1000"), "content-range" to listOf("bytes 0-99/2000")),
        )
        for (header in headers) {
            assertNull(resourceSize(header + ("Content-Length" to listOf("100")), openedLength = 100L))
        }
    }

    @Test
    fun `full unbounded open accepts Content-Length before opened length`() {
        assertEquals(1_000L, resourceSize(mapOf("content-length" to listOf(" 1000 ")), openedLength = 999L))
        assertEquals(Long.MAX_VALUE, resourceSize(mapOf("Content-Length" to listOf(Long.MAX_VALUE.toString()))))
        assertEquals(1_000L, resourceSize(emptyMap(), openedLength = 1_000L))
    }

    @Test
    fun `identical duplicate Content-Length values are allowed but conflicts are not`() {
        assertEquals(1_000L, resourceSize(mapOf("Content-Length" to listOf("1000", "1000"))))
        assertEquals(1_000L, resourceSize(mapOf("Content-Length" to listOf("1000, 1000"))))
        assertEquals(1_000L, resourceSize(mapOf("Content-Length" to listOf("1000"), "content-length" to listOf("1000"))))
        assertNull(resourceSize(mapOf("Content-Length" to listOf("1000", "2000")), openedLength = 1_000L))
    }

    @Test
    fun `limited or nonzero position opens cannot claim a full Content-Length or opened length`() {
        for (headers in listOf(emptyMap(), mapOf("Content-Length" to listOf("1000")))) {
            assertNull(resourceSize(headers, position = 10L, openedLength = 1_000L))
            assertNull(resourceSize(headers, position = -1L, openedLength = 1_000L))
            for (length in listOf(0L, 100L, 1_000L, -2L)) {
                assertNull(resourceSize(headers, requestedLength = length, openedLength = 1_000L))
            }
        }
    }

    @Test
    fun `unknown nonpositive and malformed full lengths are not sizes`() {
        for (length in listOf(C.LENGTH_UNSET.toLong(), 0L, Long.MIN_VALUE)) {
            assertNull(resourceSize(emptyMap(), openedLength = length))
        }
        for (value in listOf("", "0", "-1", "+1000", "1.5", "1e3", "1000 bytes", "9223372036854775808", "1000,")) {
            assertNull(resourceSize(mapOf("Content-Length" to listOf(value)), openedLength = 1_000L))
        }
        assertNull(resourceSize(mapOf("Content-Length" to emptyList()), openedLength = 1_000L))
    }

    @Test
    fun `nonidentity Content-Encoding blocks encoded transmission lengths including range totals`() {
        for (encoding in listOf("gzip", "br", "deflate", "identity, gzip", "", "identity,")) {
            val headers = mapOf("cOnTeNt-EnCoDiNg" to listOf(encoding), "Content-Length" to listOf("1000"))
            assertNull(resourceSize(headers, openedLength = 2_000L))
            assertNull(resourceSize(headers + ("Content-Range" to listOf("bytes 0-999/1000")), openedLength = 2_000L))
        }
        assertNull(resourceSize(mapOf("Content-Encoding" to emptyList()), openedLength = 1_000L))
        assertNull(resourceSize(mapOf("Content-Encoding" to listOf("identity", "gzip")), openedLength = 1_000L))
    }

    @Test
    fun `identity Content-Encoding is case insensitive and allows complete resource sizes`() {
        for (encoding in listOf("identity", " IDENTITY ", "identity, identity")) {
            val headers = mapOf("Content-Encoding" to listOf(encoding), "Content-Length" to listOf("1000"))
            assertEquals(1_000L, resourceSize(headers))
            assertEquals(1_000L, resourceSize(headers + ("Content-Range" to listOf("bytes 100-199/1000")), position = 100L))
            assertEquals(1_000L, resourceSize(mapOf("Content-Encoding" to listOf(encoding)), openedLength = 1_000L))
        }
    }

    private fun resourceSize(
        headers: Map<String, List<String>>,
        position: Long = 0L,
        requestedLength: Long = C.LENGTH_UNSET.toLong(),
        openedLength: Long = C.LENGTH_UNSET.toLong(),
    ): Long? = audioResourceSize(headers, position, requestedLength, openedLength)
}

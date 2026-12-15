package com.dd3boh.outertune.playback

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_ID_PREFIX
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_SOURCE
import com.dd3boh.outertune.source.lx.KuwoSearchClient
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxMusicMeta
import com.dd3boh.outertune.source.lx.LxQuality
import com.dd3boh.outertune.source.lx.LxQualityInfo
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.toMediaMetadata
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadQualityOptionsTest {
    @Test
    fun `kuwo song with MINFO exposes selectable qualities with sizes`() {
        val raw = """{"id":"28742824","name":"家，太远了","artist":"王杰","MINFO":"bitrate:128,size:4.2Mb;bitrate:320,size:10.5Mb;bitrate:2000,size:28Mb"}"""
        val song = KuwoSearchClient.parseMusicInfo(lxJson.parseToJsonElement(raw).jsonObject)!!.toMediaMetadata()

        val plan = planDownloadQuality(song, viaLx = false)
        assertTrue(plan is DownloadQualityPlan.Selectable)
        val selectable = plan as DownloadQualityPlan.Selectable
        assertEquals(listOf("128k", "320k", "flac"), selectable.options.map { it.type })
        assertEquals(listOf("4.2Mb", "10.5Mb", "28Mb"), selectable.options.map { it.sizeText })
    }

    @Test
    fun `qq song with single explicit flac size is selectable`() {
        val raw = """{"mid":"SongB","title":"歌曲","file":{"media_mid":"FileB","size_flac":120}}"""
        val song = LxSearchClient.parseQqMusicInfo(lxJson.parseToJsonElement(raw).jsonObject)!!.toMediaMetadata()

        val plan = planDownloadQuality(song, viaLx = false)
        assertTrue(plan is DownloadQualityPlan.Selectable)
        val selectable = plan as DownloadQualityPlan.Selectable
        assertEquals(listOf(DownloadQualityOption("flac", "120")), selectable.options)
    }

    @Test
    fun `netease and fallback qq songs with synthetic default 128k are unknown`() {
        val netease = LxSearchClient.parseNeteaseMusicInfo(
            lxJson.parseToJsonElement("""{"id":123,"name":"歌曲","ar":[{"name":"歌手"}]}""").jsonObject,
        )!!.toMediaMetadata()
        val qqFallback = LxSearchClient.parseQqMusicInfo(
            lxJson.parseToJsonElement("""{"mid":"SongC","title":"歌曲"}""").jsonObject,
        )!!.toMediaMetadata()
        val qishui = LxMusicInfo(
            id = "qs_1",
            songmid = "1",
            name = "汽水歌",
            singer = "歌手",
            source = "qs",
            meta = LxMusicMeta(songId = "1"),
        ).toMediaMetadata()

        assertTrue(planDownloadQuality(netease, viaLx = false) is DownloadQualityPlan.Unknown)
        assertTrue(planDownloadQuality(qqFallback, viaLx = false) is DownloadQualityPlan.Unknown)
        assertTrue(planDownloadQuality(qishui, viaLx = false) is DownloadQualityPlan.Unknown)
        assertFalse(hasExplicitQualityMetadata(netease.sourceData))
        assertFalse(hasExplicitQualityMetadata(qqFallback.sourceData))
        assertFalse(hasExplicitQualityMetadata(qishui.sourceData))
    }

    @Test
    fun `kugou concept explicit lx download exposes hash derived qualities`() {
        val hash = "abcdef0123456789abcdef0123456789"
        val song = MediaMetadata(
            id = KUGOU_CONCEPT_ID_PREFIX + hash,
            title = "概念歌",
            artists = listOf(MediaMetadata.Artist(null, "歌手")),
            duration = 200,
            genre = null,
            source = KUGOU_CONCEPT_SOURCE,
            sourceId = hash,
            sourceData = """{"hash":"$hash","hash_320":"1234567890abcdef1234567890abcdef","hash_flac":"fedcba0987654321fedcba0987654321"}""",
        )

        val plan = planDownloadQuality(song, viaLx = true)
        assertTrue(plan is DownloadQualityPlan.Selectable)
        val selectable = plan as DownloadQualityPlan.Selectable
        assertEquals(listOf("128k", "320k", "flac"), selectable.options.map { it.type })
        assertEquals("kg", selectable.targetSong.source)
    }

    @Test
    fun `script quality filtering keeps intersection or falls back when empty`() {
        val options = listOf(
            DownloadQualityOption("128k"),
            DownloadQualityOption("320k"),
            DownloadQualityOption("flac"),
        )
        assertEquals(
            listOf("128k", "320k"),
            filterDownloadOptionsByScript(options, listOf("128k", "320k")).map { it.type },
        )
        assertEquals(
            listOf("128k", "320k", "flac"),
            filterDownloadOptionsByScript(options, listOf("flac24bit")).map { it.type },
        )
        assertEquals(
            listOf("128k", "320k", "flac"),
            filterDownloadOptionsByScript(options, null).map { it.type },
        )
    }

    @Test
    fun `withoutQualityRestrictions clears placeholder quality maps for unknown downloads`() {
        val info = LxMusicInfo(
            id = "wy_123",
            songmid = "123",
            name = "歌曲",
            singer = "歌手",
            source = "wy",
            meta = LxMusicMeta(
                songId = "123",
                qualitys = listOf(LxQuality("128k")),
                _qualitys = mapOf("128k" to LxQualityInfo()),
            ),
        )
        val cleared = lxJson.parseToJsonElement(info.toMediaMetadata().sourceData!!).jsonObject.withoutQualityRestrictions()
        val meta = cleared.getValue("meta").jsonObject
        assertTrue(meta.getValue("qualitys").jsonArray.isEmpty())
        assertTrue(meta.getValue("_qualitys").jsonObject.isEmpty())
    }

    @Test
    fun `formatDetectedDownloadQuality prefers actual audio file properties`() {
        assertEquals(
            "无损（FLAC）",
            formatDetectedDownloadQuality(
                "320k",
                DownloadedAudioDetails("audio/flac", "FLAC", 950_000, 44_100, 28_000_000),
            ),
        )
        assertEquals(
            "Hi-Res（FLAC）",
            formatDetectedDownloadQuality(
                "flac",
                DownloadedAudioDetails("audio/flac", "FLAC", 2_800_000, 96_000, 68_000_000),
            ),
        )
        assertEquals(
            "320 kbps（MP3）",
            formatDetectedDownloadQuality(
                "320k",
                DownloadedAudioDetails("audio/mpeg", "MP3", 320_000, 44_100, 8_500_000),
            ),
        )
        assertEquals(
            "128 kbps（AAC）",
            formatDetectedDownloadQuality(
                "320k",
                DownloadedAudioDetails("audio/mp4", "AAC", 128_000, 44_100, 3_500_000),
            ),
        )
        assertEquals("320k", formatDetectedDownloadQuality("320k", null))
    }
}

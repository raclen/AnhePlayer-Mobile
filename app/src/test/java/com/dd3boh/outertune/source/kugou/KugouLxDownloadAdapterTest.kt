package com.dd3boh.outertune.source.kugou

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.toScriptMusicInfo
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class KugouLxDownloadAdapterTest {
    private val hash = "abcdef0123456789abcdef0123456789"
    private val hqHash = "1234567890abcdef1234567890abcdef"

    private fun song(data: String = """{"hash":"$hash","album_id":"9007199254740993","album_audio_id":"9007199254740995"}""") = MediaMetadata(
        id = "kgc_$hash", title = "歌名", artists = listOf(MediaMetadata.Artist("kgc_artist", "歌手")),
        duration = 269, album = MediaMetadata.Album("kgc_album_9007199254740993", "专辑"),
        thumbnailUrl = "https://example.invalid/cover.jpg", genre = null,
        source = KUGOU_CONCEPT_SOURCE, sourceId = hash, sourceData = data,
        liked = true, localPath = "private/original-path",
    )

    @Test fun `explicit download has an independent LX identity and leaves concept song intact`() {
        val original = song()
        val target = KugouLxDownloadAdapter.toDownloadSong(original)
        assertEquals("kg_$hash", target.id)
        assertEquals("kg", target.source)
        assertEquals(hash, target.sourceId)
        assertEquals(target.id, KugouLxDownloadAdapter.downloadId(original))
        assertEquals(original.title, target.title)
        assertEquals(original.duration, target.duration)
        assertEquals(original.artists.map { it.name }, target.artists.map { it.name })
        assertNull(target.artists.first().id)
        assertNull(target.localPath)
        assertFalse(target.liked)
        assertFalse(target.isLocal)
        assertFalse(SourceCapabilities.canDownload(original))
        assertTrue(SourceCapabilities.canDownload(target))
        assertEquals("kgc_$hash", original.id)
        assertTrue(original.liked)
        assertEquals("private/original-path", original.localPath)
        val restored = target.toSongEntity()
        assertEquals(target.source, restored.source)
        assertEquals(target.sourceId, restored.sourceId)
        assertEquals(target.sourceData, restored.sourceData)
    }

    @Test fun `only allowlisted directory fields reach the script`() {
        val target = KugouLxDownloadAdapter.toDownloadSong(song("""{
            "hash":"$hash","album_id":"9007199254740993","album_audio_id":"9007199254740995",
            "token":"private-token","userid":"private-user","url":"https://private.invalid/signed-audio",
            "headers":{"Authorization":"Bearer private-token"},"hash_320":"$hqHash","hash_flac":"bad"
        }"""))
        val music = lxJson.decodeFromString<LxMusicInfo>(target.sourceData!!)
        assertEquals(hash, music.hash)
        assertEquals(hash, music.songmid)
        assertEquals("9007199254740993", music.meta.albumId)
        assertEquals(listOf("128k", "320k"), music.meta.qualitys.map { it.type })
        assertEquals(setOf("128k", "320k"), music.meta._qualitys.keys)
        val script = (lxJson.parseToJsonElement(target.sourceData!!) as JsonObject).toScriptMusicInfo()
        assertEquals(hash, script.text("id", "songId"))
        assertEquals(hqHash, script.text("hash_320"))
        assertEquals("9007199254740995", script.text("album_audio_id"))
        for (secret in listOf("private-token", "private-user", "private.invalid", "Authorization", "kgc_")) {
            assertFalse(target.sourceData!!.contains(secret))
        }
    }

    @Test fun `uppercase hashes are normalized and optional invalid quality hashes are excluded`() {
        val original = song("""{"hash":"${hash.uppercase()}","hash_320":"not-a-hash","hash_flac":"${hqHash.uppercase()}"}""")
            .copy(sourceId = hash.uppercase())
        val target = KugouLxDownloadAdapter.toDownloadSong(original)
        val music = lxJson.decodeFromString<LxMusicInfo>(target.sourceData!!)
        assertEquals("kg_$hash", target.id)
        assertEquals(listOf("128k", "flac"), music.meta.qualitys.map { it.type })
        assertFalse(music.meta.qualitys.any { it.type == "flac24bit" })
    }

    @Test fun `invalid or mismatched identity never silently becomes an LX download`() {
        val original = song()
        for (invalid in listOf(
            original.copy(source = "kg"), original.copy(isLocal = true),
            original.copy(id = "kgc_$hqHash"), original.copy(sourceId = hqHash),
            original.copy(sourceId = null), original.copy(sourceData = null),
            original.copy(sourceData = "not-json-private-token"),
            original.copy(sourceData = """{"hash":"bad-private-token"}"""),
        )) {
            assertNull(KugouLxDownloadAdapter.downloadId(invalid))
            try {
                KugouLxDownloadAdapter.toDownloadSong(invalid)
                fail("应拒绝无法准确转换的歌曲")
            } catch (error: IOException) {
                assertEquals("歌曲缺少一致的酷狗标识，无法使用洛雪下载", error.message)
                assertNull(error.cause)
            }
        }
    }

    @Test fun `unknown duration and local artwork are not turned into guessed directory data`() {
        val target = KugouLxDownloadAdapter.toDownloadSong(song().copy(duration = -1, thumbnailUrl = "private/local-cover"))
        assertEquals(-1, target.duration)
        val music = lxJson.decodeFromString<LxMusicInfo>(target.sourceData!!)
        assertNull(music.interval)
        assertNull(music.meta.picUrl)
    }
}

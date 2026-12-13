package com.dd3boh.outertune.source.lx

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 只验证脚本参数及持久化身份，不涉及 UI 或外部网络。 */
class LxScriptMusicInfoTest {
    private fun obj(value: String) = lxJson.parseToJsonElement(value).jsonObject
    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.content

    @Test
    fun neteaseRestoresOriginalIdAndAlbumAfterQueuePersistence() {
        val info = LxSearchClient.parseNeteaseMusicInfo(obj("""{
            "id":27681762,"name":"Cry For Me (feat. Ami)","ar":[{"name":"Michita"}],
            "dt":302866,"al":{"id":2657564,"name":"Pureness","picUrl":"https://example.com/cover.jpg"}
        }"""))!!
        val entity = info.toMediaMetadata().toSongEntity()
        val persisted = obj(entity.sourceData!!)
        val script = persisted.toScriptMusicInfo()

        assertEquals("wy_27681762", entity.id)
        assertEquals("27681762", entity.sourceId)
        assertEquals("wy_27681762", persisted.text("id"))
        // 对应 Z 聚合的 id || songmid 与豆包聚合的 name + albumName 消费方式。
        assertEquals("27681762", script.text("id") ?: script.text("songmid"))
        assertEquals("Cry For Me (feat. Ami)", script.text("name"))
        assertEquals("Michita", script.text("singer"))
        assertEquals("05:02", script.text("interval"))
        assertEquals("Pureness", script.text("albumName"))
        assertEquals("2657564", script.text("albumId"))
        assertEquals("https://example.com/cover.jpg", script.text("img"))
        assertEquals(persisted["meta"], script["meta"])
        assertEquals(info, lxJson.decodeFromString<LxMusicInfo>(entity.sourceData))
    }

    @Test
    fun allCatalogPlatformsUseOriginalSongIdsAtTheScriptBoundary() {
        for ((source, id) in listOf("wy" to "27681762", "kw" to "123", "kg" to "A_B_HASH", "tx" to "SongMid", "mg" to "Copyright123")) {
            val original = obj("""{"id":"${source}_$id","source":"$source","songmid":"$id","meta":{"songId":"$id","albumName":"专辑"}}""")
            val script = original.toScriptMusicInfo()
            assertEquals(id, script.text("id"))
            assertEquals(id, script.text("songmid"))
            assertEquals("专辑", script.text("albumName"))
            assertEquals("${source}_$id", original.text("id"))
            assertEquals(script, script.toScriptMusicInfo())
        }
    }

    @Test
    fun metadataIdsAndAlbumFieldsRecoverLegacyParametersWithoutStrippingPrefixes() {
        val original = obj("""{
            "id":"wy_27681762","source":"wy","songmid":"","albumName":"","albumId":null,
            "meta":{"songId":"27681762","albumName":"Pureness","albumId":"2657564"},"_backupId":"old-id"
        }""")
        val script = original.toScriptMusicInfo()
        assertEquals("27681762", script.text("id"))
        assertEquals("27681762", script.text("songmid"))
        assertEquals("Pureness", script.text("albumName"))
        assertEquals("2657564", script.text("albumId"))
        assertFalse(script.containsKey("_backupId"))
        assertTrue(original.containsKey("_backupId"))
        val missing = obj("""{"id":"wy_27681762","source":"wy"}""").toScriptMusicInfo()
        assertFalse(missing.containsKey("id"))
        assertFalse(missing.containsKey("songmid"))
    }

    @Test
    fun existingFlatMetadataAndExactLargeIdsArePreserved() {
        val script = obj("""{
            "id":"wy_9007199254740993","source":"wy","songmid":"9007199254740993",
            "albumName":"指定专辑","albumId":"指定ID","img":"https://example.com/current.jpg",
            "meta":{"songId":"9007199254740993","albumName":"备用专辑","albumId":"备用ID","picUrl":"https://example.com/fallback.jpg"}
        }""").toScriptMusicInfo()
        assertEquals("9007199254740993", script.text("id"))
        assertTrue(script["id"]!!.jsonPrimitive.isString)
        assertEquals("指定专辑", script.text("albumName"))
        assertEquals("指定ID", script.text("albumId"))
        assertEquals("https://example.com/current.jpg", script.text("img"))
    }

    @Test
    fun qqKeepsNumericSongIdSeparateFromSongAndMediaMids() {
        val script = obj("""{
            "id":"tx_SongMid","source":"tx","songmid":"SongMid","songId":null,"strMediaMid":"FileMid",
            "meta":{"songId":"SongMid","id":"9007199254740993","strMediaMid":"FallbackFileMid","albumMid":"AlbumMid"}
        }""").toScriptMusicInfo()
        assertEquals("SongMid", script.text("id"))
        assertEquals("SongMid", script.text("songmid"))
        assertEquals("9007199254740993", script.text("songId"))
        assertEquals("FileMid", script.text("strMediaMid"))
        assertEquals("AlbumMid", script.text("albumMid"))
        assertFalse(obj("""{"id":"tx_SongMid","source":"tx","songmid":"SongMid"}""")
            .toScriptMusicInfo().containsKey("songId"))
    }

    @Test
    fun qishuiRawTrackAndUnknownPlatformsRetainTheirOwnContracts() {
        val original = obj("""{
            "id":"qs_7146240707408168993","source":"qs","songmid":"7146240707408168993",
            "raw":{"id":"7146240707408168993","vid":"video-id","bit_rates":[{"quality":"higher"}],"_backupToken":"private"}
        }""")
        val script = original.toScriptMusicInfo()
        assertEquals("7146240707408168993", script.text("id"))
        assertEquals("7146240707408168993", script.text("songId"))
        assertEquals("video-id", script.text("vid"))
        assertEquals(original["raw"]!!.jsonObject["bit_rates"], script["bit_rates"])
        assertFalse(script.containsKey("_backupToken"))
        assertFalse(script["raw"]!!.jsonObject.containsKey("_backupToken"))
        assertTrue(original["raw"]!!.jsonObject.containsKey("_backupToken"))
        val unknown = obj("""{"id":"plugin_specific_id","source":"custom","songmid":"another-id"}""")
        assertSame(unknown, unknown.toScriptMusicInfo())
    }

    @Test
    fun kugouScriptIdUsesHashWithoutChangingTheCatalogSongmid() {
        val original = obj("""{"id":"kg_HASH","source":"kg","songmid":"42","hash":"HASH","meta":{"songId":"42"}}""")
        val script = original.toScriptMusicInfo()
        assertEquals("HASH", script.text("id"))
        assertEquals("42", script.text("songmid"))
        assertEquals("HASH", script.text("hash"))
        assertEquals("kg_HASH", original.text("id"))
    }

    @Test
    fun qqRawTrackDoesNotOverwriteTheSeparateNumericSongId() {
        val original = obj("""{
            "id":"tx_SongMid","source":"tx","songmid":"SongMid","songId":"9007199254740993",
            "raw":{"id":"SongMid","strMediaMid":"FileMid"},"meta":{"songId":"SongMid","id":"123"}
        }""")
        val script = original.toScriptMusicInfo()
        assertEquals("SongMid", script.text("id"))
        assertEquals("9007199254740993", script.text("songId"))
        assertEquals("FileMid", script.text("strMediaMid"))
        assertEquals("tx_SongMid", original.text("id"))
    }

    @Test
    fun qishuiRestoredNumericNullAndMissingRawIdsRemainExactStrings() {
        for (raw in listOf("""{"id":7146240707408168993,"vid":"video-id"}""", """{"id":null,"vid":"video-id"}""", "null")) {
            val original = obj("""{"id":"qs_7146240707408168993","source":"qs","songmid":"7146240707408168993","raw":$raw}""")
            val script = original.toScriptMusicInfo()
            assertEquals("7146240707408168993", script.text("id"))
            assertTrue(script["id"]!!.jsonPrimitive.isString)
            assertEquals("7146240707408168993", script.text("songId"))
            if (raw != "null") {
                assertEquals("video-id", script.text("vid"))
                assertEquals("7146240707408168993", script["raw"]!!.jsonObject.text("id"))
                assertTrue(script["raw"]!!.jsonObject["id"]!!.jsonPrimitive.isString)
            }
            assertEquals("qs_7146240707408168993", original.text("id"))
        }
    }
}

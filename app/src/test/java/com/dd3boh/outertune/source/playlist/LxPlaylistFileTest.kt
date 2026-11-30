package com.dd3boh.outertune.source.playlist

import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.toScriptMusicInfo
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream

class LxPlaylistFileTest {
    private val kw = """{"id":"kw_42","source":"kw","name":"首曲","singer":"甲","interval":"03:13","meta":{"songId":42,"albumName":"专辑"}}"""
    private val kg = """{"id":"42_HASH","source":"kg","name":"次曲","singer":"乙","meta":{"songId":42,"hash":"HASH","qualitys":[{"type":"320k","size":"8M","hash":"HQ"}],"_qualitys":{"320k":{"hash":"HQ"}}}}"""
    private fun zip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).use { it.write(bytes) }
    }.toByteArray()

    @Test fun readsGzipAndPreservesPlaybackDataAndOrder() {
        val data = """{"type":"playListPart_v2","data":{"source":"kg","name":"粤语","list":[$kw,$kg,$kw,null,{"source":"local","name":"文件"}]}}"""
        val sheet = LxPlaylistFile.read(zip(data.toByteArray()).inputStream()).single()
        assertEquals("粤语", sheet.title)
        assertEquals(listOf("kw_42", "kg_HASH"), sheet.songs.map { it.id })
        assertEquals(3, sheet.skipped)
        assertEquals(193, sheet.songs.first().duration)
        val entity = sheet.songs.last().toSongEntity()
        assertEquals("kg", entity.source)
        assertEquals("HASH", entity.sourceId)
        val info = lxJson.parseToJsonElement(entity.sourceData!!).jsonObject.toScriptMusicInfo()
        assertEquals("42", info.getValue("songmid").jsonPrimitive.content)
        assertEquals("HASH", info.getValue("hash").jsonPrimitive.content)
        val meta = info.getValue("meta").jsonObject
        assertEquals(info["types"], meta["qualitys"])
        assertEquals(info["_types"], meta["_qualitys"])
        assertEquals("HQ", meta.getValue("qualitys").jsonArray.first().jsonObject.getValue("hash").jsonPrimitive.content)
    }

    @Test fun keepsLegacySheetsSeparateAndMapsProviderIds() {
        val file = """{"type":"playList","data":[{"name":"一","list":[{"source":"tx","name":"甲","songmid":"MID","songId":23,"strMediaMid":"MEDIA"}]},{"name":"二","list":[{"source":"mg","name":"乙","songmid":"TRACK","copyrightId":"COPY"}]}]}"""
        val sheets = LxPlaylistFile.read(("\uFEFF" + file).byteInputStream())
        assertEquals(listOf("一", "二"), sheets.map { it.title })
        val songs = sheets.map { it.songs.single() }
        assertEquals(listOf("tx_MID", "mg_COPY"), songs.map { it.id })
        assertTrue(songs.all { SourceCapabilities.isLx(it.source) })
        val qq = lxJson.parseToJsonElement(songs.first().sourceData!!).jsonObject
        assertEquals("23", qq.getValue("songId").jsonPrimitive.content)
        assertEquals("MEDIA", qq.getValue("strMediaMid").jsonPrimitive.content)
    }

    @Test fun rejectsNonPlaylistAndOversizedOrDamagedGzip() {
        listOf("{}", "{bad", """{"type":"setting","data":{}}""", """{"type":"playListPart_v2","data":{"list":null}}""").forEach {
            assertThrows(IOException::class.java) { LxPlaylistFile.read(it.byteInputStream()) }
        }
        assertThrows(IOException::class.java) { LxPlaylistFile.read(zip(ByteArray(8 * 1024 * 1024 + 1)).inputStream()) }
        assertThrows(IOException::class.java) { LxPlaylistFile.read(byteArrayOf(31, -117, 8).inputStream()) }
    }
}

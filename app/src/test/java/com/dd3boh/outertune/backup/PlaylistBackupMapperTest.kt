package com.dd3boh.outertune.backup

import com.dd3boh.outertune.radio.RadioStation
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.toScriptMusicInfo
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistBackupMapperTest {
    @Test
    fun parsesDesktopBackupAndConvertsSongsToPlayableMetadata() {
        val rawJson = """
            {
              "version": 1,
              "createdAt": 1733100000000,
              "musicSheets": [
                {
                  "id": "favorite",
                  "title": "默认收藏",
                  "musicList": [
                    {
                      "id": "186016",
                      "platform": "wy",
                      "title": "晴天",
                      "artist": "周杰伦",
                      "album": "叶惠美",
                      "artwork": "http://p1.music.126.net/cover.jpg",
                      "duration": 269,
                      "songId": 186016,
                      "songmid": "186016",
                      "raw": { "id": 186016, "name": "晴天" }
                    },
                    {
                      "id": "HASH123",
                      "platform": "kg",
                      "title": "浮夸",
                      "artist": "陈奕迅",
                      "duration": 280,
                      "hash": "HASH123"
                    },
                    {
                      "id": "local-1",
                      "platform": "local",
                      "title": "本地文件"
                    }
                  ]
                },
                {
                  "id": "sheet_1",
                  "title": "通勤歌单",
                  "musicList": [
                    {
                      "id": "001ABC",
                      "platform": "tx",
                      "title": "稻香",
                      "artist": "周杰伦",
                      "songmid": "001ABC",
                      "strMediaMid": "002DEF"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = PlaylistBackupMapper.parseBackupJson(rawJson)
        assertEquals(2, parsed.musicSheets.size)

        val favoriteSongs = parsed.musicSheets[0].musicList.mapNotNull(PlaylistBackupMapper::jsonItemToMediaMetadata)
        assertEquals(2, favoriteSongs.size)

        val wy = favoriteSongs[0]
        assertEquals("wy_186016", wy.id)
        assertEquals("wy", wy.source)
        assertEquals("186016", wy.sourceId)
        assertEquals(269, wy.duration)
        assertEquals("https://p1.music.126.net/cover.jpg", wy.thumbnailUrl)
        val wyEntity = wy.toSongEntity()
        val wyScript = lxJson.parseToJsonElement(wyEntity.sourceData!!).jsonObject.toScriptMusicInfo()
        assertEquals("186016", wyScript.getValue("songmid").jsonPrimitive.content)

        val kg = favoriteSongs[1]
        assertEquals("kg_HASH123", kg.id)
        assertEquals("HASH123", kg.sourceId)

        val tx = PlaylistBackupMapper.jsonItemToMediaMetadata(parsed.musicSheets[1].musicList.single())!!
        assertEquals("tx_001ABC", tx.id)
        assertEquals("002DEF", lxJson.parseToJsonElement(tx.sourceData!!).jsonObject.getValue("strMediaMid").jsonPrimitive.content)
    }

    @Test
    fun parsesLegacyBackupWithoutVersionAndHandlesRadioFavorites() {
        val legacyJson = """{"musicSheets":[{"id":"__radio_favorite__","title":"电台收藏","musicList":[{"platform":"radio-browser","id":"uuid-1","title":"BBC Radio","artist":"UK · english","url":"https://stream.example.com/live.mp3","radioBrowser":{"country":"UK","countryCode":"GB","language":"english","tags":["news","pop"],"codec":"MP3","bitrate":128,"isHls":false}}]}]}"""
        val parsed = PlaylistBackupMapper.parseBackupJson(legacyJson)
        assertEquals(1, parsed.version)
        val radioItem = parsed.musicSheets.single().musicList.single()
        val station = PlaylistBackupMapper.backupJsonToRadioStation(radioItem)
        assertNotNull(station)
        assertEquals("uuid-1", station!!.stationUuid)
        assertEquals("https://stream.example.com/live.mp3", station.playUrl)
        assertEquals(128, station.bitrate)

        val roundTrip = PlaylistBackupMapper.radioStationToBackupJson(
            RadioStation(
                stationUuid = station.stationUuid,
                name = station.name,
                url = station.url,
                urlResolved = station.urlResolved,
                country = station.country,
                countryCode = station.countryCode,
                language = station.language,
                tags = station.tags,
                codec = station.codec,
                bitrate = station.bitrate,
            ),
        )
        assertNotNull(roundTrip)
        assertEquals("radio-browser", roundTrip!!.getValue("platform").jsonPrimitive.content)
        assertNull(PlaylistBackupMapper.backupJsonToRadioStation(buildJsonObject { put("platform", "wy") }))
    }

    @Test
    fun mergesSheetsAndComputesDeterministicHash() {
        val songA = buildJsonObject {
            put("platform", "wy")
            put("id", "1")
            put("title", "Song A")
        }
        val songB = buildJsonObject {
            put("platform", "tx")
            put("id", "2")
            put("title", "Song B")
        }
        val songC = buildJsonObject {
            put("platform", "kg")
            put("id", "3")
            put("title", "Song C")
        }

        val local = listOf(
            BackupSheet("favorite", "默认收藏", listOf(songA)),
            BackupSheet("local_id_1", "夜跑", listOf(songB)),
        )
        val remote = listOf(
            BackupSheet("favorite", "默认收藏", listOf(songA, songC)),
            BackupSheet("desktop_id_1", "夜跑", listOf(songC)),
            BackupSheet("desktop_id_2", "古典", listOf(songA)),
        )

        val merged = PlaylistBackupMapper.mergeBackupSheets(local, remote)
        assertEquals(3, merged.size)
        assertEquals(listOf("1", "3"), merged[0].musicList.map { it.getValue("id").jsonPrimitive.content })
        assertEquals(listOf("2", "3"), merged[1].musicList.map { it.getValue("id").jsonPrimitive.content })
        assertEquals("古典", merged[2].title)

        val h1 = PlaylistBackupMapper.computeSheetsHash(merged)
        val h2 = PlaylistBackupMapper.computeSheetsHash(merged)
        assertEquals(h1, h2)
        assertTrue(h1.isNotBlank())
    }
}

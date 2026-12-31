package com.dd3boh.outertune.backup

import com.dd3boh.outertune.db.entities.ArtistEntity
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.radio.RadioStation
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.toScriptMusicInfo
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class PlaylistBackupMapperTest {
    @Test
    fun webDavPlaylistAndFavoriteDoNotCreateOrOverwriteDeviceFiles() {
        val metadata = requireNotNull(PlaylistBackupMapper.jsonItemToMediaMetadata(buildJsonObject {
            put("platform", "wy")
            put("id", "123")
            put("title", "同步歌曲")
            put("localPath", "/another-device/music.mp3")
            put("dateDownload", 12345)
        }))
        val playlistSong = metadata.toSongEntity().mergeWebDavSong(metadata, markLiked = false, likedDateOverride = null)
        assertFalse(playlistSong.isLocal)
        assertFalse(playlistSong.liked)
        assertNull(playlistSong.inLibrary)
        assertNull(playlistSong.localPath)
        assertNull(playlistSong.dateDownload)

        val time = LocalDateTime.of(2026, 1, 1, 12, 0)
        val favorite = playlistSong.mergeWebDavSong(metadata, markLiked = true, likedDateOverride = time)
        assertEquals(playlistSong.copy(liked = true, likedDate = time), favorite)
        val downloaded = favorite.copy(localPath = "content://downloads/123", dateDownload = time.plusDays(1))
        assertEquals(downloaded, downloaded.mergeWebDavSong(metadata, markLiked = false, likedDateOverride = null))
    }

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

    @Test
    fun parsesMusicFreeStylePlatformsAndPrefixedIdsWithLosslessRoundTrip() {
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
                      "id": "HASH_KG_1",
                      "platform": "酷狗音乐",
                      "title": "浮夸",
                      "artist": "陈奕迅",
                      "duration": 280.6,
                      "hash": "HASH_KG_1"
                    },
                    {
                      "id": "网易云音乐@186016",
                      "platform": "网易云音乐",
                      "title": "晴天",
                      "artist": "周杰伦",
                      "artwork": "//p1.music.126.net/cover.jpg",
                      "qualities": { "low": {}, "high": {}, "super": {} }
                    },
                    {
                      "id": "tx@001ABC",
                      "platform": "QQ音乐",
                      "title": "稻香",
                      "artist": "周杰伦",
                      "media_mid": "002DEF",
                      "raw": { "songid": 102065756, "albummid": "003ALB" }
                    },
                    {
                      "id": "酷狗音乐@HASH_ONLY_ID",
                      "title": "单ID前缀曲目",
                      "artist": "测试歌手"
                    },
                    {
                      "id": "MUSIC_998877",
                      "platform": "酷我音乐",
                      "title": "起风了",
                      "artist": "买辣椒也用券"
                    },
                    {
                      "id": "60054701923",
                      "platform": "咪咕音乐",
                      "title": "青花瓷",
                      "artist": "周杰伦",
                      "copyrightId": "60054701923",
                      "contentId": "600902000006889306"
                    },
                    {
                      "id": "7123456789012345678",
                      "platform": "汽水音乐",
                      "title": "汽水测试",
                      "artist": "独立音乐人",
                      "raw": { "id": "7123456789012345678", "vid": "v123" }
                    },
                    {
                      "id": "CONCEPT_1",
                      "platform": "酷狗概念版",
                      "title": "概念版隔离曲目"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = PlaylistBackupMapper.parseBackupJson(rawJson)
        val songs = parsed.musicSheets.single().musicList.mapNotNull(PlaylistBackupMapper::jsonItemToMediaMetadata)
        // 酷狗概念版被严格隔离排除，其余 7 首 MusicFree / 洛雪风格曲目全部成功识别
        assertEquals(7, songs.size)

        val kg = songs[0]
        assertEquals("kg_HASH_KG_1", kg.id)
        assertEquals("kg", kg.source)
        assertEquals("HASH_KG_1", kg.sourceId)
        assertEquals(280, kg.duration)

        val wy = songs[1]
        assertEquals("wy_186016", wy.id)
        assertEquals("wy", wy.source)
        assertEquals("186016", wy.sourceId)
        assertEquals("https://p1.music.126.net/cover.jpg", wy.thumbnailUrl)
        val wyScript = lxJson.parseToJsonElement(wy.sourceData!!).jsonObject.toScriptMusicInfo()
        assertFalse(wyScript.keys.any { it.startsWith("_backup") })

        val tx = songs[2]
        assertEquals("tx_001ABC", tx.id)
        assertEquals("tx", tx.source)
        assertEquals("001ABC", tx.sourceId)
        val txData = lxJson.parseToJsonElement(tx.sourceData!!).jsonObject
        assertEquals("002DEF", txData.getValue("strMediaMid").jsonPrimitive.content)
        assertEquals("003ALB", txData.getValue("albumMid").jsonPrimitive.content)
        assertEquals("102065756", txData.getValue("songId").jsonPrimitive.content)

        val kgPrefixed = songs[3]
        assertEquals("kg_HASH_ONLY_ID", kgPrefixed.id)
        assertEquals("HASH_ONLY_ID", kgPrefixed.sourceId)

        val kw = songs[4]
        assertEquals("kw_998877", kw.id)
        assertEquals("998877", kw.sourceId)

        val mg = songs[5]
        assertEquals("mg_60054701923", mg.id)
        assertEquals("mg", mg.source)

        val qs = songs[6]
        assertEquals("qs_7123456789012345678", qs.id)
        assertEquals("qs", qs.source)

        // 验证导出回写保留桌面端原始 platform 与 id，且不泄漏内部 _backup 字段
        val exportedKg = PlaylistBackupMapper.songToBackupJson(kg.toDomainSong())!!
        assertEquals("酷狗音乐", exportedKg.getValue("platform").jsonPrimitive.content)
        assertEquals("HASH_KG_1", exportedKg.getValue("id").jsonPrimitive.content)
        assertFalse(exportedKg.keys.any { it.startsWith("_backup") })

        val exportedWy = PlaylistBackupMapper.songToBackupJson(wy.toDomainSong())!!
        assertEquals("网易云音乐", exportedWy.getValue("platform").jsonPrimitive.content)
        assertEquals("网易云音乐@186016", exportedWy.getValue("id").jsonPrimitive.content)
    }

    @Test
    fun syncHashAndPushPreserveForeignDesktopItemsAndDeduplicateAcrossStyles() {
        val mfKugou = buildJsonObject {
            put("platform", "酷狗音乐")
            put("id", "HASH_SAME")
            put("title", "同曲不同源名")
            put("artist", "歌手A")
        }
        val lxKugou = buildJsonObject {
            put("platform", "kg")
            put("id", "HASH_SAME")
            put("title", "同曲不同源名")
            put("artist", "歌手A")
        }
        val desktopLocal = buildJsonObject {
            put("platform", "本地")
            put("id", "D:\\Music\\local.flac")
            put("title", "桌面本地无损")
        }
        val thirdPartyPlugin = buildJsonObject {
            put("platform", "bilibili")
            put("id", "BV1xx411c7mD")
            put("title", "B站音频")
        }
        val androidNewSong = buildJsonObject {
            put("platform", "wy")
            put("id", "999999")
            put("title", "安卓新增歌曲")
            put("artist", "歌手B")
        }

        val remoteAfterDesktopUpload = listOf(
            BackupSheet("favorite", "默认收藏", listOf(mfKugou, desktopLocal, thirdPartyPlugin)),
            BackupSheet("__radio_favorite__", "电台收藏", emptyList()),
            BackupSheet("desktop_local_only", "纯本地文件夹歌单", listOf(desktopLocal)),
        )

        // 模拟安卓拉取入库后再导出本地快照（仅含可识别的在线歌曲，无空电台与纯本地歌单）
        val importedMeta = PlaylistBackupMapper.jsonItemToMediaMetadata(mfKugou)!!
        val exportedAfterPull = PlaylistBackupMapper.songToBackupJson(importedMeta.toDomainSong())!!
        val localAfterPull = listOf(
            BackupSheet("favorite", "默认收藏", listOf(exportedAfterPull)),
        )

        // 拉取后双端同步基线哈希完全一致，不会在下一次同步误判为本地删除并覆盖远端
        assertEquals(
            PlaylistBackupMapper.computeSyncSheetsHash(remoteAfterDesktopUpload),
            PlaylistBackupMapper.computeSyncSheetsHash(localAfterPull),
        )

        // 模拟安卓新增歌曲并推送：保留远端 "酷狗音乐" 标识，且不丢失远端本地文件与第三方插件条目
        val localAfterAdd = listOf(
            BackupSheet("favorite", "默认收藏", listOf(lxKugou, androidNewSong)),
        )
        val pushed = PlaylistBackupMapper.preparePushSheets(localAfterAdd, remoteAfterDesktopUpload)
        assertEquals(2, pushed.size)
        val favItems = pushed[0].musicList
        assertEquals(4, favItems.size)
        assertEquals("酷狗音乐", favItems[0].getValue("platform").jsonPrimitive.content)
        assertEquals("wy", favItems[1].getValue("platform").jsonPrimitive.content)
        assertEquals("本地", favItems[2].getValue("platform").jsonPrimitive.content)
        assertEquals("bilibili", favItems[3].getValue("platform").jsonPrimitive.content)
        assertEquals("desktop_local_only", pushed[1].id)

        // 模拟双向合并：kg 与 酷狗音乐 识别为同一首歌不重复，且远端异构条目完整保留
        val merged = PlaylistBackupMapper.mergeBackupSheets(localAfterAdd, remoteAfterDesktopUpload)
        val mergedFav = merged.first { it.id == "favorite" }.musicList
        assertEquals(4, mergedFav.size)
        assertEquals("酷狗音乐", mergedFav[0].getValue("platform").jsonPrimitive.content)
    }

    @Test
    fun conceptSongsStayOutOfBackupAndLxKugouNamespace() {
        val hash = "abcdef0123456789abcdef0123456789"
        val concept = MediaMetadata(
            id = "kgc_$hash",
            title = "概念版歌曲",
            artists = listOf(MediaMetadata.Artist(null, "歌手")),
            duration = 180,
            genre = null,
            source = "kg_concept",
            sourceId = hash,
            sourceData = """{"hash":"$hash"}""",
        )
        assertNull(PlaylistBackupMapper.songToBackupJson(concept.toDomainSong()))

        for (item in listOf(
            buildJsonObject {
                put("platform", "kg_concept")
                put("id", "kgc_$hash")
                put("title", "概念版歌曲")
            },
            buildJsonObject {
                put("platform", "酷狗概念版")
                put("id", "CONCEPT_1")
                put("title", "概念版歌曲")
            },
            buildJsonObject {
                put("platform", "kg")
                put("id", "kgc_$hash")
                put("title", "伪装成洛雪的酷狗歌曲")
            },
            buildJsonObject {
                put("platform", "kg")
                put("id", hash)
                put("hash", "kgc_$hash")
                put("title", "伪装哈希的酷狗歌曲")
            },
        )) {
            assertNull(PlaylistBackupMapper.jsonItemToMediaMetadata(item))
        }

        val lx = PlaylistBackupMapper.jsonItemToMediaMetadata(
            buildJsonObject {
                put("platform", "kg")
                put("id", hash)
                put("title", "正常洛雪酷狗歌曲")
            },
        )!!
        assertEquals("kg", lx.source)
        assertEquals(hash, lx.sourceId)
        assertFalse(lx.sourceData.orEmpty().contains("kg_concept"))
        assertFalse(lx.sourceData.orEmpty().contains("kgc_"))
    }

    @Test
    fun backupExportStripsInternalKeysAndImportIgnoresTopLevelCredentials() {
        val sourceData = """
            {
              "id":"kg_HASH_BACKUP","source":"kg","songmid":"HASH_BACKUP","hash":"HASH_BACKUP",
              "_backupPlatform":"酷狗音乐","_backupId":"HASH_BACKUP",
              "meta":{"songId":"HASH_BACKUP","albumName":"专辑"}
            }
        """.trimIndent()
        val metadata = MediaMetadata(
            id = "kg_HASH_BACKUP",
            title = "备份边界测试",
            artists = listOf(MediaMetadata.Artist(null, "歌手")),
            duration = 200,
            genre = null,
            source = "kg",
            sourceId = "HASH_BACKUP",
            sourceData = sourceData,
        )
        val exported = PlaylistBackupMapper.songToBackupJson(metadata.toDomainSong())!!
        assertEquals("酷狗音乐", exported.getValue("platform").jsonPrimitive.content)
        assertEquals("HASH_BACKUP", exported.getValue("id").jsonPrimitive.content)
        assertFalse(exported.toString().contains("_backup"))

        val imported = PlaylistBackupMapper.jsonItemToMediaMetadata(
            buildJsonObject {
                put("platform", "kg")
                put("id", "HASH_IMPORT")
                put("title", "导入边界测试")
                put("token", "TOP_LEVEL_TOKEN")
                put("cookie", "TOP_LEVEL_COOKIE")
                put("ekey", "TOP_LEVEL_EKEY")
                put("Authorization", "TOP_LEVEL_AUTH")
            },
        )!!
        assertEquals("kg", imported.source)
        assertEquals("HASH_IMPORT", imported.sourceId)
        for (secret in listOf("TOP_LEVEL_TOKEN", "TOP_LEVEL_COOKIE", "TOP_LEVEL_EKEY", "TOP_LEVEL_AUTH")) {
            assertFalse(imported.sourceData.orEmpty().contains(secret))
        }
    }

    private fun MediaMetadata.toDomainSong(): Song = Song(
        song = toSongEntity(),
        artists = artists.mapIndexed { index, artist ->
            ArtistEntity(id = "artist_$index", name = artist.name)
        },
    )
}

package com.dd3boh.outertune.source.kugou

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxMusicMeta
import com.dd3boh.outertune.source.lx.LxQuality
import com.dd3boh.outertune.source.lx.LxQualityInfo
import com.dd3boh.outertune.source.lx.toMediaMetadata
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.Locale

/** 仅供用户显式选择洛雪下载；不修改概念版播放条目，也不复用账号授权或取流地址。 */
internal object KugouLxDownloadAdapter {
    private val hashPattern = Regex("[a-f0-9]{32}")
    private const val INVALID_SONG = "歌曲缺少一致的酷狗标识，无法使用洛雪下载"

    fun isConceptSong(song: MediaMetadata): Boolean =
        !song.isLocal && song.source == KUGOU_CONCEPT_SOURCE && song.id.startsWith(KUGOU_CONCEPT_ID_PREFIX)

    fun downloadId(song: MediaMetadata): String? = runCatching { "kg_${readInfo(song).text("hash").lowercase(Locale.ROOT)}" }.getOrNull()

    fun toDownloadSong(song: MediaMetadata): MediaMetadata {
        val info = readInfo(song)
        val hash = info.text("hash").lowercase(Locale.ROOT)
        val hqHash = validHash(info.text("hash_320"))
        val flacHash = validHash(info.text("hash_flac"))
        val qualities = buildList {
            add(LxQuality("128k"))
            if (hqHash != null) add(LxQuality("320k"))
            if (flacHash != null) add(LxQuality("flac"))
        }
        // 重新构造白名单参数，不能把原始 sourceData 整包交给用户音源。
        val music = LxMusicInfo(
            id = "kg_$hash", songmid = hash, hash = hash, source = "kg",
            name = song.title, singer = song.artists.joinToString("、") { it.name },
            interval = song.duration.takeIf { it >= 0 }?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" },
            meta = LxMusicMeta(
                songId = hash, albumName = song.album?.title.orEmpty(),
                albumId = info.text("album_id").takeIf { it.matches(Regex("\\d+")) },
                picUrl = song.thumbnailUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
                qualitys = qualities, _qualitys = qualities.associate { it.type to LxQualityInfo() },
            ),
            raw = buildJsonObject {
                hqHash?.let { put("hash_320", it) }
                flacHash?.let { put("hash_flac", it) }
                info.text("album_audio_id").takeIf { it.matches(Regex("\\d+")) }?.let { put("album_audio_id", it) }
            },
        )
        return music.toMediaMetadata().copy(
            duration = song.duration,
            artists = song.artists.map { MediaMetadata.Artist(null, it.name) },
            trackNumber = song.trackNumber, discNumber = song.discNumber, year = song.year,
        )
    }

    private fun validHash(value: String): String? = value.lowercase(Locale.ROOT).takeIf(hashPattern::matches)

    private fun readInfo(song: MediaMetadata): JsonObject {
        if (!isConceptSong(song)) throw IOException(INVALID_SONG)
        val info = song.sourceData?.let { runCatching { kugouJson.parseToJsonElement(it) as? JsonObject }.getOrNull() }
            ?: throw IOException(INVALID_SONG)
        val hash = validHash(info.text("hash")) ?: throw IOException(INVALID_SONG)
        if (song.id != KUGOU_CONCEPT_ID_PREFIX + hash || song.sourceId?.lowercase(Locale.ROOT) != hash) {
            throw IOException(INVALID_SONG)
        }
        return info
    }
}

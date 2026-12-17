/*
 * Copyright (C) 2025 O﻿ute﻿rTu﻿ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.utils.scanners

import android.os.ParcelFileDescriptor
import android.util.Log
import com.dd3boh.outertune.constants.DEBUG_SAVE_OUTPUT
import com.dd3boh.outertune.constants.EXTRACTOR_DEBUG
import com.dd3boh.outertune.constants.SCANNER_DEBUG
import com.dd3boh.outertune.db.entities.AlbumEntity
import com.dd3boh.outertune.db.entities.ArtistEntity
import com.dd3boh.outertune.db.entities.FormatEntity
import com.dd3boh.outertune.db.entities.GenreEntity
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.models.SongTempData
import com.dd3boh.outertune.ui.utils.ARTIST_SEPARATORS
import com.dd3boh.outertune.ui.utils.ARTIST_NAME_SEPARATORS
import com.dd3boh.outertune.ui.utils.EXTRACTOR_TAG
import com.kyant.taglib.TagLib
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale


class TagLibScanner : MetadataScanner {

    /** 从本地音频文件内嵌标签直接解析出的完整元数据。 */
    internal data class EmbeddedLocalMetadata(
        val title: String? = null,
        val artistText: String? = null,
        val artists: List<String> = emptyList(),
        val album: String? = null,
        val genres: List<String> = emptyList(),
        val year: Int? = null,
        val date: LocalDateTime? = null,
        val trackNumber: Int? = null,
        val discNumber: Int? = null,
    ) {
        val hasAnyValue: Boolean
            get() = !title.isNullOrBlank() ||
                !artistText.isNullOrBlank() ||
                artists.isNotEmpty() ||
                !album.isNullOrBlank() ||
                genres.isNotEmpty() ||
                year != null ||
                date != null ||
                trackNumber != null ||
                discNumber != null
    }

    companion object {
        private const val UNKNOWN_TAG = "<unknown>"
        private val PRIMARY_ARTIST_KEYS = setOf("ARTIST")
        private val SECONDARY_ARTIST_KEYS = setOf("ARTISTS")
        private val FALLBACK_ARTIST_KEYS = setOf("ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST", "PERFORMER", "AUTHOR")
        private val ALL_ARTIST_KEYS = PRIMARY_ARTIST_KEYS + SECONDARY_ARTIST_KEYS + FALLBACK_ARTIST_KEYS
        private val DATE_KEYS = setOf("DATE", "YEAR", "ORIGINALDATE", "ORIGINALYEAR")
        private val TRACK_KEYS = setOf("TRACKNUMBER", "TRACK")
        private val DISC_KEYS = setOf("DISCNUMBER", "DISC")
        private val HANDLED_STANDARD_KEYS = ALL_ARTIST_KEYS + setOf("TITLE", "ALBUM", "GENRE") + DATE_KEYS + TRACK_KEYS + DISC_KEYS
        private val FULL_ISO_DATE_REGEX = Regex("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2}).*$")
        private val YEAR_PREFIX_REGEX = Regex("^(\\d{4})(?:\\D.*)?$")

        internal fun isUnknownTagValue(value: String?): Boolean =
            value.isNullOrBlank() || value.trim().equals(UNKNOWN_TAG, ignoreCase = true)

        /** 解析 "3" 或 "3/12" 这类轨道/碟片编号，返回正整数。 */
        internal fun parseLeadingPositiveInt(raw: String?): Int? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val numberPart = trimmed.substringBefore('/').trim()
            return numberPart.toIntOrNull()?.takeIf { it > 0 }
        }

        /** 解析标签中的日期与年份（支持 YYYY-MM-DD、YYYY/M/D、YYYY-MM、YYYY）。 */
        internal fun parseDateAndYear(raw: String?): Pair<LocalDateTime?, Int?> {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null to null
            FULL_ISO_DATE_REGEX.matchEntire(trimmed)?.let { match ->
                val y = match.groupValues[1].toIntOrNull()
                val m = match.groupValues[2].toIntOrNull()
                val d = match.groupValues[3].toIntOrNull()
                if (y != null && m != null && d != null) {
                    val parsed = runCatching { LocalDate.of(y, m, d).atStartOfDay() }.getOrNull()
                    if (parsed != null) return parsed to y
                }
            }
            val parsedYear = YEAR_PREFIX_REGEX.matchEntire(trimmed)
                ?.groupValues?.getOrNull(1)
                ?.toIntOrNull()
                ?.takeIf { it in 1000..9999 }
            return null to parsedYear
        }

        /**
         * 从音频内嵌标签中提取音乐人：优先 ARTIST，其次 ARTISTS，最后回退到 ALBUMARTIST/PERFORMER/AUTHOR。
         */
        internal fun extractEmbeddedArtists(propertyMap: Map<String, Array<String>>): List<String> {
            fun collect(keys: Set<String>): List<String> {
                val result = ArrayList<String>()
                val seen = HashSet<String>()
                propertyMap.forEach { (key, values) ->
                    if (key.uppercase(Locale.ROOT) !in keys) return@forEach
                    values.forEach { raw ->
                        LocalTagEncodingRepair.repair(raw).split(ARTIST_NAME_SEPARATORS).forEach { part ->
                            val trimmed = part.trim()
                            if (!isUnknownTagValue(trimmed)) {
                                val normalized = trimmed.lowercase(Locale.ROOT)
                                if (seen.add(normalized)) {
                                    result.add(trimmed)
                                }
                            }
                        }
                    }
                }
                return result
            }

            return collect(PRIMARY_ARTIST_KEYS).ifEmpty {
                collect(SECONDARY_ARTIST_KEYS).ifEmpty {
                    collect(FALLBACK_ARTIST_KEYS)
                }
            }
        }

        /** 提取当前优先级下的原始歌手文本；多个独立标签值使用 & 作为显示兜底。 */
        internal fun extractEmbeddedArtistText(propertyMap: Map<String, Array<String>>): String? {
            fun collect(keys: Set<String>): List<String> = propertyMap
                .filter { (key, _) -> key.uppercase(Locale.ROOT) in keys }
                .flatMap { (_, values) -> values.asList() }
                .map { LocalTagEncodingRepair.repair(it).trim() }
                .filterNot(::isUnknownTagValue)

            return (collect(PRIMARY_ARTIST_KEYS).ifEmpty {
                collect(SECONDARY_ARTIST_KEYS).ifEmpty {
                    collect(FALLBACK_ARTIST_KEYS)
                }
            }).joinToString(" & ").takeIf { it.isNotBlank() }
        }

        /** 从 TagLib 属性表一次性提取标题、音乐人、专辑、流派、日期/年份、轨道号与碟片号。 */
        internal fun extractEmbeddedMetadata(propertyMap: Map<String, Array<String>>): EmbeddedLocalMetadata {
            var title: String? = null
            var album: String? = null
            val genres = ArrayList<String>()
            val seenGenres = HashSet<String>()
            var date: LocalDateTime? = null
            var year: Int? = null
            var trackNumber: Int? = null
            var discNumber: Int? = null

            val artistText = extractEmbeddedArtistText(propertyMap)
            val artists = extractEmbeddedArtists(propertyMap)

            propertyMap.forEach { (key, values) ->
                val upperKey = key.uppercase(Locale.ROOT)
                values.forEach { raw ->
                    when (upperKey) {
                        "TITLE" -> {
                            if (title == null) {
                                val repaired = LocalTagEncodingRepair.repair(raw).trim()
                                if (!isUnknownTagValue(repaired)) {
                                    title = repaired
                                }
                            }
                        }

                        "ALBUM" -> {
                            if (album == null) {
                                val repaired = LocalTagEncodingRepair.repair(raw).trim()
                                if (!isUnknownTagValue(repaired)) {
                                    album = repaired
                                }
                            }
                        }

                        "GENRE" -> {
                            LocalTagEncodingRepair.repair(raw).split(ARTIST_SEPARATORS).forEach { genreVal ->
                                val trimmed = genreVal.trim()
                                if (!isUnknownTagValue(trimmed)) {
                                    val normalized = trimmed.lowercase(Locale.ROOT)
                                    if (seenGenres.add(normalized)) {
                                        genres.add(trimmed)
                                    }
                                }
                            }
                        }

                        in DATE_KEYS -> {
                            val (parsedDate, parsedYear) = parseDateAndYear(raw)
                            if (date == null && parsedDate != null) {
                                date = parsedDate
                            }
                            if (year == null && parsedYear != null) {
                                year = parsedYear
                            }
                        }

                        in TRACK_KEYS -> {
                            if (trackNumber == null) {
                                trackNumber = parseLeadingPositiveInt(raw)
                            }
                        }

                        in DISC_KEYS -> {
                            if (discNumber == null) {
                                discNumber = parseLeadingPositiveInt(raw)
                            }
                        }
                    }
                }
            }

            if (year == null && date != null) {
                year = date.year
            }

            return EmbeddedLocalMetadata(
                title = title,
                artistText = artistText,
                artists = artists,
                album = album,
                genres = genres,
                year = year,
                date = date,
                trackNumber = trackNumber,
                discNumber = discNumber,
            )
        }

        /** 快速读取本地音频文件内嵌标签中的全部元数据（不解析封面与音频流）。 */
        internal fun readEmbeddedMetadataFromFile(file: File): EmbeddedLocalMetadata {
            if (!file.isFile || !file.canRead()) return EmbeddedLocalMetadata()
            return runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    TagLib.getMetadata(fd = fd.dup().detachFd(), readPictures = false)
                        ?.propertyMap
                        ?.let(::extractEmbeddedMetadata)
                        ?: EmbeddedLocalMetadata()
                }
            }.getOrDefault(EmbeddedLocalMetadata())
        }

        /** 快速读取本地音频文件内嵌标签中的音乐人列表（不解析封面与音频流）。 */
        internal fun readEmbeddedArtistsFromFile(file: File): List<String> =
            readEmbeddedMetadataFromFile(file).artists
    }

    /**
     * Given a path to a file, extract necessary metadata.
     *
     * @param file Full file path
     */
    override suspend fun getAllMetadataFromFile(file: File): SongTempData {
        return readMetadata(file) { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }
    }

    internal fun readMetadata(file: File, open: () -> ParcelFileDescriptor): SongTempData {
        if (EXTRACTOR_DEBUG)
            Log.v(EXTRACTOR_TAG, "Starting Full Extractor session on: ${file.absolutePath}")

        open().use { fd ->
            val songId = SongEntity.generateSongId()
            var rawTitle: String? = null
            var localArtistText: String? = null
            var albumName: String? = null
            var trackNumber: Int? = null
            var discNumber: Int? = null
            var year: Int? = null
            var date: LocalDateTime? = null
            var codec: String
            var bitrate: Int
            var sampleRate: Int
            var channels: Int
            var rawDuration: Int
            var replayGain: Double? = null

            var extraData: String = "" // extra data field
            var allData = "" // for debugging

            var artistList = ArrayList<ArtistEntity>()
            var genresList = ArrayList<GenreEntity>()


            // Read audio properties
            val audioProperties = TagLib.getAudioProperties(fd.dup().detachFd())
                ?: throw IOException("无法读取音频属性")
            rawDuration = audioProperties.length
            channels = audioProperties.channels
            sampleRate = audioProperties.sampleRate
            bitrate = audioProperties.bitrate * 1000
            codec = audioProperties.codec


            // Read metadata
            val metadata = TagLib.getMetadata(fd = fd.dup().detachFd(), readPictures = false)

            /**
             * I have never seen such incomprehensible behaviour, and believe me, I have seen some
             * shit while developing this app.
             *
             * Why the everylovingfuck does this not work when you try to for each key????  but for
             * some assbackwards reason this mess works????? So much for trying to write optimized code
             */
            metadata?.propertyMap?.let { propertyMap ->
                val embedded = extractEmbeddedMetadata(propertyMap)
                rawTitle = embedded.title
                localArtistText = embedded.artistText
                albumName = embedded.album
                year = embedded.year
                date = embedded.date
                trackNumber = embedded.trackNumber
                discNumber = embedded.discNumber
                embedded.artists.forEach { artistVal ->
                    artistList.add(ArtistEntity(ArtistEntity.generateArtistId(), artistVal, isLocal = true))
                }
                embedded.genres.forEach { genreVal ->
                    genresList.add(GenreEntity(GenreEntity.generateGenreId(), genreVal, isLocal = true))
                }
                propertyMap.forEach { key, value ->
                    val upperKey = key.uppercase(Locale.ROOT)
                    value.forEach {
                        if (EXTRACTOR_DEBUG && DEBUG_SAVE_OUTPUT) {
                            allData += "\n$key: $it"
                        }
                        if (upperKey !in HANDLED_STANDARD_KEYS) {
                            extraData += "$key: $it\n"
                        }
                    }
                }
            }

            if (EXTRACTOR_DEBUG && DEBUG_SAVE_OUTPUT) {
                Log.v(EXTRACTOR_TAG,"Full output for: ${file.absolutePath} \n $allData")
            }


            /**
             * These vars need a bit more parsing
             */

            val timeNow = LocalDateTime.now()

            val title: String = if (rawTitle != null && rawTitle.isBlank() == false) { // songs with no title tag
                rawTitle.trim()
            } else {
                file.absolutePath.substringAfterLast('/').substringBeforeLast('.')
            }

            val duration: Long = (rawDuration / 1000).toLong()

            // should never be invalid if scanner even gets here fine...
            val dateModified = LocalDateTime.ofInstant(Instant.ofEpochMilli(file.lastModified()), ZoneOffset.UTC)
            val albumId = if (albumName != null) AlbumEntity.generateAlbumId() else null

            /**
             * Parse the more complicated structures
             */

            // parse album
            val albumEntity = if (albumName != null && albumId != null) AlbumEntity(
                id = albumId,
                title = albumName,
                thumbnailUrl = file.absolutePath,
                songCount = 1,
                duration = duration.toInt(),
                isLocal = true
            ) else null


            // deduplicate
            artistList = artistList.filterNot { it.name == "" }.distinctBy { it.name.lowercase() } as ArrayList<ArtistEntity>
            genresList = genresList.filterNot { it.title == "" }.distinctBy { it.title.lowercase() } as ArrayList<GenreEntity>

            return SongTempData(
                Song(
                    song = SongEntity(
                        id = songId,
                        title = title,
                        duration = duration.toInt(), // we use seconds for duration
                        thumbnailUrl = file.absolutePath,
                        trackNumber = trackNumber,
                        discNumber = discNumber,
                        albumId = albumId,
                        albumName = albumName,
                        year = year,
                        date = date,
                        dateModified = dateModified,
                        localArtistText = localArtistText,
                        isLocal = true,
                        inLibrary = timeNow,
                        localPath = file.absolutePath
                    ),
                    artists = artistList,
                    // album not working
                    album = albumEntity,
                    genre = genresList
                ),
                FormatEntity(
                    id = songId,
                    itag = -1,
                    mimeType = "audio/${file.extension}",
                    codecs = codec,
                    bitrate = bitrate,
                    sampleRate = sampleRate,
                    contentLength = fd.statSize,
                    extraComment = if (!extraData.isBlank()) extraData else null,
                )
            )
        }
    }
}

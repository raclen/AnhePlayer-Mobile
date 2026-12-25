package com.dd3boh.outertune.models

import androidx.compose.runtime.Immutable
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.utils.LocalArtworkHelper
import com.dd3boh.outertune.utils.LocalArtworkPath
import com.dd3boh.outertune.utils.LocalArtworkVersions
import java.io.File
import java.io.Serializable
import java.time.LocalDateTime
import java.time.ZoneOffset

@Immutable
data class MediaMetadata(
    val id: String,
    val title: String,
    val artists: List<Artist>,
    val duration: Int,
    val thumbnailUrl: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val album: Album? = null,
    val genre: List<Genre>?,
    val year: Int? = null,
    private val date: LocalDateTime? = null, // ID3 tag property
    private val dateModified: LocalDateTime? = null, // file property
    val inLibrary: LocalDateTime? = null, // doubles as "date added"
    val setVideoId: String? = null,
    val source: String? = null,
    val sourceId: String? = null,
    val sourceData: String? = null,
    val isLocal: Boolean = false,
    val localPath: String? = null,
    val localArtistText: String? = null,
    val liked: Boolean = false,
    val composeUidWorkaround: Double = Math.random(), // compose will crash without this hax

    var shuffleIndex: Int = -1
) : Serializable {
    data class Artist(
        val id: String?,
        val name: String,
        val isLocal: Boolean = false,
    ) : Serializable

    data class Album(
        val id: String,
        val title: String,
        val isLocal: Boolean = false,
    ) : Serializable

    data class Genre(
        val id: String?,
        val title: String,
        val isLocal: Boolean = false,
    ) : Serializable

    fun toSongEntity() = SongEntity(
        id = id,
        title = title,
        duration = duration,
        thumbnailUrl = thumbnailUrl,
        trackNumber = trackNumber,
        discNumber = discNumber,
        albumId = album?.id,
        albumName = album?.title,
        year = year,
        date = date,
        dateModified = dateModified,
        liked = liked,
        source = source,
        sourceId = sourceId,
        sourceData = sourceData,
        isLocal = isLocal,
        inLibrary = if (isLocal) LocalDateTime.now() else null,
        localPath = localPath,
        localArtistText = localArtistText,
    )

    /**
     * Returns a full date string. If no full date is present, returns the year.
     * This is the song's tag's date/year, NOT dateModified.
     */
    fun getDateString(): String? {
        return date?.toLocalDate()?.toString()
            ?: if (year != null) {
                return year.toString()
            } else {
                return null
            }
    }

    /**
     * Returns a full date modified string
     */
    fun getDateModifiedString(): String? {
        return dateModified?.toLocalDate()?.toString()
    }

    /**
     * Get the value of the date released in Epoch Seconds
     */
    fun getDateLong(): Long? = date?.toEpochSecond(ZoneOffset.UTC)

    /**
     * Get the value of the date modified in Epoch Seconds
     */
    fun getDateModifiedLong(): Long? = dateModified?.toEpochSecond(ZoneOffset.UTC)

    fun getThumbnailModel(sizeX: Int = -1, sizeY: Int = -1): Any? {
        val localSavedCover = thumbnailUrl?.takeIf {
            LocalArtworkHelper.isImagePath(it) && File(it).isFile
        }
        if (localSavedCover != null) {
            return LocalArtworkPath(localSavedCover, sizeX, sizeY, LocalArtworkVersions.versionOf(localSavedCover))
        }
        val remoteCover = thumbnailUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        if (remoteCover != null) return remoteCover
        return if (isLocal || localPath != null) {
            val target = localPath ?: thumbnailUrl
            LocalArtworkPath(target, sizeX, sizeY, LocalArtworkVersions.versionOf(target))
        } else {
            thumbnailUrl
        }
    }
}

fun Song.toMediaMetadata() = MediaMetadata(
    id = song.id,
    title = song.title,
    artists = artists.map {
        MediaMetadata.Artist(
            id = it.id,
            name = it.name,
            isLocal = it.isLocal
        )
    },
    duration = song.duration,
    thumbnailUrl = song.thumbnailUrl,
    trackNumber = song.trackNumber,
    discNumber = song.discNumber,
    album = album?.let {
        MediaMetadata.Album(
            id = it.id,
            title = it.title,
            isLocal = it.isLocal
        )
    } ?: song.albumId?.let { albumId ->
        MediaMetadata.Album(
            id = albumId,
            title = song.albumName.orEmpty(),
            // no possible local albums somehow
        )
    },
    genre = genre?.map {
        MediaMetadata.Genre(
            id = it.id,
            title = it.title,
            isLocal = it.isLocal
        )
    },
    year = song.year,
    date = song.date,
    dateModified = song.dateModified,
    inLibrary = song.inLibrary,
    liked = song.liked,
    source = song.source,
    sourceId = song.sourceId,
    sourceData = song.sourceData,
    isLocal = song.isLocal,
    localPath = song.localPath,
    localArtistText = song.localArtistText,
)

/** 本地歌曲优先显示文件标签原文，保留标签实际使用的连接符。 */
fun MediaMetadata.artistDisplayText(separator: String = ", "): String =
    if (isLocal && !localArtistText.isNullOrBlank()) {
        localArtistText.trim()
    } else {
        artists.joinToString(separator) { it.name }
    }

fun Song.artistDisplayText(separator: String = ", "): String =
    if (song.isLocal && !song.localArtistText.isNullOrBlank()) {
        song.localArtistText.trim()
    } else {
        artists.joinToString(separator) { it.name }
    }

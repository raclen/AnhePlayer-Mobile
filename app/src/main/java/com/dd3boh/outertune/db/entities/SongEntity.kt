package com.dd3boh.outertune.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.dd3boh.outertune.utils.LocalArtworkHelper
import com.dd3boh.outertune.utils.LocalArtworkPath
import com.dd3boh.outertune.utils.LocalArtworkVersions
import java.io.File
import org.apache.commons.lang3.RandomStringUtils
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneOffset

@Immutable
@Entity(
    tableName = "song",
    indices = [
        Index(
            value = ["albumId"]
        )
    ]
)
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
    val duration: Int = -1, // in seconds TODO: in milliseconds
    val thumbnailUrl: String? = null,
    val inLibrary: LocalDateTime? = null, // doubles as "date added"
    @ColumnInfo(name = "isLocal", defaultValue = false.toString())
    val isLocal: Boolean = false,
    @ColumnInfo(index = true)
    val localPath: String?,
    /** 本地文件标签中的原始歌手文本，用于保留「A & B」等连接符。 */
    val localArtistText: String? = null,
    val dateDownload: LocalDateTime? = null, // doubles as "isDownloaded" for new downloader system
    val liked: Boolean = false,
    val likedDate: LocalDateTime? = null,
    val source: String? = null,
    val sourceId: String? = null,
    val sourceData: String? = null,

    // misc non-critical tags
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val albumId: String? = null,
    val albumName: String? = null,
//    val albumArtist // if anyone wants to implement album artists in a sane way, pull requests are welcome.
    val year: Int? = null,
    val date: LocalDateTime? = null, // ID3 tag property
    val dateModified: LocalDateTime? = null, // file property
) {

    fun localToggleLike() = copy(
        liked = !liked,
        likedDate = if (!liked) LocalDateTime.now() else null,
    )

    fun toggleLike() = copy(
        liked = !liked,
        likedDate = if (!liked) LocalDateTime.now() else null,
        inLibrary = if (!liked) inLibrary ?: LocalDateTime.now() else inLibrary
    )

    fun toggleLibrary() = copy(
        inLibrary = if (inLibrary == null) LocalDateTime.now() else null,
        liked = if (inLibrary == null) liked else false,
        likedDate = if (inLibrary == null) likedDate else null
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
     * Get the value of the date released in Epoch Seconds
     */
    fun getDateLong(): Long? {
        return date?.toEpochSecond(ZoneOffset.UTC)
            ?: if (year != null) {
                LocalDateTime.of(year, Month.JANUARY, 1, 0, 0).toEpochSecond(ZoneOffset.UTC)
            } else {
                null
            }
    }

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

    companion object {
        fun generateSongId() = "LS" + RandomStringUtils.insecure().next(8, true, false)
    }
}

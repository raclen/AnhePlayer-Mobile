package com.dd3boh.outertune.extensions

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.models.artistDisplayText
import com.dd3boh.outertune.source.SourceCapabilities
import java.util.concurrent.atomic.AtomicLong

private val nextPlaybackLocator = AtomicLong()

// 仅给原生加载一个独立定位符；队列、下载和磁盘缓存仍使用原有歌曲 ID。
internal fun playbackLocatorUri(mediaId: String, source: String?): Uri =
    if (SourceCapabilities.isLx(source) || SourceCapabilities.isConcept(source) ||
        SourceCapabilities.isSubsonic(source) || SourceCapabilities.isSubsonicMediaId(mediaId)
    ) {
        Uri.Builder().path(mediaId).fragment("play-${nextPlaybackLocator.incrementAndGet()}").build()
    } else mediaId.toUri()

/** 诊断只输出生成的临时编号，不读取曲目 ID 或请求地址。 */
internal fun Uri?.playbackTraceNumber(): Long? = this?.takeIf { it.scheme == null }
    ?.fragment?.takeIf { it.startsWith("play-") }?.removePrefix("play-")?.toLongOrNull()

val MediaItem.metadata: MediaMetadata?
    get() = localConfiguration?.tag as? MediaMetadata

fun Song.toMediaItem() = MediaItem.Builder()
    .setMediaId(song.id)
    .setUri(playbackLocatorUri(song.id, song.source))
    .setCustomCacheKey(song.id)
    .setTag(toMediaMetadata())
    .setMediaMetadata(
        androidx.media3.common.MediaMetadata.Builder()
            .setTitle(song.title)
            .setSubtitle(artistDisplayText())
            .setArtist(artistDisplayText())
            .setArtworkUri((song.localPath ?: song.thumbnailUrl)?.toUri())
            .setAlbumTitle(song.albumName)
            .setMediaType(MEDIA_TYPE_MUSIC)
            .build()
    )
    .build()

fun MediaMetadata.toMediaItem() = MediaItem.Builder()
    .setMediaId(id)
    .setUri(playbackLocatorUri(id, source))
    .setCustomCacheKey(id)
    .setTag(this)
    .setMediaMetadata(
        androidx.media3.common.MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(artistDisplayText())
            .setArtist(artistDisplayText())
            .setArtworkUri((localPath ?: thumbnailUrl)?.toUri())
            .setAlbumTitle(album?.title)
            .setMediaType(MEDIA_TYPE_MUSIC)
            .build()
    )
    .build()

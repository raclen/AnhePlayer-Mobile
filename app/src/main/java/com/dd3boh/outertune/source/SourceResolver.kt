package com.dd3boh.outertune.source

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.kugou.KugouConcept
import com.dd3boh.outertune.source.lx.LxMetadataClient
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.source.lx.LxSourceItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

object SourceResolver {
    private const val PLAYBACK_RESOLVE_TIMEOUT_MS = 10_000L

    suspend fun resolve(song: MediaMetadata): String = resolve(song, null)

    internal suspend fun resolve(song: MediaMetadata, sourceItem: LxSourceItem?): String = when {
        SourceCapabilities.isConcept(song.source) -> KugouConcept.resolveStream(song).urls.first()
        SourceCapabilities.isLx(song.source) -> resolveLxForPlayback(song, sourceItem)
        else -> error("歌曲没有可用的在线来源")
    }

    private suspend fun resolveLxForPlayback(song: MediaMetadata, sourceItem: LxSourceItem?): String {
        val url = try {
            withTimeoutOrNull(PLAYBACK_RESOLVE_TIMEOUT_MS) {
                if (sourceItem == null) LxSourceRuntime.resolve(song) else LxSourceRuntime.resolveForSource(song, sourceItem)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            throw PlaybackUrlResolutionException(timedOut = false)
        } ?: throw PlaybackUrlResolutionException(timedOut = true)
        // 只验证协议和主机，实际使用原地址（包括签名参数）。
        if ((!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) ||
            url.toHttpUrlOrNull() == null
        ) throw PlaybackUrlResolutionException(timedOut = false)
        return url
    }

    suspend fun resolveLyric(song: MediaMetadata): String? = when {
        SourceCapabilities.isConcept(song.source) -> KugouConcept.resolveLyrics(song)
        SourceCapabilities.isLx(song.source) ->
            LxSourceRuntime.resolveLyric(song) ?: LxMetadataClient.fetchLyrics(song)
        else -> null
    }
}

internal class PlaybackUrlResolutionException(val timedOut: Boolean) : IOException()

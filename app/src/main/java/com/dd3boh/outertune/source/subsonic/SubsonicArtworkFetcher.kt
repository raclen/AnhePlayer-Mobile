package com.dd3boh.outertune.source.subsonic

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.CancellationException
import okio.Buffer
import java.io.IOException

internal class SubsonicArtworkFetcher(
    private val artwork: SubsonicArtwork,
    private val options: Options,
) : Fetcher {
    override suspend fun fetch(): SourceFetchResult {
        val account = SubsonicServerStore.get(options.context).getServer(artwork.serverId)
            ?: throw IOException("音乐服务器配置不存在")
        val bytes = try {
            SubsonicClient(account).coverArtBytes(artwork.coverId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            throw IOException("音乐服务器封面加载失败")
        }
        return SourceFetchResult(
            source = ImageSource(Buffer().write(bytes), options.fileSystem),
            mimeType = null,
            dataSource = DataSource.NETWORK,
        )
    }

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            SubsonicArtwork.parse(data.toString())?.let { SubsonicArtworkFetcher(it, options) }
    }
}

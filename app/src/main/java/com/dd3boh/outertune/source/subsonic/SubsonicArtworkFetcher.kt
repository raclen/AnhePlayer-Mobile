package com.dd3boh.outertune.source.subsonic

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Dimension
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
        val sizePx = resolveCoverArtSizePx(
            widthPx = (options.size.width as? Dimension.Pixels)?.px,
            heightPx = (options.size.height as? Dimension.Pixels)?.px,
        )
        val bytes = try {
            SubsonicClient(account).coverArtBytes(artwork.coverId, sizePx)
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

    companion object {
        private const val SMALL_COVER_SIZE_PX = 300
        private const val MEDIUM_COVER_SIZE_PX = 600
        private const val LARGE_COVER_SIZE_PX = 1000

        /**
         * 将目标像素归档到固定缩略图尺寸，避免列表加载数 MB 原图占满带宽并提高服务端缩略图缓存命中率。
         */
        internal fun resolveCoverArtSizePx(widthPx: Int?, heightPx: Int?): Int {
            val requested = maxOf(widthPx ?: 0, heightPx ?: 0)
            return when {
                requested <= 0 -> MEDIUM_COVER_SIZE_PX
                requested <= SMALL_COVER_SIZE_PX -> SMALL_COVER_SIZE_PX
                requested <= MEDIUM_COVER_SIZE_PX -> MEDIUM_COVER_SIZE_PX
                else -> LARGE_COVER_SIZE_PX
            }
        }
    }
}

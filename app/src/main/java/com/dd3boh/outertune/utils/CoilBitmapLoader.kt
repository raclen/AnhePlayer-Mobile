/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 O⁠ute⁠rTu⁠ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.imageLoader
import coil3.key.Keyer
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.allowHardware
import coil3.toBitmap
import com.dd3boh.outertune.R
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.guava.future
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import javax.inject.Inject

class CoilBitmapLoader @Inject constructor(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(coilCoroutine),
    private val data: LocalArtworkPath = LocalArtworkPath(null),
) : Fetcher, BitmapLoader {

    override fun supportsMimeType(mimeType: String): Boolean {
        return mimeType.startsWith("image/")
    }

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        scope.future {
            BitmapFactory.decodeByteArray(data, 0, data.size) ?: defaultCover(context)
        }

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? =
        super<BitmapLoader>.loadBitmapFromMetadata(metadata)
            ?: if (metadata.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC) {
                // 同步返回默认封面，配合 CacheBitmapLoader 避免蓝牙歌词切行时重复触发异步元数据刷新。
                Futures.immediateFuture(defaultCover(context))
            } else {
                null
            }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        scope.future {
            try {
                // local images (包含 /storage/... 音频与 /data/... 应用私有离线封面)
                val localFilePath = uri.path?.takeIf {
                    (uri.scheme == null || uri.scheme == "file") && it.startsWith("/")
                }
                val result = if (localFilePath != null) {
                    context.imageLoader.execute(
                        ImageRequest.Builder(context)
                            .data(LocalArtworkPath(localFilePath, version = LocalArtworkVersions.versionOf(localFilePath)))
                            .allowHardware(false)
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .build()
                    )
                } else {
                    context.imageLoader.execute(
                        ImageRequest.Builder(context)
                            .data(uri)
                            .allowHardware(false)
                            .build()
                    )
                }
                if (result is ErrorResult) {
                    reportException(ExecutionException(result.throwable))
                    return@future defaultCover(context)
                }

                result.image!!.toBitmap()
            } catch (e: Exception) {
                reportException(ExecutionException(e))
                return@future defaultCover(context)
            }
        }

    override suspend fun fetch(): FetchResult? {
        return try {
            val path = data.path
            if (path?.startsWith("/") == true) {
                var image = if (LocalArtworkHelper.isImagePath(path)) {
                    runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                } else {
                    val embedded = LocalArtworkHelper.readEmbeddedPictureBytes(path)
                        ?.let { art -> runCatching { BitmapFactory.decodeByteArray(art, 0, art.size) }.getOrNull() }
                    embedded
                        ?: LocalArtworkHelper.findSidecarCoverFile(path)
                            ?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }
                        ?: OfflineMediaAssetStore.findCoverFileByPath(context, path)
                            ?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }
                }

                if (image != null && data.x + data.y > 0) {
                    var realX = data.x
                    var realY = data.y

                    // scale maintaining aspect ratio
                    if (image.width != image.height) {
                        val frameW = data.x
                        val frameH = data.y
                        val imgW = image.width
                        val imgH = image.height

                        val scaleX = frameW.toFloat() / imgW
                        val scaleY = frameH.toFloat() / imgH
                        val scale = minOf(scaleX, scaleY)

                        realX = (imgW * scale).toInt()
                        realY = (imgH * scale).toInt()
                    }

                    image = image.scale(realX, realY)
                }

                ImageFetchResult(
                    image = (image ?: defaultCover(context)).asImage(),
                    isSampled = false,
                    dataSource = DataSource.DISK
                )
            } else {
                null
            }
        } catch (e: Exception) {
            reportException(e)
            ImageFetchResult(
                image = defaultCover(context).asImage(),
                isSampled = false,
                dataSource = DataSource.MEMORY
            )
        }
    }

    companion object {
        private fun defaultCover(context: Context): Bitmap =
            (ContextCompat.getDrawable(context, R.drawable.default_album_cover) as BitmapDrawable).bitmap
    }

    class Factory(
        private val context: Context,
    ) : Fetcher.Factory<LocalArtworkPath> {
        override fun create(data: LocalArtworkPath, options: Options, imageLoader: ImageLoader): Fetcher? {
            return CoilBitmapLoader(context, data = data)
        }
    }
}

class LocalArtworkPathKeyer : Keyer<LocalArtworkPath> {
    override fun key(
        data: LocalArtworkPath,
        options: Options
    ): String? {
        val path = data.path ?: return null
        val version = maxOf(data.version, LocalArtworkVersions.versionOf(path))
        return if (version > 0L) "$path;${data.x};${data.y};$version" else "$path;${data.x};${data.y}"
    }

}

data class LocalArtworkPath(
    val path: String?,
    val x: Int = -1,
    val y: Int = -1,
    val version: Long = 0L,
)

/**
 * 本地封面版本号注册表：
 * - 非 Compose 路径（Fetcher / Keyer / Notification）读取 [versions] 即可即时拿到最新版本号；
 * - Compose 组件通过 [observeVersion] / [rememberResolvedModel] 订阅版本变化，
 *   当标签编辑或封面菜单改写文件后，无需清空全局图片缓存即可精准触发列表与播放页重新加载。
 */
object LocalArtworkVersions {
    private val versions = ConcurrentHashMap<String, Long>()
    private val snapshotVersions = mutableStateMapOf<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun versionOf(path: String?): Long {
        if (path.isNullOrBlank()) return 0L
        return versions[path] ?: 0L
    }

    @Composable
    fun observeVersion(path: String?): Long {
        if (path.isNullOrBlank() || !path.startsWith("/")) return 0L
        return snapshotVersions[path] ?: versions[path] ?: 0L
    }

    @Composable
    fun rememberResolvedModel(model: Any?): Any? {
        if (model !is LocalArtworkPath) return model
        val path = model.path ?: return model
        val currentVersion = observeVersion(path)
        return if (currentVersion > model.version) model.copy(version = currentVersion) else model
    }

    fun bump(context: Context? = null, vararg paths: String?) {
        val targets = paths
            .asSequence()
            .filterNotNull()
            .map(String::trim)
            .filter { it.isNotEmpty() && it.startsWith("/") }
            .distinct()
            .toList()
        if (targets.isEmpty()) return

        val updated = HashMap<String, Long>(targets.size)
        for (path in targets) {
            val next = versions.compute(path) { _, current -> (current ?: 0L) + 1L } ?: 1L
            updated[path] = next
        }

        // 仅清理受影响路径对应的内存缓存条目，避免误伤其他歌曲封面导致列表闪烁。
        context?.imageLoader?.memoryCache?.let { cache ->
            val prefixes = targets.map { "$it;" }
            val keysToRemove = cache.keys.toList().filter { key ->
                val raw = key.key
                raw in updated || prefixes.any { raw.startsWith(it) }
            }
            keysToRemove.forEach { cache.remove(it) }
        }

        val syncSnapshot = {
            for (path in targets) {
                snapshotVersions[path] = versions[path] ?: updated[path] ?: 1L
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            syncSnapshot()
        } else {
            mainHandler.post(syncSnapshot)
        }
    }
}

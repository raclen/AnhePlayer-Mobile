package com.dd3boh.outertune.playback.wma

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener

/** 兼容 WAV 不进入在线播放缓存，租约与 Media3 实际 open/close 同寿命。 */
internal class WmaPlaybackDataSource(
    private val normal: DataSource,
    private val cache: WmaPlaybackCache,
) : DataSource {
    private val local = FileDataSource()
    private var active: DataSource? = null
    private var lease: WmaPlaybackCache.Lease? = null

    override fun addTransferListener(listener: TransferListener) {
        normal.addTransferListener(listener)
        local.addTransferListener(listener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val input = dataSpec.customData as? WmaInput
        if (input == null) {
            active = normal
            return normal.open(dataSpec)
        }
        val acquired = cache.acquire(input) { Thread.currentThread().isInterrupted }
        lease = acquired
        active = local
        return try {
            local.open(dataSpec.buildUpon().setUri(acquired.file.toUri()).setCustomData(null).build())
        } catch (error: Exception) {
            runCatching { close() }
            throw error
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        checkNotNull(active).read(buffer, offset, length)

    override fun getUri(): Uri? = active?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders.orEmpty()

    override fun close() {
        try {
            active?.close()
        } finally {
            active = null
            lease?.close()
            lease = null
        }
    }
}

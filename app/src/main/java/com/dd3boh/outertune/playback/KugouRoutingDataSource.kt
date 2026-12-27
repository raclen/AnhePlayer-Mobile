package com.dd3boh.outertune.playback

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_ID_PREFIX

/** 让概念版和音乐服务器直连独立于通用的在线播放缓存。 */
internal class KugouRoutingDataSource(
    private val cached: DataSource,
    private val online: DataSource,
    private val server: DataSource,
) : DataSource {
    private var active: DataSource? = null
    private var serverLocator: Uri? = null
    override fun addTransferListener(transferListener: TransferListener) {
        cached.addTransferListener(transferListener)
        online.addTransferListener(transferListener)
        server.addTransferListener(transferListener)
    }
    override fun open(dataSpec: DataSpec): Long {
        serverLocator = (dataSpec.customData as? ServerDirectPlayback)?.locator
        val selected = when {
            serverLocator != null -> server
            bypassesPlaybackCache(dataSpec.key, dataSpec.customData) -> online
            else -> cached
        }
        active = selected
        return selected.open(dataSpec)
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(active).read(buffer, offset, length)
    override fun getUri(): Uri? = serverLocator ?: active?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders.orEmpty()
    override fun close() {
        try { active?.close() } finally {
            active = null
            serverLocator = null
        }
    }
}

/** 服务器认证流绕过共享缓存；已下载的同一首歌不使用该标记。 */
internal data class ServerDirectPlayback(val locator: Uri)
internal object ServerOfflinePlayback
/** 本地音频与普通已下载副本绕过共享在线播放缓存，避免读写旧在线分片导致拼接错位。 */
internal object OfflineLocalPlayback

internal fun bypassesPlaybackCache(mediaId: String?, customData: Any?): Boolean =
    customData === ServerOfflinePlayback ||
        customData === OfflineLocalPlayback ||
        usesOnlineOnlyDataSource(mediaId, customData)

internal fun usesOnlineOnlyDataSource(mediaId: String?, customData: Any?): Boolean =
    mediaId?.startsWith(KUGOU_CONCEPT_ID_PREFIX) == true || customData === EphemeralOnlinePlayback

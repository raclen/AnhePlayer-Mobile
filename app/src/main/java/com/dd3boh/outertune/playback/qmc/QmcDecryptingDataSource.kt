package com.dd3boh.outertune.playback.qmc

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.dd3boh.outertune.playback.downloadManager.AudioFormatDetector

/**
 * Media3 流式 QMC 解密数据源：
 * - 位于 CacheDataSource.upstreamDataSourceFactory 与 onlineFactory 之上；
 * - 仅从 [keyStore] 进程内存读取解密器，对在线流边读边按绝对字节偏移原地解密；
 * - 写入 playerCache 的始终是解密后的明文音频，因此 App 重启、内存密钥清空后，已缓存歌曲依然可直接播放；
 * - 支持任意偏移 Seek 与 HTTP Range 分片读取；对非 QMC / 本地文件零开销透传。
 */
@UnstableApi
class QmcDecryptingDataSource(
    private val upstream: DataSource,
    private val keyStore: QmcMemoryKeyStore = QmcMemoryKeyStore.default,
    private val urlExtractor: (DataSpec) -> String? = { it.uri.toString() },
) : DataSource {

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val keyStore: QmcMemoryKeyStore = QmcMemoryKeyStore.default,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            QmcDecryptingDataSource(upstreamFactory.createDataSource(), keyStore)
    }

    private var activeCipher: QmcStreamCipher? = null
    private var currentPosition: Long = 0L
    private var headerVerified: Boolean = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        activeCipher = null
        currentPosition = dataSpec.position
        headerVerified = dataSpec.position != 0L

        val urlString = urlExtractor(dataSpec)?.trim()
        if (urlString != null &&
            (urlString.startsWith("http://", ignoreCase = true) || urlString.startsWith("https://", ignoreCase = true))
        ) {
            val registeredCipher = keyStore.findCipher(urlString)
            activeCipher = when {
                registeredCipher != null -> registeredCipher
                QmcFormatDetector.isQmcV1Path(urlString) -> QmcCipherFactory.staticCipher()
                QmcFormatDetector.isQmcV2Path(urlString) -> {
                    throw QmcMissingKeyException("缺少 QMC 内存解密密钥，无法播放加密流")
                }
                else -> null
            }
        }

        return try {
            upstream.open(dataSpec)
        } catch (error: Throwable) {
            activeCipher = null
            throw error
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val bytesRead = upstream.read(buffer, offset, length)
        if (bytesRead <= 0 || bytesRead == C.RESULT_END_OF_INPUT) return bytesRead

        val cipher = activeCipher ?: run {
            currentPosition += bytesRead
            return bytesRead
        }

        if (!headerVerified && currentPosition == 0L && bytesRead >= HEADER_PROBE_MIN_BYTES) {
            val probeLen = minOf(bytesRead, HEADER_PROBE_MAX_BYTES)
            val rawProbe = buffer.copyOfRange(offset, offset + probeLen)
            val decryptedProbe = rawProbe.copyOf()
            cipher.decrypt(decryptedProbe, 0, decryptedProbe.size, 0L)

            val decryptedLooksAudio = AudioFormatDetector.hasAudioMagic(decryptedProbe)
            val rawLooksAudio = AudioFormatDetector.hasAudioMagic(rawProbe)
            if (!decryptedLooksAudio && rawLooksAudio) {
                // 上游返回的是明文音频但携带了多余 ekey，自动旁路避免二次异或破坏明文。
                activeCipher = null
                headerVerified = true
                currentPosition += bytesRead
                return bytesRead
            }
            if (!decryptedLooksAudio) {
                throw QmcKeyException("QMC 音频流头校验失败，已拦截异常密文写入缓存")
            }
            headerVerified = true
        }

        cipher.decrypt(buffer, offset, bytesRead, currentPosition)
        currentPosition += bytesRead
        return bytesRead
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        activeCipher = null
        currentPosition = 0L
        headerVerified = false
        upstream.close()
    }

    companion object {
        private const val HEADER_PROBE_MIN_BYTES = 12
        private const val HEADER_PROBE_MAX_BYTES = 16
    }
}

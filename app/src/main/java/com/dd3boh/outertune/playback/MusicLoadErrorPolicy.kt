package com.dd3boh.outertune.playback

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import com.dd3boh.outertune.source.PlaybackUrlResolutionException
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.wma.WmaException

/** 只拦截明确的普通洛雪取流失败；不要让底层重复耗尽取流预算或反复访问已失效的地址。 */
internal class MusicLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorInfo): Long {
        val error = loadErrorInfo.exception
        if (error is WmaException || error is PlaybackUrlResolutionException || error is InvalidResponseCodeException &&
            isRecoverableLxHttpFailure(error.responseCode, error.dataSpec.key)
        ) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}

internal fun isExpiredLxLink(status: Int, mediaId: String?): Boolean =
    (status == 401 || status == 403 || status == 404 || status == 410) &&
        SourceCapabilities.isLx(mediaId?.substringBefore('_', ""))

/** 服务端限流和错误也交给有界恢复，避免先在同一个地址反复加载。 */
internal fun isRecoverableLxHttpFailure(status: Int, mediaId: String?): Boolean =
    SourceCapabilities.isLx(mediaId?.substringBefore('_', "")) &&
        (isExpiredLxLink(status, mediaId) || status == 429 || status in 500..599)

/** 输出设备、系统音频轨道和 DRM 错误不应靠换平台掩盖。 */
internal fun isPlaybackSourceFailure(errorCode: Int): Boolean = errorCode == 1003 || errorCode in 2000..4999

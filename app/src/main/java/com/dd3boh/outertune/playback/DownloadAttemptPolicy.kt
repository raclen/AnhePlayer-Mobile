package com.dd3boh.outertune.playback

import com.dd3boh.outertune.constants.DEFAULT_DOWNLOAD_QUALITY
import com.dd3boh.outertune.playback.downloadManager.DownloadHttpException
import com.dd3boh.outertune.playback.downloadManager.DownloadInvalidContentException
import com.dd3boh.outertune.playback.downloadManager.DownloadStorageException
import com.dd3boh.outertune.playback.qmc.QmcKeyException
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.lx.LxTrialAudioException
import kotlinx.coroutines.TimeoutCancellationException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

private val downloadQualityHighToLow = listOf("flac24bit", "flac", "320k", "128k")
private val expiredDownloadLinkStatuses = setOf(401, 403, 410)

/** 与桌面端默认策略一致：优先指定档、逐级降档，最后才试更高档。null 表示未声明。 */
internal fun automaticDownloadQualities(declared: List<String>?, preference: String?): List<String> {
    val preferred = canonicalDownloadQuality(preference) ?: DEFAULT_DOWNLOAD_QUALITY
    val index = downloadQualityHighToLow.indexOf(preferred)
    val order = downloadQualityHighToLow.drop(index) + downloadQualityHighToLow.take(index).asReversed()
    return if (declared == null) order else order.filter { it in declared }
}

internal fun canonicalDownloadQuality(quality: String?): String? =
    quality?.takeIf { it in downloadQualityHighToLow }

internal enum class DownloadAttemptStage { PREPARE, RESOLVE, TRANSFER, STORAGE }
internal enum class DownloadRetryAction { STOP, REFRESH_LINK, MATCH_ONLY, LOWER_QUALITY }

internal fun downloadRetryAction(
    stage: DownloadAttemptStage,
    error: Throwable,
    attemptedQuality: String?,
    automatic: Boolean,
): DownloadRetryAction {
    if (error is DownloadStorageException || error is SecurityException) return DownloadRetryAction.STOP
    return when (stage) {
        DownloadAttemptStage.TRANSFER -> when {
            error is DownloadHttpException && error.responseCode in expiredDownloadLinkStatuses -> DownloadRetryAction.REFRESH_LINK
            attemptedQuality != null && error is DownloadHttpException && error.responseCode == 404 -> DownloadRetryAction.LOWER_QUALITY
            attemptedQuality != null && automatic && error is DownloadInvalidContentException -> DownloadRetryAction.LOWER_QUALITY
            else -> DownloadRetryAction.STOP
        }
        DownloadAttemptStage.RESOLVE -> when {
            attemptedQuality == null || error.isLxConfigurationFailure() -> DownloadRetryAction.STOP
            automatic && attemptedQuality == "320k" && error is LxTrialAudioException -> DownloadRetryAction.MATCH_ONLY
            error is IllegalStateException || error is IllegalArgumentException || error is QmcKeyException ->
                DownloadRetryAction.LOWER_QUALITY
            else -> DownloadRetryAction.STOP
        }
        else -> DownloadRetryAction.STOP
    }
}

private fun Throwable.isLxConfigurationFailure(): Boolean {
    val message = message.orEmpty()
    return message.contains("尚未初始化") || message.contains("初始化失败") || message.contains("缺少洛雪") ||
        message.contains("洛雪音源参数无效") || message.contains("尚未导入洛雪") || message.startsWith("Source not supported") ||
        message.startsWith("Action not supported") || message == "Request event is not defined"
}

/** 导出日志只允许固定类别，不拼接异常消息、歌曲 ID、URL 或路径。 */
internal fun downloadDiagnosticSource(source: String?): String = when {
    SourceCapabilities.isLx(source) -> checkNotNull(source)
    SourceCapabilities.isSubsonic(source) -> "subsonic"
    SourceCapabilities.isConcept(source) -> "kg_concept"
    else -> "unknown"
}

internal fun downloadDiagnosticReason(error: Throwable): String = when {
    error is DownloadStorageException || error is SecurityException -> "storage"
    error is DownloadHttpException -> "http_${error.responseCode}"
    error is DownloadInvalidContentException -> "invalid_content"
    error is TimeoutCancellationException || error is SocketTimeoutException -> "timeout"
    error is UnknownHostException -> "dns"
    error is QmcKeyException -> "audio_unavailable"
    error.isLxConfigurationFailure() -> "source_config"
    else -> "failed"
}

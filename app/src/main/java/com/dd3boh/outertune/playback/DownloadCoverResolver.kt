package com.dd3boh.outertune.playback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** 原平台优先，真正读到图片才停止；跨平台补全与播放页的自动匹配开关无关。 */
internal suspend fun <T : Any> resolveDownloadCover(
    coverSources: List<suspend () -> String?>,
    loadCover: suspend (String) -> T?,
    matchCover: suspend (suspend (String) -> T?) -> T?,
    sourceTimeoutMillis: Long = 5_000L,
): T? {
    val attemptedUrls = HashSet<String>()
    suspend fun loadOnce(rawUrl: String): T? {
        val url = rawUrl.trim()
        if ((!url.startsWith("https://") && !url.startsWith("http://")) || !attemptedUrls.add(url)) return null
        return optionalDownloadCover { loadCover(url) }
    }

    // 不预先请求所有来源，已有可用封面时不等待脚本和平台详情接口。
    for (source in coverSources) {
        val cover = withTimeoutOrNull(sourceTimeoutMillis) {
            optionalDownloadCover { source()?.let { loadOnce(it) } }
        }
        if (cover != null) return cover
    }
    return optionalDownloadCover { matchCover { loadOnce(it) } }
}

private suspend fun <T> optionalDownloadCover(fetch: suspend () -> T?): T? = try {
    fetch()
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    null
}

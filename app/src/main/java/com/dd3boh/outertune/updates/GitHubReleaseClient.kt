package com.dd3boh.outertune.updates

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class UpdateCheckException(
    message: String,
    val isRateLimited: Boolean = false,
) : IOException(message)

internal data class UpdateCheckSource(
    val url: String,
    val isApi: Boolean,
)

internal object GitHubReleaseClient {
    private const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024
    internal const val MIRROR_FRESHNESS_GRACE_MS = 1_200L

    internal val PRIMARY_SOURCES = listOf(
        // 网站同款镜像访问静态清单（无 API 限流，v2.0.74+ 起生效）
        UpdateCheckSource(buildMirroredUrl("https://ghfast.top/", APP_LATEST_RELEASE_MANIFEST_URL), isApi = false),
        // 桌面端同款代理节点访问 Releases API（兼容已有及历史版本）
        UpdateCheckSource(buildMirroredUrl("https://cdn.gh-proxy.org/", APP_RELEASES_API), isApi = true),
        UpdateCheckSource(buildMirroredUrl("https://gh-proxy.org/", APP_RELEASES_API), isApi = true),
        // 官方直连兜底（海外/代理网络）
        UpdateCheckSource(APP_RELEASES_API, isApi = true),
    )

    internal val FALLBACK_SOURCES = listOf(
        UpdateCheckSource(buildMirroredUrl("https://hk.gh-proxy.org/", APP_RELEASES_API), isApi = true),
        UpdateCheckSource(buildMirroredUrl("https://cdn.gh-proxy.org/", APP_LATEST_RELEASE_MANIFEST_URL), isApi = false),
        UpdateCheckSource(buildMirroredUrl("https://gh-proxy.org/", APP_LATEST_RELEASE_MANIFEST_URL), isApi = false),
        UpdateCheckSource(buildMirroredUrl("https://hk.gh-proxy.org/", APP_LATEST_RELEASE_MANIFEST_URL), isApi = false),
        UpdateCheckSource(APP_LATEST_RELEASE_MANIFEST_URL, isApi = false),
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun latestRelease(flavor: String): AppRelease = withContext(Dispatchers.IO) {
        fetchLatestRelease(
            flavor = flavor,
            sourceWaves = listOf(PRIMARY_SOURCES, FALLBACK_SOURCES),
            graceMillis = MIRROR_FRESHNESS_GRACE_MS,
            fetchBody = ::requestSource,
        )
    }

    internal suspend fun fetchLatestRelease(
        flavor: String,
        sourceWaves: List<List<UpdateCheckSource>>,
        graceMillis: Long = MIRROR_FRESHNESS_GRACE_MS,
        fetchBody: suspend (UpdateCheckSource) -> String,
    ): AppRelease {
        val allErrors = mutableListOf<Exception>()
        for (wave in sourceWaves) {
            if (wave.isEmpty()) continue
            val result = fetchWave(wave, flavor, graceMillis, fetchBody)
            if (result.anySuccess) {
                return result.bestRelease
                    ?: throw UpdateCheckException("暂未找到可用的正式 APK，请稍后再试")
            }
            allErrors += result.errors
        }

        val networkError = allErrors.firstOrNull { it !is UpdateCheckException }
        if (networkError != null) throw networkError
        if (allErrors.any { (it as? UpdateCheckException)?.isRateLimited == true }) {
            throw UpdateCheckException("GitHub 检查更新次数受限，请稍后重试", isRateLimited = true)
        }
        throw allErrors.lastOrNull() ?: UpdateCheckException("无法检查更新，请稍后重试")
    }

    private sealed interface WaveOutcome {
        data class Success(val release: AppRelease?) : WaveOutcome
        data class Failure(val error: Exception) : WaveOutcome
        data class Cancelled(val error: CancellationException) : WaveOutcome
    }

    private data class WaveResult(
        val anySuccess: Boolean,
        val bestRelease: AppRelease?,
        val errors: List<Exception>,
    )

    private suspend fun fetchWave(
        sources: List<UpdateCheckSource>,
        flavor: String,
        graceMillis: Long,
        fetchBody: suspend (UpdateCheckSource) -> String,
    ): WaveResult = coroutineScope {
        val channel = Channel<WaveOutcome>(Channel.UNLIMITED)
        val jobs = sources.map { source ->
            val job = launch {
                val outcome = try {
                    val response = fetchBody(source)
                    val release = try {
                        findLatestRelease(response, flavor)
                    } catch (_: IllegalArgumentException) {
                        throw UpdateCheckException("更新信息格式异常，请稍后重试")
                    }
                    WaveOutcome.Success(release)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    WaveOutcome.Failure(error)
                }
                channel.trySend(outcome)
            }
            job.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    channel.trySend(WaveOutcome.Cancelled(cause))
                }
            }
            job
        }

        var received = 0
        var anySuccess = false
        var bestRelease: AppRelease? = null
        val errors = mutableListOf<Exception>()

        try {
            while (received < sources.size && !anySuccess) {
                when (val outcome = channel.receive()) {
                    is WaveOutcome.Success -> {
                        anySuccess = true
                        val candidate = outcome.release
                        if (candidate != null && isBetterRelease(candidate, bestRelease)) {
                            bestRelease = candidate
                        }
                    }
                    is WaveOutcome.Failure -> errors += outcome.error
                    is WaveOutcome.Cancelled -> throw outcome.error
                }
                received++
            }

            // 镜像 CDN 可能缓存短时旧数据：拿到首个有效结果后短暂等待其余源，优先取更高版本
            if (anySuccess && received < sources.size && graceMillis > 0L) {
                withTimeoutOrNull(graceMillis) {
                    while (received < sources.size) {
                        when (val outcome = channel.receive()) {
                            is WaveOutcome.Success -> {
                                val candidate = outcome.release
                                if (candidate != null && isBetterRelease(candidate, bestRelease)) {
                                    bestRelease = candidate
                                }
                            }
                            is WaveOutcome.Failure -> errors += outcome.error
                            is WaveOutcome.Cancelled -> throw outcome.error
                        }
                        received++
                    }
                }
            }
        } finally {
            jobs.forEach { it.cancel() }
            channel.close()
        }

        WaveResult(anySuccess = anySuccess, bestRelease = bestRelease, errors = errors)
    }

    private suspend fun requestSource(source: UpdateCheckSource): String = suspendCancellableCoroutine { continuation ->
        val builder = Request.Builder()
            .url(source.url)
            .header("User-Agent", "AnhePlayer-Mobile")
        if (source.isApi) {
            builder
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
        } else {
            builder.header("Accept", "application/json")
        }
        val call = client.newCall(builder.build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.use {
                        if (!it.isSuccessful) {
                            val isRateLimited = it.code == 403 || it.code == 429
                            val message = if (isRateLimited) {
                                "GitHub 检查更新次数受限，请稍后重试"
                            } else {
                                "检查更新失败（HTTP ${it.code}），请稍后重试"
                            }
                            throw UpdateCheckException(message, isRateLimited = isRateLimited)
                        }
                        val sourceBody = it.body.source()
                        sourceBody.request(MAX_RESPONSE_BYTES + 1)
                        if (sourceBody.buffer.size > MAX_RESPONSE_BYTES) {
                            throw UpdateCheckException("更新信息过大，请稍后重试")
                        }
                        sourceBody.readUtf8()
                    }
                    if (continuation.isActive) continuation.resume(body)
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
            }
        })
    }
}

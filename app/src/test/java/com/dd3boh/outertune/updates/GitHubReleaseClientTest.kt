package com.dd3boh.outertune.updates

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** 验证多源并发检查更新、镜像回退与异常归因，不依赖真实网络或 UI。 */
class GitHubReleaseClientTest {
    @Test
    fun mirrorSucceedsWhenOfficialSourceFails() = runBlocking {
        val mirror = UpdateCheckSource("https://cdn.gh-proxy.org/api", isApi = true)
        val official = UpdateCheckSource("https://api.github.com/api", isApi = true)

        val release = GitHubReleaseClient.fetchLatestRelease(
            flavor = "core",
            sourceWaves = listOf(listOf(mirror, official)),
            graceMillis = 50L,
        ) { source ->
            if (source == official) throw IOException("connect timed out")
            releasesJson("2.0.73", 273)
        }

        assertEquals("2.0.73", release.version)
        assertEquals(273L, release.versionCode)
    }

    @Test
    fun selectsHighestVersionAcrossFastMirrors() = runBlocking {
        val staleMirror = UpdateCheckSource("https://cdn.gh-proxy.org/api", isApi = true)
        val freshMirror = UpdateCheckSource("https://ghfast.top/latest-release.json", isApi = false)

        val release = GitHubReleaseClient.fetchLatestRelease(
            flavor = "core",
            sourceWaves = listOf(listOf(staleMirror, freshMirror)),
            graceMillis = 500L,
        ) { source ->
            if (source == freshMirror) {
                delay(40L)
                releasesJson("2.0.74", 274)
            } else {
                releasesJson("2.0.73", 273)
            }
        }

        assertEquals("2.0.74", release.version)
        assertEquals(274L, release.versionCode)
    }

    @Test
    fun slowBlockedSourceDoesNotDelayFastMirrorBeyondGraceWindow() = runBlocking {
        val fastMirror = UpdateCheckSource("https://cdn.gh-proxy.org/api", isApi = true)
        val hangingOfficial = UpdateCheckSource("https://api.github.com/api", isApi = true)

        val startedAt = System.nanoTime()
        val release = GitHubReleaseClient.fetchLatestRelease(
            flavor = "core",
            sourceWaves = listOf(listOf(fastMirror, hangingOfficial)),
            graceMillis = 80L,
        ) { source ->
            if (source == hangingOfficial) {
                delay(5_000L)
                releasesJson("2.0.99", 299)
            } else {
                releasesJson("2.0.73", 273)
            }
        }
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        assertEquals("2.0.73", release.version)
        assertTrue("预期在短等待窗口后快速返回，实际耗时 ${elapsedMs}ms", elapsedMs < 1_000L)
    }

    @Test
    fun fallsBackToSecondWaveWhenPrimaryWaveFails() = runBlocking {
        val primary1 = UpdateCheckSource("https://ghfast.top/latest-release.json", isApi = false)
        val primary2 = UpdateCheckSource("https://cdn.gh-proxy.org/api", isApi = true)
        val secondary = UpdateCheckSource("https://hk.gh-proxy.org/api", isApi = true)

        val release = GitHubReleaseClient.fetchLatestRelease(
            flavor = "core",
            sourceWaves = listOf(listOf(primary1, primary2), listOf(secondary)),
            graceMillis = 50L,
        ) { source ->
            when (source) {
                primary1 -> throw UpdateCheckException("检查更新失败（HTTP 404），请稍后重试")
                primary2 -> throw UpdateCheckException("GitHub 检查更新次数受限，请稍后重试", isRateLimited = true)
                else -> releasesJson("2.0.73", 273)
            }
        }

        assertEquals("2.0.73", release.version)
    }

    @Test
    fun allRateLimitedReportsRateLimitError() = runBlocking {
        val sources = listOf(
            UpdateCheckSource("https://cdn.gh-proxy.org/api", isApi = true),
            UpdateCheckSource("https://api.github.com/api", isApi = true),
        )

        val error = runCatching {
            GitHubReleaseClient.fetchLatestRelease(
                flavor = "core",
                sourceWaves = listOf(sources),
                graceMillis = 50L,
            ) {
                throw UpdateCheckException("GitHub 检查更新次数受限，请稍后重试", isRateLimited = true)
            }
        }.exceptionOrNull() as? UpdateCheckException

        assertTrue(error?.isRateLimited == true)
        assertEquals("GitHub 检查更新次数受限，请稍后重试", error?.message)
    }

    @Test
    fun cancellationIsPropagatedImmediately() = runBlocking {
        val source = UpdateCheckSource("https://cdn.gh-proxy.org/api", isApi = true)
        val cancellation = CancellationException("调用方取消")

        val error = runCatching {
            GitHubReleaseClient.fetchLatestRelease(
                flavor = "core",
                sourceWaves = listOf(listOf(source)),
                graceMillis = 50L,
            ) {
                throw cancellation
            }
        }.exceptionOrNull()

        assertTrue("取消异常应向上抛出，实际为 $error", error is CancellationException)
        assertEquals("调用方取消", error?.message)
    }

    @Test
    fun downloadAndApiMirrorsKeepOfficialFallbackLast() {
        assertEquals("", RELEASE_DOWNLOAD_MIRRORS.last())
        assertEquals("", RELEASE_API_MIRRORS.last())
        assertTrue(RELEASE_DOWNLOAD_MIRRORS.first() == "https://ghfast.top/")
        assertEquals(
            "https://ghfast.top/$APP_PROJECT_URL/releases/download/v2.0.73/app.apk",
            buildMirroredUrl("https://ghfast.top/", "$APP_PROJECT_URL/releases/download/v2.0.73/app.apk"),
        )
        assertEquals(
            "$APP_PROJECT_URL/releases/download/v2.0.73/app.apk",
            buildMirroredUrl("", "$APP_PROJECT_URL/releases/download/v2.0.73/app.apk"),
        )
    }

    private fun releasesJson(version: String, code: Int): String {
        val name = "AnhePlayer-$version-core-arm64-v8a-release-$code.apk"
        val release: JsonObject = buildJsonObject {
            put("tag_name", "v$version")
            put("draft", false)
            put("prerelease", false)
            put("html_url", "$APP_PROJECT_URL/releases/tag/v$version")
            put("body", "更新内容")
            put("assets", JsonArray(listOf(buildJsonObject {
                put("name", name)
                put("state", "uploaded")
                put("size", 1024)
                put("browser_download_url", "$APP_PROJECT_URL/releases/download/v$version/$name")
            })))
        }
        return JsonArray(listOf(release)).toString()
    }
}

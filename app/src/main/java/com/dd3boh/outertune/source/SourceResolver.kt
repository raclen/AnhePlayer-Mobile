package com.dd3boh.outertune.source

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.kugou.KugouConcept
import com.dd3boh.outertune.source.lx.LxMetadataClient
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.source.lx.LxSourceItem
import com.dd3boh.outertune.source.lx.LxTrialAudioException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

object SourceResolver {
    private const val PLAYBACK_RESOLVE_TIMEOUT_MS = 10_000L

    suspend fun resolve(song: MediaMetadata): String = resolve(song, null)

    internal suspend fun resolve(song: MediaMetadata, sourceItem: LxSourceItem?): String = when {
        SourceCapabilities.isSubsonicMediaId(song.id) || SourceCapabilities.isSubsonic(song.source) -> resolveServerStream(song)
        SourceCapabilities.isConcept(song.source) -> KugouConcept.resolveStream(song).urls.first()
        SourceCapabilities.isLx(song.source) -> resolveLxForPlayback(song, sourceItem)
        else -> error("歌曲没有可用的在线来源")
    }

    internal fun resolveServerStream(song: MediaMetadata): String {
        if (!SourceCapabilities.matchesSubsonicIdentity(song)) throw ServerPlaybackResolutionException("identity")
        return try {
            subsonicClient(song).streamUrl(requireServerSongId(song))
        } catch (_: IllegalArgumentException) {
            throw ServerPlaybackResolutionException("address")
        } catch (_: IllegalStateException) {
            throw ServerPlaybackResolutionException("configuration")
        }
    }

    /** 生成不含凭据的服务器账号指纹，用于校验预加载临时文件是否仍归属当前配置。 */
    internal fun serverAccountScope(song: MediaMetadata): String? {
        if (!SourceCapabilities.matchesSubsonicIdentity(song)) return null
        val serverId = SourceCapabilities.subsonicServerId(song.source) ?: return null
        val account = com.dd3boh.outertune.source.subsonic.SubsonicServerStore
            .get(com.dd3boh.outertune.App.instance)
            .getServer(serverId) ?: return null
        return "${account.id}|${account.baseUrl}|${account.username}|${account.authMode.name}|${account.apiVersion}"
    }

    private fun subsonicClient(song: MediaMetadata): com.dd3boh.outertune.source.subsonic.SubsonicClient {
        val serverId = SourceCapabilities.subsonicServerId(song.source) ?: error("音乐服务器配置不存在")
        val account = com.dd3boh.outertune.source.subsonic.SubsonicServerStore
            .get(com.dd3boh.outertune.App.instance)
            .getServer(serverId) ?: error("音乐服务器配置不存在")
        return com.dd3boh.outertune.source.subsonic.SubsonicClient(account)
    }

    private fun requireServerSongId(song: MediaMetadata): String =
        song.sourceId?.takeIf(String::isNotBlank) ?: error("服务器歌曲编号缺失")

    private suspend fun resolveLxForPlayback(song: MediaMetadata, sourceItem: LxSourceItem?): String {
        val url = try {
            withTimeoutOrNull(PLAYBACK_RESOLVE_TIMEOUT_MS) {
                if (sourceItem == null) LxSourceRuntime.resolve(song) else LxSourceRuntime.resolveForSource(song, sourceItem)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw PlaybackUrlResolutionException(
                timedOut = false,
                unsupportedSource = error.isUnsupportedScriptSource(),
                trialAudio = generateSequence<Throwable>(error) { it.cause }.any { it is LxTrialAudioException },
            )
        } ?: throw PlaybackUrlResolutionException(timedOut = true)
        // 只验证协议和主机，实际使用原地址（包括签名参数）。
        if ((!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) ||
            url.toHttpUrlOrNull() == null
        ) throw PlaybackUrlResolutionException(timedOut = false)
        return url
    }

    /** 预加载桥接对未声明的平台或动作会给出固定提示，据此区分「音源不支持」与网络取流失败。 */
    private fun Exception.isUnsupportedScriptSource(): Boolean =
        generateSequence(this as Throwable?) { it.cause }.mapNotNull { it.message }.any { message ->
            message.startsWith("Source not supported:") || message.startsWith("Action not supported:")
        }

    suspend fun resolveLyric(song: MediaMetadata): String? = when {
        SourceCapabilities.isConcept(song.source) -> KugouConcept.resolveLyrics(song)
        SourceCapabilities.isLx(song.source) ->
            LxSourceRuntime.resolveLyric(song) ?: LxMetadataClient.fetchLyrics(song)
        SourceCapabilities.isSubsonic(song.source) -> subsonicClient(song).lyrics(requireServerSongId(song))
        else -> null
    }
}

internal class ServerPlaybackResolutionException(val reason: String) : IOException()

internal class PlaybackUrlResolutionException(
    val timedOut: Boolean,
    val unsupportedSource: Boolean = false,
    val trialAudio: Boolean = false,
) : IOException()

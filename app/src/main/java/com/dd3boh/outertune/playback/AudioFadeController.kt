package com.dd3boh.outertune.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.DeviceInfo
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.roundToLong

/**
 * 淡入淡出音量曲线与时长计算辅助工具，保持纯 Kotlin 实现以便单元测试。
 */
internal object AudioFadeMath {
    const val DEFAULT_ENABLED = true
    const val DEFAULT_DURATION_MS = 500
    val DURATION_OPTIONS_MS = listOf(300, 500, 1000, 2000)
    const val SKIP_FADE_OUT_MAX_MS = 220

    fun sanitizeDurationMs(durationMs: Int): Int =
        if (durationMs <= 0) DEFAULT_DURATION_MS else durationMs.coerceIn(100, 5000)

    fun fadeInGain(from: Float, progress: Float): Float {
        val clampedFrom = from.coerceIn(0f, 1f)
        val t = progress.coerceIn(0f, 1f)
        return (clampedFrom + (1f - clampedFrom) * (t * t)).coerceIn(0f, 1f)
    }

    fun fadeOutGain(from: Float, progress: Float): Float {
        val clampedFrom = from.coerceIn(0f, 1f)
        val t = progress.coerceIn(0f, 1f)
        val inv = 1f - t
        return (clampedFrom * inv * inv).coerceIn(0f, 1f)
    }

    fun skipFadeOutDurationMs(fadeDurationMs: Int): Long =
        minOf(sanitizeDurationMs(fadeDurationMs), SKIP_FADE_OUT_MAX_MS).toLong()

    fun proportionalDurationMs(fadeDurationMs: Int, delta: Float): Long =
        (sanitizeDurationMs(fadeDurationMs) * delta.coerceIn(0f, 1f)).roundToLong().coerceAtLeast(1L)
}

/**
 * 控制播放器的淡入淡出：
 * - 开启时，待播或暂停态将淡入倍率预先置于 0，避免起播瞬间突然响出最大音量。
 * - 暂停时先立即对外通知暂停状态并平滑降低音量，再真正暂停底层 ExoPlayer；
 *   若淡出中途再次点击播放，则取消暂停并从当前音量平滑恢复。
 * - 切歌（手动上一首/下一首/选曲或自动切曲）时平滑过渡音量。
 */
@OptIn(UnstableApi::class)
internal class AudioFadeController(
    private val exoPlayer: ExoPlayer,
    private val scope: CoroutineScope,
    initialEnabled: Boolean = AudioFadeMath.DEFAULT_ENABLED,
    initialDurationMs: Int = AudioFadeMath.DEFAULT_DURATION_MS,
    initialBaseVolume: Float = 1f,
) {
    private var fadeEnabled: Boolean = initialEnabled
    private var fadeDurationMs: Int = AudioFadeMath.sanitizeDurationMs(initialDurationMs)
    private var baseVolume: Float = initialBaseVolume.coerceIn(0f, 1f)
    private var fadeMultiplier: Float = if (initialEnabled && !exoPlayer.isPlaying) 0f else 1f
    private var pendingFadeIn: Boolean = initialEnabled && !exoPlayer.isPlaying

    private var fadeJob: Job? = null
    private var pendingSkipAction: (() -> Unit)? = null

    private var emittedPausedForFadeOut: Boolean = false
    private var suppressPendingIsPlayingFalse: Boolean = false
    private var suppressedPlayWhenReadyEvent: Boolean = false
    private var suppressedIsPlayingEvent: Boolean = false

    private val listeners = CopyOnWriteArraySet<Player.Listener>()

    private val internalListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (listeners.isEmpty()) {
                suppressPendingIsPlayingFalse = false
                suppressedPlayWhenReadyEvent = false
                suppressedIsPlayingEvent = false
                return
            }
            suppressPendingIsPlayingFalse = false
            val filtered = filterSuppressedEvents(events) ?: return
            listeners.forEach { it.onEvents(forwardingPlayer, filtered) }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            listeners.forEach { it.onTimelineChanged(timeline, reason) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                fadeEnabled &&
                exoPlayer.playWhenReady &&
                !emittedPausedForFadeOut
            ) {
                cancelFadeJobOnly()
                setFadeMultiplier(0f)
                if (exoPlayer.isPlaying) {
                    pendingFadeIn = false
                    startFadeIn(fromCurrent = false)
                } else {
                    pendingFadeIn = true
                }
            }
            listeners.forEach { it.onMediaItemTransition(mediaItem, reason) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            listeners.forEach { it.onTracksChanged(tracks) }
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            listeners.forEach { it.onMediaMetadataChanged(mediaMetadata) }
        }

        override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) {
            listeners.forEach { it.onPlaylistMetadataChanged(mediaMetadata) }
        }

        override fun onIsLoadingChanged(isLoading: Boolean) {
            listeners.forEach { it.onIsLoadingChanged(isLoading) }
        }

        @Deprecated("Deprecated in Java")
        override fun onLoadingChanged(isLoading: Boolean) {
            @Suppress("DEPRECATION")
            listeners.forEach { it.onLoadingChanged(isLoading) }
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            listeners.forEach { it.onAvailableCommandsChanged(availableCommands) }
        }

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
            listeners.forEach { it.onTrackSelectionParametersChanged(parameters) }
        }

        @Deprecated("Deprecated in Java")
        override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) {
            val effectivePlayWhenReady = if (emittedPausedForFadeOut) false else playWhenReady
            @Suppress("DEPRECATION")
            listeners.forEach { it.onPlayerStateChanged(effectivePlayWhenReady, playbackState) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                if (emittedPausedForFadeOut) {
                    cancelFadeJobOnly()
                    emittedPausedForFadeOut = false
                    exoPlayer.playWhenReady = false
                }
                if (fadeEnabled && !exoPlayer.isPlaying) {
                    pendingFadeIn = true
                    setFadeMultiplier(0f)
                }
            }
            listeners.forEach { it.onPlaybackStateChanged(playbackState) }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (emittedPausedForFadeOut) {
                if (!playWhenReady) {
                    emittedPausedForFadeOut = false
                    suppressPendingIsPlayingFalse = true
                    suppressedPlayWhenReadyEvent = true
                    return
                }
                emittedPausedForFadeOut = false
                suppressPendingIsPlayingFalse = false
                cancelFadeJobOnly()
            }
            if (!playWhenReady) {
                pendingSkipAction = null
                cancelFadeJobOnly()
                pendingFadeIn = fadeEnabled
                setFadeMultiplier(if (fadeEnabled) 0f else 1f)
            } else if (fadeEnabled) {
                suppressPendingIsPlayingFalse = false
                if (exoPlayer.isPlaying && pendingFadeIn) {
                    pendingFadeIn = false
                    startFadeIn(fromCurrent = true)
                } else if (!exoPlayer.isPlaying && fadeJob?.isActive != true) {
                    pendingFadeIn = true
                    setFadeMultiplier(0f)
                }
            } else {
                suppressPendingIsPlayingFalse = false
            }
            listeners.forEach { it.onPlayWhenReadyChanged(playWhenReady, reason) }
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            listeners.forEach { it.onPlaybackSuppressionReasonChanged(playbackSuppressionReason) }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (emittedPausedForFadeOut || (!isPlaying && suppressPendingIsPlayingFalse)) {
                suppressPendingIsPlayingFalse = false
                suppressedIsPlayingEvent = true
                return
            }
            suppressPendingIsPlayingFalse = false
            if (isPlaying) {
                if (fadeEnabled && pendingFadeIn) {
                    pendingFadeIn = false
                    startFadeIn(fromCurrent = true)
                } else if (!fadeEnabled) {
                    setFadeMultiplier(1f)
                }
            }
            listeners.forEach { it.onIsPlayingChanged(isPlaying) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            listeners.forEach { it.onRepeatModeChanged(repeatMode) }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            listeners.forEach { it.onShuffleModeEnabledChanged(shuffleModeEnabled) }
        }

        override fun onPlayerError(error: PlaybackException) {
            listeners.forEach { it.onPlayerError(error) }
        }

        override fun onPlayerErrorChanged(error: PlaybackException?) {
            listeners.forEach { it.onPlayerErrorChanged(error) }
        }

        @Deprecated("Deprecated in Java")
        override fun onPositionDiscontinuity(reason: Int) {
            @Suppress("DEPRECATION")
            listeners.forEach { it.onPositionDiscontinuity(reason) }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            listeners.forEach { it.onPositionDiscontinuity(oldPosition, newPosition, reason) }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            listeners.forEach { it.onPlaybackParametersChanged(playbackParameters) }
        }

        override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) {
            listeners.forEach { it.onSeekBackIncrementChanged(seekBackIncrementMs) }
        }

        override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) {
            listeners.forEach { it.onSeekForwardIncrementChanged(seekForwardIncrementMs) }
        }

        override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) {
            listeners.forEach { it.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs) }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            listeners.forEach { it.onVideoSizeChanged(videoSize) }
        }

        override fun onSurfaceSizeChanged(width: Int, height: Int) {
            listeners.forEach { it.onSurfaceSizeChanged(width, height) }
        }

        override fun onRenderedFirstFrame() {
            listeners.forEach { it.onRenderedFirstFrame() }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            listeners.forEach { it.onAudioSessionIdChanged(audioSessionId) }
        }

        override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) {
            listeners.forEach { it.onAudioAttributesChanged(audioAttributes) }
        }

        override fun onVolumeChanged(volume: Float) {
            listeners.forEach { it.onVolumeChanged(volume) }
        }

        override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) {
            listeners.forEach { it.onSkipSilenceEnabledChanged(skipSilenceEnabled) }
        }

        @Deprecated("Deprecated in Java")
        override fun onCues(cues: MutableList<Cue>) {
            @Suppress("DEPRECATION")
            listeners.forEach { it.onCues(cues) }
        }

        override fun onCues(cueGroup: CueGroup) {
            listeners.forEach { it.onCues(cueGroup) }
        }

        override fun onMetadata(metadata: Metadata) {
            listeners.forEach { it.onMetadata(metadata) }
        }

        override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
            listeners.forEach { it.onDeviceInfoChanged(deviceInfo) }
        }

        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
            listeners.forEach { it.onDeviceVolumeChanged(volume, muted) }
        }
    }

    private val forwardingPlayer: ForwardingPlayer = object : ForwardingPlayer(exoPlayer) {
        override fun addListener(listener: Player.Listener) {
            listeners.add(listener)
        }

        override fun removeListener(listener: Player.Listener) {
            listeners.remove(listener)
        }

        override fun getPlayWhenReady(): Boolean =
            if (emittedPausedForFadeOut) false else super.getPlayWhenReady()

        override fun isPlaying(): Boolean =
            if (emittedPausedForFadeOut) false else super.isPlaying()

        override fun play() {
            setPlayWhenReady(true)
        }

        override fun pause() {
            setPlayWhenReady(false)
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            handleSetPlayWhenReady(playWhenReady)
        }

        override fun seekToNext() {
            performTrackTransition { exoPlayer.seekToNext() }
        }

        override fun seekToNextMediaItem() {
            performTrackTransition { exoPlayer.seekToNextMediaItem() }
        }

        override fun seekToPrevious() {
            performTrackTransition { exoPlayer.seekToPrevious() }
        }

        override fun seekToPreviousMediaItem() {
            performTrackTransition { exoPlayer.seekToPreviousMediaItem() }
        }

        override fun seekToDefaultPosition() {
            performTrackTransition { exoPlayer.seekToDefaultPosition() }
        }

        override fun seekToDefaultPosition(mediaItemIndex: Int) {
            if (mediaItemIndex != exoPlayer.currentMediaItemIndex) {
                performTrackTransition { exoPlayer.seekToDefaultPosition(mediaItemIndex) }
            } else {
                super.seekToDefaultPosition(mediaItemIndex)
            }
        }

        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            if (mediaItemIndex != exoPlayer.currentMediaItemIndex) {
                performTrackTransition { exoPlayer.seekTo(mediaItemIndex, positionMs) }
            } else {
                super.seekTo(mediaItemIndex, positionMs)
            }
        }

        override fun stop() {
            cancelForImmediateStop()
            super.stop()
        }
    }

    val player: Player
        get() = forwardingPlayer

    init {
        exoPlayer.addListener(internalListener)
        applyEffectiveVolume()
    }

    fun setBaseVolume(volume: Float) {
        baseVolume = volume.coerceIn(0f, 1f)
        applyEffectiveVolume()
    }

    fun updateConfig(enabled: Boolean, durationMs: Int) {
        fadeEnabled = enabled
        fadeDurationMs = AudioFadeMath.sanitizeDurationMs(durationMs)
        if (!enabled) {
            pendingSkipAction?.let { action ->
                pendingSkipAction = null
                cancelFadeJobOnly()
                action()
            }
            cancelFadeJobOnly()
            pendingFadeIn = false
            if (emittedPausedForFadeOut) {
                exoPlayer.playWhenReady = false
            }
            setFadeMultiplier(1f)
        } else if (!exoPlayer.isPlaying && !emittedPausedForFadeOut) {
            pendingFadeIn = true
            setFadeMultiplier(0f)
        }
    }

    fun prepareFadeIn() {
        if (!fadeEnabled) return
        pendingSkipAction = null
        cancelFadeJobOnly()
        if (emittedPausedForFadeOut) {
            emittedPausedForFadeOut = false
        }
        if (!exoPlayer.isPlaying) {
            pendingFadeIn = true
            setFadeMultiplier(0f)
        } else {
            pendingFadeIn = false
            startFadeIn(fromCurrent = true)
        }
    }

    fun cancelForImmediateStop() {
        pendingSkipAction = null
        cancelFadeJobOnly()
        emittedPausedForFadeOut = false
        suppressPendingIsPlayingFalse = false
        suppressedPlayWhenReadyEvent = false
        suppressedIsPlayingEvent = false
        if (fadeEnabled) {
            pendingFadeIn = true
            setFadeMultiplier(0f)
        } else {
            pendingFadeIn = false
            setFadeMultiplier(1f)
        }
    }

    fun release() {
        cancelForImmediateStop()
        exoPlayer.removeListener(internalListener)
        listeners.clear()
    }

    private fun handleSetPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady) {
            pendingSkipAction = null
            if (emittedPausedForFadeOut) {
                emittedPausedForFadeOut = false
                cancelFadeJobOnly()
                notifyPlayStateChanged(playWhenReady = true, isPlaying = exoPlayer.isPlaying)
                if (exoPlayer.isPlaying) {
                    pendingFadeIn = false
                    startFadeIn(fromCurrent = true)
                } else {
                    pendingFadeIn = fadeEnabled
                    setFadeMultiplier(if (fadeEnabled) 0f else 1f)
                    exoPlayer.playWhenReady = true
                }
                return
            }
            if (fadeEnabled && !exoPlayer.playWhenReady) {
                pendingFadeIn = true
                setFadeMultiplier(0f)
            }
            exoPlayer.playWhenReady = true
            return
        }

        // 暂停路径
        pendingSkipAction = null
        if (emittedPausedForFadeOut) return

        if (fadeEnabled && exoPlayer.isPlaying) {
            cancelFadeJobOnly()
            pendingFadeIn = false
            emittedPausedForFadeOut = true
            notifyPlayStateChanged(playWhenReady = false, isPlaying = false)
            val startGain = fadeMultiplier.coerceIn(0f, 1f)
            if (startGain <= 0.001f) {
                pendingFadeIn = true
                setFadeMultiplier(0f)
                exoPlayer.playWhenReady = false
                return
            }
            val durationMs = AudioFadeMath.proportionalDurationMs(fadeDurationMs, startGain)
            fadeJob = scope.launch {
                val startMs = SystemClock.elapsedRealtime()
                while (isActive && emittedPausedForFadeOut) {
                    val progress = ((SystemClock.elapsedRealtime() - startMs) / durationMs.toFloat()).coerceIn(0f, 1f)
                    setFadeMultiplier(AudioFadeMath.fadeOutGain(startGain, progress))
                    if (progress >= 1f) break
                    delay(FRAME_STEP_MS)
                }
                if (isActive && emittedPausedForFadeOut) {
                    pendingFadeIn = true
                    setFadeMultiplier(0f)
                    exoPlayer.playWhenReady = false
                }
            }
        } else {
            cancelFadeJobOnly()
            pendingFadeIn = fadeEnabled
            setFadeMultiplier(if (fadeEnabled) 0f else 1f)
            exoPlayer.playWhenReady = false
        }
    }

    private fun performTrackTransition(action: () -> Unit) {
        if (!fadeEnabled || !exoPlayer.isPlaying || emittedPausedForFadeOut) {
            if (fadeEnabled && exoPlayer.playWhenReady) {
                pendingFadeIn = true
                setFadeMultiplier(0f)
            }
            action()
            if (fadeEnabled && exoPlayer.isPlaying && pendingFadeIn) {
                pendingFadeIn = false
                startFadeIn(fromCurrent = false)
            }
            return
        }

        // 快速连点切歌时，立即完成上一首待执行的切歌，再对新曲目做短暂淡出。
        pendingSkipAction?.let { previous ->
            pendingSkipAction = null
            cancelFadeJobOnly()
            previous()
        }

        val startGain = fadeMultiplier.coerceIn(0f, 1f)
        val skipOutMs = AudioFadeMath.skipFadeOutDurationMs(fadeDurationMs)
        pendingSkipAction = action
        cancelFadeJobOnly()
        fadeJob = scope.launch {
            val startMs = SystemClock.elapsedRealtime()
            while (isActive) {
                val progress = ((SystemClock.elapsedRealtime() - startMs) / skipOutMs.toFloat()).coerceIn(0f, 1f)
                setFadeMultiplier(AudioFadeMath.fadeOutGain(startGain, progress))
                if (progress >= 1f) break
                delay(FRAME_STEP_MS)
            }
            if (isActive && pendingSkipAction != null) {
                val toRun = pendingSkipAction
                pendingSkipAction = null
                pendingFadeIn = true
                setFadeMultiplier(0f)
                toRun?.invoke()
                if (exoPlayer.isPlaying && pendingFadeIn) {
                    pendingFadeIn = false
                    startFadeIn(fromCurrent = false)
                }
            }
        }
    }

    private fun startFadeIn(fromCurrent: Boolean) {
        cancelFadeJobOnly()
        if (!fadeEnabled) {
            setFadeMultiplier(1f)
            return
        }
        val startGain = if (fromCurrent) fadeMultiplier.coerceIn(0f, 1f) else 0f
        if (startGain >= 0.999f) {
            setFadeMultiplier(1f)
            return
        }
        val durationMs = AudioFadeMath.proportionalDurationMs(fadeDurationMs, 1f - startGain)
        setFadeMultiplier(startGain)
        fadeJob = scope.launch {
            val startMs = SystemClock.elapsedRealtime()
            while (isActive && fadeEnabled && !emittedPausedForFadeOut) {
                val progress = ((SystemClock.elapsedRealtime() - startMs) / durationMs.toFloat()).coerceIn(0f, 1f)
                setFadeMultiplier(AudioFadeMath.fadeInGain(startGain, progress))
                if (progress >= 1f) break
                delay(FRAME_STEP_MS)
            }
            if (isActive && fadeEnabled && !emittedPausedForFadeOut) {
                setFadeMultiplier(1f)
            }
        }
    }

    private fun notifyPlayStateChanged(playWhenReady: Boolean, isPlaying: Boolean) {
        val reason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
        listeners.forEach { it.onPlayWhenReadyChanged(playWhenReady, reason) }
        listeners.forEach { it.onIsPlayingChanged(isPlaying) }
        val flags = FlagSet.Builder()
            .addAll(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_IS_PLAYING_CHANGED)
            .build()
        val events = Player.Events(flags)
        listeners.forEach { it.onEvents(forwardingPlayer, events) }
    }

    private fun filterSuppressedEvents(events: Player.Events): Player.Events? {
        val dropPlayWhenReady = suppressedPlayWhenReadyEvent
        val dropIsPlaying = suppressedIsPlayingEvent
        suppressedPlayWhenReadyEvent = false
        suppressedIsPlayingEvent = false
        if (!dropPlayWhenReady && !dropIsPlaying) return events

        val builder = FlagSet.Builder()
        for (i in 0 until events.size()) {
            val event = events.get(i)
            if (dropPlayWhenReady && event == Player.EVENT_PLAY_WHEN_READY_CHANGED) continue
            if (dropIsPlaying && event == Player.EVENT_IS_PLAYING_CHANGED) continue
            builder.add(event)
        }
        val filteredFlags = builder.build()
        return if (filteredFlags.size() > 0) Player.Events(filteredFlags) else null
    }

    private fun cancelFadeJobOnly() {
        fadeJob?.cancel()
        fadeJob = null
    }

    private fun setFadeMultiplier(value: Float) {
        fadeMultiplier = value.coerceIn(0f, 1f)
        applyEffectiveVolume()
    }

    private fun applyEffectiveVolume() {
        val effective = (baseVolume * fadeMultiplier).coerceIn(0f, 1f)
        if (exoPlayer.volume != effective) {
            exoPlayer.volume = effective
        }
    }

    companion object {
        private const val FRAME_STEP_MS = 16L
    }
}

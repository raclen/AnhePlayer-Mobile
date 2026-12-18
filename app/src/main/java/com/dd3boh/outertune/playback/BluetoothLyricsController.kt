package com.dd3boh.outertune.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.content.getSystemService
import androidx.media3.common.AudioAttributes
import androidx.media3.common.DeviceInfo
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata as Media3Metadata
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
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.uninitializedLyric
import com.dd3boh.outertune.extensions.currentMetadata
import com.dd3boh.outertune.extensions.metadata
import com.dd3boh.outertune.models.MediaMetadata as AppMediaMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.akanework.gramophone.logic.utils.SemanticLyrics
import org.akanework.gramophone.logic.utils.SemanticLyrics.LyricLine
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.roundToLong

/**
 * 蓝牙歌词（AVRCP 车机元数据）显示位置。
 */
enum class BluetoothLyricsMode {
    /** 将当前歌词写入标题栏，原歌名与歌手合并放入歌手栏（绝大多数车机兼容性最佳）。 */
    TITLE,

    /** 标题栏保留原歌名，将当前歌词写入歌手栏，原歌手放入专辑栏。 */
    ARTIST,
    ;

    companion object {
        fun fromStoredValue(raw: String?): BluetoothLyricsMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TITLE
    }
}

/**
 * 蓝牙歌词配置快照。
 */
data class BluetoothLyricsConfig(
    val enabled: Boolean = false,
    val mode: BluetoothLyricsMode = BluetoothLyricsMode.TITLE,
    val includeTranslation: Boolean = false,
    val onlyWhenBluetoothConnected: Boolean = true,
)

/**
 * 蓝牙歌词单条时间轴条目（已清洗为单行文本）。
 */
internal data class BluetoothLyricEntry(
    val startMs: Long,
    val mainText: String,
    val translationText: String? = null,
)

/**
 * 与 UI 无关的蓝牙歌词时间轴，负责将 [SemanticLyrics] 规整为有序单行列表并按进度定位当前句。
 */
internal data class BluetoothLyricsTimeline(
    val entries: List<BluetoothLyricEntry>,
) {
    val isEmpty: Boolean get() = entries.isEmpty()

    /**
     * 找到当前播放进度对应的歌词索引；尚未到达第一句或时间轴为空时返回 -1。
     */
    fun findActiveIndex(positionMs: Long, lookaheadMs: Long = DEFAULT_LOOKAHEAD_MS): Int {
        if (entries.isEmpty()) return -1
        val queryMs = (positionMs.coerceAtLeast(0L) + lookaheadMs.coerceAtLeast(0L))
        var lo = 0
        var hi = entries.lastIndex
        var result = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (entries[mid].startMs <= queryMs) {
                result = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return result
    }

    /**
     * 返回下一次需要切换歌词的时间点（毫秒）；已处于最后一句或无后续句时返回 null。
     */
    fun nextTransitionMs(activeIndex: Int): Long? {
        val nextIndex = activeIndex + 1
        return entries.getOrNull(nextIndex)?.startMs
    }

    /**
     * 格式化指定索引的蓝牙推送文本。
     */
    fun formatLine(index: Int, includeTranslation: Boolean): String? {
        val entry = entries.getOrNull(index) ?: return null
        if (!includeTranslation) return entry.mainText
        val translation = entry.translationText?.takeIf {
            it.isNotEmpty() && !it.equals(entry.mainText, ignoreCase = true)
        }
        return if (translation != null) "${entry.mainText} / $translation" else entry.mainText
    }

    companion object {
        val EMPTY = BluetoothLyricsTimeline(emptyList())

        /** 轻微提前量，抵消蓝牙 AVRCP 元数据推送与车机屏幕渲染延迟。 */
        const val DEFAULT_LOOKAHEAD_MS = 150L

        /** 合并逐字行时视为句子边界的标点。 */
        private const val CHARACTER_LINE_PUNCTUATION = "，。！？；：、…,.!?;:"

        /** 相邻逐字行允许的最大间隔，超过则视为换句。 */
        private const val CHARACTER_LINE_MAX_GAP_MS = 2_500L

        private val LINE_BREAK_REGEX = Regex("[\\r\\n\\t]+")
        private val MULTI_SPACE_REGEX = Regex(" {2,}")

        fun normalizeSingleLine(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            return raw
                .replace(LINE_BREAK_REGEX, " ")
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
        }

        fun from(lyrics: SemanticLyrics?): BluetoothLyricsTimeline {
            if (lyrics == null || lyrics == uninitializedLyric) return EMPTY
            val synced = lyrics as? SemanticLyrics.SyncedLyrics ?: return EMPTY
            if (synced.text.isEmpty()) return EMPTY

            val merged = mergeCharacterLevelLines(synced.text)
            val grouped = mutableListOf<Pair<LyricLine, MutableList<String>>>()
            for (line in merged) {
                val normalized = normalizeSingleLine(line.text)
                if (line.isTranslated && grouped.isNotEmpty()) {
                    if (normalized.isNotEmpty()) {
                        grouped.last().second.add(normalized)
                    }
                } else {
                    grouped.add(line to mutableListOf())
                }
            }

            // 丢弃空白间奏占位行，按开始时间升序排列；相同时间戳保留最后一条非空主歌词，避免连续抖动。
            val sortedEntries = grouped
                .mapNotNull { (main, translations) ->
                    val mainText = normalizeSingleLine(main.text)
                    if (mainText.isEmpty()) {
                        null
                    } else {
                        BluetoothLyricEntry(
                            startMs = main.start.toLong().coerceAtLeast(0L),
                            mainText = mainText,
                            translationText = translations.firstOrNull(),
                        )
                    }
                }
                .sortedBy { it.startMs }

            if (sortedEntries.isEmpty()) return EMPTY

            val deduped = ArrayList<BluetoothLyricEntry>(sortedEntries.size)
            for (entry in sortedEntries) {
                val prev = deduped.lastOrNull()
                if (prev != null && prev.startMs == entry.startMs) {
                    deduped[deduped.lastIndex] = entry
                } else {
                    deduped.add(entry)
                }
            }
            return BluetoothLyricsTimeline(deduped)
        }

        /**
         * 将逐字 LRC（每字独立一行）合并为整句，避免短间隔高频刷新撑爆蓝牙 AVRCP 通道。
         */
        private fun mergeCharacterLevelLines(lines: List<LyricLine>): List<LyricLine> {
            val result = ArrayList<LyricLine>(lines.size)
            var i = 0
            while (i < lines.size) {
                val first = lines[i]
                if (!first.isCharacterLevelLine()) {
                    result.add(first)
                    i++
                    continue
                }
                var end = i + 1
                while (end < lines.size) {
                    val previous = lines[end - 1]
                    val next = lines[end]
                    if (!next.isCharacterLevelLine() || next.speaker != previous.speaker) break
                    if (previous.text.last() in CHARACTER_LINE_PUNCTUATION) break
                    val gap = next.start.toLong() - previous.start.toLong()
                    if (gap <= 0L || gap > CHARACTER_LINE_MAX_GAP_MS) break
                    end++
                }
                if (end - i < 2) {
                    result.add(first)
                    i++
                    continue
                }
                val text = StringBuilder(end - i)
                for (k in i until end) {
                    text.append(lines[k].text)
                }
                val last = lines[end - 1]
                result.add(
                    LyricLine(
                        text = text.toString(),
                        start = first.start,
                        end = last.end.takeIf { it >= first.start } ?: last.start,
                        words = null,
                        speaker = first.speaker,
                        isTranslated = false,
                    )
                )
                i = end
            }
            return result
        }

        private fun LyricLine.isCharacterLevelLine(): Boolean =
            text.length == 1 && !text[0].isWhitespace() && !isTranslated
    }
}

/**
 * 将当前歌词行合成进 Media3 [Media3Metadata]，保留封面、媒体类型、时长等所有原始字段。
 */
internal object BluetoothLyricsFormatter {
    fun apply(
        base: Media3Metadata,
        lyricText: String?,
        mode: BluetoothLyricsMode,
    ): Media3Metadata {
        val cleanedLyric = BluetoothLyricsTimeline.normalizeSingleLine(lyricText)
        if (cleanedLyric.isEmpty()) return base

        val originalTitle = base.title?.toString()?.trim().orEmpty()
        val originalArtist = base.artist?.toString()?.trim().orEmpty()

        return when (mode) {
            BluetoothLyricsMode.TITLE -> {
                val combinedArtist = when {
                    originalTitle.isNotEmpty() && originalArtist.isNotEmpty() -> "$originalTitle - $originalArtist"
                    originalTitle.isNotEmpty() -> originalTitle
                    originalArtist.isNotEmpty() -> originalArtist
                    else -> null
                }
                base.buildUpon()
                    .setTitle(cleanedLyric)
                    .setDisplayTitle(cleanedLyric)
                    .setArtist(combinedArtist)
                    .setSubtitle(combinedArtist)
                    .build()
            }

            BluetoothLyricsMode.ARTIST -> {
                val builder = base.buildUpon()
                    .setTitle(originalTitle.ifEmpty { base.title })
                    .setDisplayTitle(originalTitle.ifEmpty { base.displayTitle ?: base.title })
                    .setArtist(cleanedLyric)
                    .setSubtitle(cleanedLyric)
                if (originalArtist.isNotEmpty()) {
                    builder.setAlbumTitle(originalArtist)
                }
                builder.build()
            }
        }
    }
}

/**
 * 监听当前系统是否连接了蓝牙音频输出设备（A2DP / BLE Audio）。
 *
 * 使用 [AudioManager.registerAudioDeviceCallback] 与 [AudioManager.getDevices]，
 * 无需申请 Android 12+ `BLUETOOTH_CONNECT` 运行时危险权限即可精准感知车载蓝牙连接状态。
 */
internal class BluetoothAudioOutputMonitor(
    context: Context,
    private val onConnectionChanged: (Boolean) -> Unit,
) {
    private val audioManager: AudioManager? = context.getSystemService()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var registered = false

    @Volatile
    var isConnected: Boolean = queryConnected()
        private set

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refreshState()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refreshState()
        }
    }

    fun start() {
        if (registered) return
        val manager = audioManager ?: return
        isConnected = queryConnected()
        manager.registerAudioDeviceCallback(callback, mainHandler)
        registered = true
        onConnectionChanged(isConnected)
    }

    fun stop() {
        if (!registered) return
        registered = false
        runCatching { audioManager?.unregisterAudioDeviceCallback(callback) }
    }

    private fun refreshState() {
        val nowConnected = queryConnected()
        if (nowConnected != isConnected) {
            isConnected = nowConnected
            onConnectionChanged(nowConnected)
        }
    }

    private fun queryConnected(): Boolean {
        val manager = audioManager ?: return false
        val outputs = runCatching { manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
            ?: return false
        return outputs.any { isBluetoothAudioDeviceType(it.type) }
    }

    companion object {
        fun isBluetoothAudioDeviceType(type: Int): Boolean {
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                ) {
                    return true
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (type == AudioDeviceInfo.TYPE_BLE_BROADCAST) return true
            }
            return false
        }
    }
}

/**
 * 蓝牙歌词推送控制器。
 *
 * 通过轻量 [ForwardingPlayer]（[sessionPlayer]）仅向 `MediaLibrarySession` 覆写对外暴露的
 * [Media3Metadata]，使系统蓝牙 AVRCP 协议把当前播放歌词实时推送到车机屏幕，
 * 同时完全不改动底层播放器条目与 App 内部 UI / 播放队列 / 历史记录元数据。
 */
@OptIn(UnstableApi::class)
internal class BluetoothLyricsController(
    private val delegatePlayer: Player,
    private val scope: CoroutineScope,
    private val lyricsLoader: suspend (AppMediaMetadata) -> SemanticLyrics?,
    private val metadataResolver: (MediaItem) -> AppMediaMetadata? = { it.metadata ?: delegatePlayer.currentMetadata },
    initialConfig: BluetoothLyricsConfig = BluetoothLyricsConfig(),
    initialBluetoothConnected: Boolean = false,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val lookaheadMs: Long = BluetoothLyricsTimeline.DEFAULT_LOOKAHEAD_MS,
) {
    private var config: BluetoothLyricsConfig = initialConfig
    private var isBluetoothConnected: Boolean = initialBluetoothConnected

    private var loadedMediaId: String? = null
    private var currentTimeline: BluetoothLyricsTimeline = BluetoothLyricsTimeline.EMPTY
    private var activeLyricText: String? = null
    private var lastEmittedMetadata: Media3Metadata? = null

    private var loadGeneration: Long = 0L
    private var loadLyricsJob: Job? = null
    private var tickJob: Job? = null
    private var released: Boolean = false

    private val sessionListeners = CopyOnWriteArraySet<Player.Listener>()

    private val internalListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            sessionListeners.forEach { it.onEvents(sessionPlayer, events) }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            sessionListeners.forEach { it.onTimelineChanged(timeline, reason) }
            reconcileTrackAndSchedule()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val newMediaId = mediaItem?.mediaId
            if (newMediaId != loadedMediaId) {
                clearLyricsState(emitRestoreIfNeeded = false)
            } else {
                // 单曲循环重头播放：先清除旧句，避免前奏残留上一轮尾句。
                activeLyricText = null
            }
            sessionListeners.forEach { it.onMediaItemTransition(mediaItem, reason) }
            reconcileTrackAndSchedule()
        }

        override fun onTracksChanged(tracks: Tracks) {
            sessionListeners.forEach { it.onTracksChanged(tracks) }
        }

        override fun onMediaMetadataChanged(mediaMetadata: Media3Metadata) {
            val effective = computeEffectiveMetadata(mediaMetadata)
            lastEmittedMetadata = effective
            sessionListeners.forEach { it.onMediaMetadataChanged(effective) }
        }

        override fun onPlaylistMetadataChanged(mediaMetadata: Media3Metadata) {
            sessionListeners.forEach { it.onPlaylistMetadataChanged(mediaMetadata) }
        }

        override fun onIsLoadingChanged(isLoading: Boolean) {
            sessionListeners.forEach { it.onIsLoadingChanged(isLoading) }
        }

        @Deprecated("Deprecated in Java")
        override fun onLoadingChanged(isLoading: Boolean) {
            @Suppress("DEPRECATION")
            sessionListeners.forEach { it.onLoadingChanged(isLoading) }
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            sessionListeners.forEach { it.onAvailableCommandsChanged(availableCommands) }
        }

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
            sessionListeners.forEach { it.onTrackSelectionParametersChanged(parameters) }
        }

        @Deprecated("Deprecated in Java")
        override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) {
            @Suppress("DEPRECATION")
            sessionListeners.forEach { it.onPlayerStateChanged(playWhenReady, playbackState) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            sessionListeners.forEach { it.onPlaybackStateChanged(playbackState) }
            reconcileTrackAndSchedule()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            sessionListeners.forEach { it.onPlayWhenReadyChanged(playWhenReady, reason) }
            reconcileTrackAndSchedule()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            sessionListeners.forEach { it.onPlaybackSuppressionReasonChanged(playbackSuppressionReason) }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            sessionListeners.forEach { it.onIsPlayingChanged(isPlaying) }
            reconcileTrackAndSchedule()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            sessionListeners.forEach { it.onRepeatModeChanged(repeatMode) }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            sessionListeners.forEach { it.onShuffleModeEnabledChanged(shuffleModeEnabled) }
        }

        override fun onPlayerError(error: PlaybackException) {
            sessionListeners.forEach { it.onPlayerError(error) }
        }

        override fun onPlayerErrorChanged(error: PlaybackException?) {
            sessionListeners.forEach { it.onPlayerErrorChanged(error) }
        }

        @Deprecated("Deprecated in Java")
        override fun onPositionDiscontinuity(reason: Int) {
            @Suppress("DEPRECATION")
            sessionListeners.forEach { it.onPositionDiscontinuity(reason) }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            sessionListeners.forEach { it.onPositionDiscontinuity(oldPosition, newPosition, reason) }
            resyncCurrentLineAndSchedule()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            sessionListeners.forEach { it.onPlaybackParametersChanged(playbackParameters) }
            resyncCurrentLineAndSchedule()
        }

        override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) {
            sessionListeners.forEach { it.onSeekBackIncrementChanged(seekBackIncrementMs) }
        }

        override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) {
            sessionListeners.forEach { it.onSeekForwardIncrementChanged(seekForwardIncrementMs) }
        }

        override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) {
            sessionListeners.forEach { it.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs) }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            sessionListeners.forEach { it.onVideoSizeChanged(videoSize) }
        }

        override fun onSurfaceSizeChanged(width: Int, height: Int) {
            sessionListeners.forEach { it.onSurfaceSizeChanged(width, height) }
        }

        override fun onRenderedFirstFrame() {
            sessionListeners.forEach { it.onRenderedFirstFrame() }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            sessionListeners.forEach { it.onAudioSessionIdChanged(audioSessionId) }
        }

        override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) {
            sessionListeners.forEach { it.onAudioAttributesChanged(audioAttributes) }
        }

        override fun onVolumeChanged(volume: Float) {
            sessionListeners.forEach { it.onVolumeChanged(volume) }
        }

        override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) {
            sessionListeners.forEach { it.onSkipSilenceEnabledChanged(skipSilenceEnabled) }
        }

        @Deprecated("Deprecated in Java")
        override fun onCues(cues: MutableList<Cue>) {
            @Suppress("DEPRECATION")
            sessionListeners.forEach { it.onCues(cues) }
        }

        override fun onCues(cueGroup: CueGroup) {
            sessionListeners.forEach { it.onCues(cueGroup) }
        }

        override fun onMetadata(metadata: Metadata) {
            sessionListeners.forEach { it.onMetadata(metadata) }
        }

        override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
            sessionListeners.forEach { it.onDeviceInfoChanged(deviceInfo) }
        }

        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
            sessionListeners.forEach { it.onDeviceVolumeChanged(volume, muted) }
        }
    }

    /**
     * 专供 `MediaLibrarySession` 使用的播放器包装层，仅覆写对外暴露的 [getMediaMetadata]。
     */
    val sessionPlayer: Player = object : ForwardingPlayer(delegatePlayer) {
        override fun addListener(listener: Player.Listener) {
            sessionListeners.add(listener)
        }

        override fun removeListener(listener: Player.Listener) {
            sessionListeners.remove(listener)
        }

        override fun getMediaMetadata(): Media3Metadata =
            computeEffectiveMetadata(super.getMediaMetadata())
    }

    init {
        delegatePlayer.addListener(internalListener)
        reconcileTrackAndSchedule()
    }

    /** 当前是否满足推送蓝牙歌词的环境条件。 */
    fun isPushConditionMet(): Boolean =
        !released && config.enabled && (!config.onlyWhenBluetoothConnected || isBluetoothConnected)

    fun updateConfig(newConfig: BluetoothLyricsConfig) {
        if (released || newConfig == config) return
        config = newConfig
        reconcileTrackAndSchedule(forceEmit = true)
    }

    fun updateBluetoothConnected(connected: Boolean) {
        if (released || connected == isBluetoothConnected) return
        isBluetoothConnected = connected
        reconcileTrackAndSchedule(forceEmit = true)
    }

    /**
     * 用户在歌词菜单手动编辑、搜索、刷新或删除歌词后立即同步到车机。
     */
    fun onLyricsOverridden(mediaId: String, lyrics: SemanticLyrics?) {
        if (released) return
        val currentId = delegatePlayer.currentMediaItem?.mediaId ?: return
        if (currentId != mediaId) return

        cancelLoadJob()
        loadedMediaId = mediaId
        currentTimeline = BluetoothLyricsTimeline.from(lyrics)
        resyncCurrentLineAndSchedule(forceEmit = true)
    }

    /**
     * 标签编辑器改写本地歌词后强制重新读取当前歌曲歌词。
     */
    fun reloadLyricsFor(mediaId: String) {
        if (released) return
        val currentId = delegatePlayer.currentMediaItem?.mediaId ?: return
        if (currentId != mediaId) return

        cancelLoadJob()
        loadedMediaId = null
        currentTimeline = BluetoothLyricsTimeline.EMPTY
        reconcileTrackAndSchedule(forceEmit = true)
    }

    fun release() {
        if (released) return
        released = true
        cancelTickJob()
        cancelLoadJob()
        activeLyricText = null
        currentTimeline = BluetoothLyricsTimeline.EMPTY
        loadedMediaId = null
        delegatePlayer.removeListener(internalListener)
        sessionListeners.clear()
    }

    private fun reconcileTrackAndSchedule(forceEmit: Boolean = false) {
        if (released) return

        if (!isPushConditionMet()) {
            cancelTickJob()
            cancelLoadJob()
            val hadOverride = activeLyricText != null
            activeLyricText = null
            if (hadOverride || forceEmit) {
                emitEffectiveMetadataIfChanged()
            }
            return
        }

        val currentItem = delegatePlayer.currentMediaItem
        val currentId = currentItem?.mediaId
        if (currentId == null) {
            clearLyricsState(emitRestoreIfNeeded = true)
            return
        }

        if (currentId != loadedMediaId) {
            clearLyricsState(emitRestoreIfNeeded = false)
            val appMetadata = metadataResolver(currentItem)
            if (appMetadata != null && appMetadata.id == currentId) {
                startLoadLyrics(currentId, appMetadata)
            }
            emitEffectiveMetadataIfChanged()
            return
        }

        resyncCurrentLineAndSchedule(forceEmit = forceEmit)
    }

    private fun startLoadLyrics(mediaId: String, metadata: AppMediaMetadata) {
        cancelLoadJob()
        loadedMediaId = mediaId
        val generation = ++loadGeneration
        loadLyricsJob = scope.launch {
            val loaded = try {
                withContext(ioDispatcher) { lyricsLoader(metadata) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (released || generation != loadGeneration) return@launch
            if (delegatePlayer.currentMediaItem?.mediaId != mediaId) return@launch
            if (!isPushConditionMet()) return@launch

            currentTimeline = BluetoothLyricsTimeline.from(loaded)
            resyncCurrentLineAndSchedule(forceEmit = true)
        }
    }

    private fun resyncCurrentLineAndSchedule(forceEmit: Boolean = false) {
        cancelTickJob()
        if (released) return

        val shouldShowLyric = isPushConditionMet() &&
            delegatePlayer.isPlaying &&
            !currentTimeline.isEmpty

        if (!shouldShowLyric) {
            val hadOverride = activeLyricText != null
            activeLyricText = null
            if (hadOverride || forceEmit) {
                emitEffectiveMetadataIfChanged()
            }
            return
        }

        updateActiveLineAndScheduleNext(forceEmit = forceEmit)
    }

    private fun updateActiveLineAndScheduleNext(forceEmit: Boolean = false) {
        if (released || !isPushConditionMet() || !delegatePlayer.isPlaying || currentTimeline.isEmpty) {
            val hadOverride = activeLyricText != null
            activeLyricText = null
            if (hadOverride || forceEmit) emitEffectiveMetadataIfChanged()
            return
        }

        val positionMs = delegatePlayer.currentPosition.coerceAtLeast(0L)
        val activeIndex = currentTimeline.findActiveIndex(positionMs, lookaheadMs)
        val nextLyric = if (activeIndex >= 0) {
            currentTimeline.formatLine(activeIndex, config.includeTranslation)
        } else {
            null
        }

        if (nextLyric != activeLyricText || forceEmit) {
            activeLyricText = nextLyric
            emitEffectiveMetadataIfChanged()
        }

        val nextTransitionMs = currentTimeline.nextTransitionMs(activeIndex) ?: return
        val speed = delegatePlayer.playbackParameters.speed.takeIf { it > 0f } ?: 1f
        val rawDelayMs = (((nextTransitionMs - lookaheadMs) - positionMs) / speed).roundToLong()
        val delayMs = rawDelayMs.coerceIn(MIN_TICK_DELAY_MS, MAX_TICK_DELAY_MS)

        tickJob = scope.launch {
            delay(delayMs)
            if (isActive && !released) {
                updateActiveLineAndScheduleNext(forceEmit = false)
            }
        }
    }

    private fun clearLyricsState(emitRestoreIfNeeded: Boolean) {
        cancelTickJob()
        cancelLoadJob()
        loadedMediaId = null
        currentTimeline = BluetoothLyricsTimeline.EMPTY
        val hadOverride = activeLyricText != null
        activeLyricText = null
        if (emitRestoreIfNeeded && hadOverride) {
            emitEffectiveMetadataIfChanged()
        }
    }

    private fun computeEffectiveMetadata(base: Media3Metadata): Media3Metadata {
        val lyric = activeLyricText
        if (lyric.isNullOrEmpty() || !isPushConditionMet()) return base
        return BluetoothLyricsFormatter.apply(base, lyric, config.mode)
    }

    private fun emitEffectiveMetadataIfChanged() {
        val effective = computeEffectiveMetadata(delegatePlayer.mediaMetadata)
        if (effective == lastEmittedMetadata) return
        lastEmittedMetadata = effective

        sessionListeners.forEach { it.onMediaMetadataChanged(effective) }
        if (sessionListeners.isNotEmpty()) {
            val flags = FlagSet.Builder()
                .add(Player.EVENT_MEDIA_METADATA_CHANGED)
                .build()
            val events = Player.Events(flags)
            sessionListeners.forEach { it.onEvents(sessionPlayer, events) }
        }
    }

    private fun cancelLoadJob() {
        loadGeneration++
        loadLyricsJob?.cancel()
        loadLyricsJob = null
    }

    private fun cancelTickJob() {
        tickJob?.cancel()
        tickJob = null
    }

    companion object {
        /** 最小定时推进间隔，避免异常 LRC 高频刷屏导致蓝牙车机卡顿。 */
        private const val MIN_TICK_DELAY_MS = 180L

        /** 单次最长休眠上限，长间奏期间定期核对播放进度防止漂移。 */
        private const val MAX_TICK_DELAY_MS = 15_000L
    }
}

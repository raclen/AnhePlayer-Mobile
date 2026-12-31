/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.playback

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.SQLException
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Binder
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import android.widget.Toast
import androidx.compose.runtime.snapshots.Snapshot
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY
import androidx.media3.common.Player.EVENT_TIMELINE_CHANGED
import androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
import androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
import androidx.media3.common.Player.REPEAT_MODE_ALL
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.REPEAT_MODE_ONE
import androidx.media3.common.Player.STATE_IDLE
import androidx.media3.common.Timeline
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlaybackStats
import androidx.media3.exoplayer.analytics.PlaybackStatsListener
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioOffloadSupportProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.CommandButton.ICON_UNDEFINED
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import com.dd3boh.outertune.MainActivity
import com.dd3boh.outertune.R
import com.dd3boh.outertune.cache.AppCacheManager
import com.dd3boh.outertune.constants.AudioDecoderKey
import com.dd3boh.outertune.constants.AudioFadeDurationMsKey
import com.dd3boh.outertune.constants.AudioFadeEnabledKey
import com.dd3boh.outertune.constants.AudioGaplessOffloadKey
import com.dd3boh.outertune.constants.AudioNormalizationKey
import com.dd3boh.outertune.constants.AutoResumeOnStartupKey
import com.dd3boh.outertune.constants.AudioOffloadKey
import com.dd3boh.outertune.constants.AutoLoadMoreKey
import com.dd3boh.outertune.constants.BluetoothLyricsEnabledKey
import com.dd3boh.outertune.constants.BluetoothLyricsIncludeTranslationKey
import com.dd3boh.outertune.constants.BluetoothLyricsModeKey
import com.dd3boh.outertune.constants.BluetoothLyricsOnlyWhenBluetoothConnectedKey
import com.dd3boh.outertune.constants.ENABLE_FFMETADATAEX
import com.dd3boh.outertune.constants.KeepAliveKey
import com.dd3boh.outertune.constants.KugouPlaybackQualityKey
import com.dd3boh.outertune.constants.DEFAULT_LX_AUTO_SWITCH_SOURCE
import com.dd3boh.outertune.constants.LxActiveSourceIdKey
import com.dd3boh.outertune.constants.LxAutoSwitchSourceKey
import com.dd3boh.outertune.constants.LxSourceListKey
import com.dd3boh.outertune.constants.LxSourceSelectionRevisionKey
import com.dd3boh.outertune.constants.MAX_PLAYER_CONSECUTIVE_ERR
import com.dd3boh.outertune.constants.MaxQueuesKey
import com.dd3boh.outertune.constants.MediaSessionConstants.CommandToggleLike
import com.dd3boh.outertune.constants.MediaSessionConstants.CommandToggleRepeatMode
import com.dd3boh.outertune.constants.MediaSessionConstants.CommandToggleShuffle
import com.dd3boh.outertune.constants.PauseListenHistoryKey
import com.dd3boh.outertune.constants.PersistentQueueKey
import com.dd3boh.outertune.constants.PlaybackErrorDialogDismissedDayKey
import com.dd3boh.outertune.constants.PlayerVolumeKey
import com.dd3boh.outertune.constants.RepeatModeKey
import com.dd3boh.outertune.constants.ScanPathsKey
import com.dd3boh.outertune.constants.ShuffleModeKey
import com.dd3boh.outertune.constants.SkipOnErrorKey
import com.dd3boh.outertune.constants.SkipSilenceKey
import com.dd3boh.outertune.constants.StopMusicOnTaskClearKey
import com.dd3boh.outertune.constants.minPlaybackDurKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.Event
import com.dd3boh.outertune.di.AppModule.PlayerCache
import com.dd3boh.outertune.extensions.SilentHandler
import com.dd3boh.outertune.extensions.collect
import com.dd3boh.outertune.extensions.collectLatest
import com.dd3boh.outertune.extensions.currentMetadata
import com.dd3boh.outertune.extensions.findNextMediaItemById
import com.dd3boh.outertune.extensions.metadata
import com.dd3boh.outertune.extensions.playbackTraceNumber
import com.dd3boh.outertune.extensions.playbackLocatorUri
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.extensions.setOffloadEnabled
import com.dd3boh.outertune.lyrics.LyricsHelper
import com.dd3boh.outertune.models.HybridCacheDataSinkFactory
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.artistDisplayText
import com.dd3boh.outertune.models.PlaybackPathFailure
import com.dd3boh.outertune.models.PlaybackPathStatus
import com.dd3boh.outertune.models.PlaybackPlatform
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.downloadManager.AudioFormatDetector
import com.dd3boh.outertune.playback.qmc.QmcDecryptingDataSource
import com.dd3boh.outertune.playback.qmc.QmcFormatDetector
import com.dd3boh.outertune.playback.qmc.QmcKeyException
import com.dd3boh.outertune.playback.qmc.QmcMemoryKeyStore
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.playback.queues.Queue
import com.dd3boh.outertune.playback.wma.DocumentWmaInput
import com.dd3boh.outertune.playback.wma.FileWmaInput
import com.dd3boh.outertune.playback.wma.WmaPlaybackCache
import com.dd3boh.outertune.playback.wma.WmaPlaybackDataSource
import com.dd3boh.outertune.playback.wma.authorizedWmaDocument
import com.dd3boh.outertune.playback.wma.isWmaName
import com.dd3boh.outertune.source.PlaybackUrlResolutionException
import com.dd3boh.outertune.source.ServerPlaybackResolutionException
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.SourceResolver
import com.dd3boh.outertune.source.kugou.KugouAccountStatus
import com.dd3boh.outertune.source.kugou.KugouConcept
import com.dd3boh.outertune.source.kugou.KugouPlaybackAccess
import com.dd3boh.outertune.source.kugou.KugouPlaybackProtocol
import com.dd3boh.outertune.source.kugou.KugouResolvedStream
import com.dd3boh.outertune.source.subsonic.ServerStreamException
import com.dd3boh.outertune.source.subsonic.ServerStreamFailure
import com.dd3boh.outertune.source.subsonic.SubsonicStreamResponse
import com.dd3boh.outertune.source.lx.LxPlaybackFallbackResult
import com.dd3boh.outertune.source.lx.LxPlaybackFallbackStage
import com.dd3boh.outertune.source.lx.LxPlaybackSourceRecoveryClient
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.LxSourceItem
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.source.lx.LxSourceSelection
import com.dd3boh.outertune.source.lx.LxTrialAudioException
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.CoilBitmapLoader
import com.dd3boh.outertune.utils.NetworkConnectivityObserver
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.enumPreference
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.playerCoroutine
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.outertune.utils.scanners.uriListFromString
import com.dd3boh.wma.JniWmaPreparer
import com.dd3boh.wma.WmaException
import com.dd3boh.wma.WmaFailure
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.AndroidEntryPoint
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject
import kotlin.math.min
import kotlin.math.pow

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@AndroidEntryPoint
class MusicService : MediaLibraryService(),
    Player.Listener,
    PlaybackStatsListener.Callback {
    val TAG = MusicService::class.simpleName.toString()

    @Inject
    lateinit var database: MusicDatabase
    private val scope = CoroutineScope(Dispatchers.Main)
    private val offloadScope = CoroutineScope(playerCoroutine)
    private val historyDispatcher = Dispatchers.IO.limitedParallelism(1)
    private var audioFocusJob: Job? = null
    private var queueLoadJob: Job? = null
    private var kugouRadioAutoLoadJob: Job? = null
    private var kugouQualityJob: Job? = null
    private var kugouRadioActiveLoadKey: KugouRadioLoadKey? = null
    private var kugouRadioLastAttempt: KugouRadioAutoLoadState? = null
    private var networkWatchJob: Job? = null

    // Critical player components
    @Inject
    lateinit var downloadUtil: DownloadUtil

    @Inject
    lateinit var lyricsHelper: LyricsHelper

    @Inject
    lateinit var mediaLibrarySessionCallback: MediaLibrarySessionCallback

    private val binder = MusicBinder()
    private lateinit var connectivityManager: ConnectivityManager

    val qbInit = MutableStateFlow(false)
    var queueBoard = MutableStateFlow(QueueBoard(this, maxQueues = 1))
    var queuePlaylistId: String? = null

    @Inject
    @PlayerCache
    lateinit var playerCache: SimpleCache

    @Inject
    lateinit var cacheManager: AppCacheManager

    // 本地 WMA 首播缓存：512 MiB LRU，失败或取消都不发布半成品。
    private val wmaPlaybackCache by lazy {
        WmaPlaybackCache(JniWmaPreparer, File(cacheDir, "wma-pcm"))
    }

    private lateinit var exoPlayer: ExoPlayer
    lateinit var player: Player
    private lateinit var audioFadeController: AudioFadeController
    private lateinit var bluetoothAudioMonitor: BluetoothAudioOutputMonitor
    private lateinit var bluetoothLyricsController: BluetoothLyricsController
    lateinit var equalizerController: EqualizerController
    private lateinit var mediaSession: MediaLibrarySession
    private var selfControllerFuture: ListenableFuture<MediaController>? = null
    private var isShuttingDownForExit = false

    // Player components
    private lateinit var connectivityObserver: NetworkConnectivityObserver
    val waitingForNetworkConnection = MutableStateFlow(false)

    lateinit var sleepTimer: SleepTimer

    // Player vars
    val currentMediaMetadata = MutableStateFlow<MediaMetadata?>(null)
    private val audioDetailsTracker = PlaybackAudioDetailsTracker<MusicTarget>()
    internal val currentAudioDetails = audioDetailsTracker.state
    private class AudioDetailsTarget(val target: MusicTarget)
    @Volatile private var audioDetailsTarget: AudioDetailsTarget? = null

    private val currentSong = currentMediaMetadata.flatMapLatest { mediaMetadata ->
        database.song(mediaMetadata?.id)
    }.stateIn(offloadScope, SharingStarted.Lazily, null)

    private val currentFormat = currentMediaMetadata.flatMapLatest { mediaMetadata ->
        database.format(mediaMetadata?.id)
    }

    private val normalizeFactor = MutableStateFlow(1f)

    private var audioDecoder = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
    private var isGaplessOffloadAllowed = false
    val playerVolume = MutableStateFlow(1f)

    private var isAudioEffectSessionOpened = false

    var consecutivePlaybackErr = 0

    private data class ConceptStreamCache(
        val stream: KugouResolvedStream,
        val quality: String,
        val accountScope: String?,
        val candidate: Int = 0,
    )
    private val conceptRouteLock = Any()
    private val conceptStreams = LruCache<Uri, ConceptStreamCache>(64)
    private val conceptRetries = LruCache<Uri, Int>(64)
    private val conceptStandardRoutes = LruCache<Uri, String>(64)
    private var conceptQualityRevision = 0L
    private var conceptPreferredQuality = KugouPlaybackProtocol.DEFAULT_QUALITY
    private data class ConceptPreload(val mediaId: String, val sourceData: String?, val route: ConceptStreamCache) {
        fun matches(song: MediaMetadata) = mediaId == song.id && sourceData == song.sourceData
    }
    private var conceptPreload: ConceptPreload? = null

    /** 在线歌曲解析出的地址只在内存中短期复用。 */
    private data class SongStreamCache(val first: String, val second: Long, val sourceItem: LxSourceItem?)
    private val songUrlCache = java.util.concurrent.ConcurrentHashMap<String, SongStreamCache>()
    private val originalPlaybackSources = java.util.concurrent.ConcurrentHashMap<Uri, LxSourceItem>()
    // 路由由加载线程实际选出，不在主线程或看门狗里额外扫描下载目录。
    private val onlinePlaybackRoutes = LruCache<Uri, Boolean>(64)
    // 替代平台只改变加载路由，不替换队列、数据库或系统通知里的原曲身份。
    private val fallbackPlaybackRoutes = java.util.concurrent.ConcurrentHashMap<Uri, LxPlaybackFallbackResult>()
    private lateinit var rejectedPlaybackCache: RejectedPlaybackCache
    private var incompleteAudioJob: Job? = null
    private val incompleteAudioGuard = PlaybackRecoveryGuard<MusicTarget>()
    private class IncompleteAudioCheck(val target: MusicTarget, var token: PlaybackRecoveryGuard.Token<MusicTarget>)
    private var incompleteAudioCheck: IncompleteAudioCheck? = null
    private var handlingIncompleteAudio = false
    private var seekedCompletenessTarget: MusicTarget? = null

    // 在线播放与音乐服务器播放时预加载队列下一首：提前解析取流地址、歌词并整首预加载音频。
    private class NextTrackPreloadTarget(
        val windowUid: Any,
        val mediaId: String,
        val source: String?,
        val sourceData: String?,
        val song: MediaMetadata,
    ) {
        fun matches(other: NextTrackPreloadTarget?): Boolean = other != null &&
            other.windowUid == windowUid && other.mediaId == mediaId &&
            other.source == source && other.sourceData == sourceData
    }
    private class ServerPreloadFile(
        val mediaId: String,
        val accountScope: String,
        val file: File,
    )
    private var nextTrackPreloadTarget: NextTrackPreloadTarget? = null
    private var nextTrackPreloadJob: Job? = null
    @Volatile private var serverPreloadReady: ServerPreloadFile? = null
    @Volatile private var serverPreloadActive: ServerPreloadFile? = null
    // 预取洛雪音频复用同一 OkHttpClient 连接池；音乐服务器预取单独经过 Subsonic 响应校验拦截器。
    private val preloadHttpClient by lazy { OkHttpClient.Builder().build() }
    private val serverPreloadHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(SubsonicStreamResponse)
            .retryOnConnectionFailure(false)
            .build()
    }

    // 歌曲可以重复入队；恢复只认当前原生队列窗口，不能用歌曲 ID 代替条目身份。
    private data class MusicTarget(val windowUid: Any, val mediaId: String, val locator: Uri?)
    private class OnlineAttempt(val target: MusicTarget, now: Long, position: Long, fallback: Boolean = false,
        startupBudgetMs: Long = 8_000L) {
        val progress = OnlinePlaybackProgress(now, position, if (fallback) startupBudgetMs else OnlinePlaybackProgress.STARTUP_TIMEOUT_MS)
    }

    private class SourceRecoveryAttempt(
        val token: PlaybackRecoveryGuard.Token<MusicTarget>,
        val error: PlaybackException,
    ) {
        var client: LxPlaybackSourceRecoveryClient? = null
        var snapshot: LxSourceRuntime.SourceSnapshot? = null
        var sourceItems: List<LxSourceItem> = emptyList()
        var confirmedPlayback = false
        var promotingDefault = false
        var promotedSourceId: String? = null
        var promotionJob: Job? = null
        var selectionJob: Job? = null
    }
    private val sourceRecoveryGuard = PlaybackRecoveryGuard<MusicTarget>(90_000L)
    private var autoSwitchSource = DEFAULT_LX_AUTO_SWITCH_SOURCE
    private var autoSwitchJob: Job? = null
    private var sourceRecovery: SourceRecoveryAttempt? = null
    private var sourceRecoveryJob: Job? = null
    private var sourceRecoveryDeadlineJob: Job? = null
    private val playbackPathTracker = PlaybackPathTracker<MusicTarget>()
    val playbackPath = playbackPathTracker.state
    private val playbackHistoryTracker = PlaybackHistoryTracker<MusicTarget>()
    private var refreshedLxTarget: MusicTarget? = null
    private var suppressedRecoveryTarget: MusicTarget? = null

    private data class KugouRadioLoadKey(
        val queueId: Long,
        val queueRevision: Long,
        val mode: com.dd3boh.outertune.source.kugou.KugouRadioMode,
    )

    private data class KugouRadioAutoLoadState(
        val queueId: Long,
        val queueRevision: Long,
        val mode: com.dd3boh.outertune.source.kugou.KugouRadioMode,
        val queueSize: Int,
        val currentIndex: Int,
        val completedAtMs: Long,
        val addedCount: Int,
    )

    private var onlineAttempt: OnlineAttempt? = null
    private var musicWatchdog: Job? = null
    private var waitingNetworkTarget: MusicTarget? = null

    private var previousTransitionId: String? = null

    val playbackErrorDialogInfo = MutableStateFlow<com.dd3boh.outertune.models.PlaybackErrorDialogInfo?>(null)
    private var playbackErrorDialogDismissedDay: Long? = null

    fun dismissPlaybackErrorDialog() {
        playbackErrorDialogInfo.value = null
    }

    fun dismissPlaybackErrorDialogForToday() {
        val today = LocalDate.now().toEpochDay()
        // 先更新内存，避免 DataStore 写入完成前再次弹出；持久化后重启仍有效。
        playbackErrorDialogDismissedDay = today
        dismissPlaybackErrorDialog()
        scope.launch(SilentHandler) {
            dataStore.edit { preferences ->
                preferences[PlaybackErrorDialogDismissedDayKey] = today
            }
        }
    }

    private fun notifyPlaybackError(error: PlaybackException? = null, safeDetail: String? = null) {
        val dismissedDay = playbackErrorDialogDismissedDay
            ?: dataStore.get(PlaybackErrorDialogDismissedDayKey, Long.MIN_VALUE).also {
                playbackErrorDialogDismissedDay = it
            }
        // 每次错误都按设备本地自然日判断，跨天无需重启即可恢复提醒。
        if (dismissedDay == LocalDate.now().toEpochDay()) return

        val currentSong = player.currentMetadata
            ?: currentMediaMetadata.value?.takeIf { it.id == player.currentMediaItem?.mediaId }
            ?: player.currentMediaItem?.mediaId?.let { id ->
                queueBoard.value.getCurrentQueue()?.findSong(id)
            }
            ?: queueBoard.value.getCurrentQueue()?.getCurrentSong()

        val isLocal = currentSong?.isLocal == true
        val source = currentSong?.source
        val platformName = when {
            isLocal -> "本地音乐"
            SourceCapabilities.isSubsonic(source) || SourceCapabilities.isSubsonicMediaId(player.currentMediaItem?.mediaId) ->
                PlaybackPlatform.MUSIC_SERVER.displayName
            com.dd3boh.outertune.source.SourceCapabilities.isConcept(source) -> "酷狗概念版"
            source == "kg" -> "酷狗音乐"
            source == "wy" -> "网易云音乐"
            source == "tx" -> "QQ 音乐"
            source == "kw" -> "酷我音乐"
            source == "qs" -> "汽水音乐"
            !source.isNullOrBlank() -> source
            else -> "当前平台"
        }

        val detail = safeDetail ?: if (SourceCapabilities.isConcept(source) && error != null) {
            com.dd3boh.outertune.source.kugou.KugouPlaybackProtocol.safeFailure(error)
        } else null

        playbackErrorDialogInfo.value = com.dd3boh.outertune.models.PlaybackErrorDialogInfo(
            songTitle = currentSong?.title,
            artistName = currentSong?.artistDisplayText(),
            platformName = platformName,
            source = source,
            isLocal = isLocal,
            detailMessage = detail,
            errorCode = error?.errorCode,
            errorMessage = detail,
        )
    }

    override fun onCreate() {
        Log.i(TAG, "Starting MusicService")
        super.onCreate()
        rejectedPlaybackCache = RejectedPlaybackCache(playerCache) { evict -> offloadScope.launch { evict() } }
        clearServerPreloadDir()

        // Service 构造时尚未绑定 Context，持久化设置必须在 onCreate 中读取，并先于播放器初始化。
        audioDecoder = dataStore.get(AudioDecoderKey, DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
        isGaplessOffloadAllowed = dataStore.get(AudioGaplessOffloadKey, false)
        playerVolume.value = dataStore.get(PlayerVolumeKey, 1f).coerceIn(0f, 1f)
        val initialFadeEnabled = dataStore.get(AudioFadeEnabledKey, AudioFadeMath.DEFAULT_ENABLED)
        autoSwitchSource = dataStore.get(LxAutoSwitchSourceKey, DEFAULT_LX_AUTO_SWITCH_SOURCE)
        conceptPreferredQuality = KugouPlaybackProtocol.normalizeQuality(
            dataStore.get(KugouPlaybackQualityKey, KugouPlaybackProtocol.DEFAULT_QUALITY),
        )
        val initialFadeDurationMs = dataStore.get(AudioFadeDurationMsKey, AudioFadeMath.DEFAULT_DURATION_MS)
        val handleAudioFocus = handlesAudioFocus()

        exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(createDataSourceFactory()).setLoadErrorHandlingPolicy(MusicLoadErrorPolicy())
            )
            .setRenderersFactory(createRenderersFactory(isGaplessOffloadAllowed))
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), handleAudioFocus
            )
            .setSeekBackIncrementMs(5000)
            .setSeekForwardIncrementMs(5000)
            .build()
            .apply {
                // 主动分配音频会话 ID：会话未分配（0）时，部分设备无法创建均衡器等音效
                val audioSessionId = getSystemService<AudioManager>()?.generateAudioSessionId()
                if (audioSessionId != null && audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                    setAudioSessionId(audioSessionId)
                }

                // 队列已经按自己的 shuffleIndex 排序，Media3 只负责暴露全局开关，不能再随机一次。
                setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(0))
                shuffleModeEnabled = dataStore.get(ShuffleModeKey, false)

                // listeners
                addListener(this@MusicService)
                addAnalyticsListener(PlaybackStatsListener(false, this@MusicService))
                addAnalyticsListener(object : AnalyticsListener {
                    override fun onAudioInputFormatChanged(
                        eventTime: AnalyticsListener.EventTime,
                        format: Format,
                        decoderReuseEvaluation: DecoderReuseEvaluation?,
                    ) {
                        val target = audioDetailsEventTarget(eventTime) ?: return
                        beginAudioDetails(target)
                        audioDetailsTracker.format(target, format.toAudioStreamDetails())
                    }

                    override fun onLoadCompleted(
                        eventTime: AnalyticsListener.EventTime,
                        loadEventInfo: LoadEventInfo,
                        mediaLoadData: MediaLoadData,
                    ) {
                        if (mediaLoadData.dataType != C.DATA_TYPE_MEDIA) return
                        val target = audioDetailsEventTarget(eventTime) ?: return
                        // 唯一 locator 的资源大小已在 open 时上报，不能让旧加载完成事件覆盖换源后的值。
                        if (target.locator.playbackTraceNumber() != null) return
                        beginAudioDetails(target)
                        val spec = loadEventInfo.dataSpec
                        val size = audioResourceSize(loadEventInfo.responseHeaders, spec.position, spec.length, C.LENGTH_UNSET.toLong())
                        if (size != null) audioDetailsTracker.size(target, size)
                    }
                })

                // misc
                setOffloadEnabled(dataStore.get(AudioOffloadKey, false))
            }
        audioFadeController = AudioFadeController(
            exoPlayer = exoPlayer,
            scope = scope,
            initialEnabled = initialFadeEnabled,
            initialDurationMs = initialFadeDurationMs,
            initialBaseVolume = playerVolume.value,
        )
        player = audioFadeController.player
        sleepTimer = SleepTimer(scope, player)
        player.addListener(sleepTimer)
        audioFocusJob = observeAudioFocus(exoPlayer, handleAudioFocus)
        playbackHandoff.onRadioSelected = ::pauseForRadio

        val initialBluetoothLyricsConfig = BluetoothLyricsConfig(
            enabled = dataStore.get(BluetoothLyricsEnabledKey, false),
            mode = BluetoothLyricsMode.fromStoredValue(
                dataStore.get(BluetoothLyricsModeKey, BluetoothLyricsMode.TITLE.name)
            ),
            includeTranslation = dataStore.get(BluetoothLyricsIncludeTranslationKey, false),
            onlyWhenBluetoothConnected = dataStore.get(BluetoothLyricsOnlyWhenBluetoothConnectedKey, true),
        )
        bluetoothAudioMonitor = BluetoothAudioOutputMonitor(this) { connected ->
            if (::bluetoothLyricsController.isInitialized) {
                bluetoothLyricsController.updateBluetoothConnected(connected)
            }
        }
        bluetoothLyricsController = BluetoothLyricsController(
            delegatePlayer = player,
            scope = scope,
            lyricsLoader = { metadata -> lyricsHelper.getLyrics(metadata) },
            metadataResolver = { item ->
                item.metadata
                    ?: currentMediaMetadata.value?.takeIf { it.id == item.mediaId }
            },
            initialConfig = initialBluetoothLyricsConfig,
            initialBluetoothConnected = bluetoothAudioMonitor.isConnected,
        )
        bluetoothAudioMonitor.start()

        mediaLibrarySessionCallback.apply {
            service = this@MusicService
            toggleLike = ::toggleLike
            toggleLibrary = ::toggleLibrary
        }

        mediaSession = MediaLibrarySession.Builder(this, bluetoothLyricsController.sessionPlayer, mediaLibrarySessionCallback)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            // 使用 CacheBitmapLoader 缓存同曲封面，避免蓝牙歌词切行时重复解码或封面闪烁。
            .setBitmapLoader(CacheBitmapLoader(CoilBitmapLoader(this)))
            .build()

        player.repeatMode = dataStore.get(RepeatModeKey, REPEAT_MODE_OFF)

        scope.launch {
            val initialAccount = com.dd3boh.outertune.source.kugou.KugouConcept.accountState.value
            var previousAccount = initialAccount.accountScope
            var restoredAccountObserved = initialAccount.status != com.dd3boh.outertune.source.kugou.KugouAccountStatus.RESTORING
            com.dd3boh.outertune.source.kugou.KugouConcept.accountState.collect { account ->
                if (account.status != com.dd3boh.outertune.source.kugou.KugouAccountStatus.RESTORING) {
                    if (restoredAccountObserved && previousAccount != account.accountScope) {
                        AppLogManager.i(TAG, "酷狗账号变化，清空概念版播放缓存")
                        kugouRadioAutoLoadJob?.cancel()
                        kugouRadioActiveLoadKey = null
                        kugouRadioLastAttempt = null
                        resetConceptRoutes()
                        if (com.dd3boh.outertune.source.SourceCapabilities.isConcept(currentMediaMetadata.value?.source)) {
                            player.stop()
                        }
                    }
                    if (account.status == com.dd3boh.outertune.source.kugou.KugouAccountStatus.EXPIRED &&
                        com.dd3boh.outertune.source.SourceCapabilities.isConcept(currentMediaMetadata.value?.source)) {
                        AppLogManager.i(TAG, "酷狗登录已失效，停止概念版播放")
                        kugouRadioAutoLoadJob?.cancel()
                        kugouRadioActiveLoadKey = null
                        kugouRadioLastAttempt = null
                        resetConceptRoutes()
                        player.stop()
                    }
                    previousAccount = account.accountScope
                    restoredAccountObserved = true
                }
            }
        }

        // 应用内均衡器：绑定播放器音频会话，设置变化由 DataStore 驱动
        equalizerController = EqualizerController(this, exoPlayer, scope)
        equalizerController.start()

        // Keep a connected controller so that notification works
        val sessionToken = SessionToken(this, ComponentName(this, MusicService::class.java))
        val controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
        selfControllerFuture = controllerFuture
        controllerFuture.addListener({
            if (!controllerFuture.isCancelled) {
                runCatching { controllerFuture.get() }
            }
        }, MoreExecutors.directExecutor())

        autoSwitchJob = scope.launch {
            dataStore.data.map { LxSourceSelection.autoSwitchEnabled(it) }.distinctUntilChanged().collect { enabled ->
                autoSwitchSource = enabled
                if (!enabled) sourceRecovery?.let(::stopPendingSourceRecovery)
            }
        }

        // 音质设置改变后，不能让当前 MediaPeriod 继续沿用旧的酷狗地址/音质。
        kugouQualityJob = scope.launch {
            dataStore.data
                .map { KugouPlaybackProtocol.normalizeQuality(it[KugouPlaybackQualityKey] ?: KugouPlaybackProtocol.DEFAULT_QUALITY) }
                .distinctUntilChanged()
                .collect(::reloadCurrentKugouPlaybackForQualityChange)
        }

        connectivityManager = getSystemService()!!
        connectivityObserver = NetworkConnectivityObserver(this, defaultNetworkOnly = true)
        networkWatchJob = scope.launch {
            connectivityObserver.networkStatus.collect {
                val target = waitingNetworkTarget ?: return@collect
                if (!hasNetwork()) return@collect
                clearNetworkWait()
                if (player.playWhenReady && !playbackHandoff.isRadioSelected && target == currentMusicTarget()) {
                    player.prepare()
                }
            }
        }

        currentSong.collect(scope) {
            updateNotification()
        }

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(
                this@MusicService,
                { NOTIFICATION_ID },
                CHANNEL_ID,
                R.string.music_player
            )
                .apply {
                    setSmallIcon(R.drawable.small_icon)
                }
        )

        // lateinit tasks
        offloadScope.launch {
            Log.i(TAG, "Launching MusicService offloadScope tasks")
            if (!qbInit.value) {
                initQueue()
            }

            combine(playerVolume, normalizeFactor) { playerVolume, normalizeFactor ->
                playerVolume * normalizeFactor
            }.collectLatest(scope) {
                withContext(Dispatchers.Main) {
                    audioFadeController.setBaseVolume(it)
                }
            }

            combine(
                dataStore.data
                    .map { it[AudioFadeEnabledKey] ?: AudioFadeMath.DEFAULT_ENABLED }
                    .distinctUntilChanged(),
                dataStore.data
                    .map { it[AudioFadeDurationMsKey] ?: AudioFadeMath.DEFAULT_DURATION_MS }
                    .distinctUntilChanged(),
            ) { enabled, durationMs ->
                enabled to durationMs
            }.collectLatest(scope) { (enabled, durationMs) ->
                withContext(Dispatchers.Main) {
                    audioFadeController.updateConfig(enabled, durationMs)
                }
            }

            dataStore.data
                .map { prefs ->
                    BluetoothLyricsConfig(
                        enabled = prefs[BluetoothLyricsEnabledKey] ?: false,
                        mode = BluetoothLyricsMode.fromStoredValue(prefs[BluetoothLyricsModeKey]),
                        includeTranslation = prefs[BluetoothLyricsIncludeTranslationKey] ?: false,
                        onlyWhenBluetoothConnected = prefs[BluetoothLyricsOnlyWhenBluetoothConnectedKey] ?: true,
                    )
                }
                .distinctUntilChanged()
                .collectLatest(scope) { config ->
                    withContext(Dispatchers.Main) {
                        bluetoothLyricsController.updateConfig(config)
                    }
                }

            playerVolume.debounce(1000).collect(scope) { volume ->
                dataStore.edit { settings ->
                    settings[PlayerVolumeKey] = volume
                }
            }

            dataStore.data
                .map { it[SkipSilenceKey] ?: false }
                .distinctUntilChanged()
                .collectLatest(scope) {
                    withContext(Dispatchers.Main) {
                        exoPlayer.skipSilenceEnabled = it
                    }
                }

            combine(
                currentFormat,
                dataStore.data
                    .map { it[AudioNormalizationKey] ?: true }
                    .distinctUntilChanged()
            ) { format, normalizeAudio ->
                format to normalizeAudio
            }.collectLatest(scope) { (format, normalizeAudio) ->
                normalizeFactor.value = if (normalizeAudio && format?.loudnessDb != null) {
                    min(10f.pow(-format.loudnessDb.toFloat() / 20), 1f)
                } else {
                    1f
                }
            }


        }
    }


// Library functions

    private suspend fun recoverSong(mediaId: String) {
        val song = database.song(mediaId).first()
        val mediaMetadata = withContext(Dispatchers.Main) {
            player.findNextMediaItemById(mediaId)?.metadata
        } ?: return
        val duration = song?.song?.duration?.takeIf { it != -1 }
            ?: mediaMetadata.duration.takeIf { it != -1 }
            ?: -1
        database.query {
            if (song == null) insert(mediaMetadata.copy(duration = duration))
            else if (song.song.duration == -1) update(song.song.copy(duration = duration))
        }
    }

    fun toggleLibrary() {
        database.query {
            currentSong.value?.let {
                update(it.song.toggleLibrary())
            }
        }
    }

    fun toggleLike() {
        database.query {
            currentSong.value?.let {
                val song = it.song.toggleLike()
                update(song)

            }
        }
    }



// Queue

    private fun rememberQueuePosition() {
        val current = queueBoard.value.getCurrentQueue() ?: return
        if (player.currentMediaItem != null && player.mediaItemCount == current.getSize()) {
            current.setCurrentQueuePos(player.currentMediaItemIndex)
            current.lastSongPos = player.currentPosition
        }
    }

    internal fun switchToQueue(queue: MultiQueueObject) {
        val board = queueBoard.value
        if (board.getCurrentQueue() === queue || queue.queue.isEmpty() || board.masterQueues.none { it === queue }) return
        val resume = player.playWhenReady
        rememberQueuePosition()
        queueLoadJob?.cancel()
        kugouRadioAutoLoadJob?.cancel()
        playbackHandoff.selectMusic()
        val start = board.prepareQueueForPlayback(queue, QueueStartOrder.RESTORE)
        queuePlaylistId = queue.playlistId
        player.setMediaItems(queue.getCurrentQueueShuffled().map { it.toMediaItem() }, start, queue.lastSongPos)
        player.prepare()
        player.playWhenReady = resume
    }

    internal fun clearCurrentQueue(queue: MultiQueueObject) {
        val board = queueBoard.value
        if (board.getCurrentQueue() !== queue) return
        queueLoadJob?.cancel()
        kugouRadioAutoLoadJob?.cancel()
        player.pause()
        player.clearMediaItems()
        board.deleteQueue(queue)
        board.getCurrentQueue()?.let { previous ->
            queuePlaylistId = previous.playlistId
            board.setCurrQueue(previous, false)
            player.pause()
        }
    }

    internal fun removeCurrentQueueSongs(indices: Set<Int>): Boolean {
        val board = queueBoard.value
        val queue = board.getCurrentQueue() ?: return false
        if (indices.isEmpty() || indices.any { it !in queue.getCurrentQueueShuffled().indices }) return false
        if (indices.size == queue.getSize()) {
            clearCurrentQueue(queue)
            return true
        }

        val wasPlaying = player.playWhenReady
        val currentIndex = if (player.mediaItemCount > 0) player.currentMediaItemIndex else queue.getQueuePosShuffled()
        val currentRemoved = currentIndex in indices
        val oldPosition = player.currentPosition
        val timelineMatches = player.mediaItemCount == queue.getSize()
        if (!board.removeSongs(queue, indices)) return false
        if (timelineMatches) {
            indices.sortedDescending().forEach(player::removeMediaItem)
            if (currentRemoved) player.seekTo(queue.getQueuePosShuffled().coerceIn(0, queue.getSize() - 1), C.TIME_UNSET)
            queue.lastSongPos = if (currentRemoved) C.TIME_UNSET else oldPosition
        } else {
            queue.lastSongPos = if (currentRemoved) C.TIME_UNSET else oldPosition
            board.syncCurrentQueueAfterRemoval(queue)
        }
        player.playWhenReady = wasPlaying
        return true
    }

    /**
     * Play a queue.
     *
     * @param queue Queue to play.
     * @param playWhenReady
     * @param shouldResume Set to true for the player should resume playing at the current song's last save position or
     * false to start from the beginning.
     * @param replace Replace media items instead of the underlying logic
     * @param title Title override for the queue. If this value us unspecified, this method takes the value from queue.
     * If both are unspecified, the title will default to "Queue".
     */
    fun playQueue(
        queue: Queue,
        playWhenReady: Boolean = true,
        shouldResume: Boolean = false,
        replace: Boolean = false,
        isRadio: Boolean = false,
        title: String? = null
    ) {
        rememberQueuePosition()
        if (playWhenReady) playbackHandoff.selectMusic()
        queueLoadJob?.cancel()
        kugouRadioAutoLoadJob?.cancel()
        kugouRadioActiveLoadKey = null
        kugouRadioLastAttempt = null
        if (!qbInit.value) {
            runBlocking(Dispatchers.IO) {
                initQueue()
            }
        }

        var queueTitle = title
        queuePlaylistId = queue.playlistId
        var q: MultiQueueObject? = null
        val preloadItem = queue.preloadItem
        // 保持独立的队列加载任务，但在切换播放来源或销毁服务时取消。
        queueLoadJob = CoroutineScope(Dispatchers.Main).launch {
            Log.d(TAG, "playQueue: Resolving additional queue data...")
            try {
                if (preloadItem != null) {
                    q = queueBoard.value.addQueue(
                        queueTitle ?: "Radio\u2060temp",
                        listOf(preloadItem),
                        replace = replace,
                        saveToDb = false,
                    )
                    queueBoard.value.loadQueue(q, true, QueueStartOrder.SELECTED)
                }

                val initialStatus = withContext(Dispatchers.IO) { queue.getInitialStatus() }
                ensureActive()
                // do not find a title if an override is provided
                if ((title == null) && initialStatus.title != null) {
                    queueTitle = initialStatus.title

                    if (preloadItem != null && q != null) {
                        queueBoard.value.renameQueue(q!!, queueTitle)
                    }
                }

                val items = ArrayList<MediaMetadata>()
                Log.d(TAG, "playQueue: Queue initial status item count: ${initialStatus.items.size}")
                if (!initialStatus.items.isEmpty()) {
                    if (preloadItem != null) {
                        items.add(preloadItem)
                        items.addAll(initialStatus.items.subList(1, initialStatus.items.size))
                    } else {
                        items.addAll(initialStatus.items)
                    }
                    // QueueBoard 沿用 playlistId 字段持久化标记；仅传入专区电台 ID，其他队列行为不变。
                    val conceptRadioId = queue.playlistId?.takeIf { id ->
                        items.all { it.source == "kg_concept" } &&
                            com.dd3boh.outertune.source.kugou.KugouRadioMode.fromQueue(id, null, items.firstOrNull()?.source) != null
                    }
                    val q = queueBoard.value.addQueue(
                        queueTitle ?: getString(R.string.queue),
                        items,
                        startIndex = initialStatus.mediaItemIndex,
                        replace = replace || preloadItem != null,
                        continuationEndpoint = if (isRadio) items.takeLast(4).shuffled().first().id else conceptRadioId,
                        saveToDb = false,
                    )
                    val startOrder = if (queue.startShuffled) QueueStartOrder.RANDOM else QueueStartOrder.SELECTED
                    queueBoard.value.loadQueue(q, shouldResume, startOrder)
                    val requested = items.getOrNull(initialStatus.mediaItemIndex)
                    if (SourceCapabilities.isSubsonic(requested?.source)) {
                        val active = player.currentMediaItem
                        val selected = PlaybackPlatform.fromSource(active?.metadata?.source, active?.metadata?.isLocal == true)
                        AppLogManager.i(TAG, "playback window=${active?.localConfiguration?.uri.playbackTraceNumber()} " +
                            "stage=queue requested=MUSIC_SERVER selected=${selected.name} sameTrack=${active?.mediaId == requested?.id}")
                    }
                    if (queue.startShuffled) player.shuffleModeEnabled = true
                }

                player.prepare()
                player.playWhenReady = playWhenReady
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
                Toast.makeText(this@MusicService, "plr: ${e.message}", Toast.LENGTH_LONG)
                    .show()
            }

            Log.d(TAG, "playQueue: Queue additional data resolution complete")
        }
    }

    /**
     * 将单曲插播到当前队列并立即播放；若当前没有可用队列，则新建仅含该曲的队列。
     * 用于搜索结果点歌等场景，避免把整页搜索结果全部写入播放队列。
     */
    fun playSingleInCurrentQueue(
        item: MediaMetadata,
        playWhenReady: Boolean = true,
        fallbackTitle: String? = null,
    ) {
        rememberQueuePosition()
        if (playWhenReady) playbackHandoff.selectMusic()
        queueLoadJob?.cancel()
        kugouRadioAutoLoadJob?.cancel()
        kugouRadioActiveLoadKey = null
        kugouRadioLastAttempt = null
        if (!qbInit.value) {
            runBlocking(Dispatchers.IO) {
                initQueue()
            }
        }

        val currentQueue = queueBoard.value.getCurrentQueue()?.takeIf { it.queue.isNotEmpty() }
        if (currentQueue == null) {
            playQueue(
                queue = ListQueue(
                    title = fallbackTitle ?: item.title,
                    items = listOf(item),
                    startIndex = 0,
                ),
                playWhenReady = playWhenReady,
                replace = true,
            )
            return
        }

        queuePlaylistId = currentQueue.playlistId
        val result = queueBoard.value.playSingleInCurrentQueue(item) ?: return
        if (SourceCapabilities.isSubsonic(item.source)) {
            val active = player.currentMediaItem
            val selected = PlaybackPlatform.fromSource(active?.metadata?.source, active?.metadata?.isLocal == true)
            AppLogManager.i(
                TAG,
                "playback window=${active?.localConfiguration?.uri.playbackTraceNumber()} " +
                    "stage=queue requested=MUSIC_SERVER selected=${selected.name} sameTrack=${active?.mediaId == result.entry.id}",
            )
        }
        player.prepare()
        player.playWhenReady = playWhenReady
    }

    /**
     * Add items to queue, right after current playing item
     */
    fun enqueueNext(items: List<MediaItem>) {
        scope.launch {
            if (!qbInit.value) {

                // when enqueuing next when player isn't active, play as a new song
                if (items.isNotEmpty()) {
                    playQueue(
                        ListQueue(
                            title = items.first().mediaMetadata.title.toString(),
                            items = items.mapNotNull { it.metadata }
                        )
                    )
                }
            } else {
                // enqueue next
                queueBoard.value.getCurrentQueue()?.let {
                    queueBoard.value.addSongsToQueue(it, player.currentMediaItemIndex + 1, items.mapNotNull { it.metadata })
                }
            }
        }
    }

    /**
     * Add items to end of current queue
     */
    fun enqueueEnd(items: List<MediaItem>) {
        queueBoard.value.enqueueEnd(items.mapNotNull { it.metadata })
    }

    /** 仅由桌面启动入口请求；等待持久化队列就绪后恢复上次队列与断点。 */
    fun resumePlaybackOnAppStartup() {
        val initialMediaId = player.currentMediaItem?.mediaId
        val initialMediaItemCount = player.mediaItemCount
        val initialMediaItemIndex = player.currentMediaItemIndex
        val initialPlayWhenReady = player.playWhenReady

        scope.launch {
            if (!qbInit.value) qbInit.first { it }

            val preferences = dataStore.data.first()
            if (preferences[AutoResumeOnStartupKey] != true ||
                preferences[PersistentQueueKey] == false ||
                isShuttingDownForExit || playbackHandoff.isRadioSelected ||
                player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE
            ) return@launch

            // 等待队列初始化期间若系统或用户已经改变播放内容/意图，不覆盖新状态。
            if (player.currentMediaItem?.mediaId != initialMediaId ||
                player.mediaItemCount != initialMediaItemCount ||
                player.currentMediaItemIndex != initialMediaItemIndex ||
                player.playWhenReady != initialPlayWhenReady
            ) return@launch

            if (player.currentMediaItem == null) {
                val queue = queueBoard.value.getCurrentQueue()?.takeIf { it.queue.isNotEmpty() }
                    ?: return@launch
                if (queueBoard.value.setCurrQueue(true) == null) return@launch
                player.prepare()
            }

            if (!isShuttingDownForExit && !playbackHandoff.isRadioSelected) {
                player.play()
                Log.i(TAG, "App startup resumed the saved music queue")
            }
        }
    }

    suspend fun initQueue() {
        Log.i(TAG, "+initQueue()")
        val persistQueue = dataStore.get(PersistentQueueKey, true)
        val maxQueues = dataStore.get(MaxQueuesKey, 19)
        val queues = if (persistQueue) database.readQueue() else emptyList()
        // initQueue 可能在 IO/offload 线程执行，QueueBoard 的 Compose 快照状态必须在可变快照中创建。
        val board = Snapshot.withMutableSnapshot { QueueBoard(this, queues, maxQueues) }
        queueBoard.value = board
        Log.d(TAG, "Queue with $maxQueues queue limit. Persist queue = $persistQueue. Queues loaded = ${board.masterQueues.size}")
        qbInit.value = true
        Log.i(TAG, "-initQueue()")
    }

    fun deInitQueue() {
        Log.i(TAG, "+deInitQueue()")
        // 重复关闭且没有媒体时不再保存；系统直接续播后即使 qbInit 为 false 仍需保存。
        if (!qbInit.value && player.currentMediaItem == null) return
        val board = queueBoard.value
        // 播放器状态只能在主线程读取；无媒体时保留队列原有断点，包括合法的 0 毫秒。
        val pos = player.currentPosition.takeIf { player.currentMediaItem != null }
        val data = snapshotQueuesForPersistence(board.getAllQueues(), board.getCurrentQueue()?.id, pos)
        board.shutdown()
        if (dataStore.get(PersistentQueueKey, true)) {
            runBlocking(Dispatchers.IO) {
                // 先等旧写入结束，避免它们在最终快照落盘后反向覆盖断点或排序。
                board.awaitPendingWrites()
                saveQueueToDisk(data)
            }
        }
        // do not replace the object. Can lead to entire queue being deleted even though it is supposed to be saved already
        qbInit.value = false
        Log.i(TAG, "-deInitQueue()")
    }

    private fun saveQueueToDisk(data: List<MultiQueueObject>) {
        // 队列尚未从磁盘加载或已被清空时不能写库，
        // 否则 updateAllQueues 里的 nukeAliens 会误删持久化队列。
        if (data.isEmpty()) {
            Log.w(TAG, "saveQueueToDisk: queue board is empty, skipping save")
            return
        }
        database.updateAllQueues(data)
    }


// Audio playback

    private fun openAudioEffectSession() {
        if (isAudioEffectSessionOpened) return
        isAudioEffectSessionOpened = true
        sendBroadcast(
            Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, exoPlayer.audioSessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            }
        )
    }

    private fun closeAudioEffectSession() {
        if (!isAudioEffectSessionOpened) return
        isAudioEffectSessionOpened = false
        sendBroadcast(
            Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, exoPlayer.audioSessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            }
        )
    }

    private fun createCacheDataSource(): CacheDataSource.Factory {
        val httpUpstream = DefaultDataSource.Factory(
            this,
            OkHttpDataSource.Factory(OkHttpClient.Builder().build())
        )
        return CacheDataSource.Factory()
            .setCache(playerCache)
            .setUpstreamDataSourceFactory(
                QmcDecryptingDataSource.Factory(httpUpstream, QmcMemoryKeyStore.default)
            )
            .setCacheWriteDataSinkFactory(
                HybridCacheDataSinkFactory(playerCache) { dataSpec ->
                    val isLocal = queueBoard.value.getCurrentQueue()?.findSong(dataSpec.key ?: "")?.isLocal == true
                    val shouldCache = !isLocal && cacheManager.isCacheEnabled() &&
                        dataSpec.key?.let(rejectedPlaybackCache::contains) != true
                    Log.d(TAG, "SONG CACHE: $shouldCache")
                    shouldCache
                }
            )
            .setFlags(FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private fun createDataSourceFactory(): DataSource.Factory {
        val cacheFactory = createCacheDataSource()
        val onlineFactory = QmcDecryptingDataSource.Factory(
            DefaultDataSource.Factory(this, OkHttpDataSource.Factory(OkHttpClient.Builder().build())),
            QmcMemoryKeyStore.default,
        )
        val serverFactory = OkHttpDataSource.Factory(OkHttpClient.Builder()
            .addInterceptor(SubsonicStreamResponse)
            .retryOnConnectionFailure(false)
            .build())
        val routingFactory = DataSource.Factory {
            WmaPlaybackDataSource(
                KugouRoutingDataSource(cacheFactory.createDataSource(), onlineFactory.createDataSource(), serverFactory.createDataSource()),
                wmaPlaybackCache,
            )
        }
        val resolvingFactory = ResolvingDataSource.Factory(routingFactory) { dataSpec ->
            val mediaId = dataSpec.key ?: error("No media id")

            val queuedSong = queueBoard.value.getCurrentQueue()?.findSong(mediaId)
            // 恢复播放时，QueueBoard 可能还没完成初始化。
            val song = queuedSong ?: runBlocking { database.song(mediaId).first()?.toMediaMetadata() }
            val serverTrack = SourceCapabilities.isSubsonicMediaId(mediaId) || SourceCapabilities.isSubsonic(song?.source)
            fun logServerRoute(route: String) {
                if (!serverTrack || dataSpec.position != 0L) return
                val lookup = when {
                    queuedSong != null -> "queue"
                    song != null -> "database"
                    else -> "missing"
                }
                AppLogManager.i(TAG, "playback window=${dataSpec.uri.playbackTraceNumber()} source=MUSIC_SERVER " +
                    "stage=route lookup=$lookup route=$route")
            }
            if (!serverTrack && SourceCapabilities.isConcept(song?.source)) {
                val conceptSong = checkNotNull(song)
                check(mediaId.startsWith(com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_ID_PREFIX)) { "概念版歌曲标识不正确" }
                val cached = runBlocking(Dispatchers.IO) { resolveConceptPlayback(dataSpec.uri, conceptSong) }
                reportPlaybackPathLoad(dataSpec.uri, PlaybackPlatform.CONCEPT)
                return@Factory dataSpec.buildUpon().setUri(cached.stream.urls[cached.candidate])
                    .setHttpRequestHeaders(cached.stream.headers).build()
            }
            if (!serverTrack) {
                fallbackPlaybackRoutes[dataSpec.uri]?.let { route ->
                    // 已建立的备用 MediaPeriod 固定使用这一份音频，下载完成也不改变其字节路由。
                    onlinePlaybackRoutes.put(dataSpec.uri, true)
                    reportPlaybackPathLoad(dataSpec.uri, PlaybackPlatform.fromSource(route.song.source), route.sourceItem)
                    return@Factory dataSpec.buildUpon().setUri(route.url.toUri())
                        .setCustomData(EphemeralOnlinePlayback).build()
                }
            }
            downloadUtil.localMgr.getFilePathIfExists(mediaId)?.let { downloadedFile ->
                Log.d(TAG, "PLAYING: downloaded file")
                if (!serverTrack && SourceCapabilities.isLx(song?.source)) onlinePlaybackRoutes.put(dataSpec.uri, false)
                logServerRoute("downloaded")
                reportPlaybackPathLoad(dataSpec.uri, PlaybackPlatform.DOWNLOADED)
                return@Factory dataSpec.buildUpon()
                    .setUri(downloadedFile)
                    // 离线副本（包括洛雪已下载文件）不得读写共享 playerCache，避免与旧在线分片拼接错位。
                    .setCustomData(if (serverTrack) ServerOfflinePlayback else OfflineLocalPlayback)
                    .build()
            }
            if (serverTrack) {
                if (song == null || !SourceCapabilities.matchesSubsonicIdentity(song)) {
                    logServerRoute("blocked")
                    throw ServerPlaybackResolutionException(if (song == null) "missing_metadata" else "identity")
                }
                val preloadedFile = resolveServerPreloadFile(mediaId, song)
                if (preloadedFile != null) {
                    logServerRoute("preloaded")
                    reportPlaybackPathLoad(dataSpec.uri, PlaybackPlatform.MUSIC_SERVER)
                    return@Factory dataSpec.buildUpon().setUri(preloadedFile.toUri())
                        .setCustomData(ServerOfflinePlayback).build()
                }
                // 每次打开都读取当前服务器配置；旧地址和旧缓存分片都不能参与直连。
                logServerRoute("direct")
                reportPlaybackPathLoad(dataSpec.uri, PlaybackPlatform.MUSIC_SERVER)
                val address = SourceResolver.resolveServerStream(song)
                return@Factory dataSpec.buildUpon().setUri(address.toUri())
                    .setCustomData(ServerDirectPlayback(dataSpec.uri)).build()
            }
            // local song
            if (song?.localPath != null) {
                if (song.isLocal) {
                    reportPlaybackPathLoad(dataSpec.uri, PlaybackPlatform.LOCAL)
                    Log.d(TAG, "PLAYING: local song")
                    val file = File(song.localPath)
                    if (isWmaName(file.name)) {
                        val direct = FileWmaInput(file)
                        val input = if (file.isFile && file.canRead()) direct else {
                            val roots = uriListFromString(dataStore.get(ScanPathsKey, ""))
                            authorizedWmaDocument(this, file, roots)?.let { uri ->
                                DocumentWmaInput(file.absolutePath, contentResolver, uri)
                            } ?: direct
                        }
                        return@Factory dataSpec.buildUpon().setCustomData(input).build()
                    }
                    if (!file.exists()) {
                        throw PlaybackException(
                            "File not found",
                            Throwable(),
                            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
                        )
                    }
                    // 纯本地文件绕过在线 playerCache，避免恢复播放竞态误写或读取旧缓存分片。
                    return@Factory dataSpec.buildUpon()
                        .setUri(file.toUri())
                        .setCustomData(OfflineLocalPlayback)
                        .build()
                }
            }

            if (SourceCapabilities.isLx(song?.source)) onlinePlaybackRoutes.put(dataSpec.uri, true)
            reportPlaybackPathLoad(dataSpec.uri, PlaybackPlatform.fromSource(song?.source))
            val bypassRejectedCache = rejectedPlaybackCache.contains(mediaId)
            val isCache = !bypassRejectedCache && playerCache.isCached(mediaId, dataSpec.position, CHUNK_LENGTH)
            if (isCache) {
                Log.d(TAG, "PLAYING: remote song (cache = true)")
                offloadScope.launch { recoverSong(mediaId) }
                return@Factory dataSpec
            }

            val activeSourceItem = if (SourceCapabilities.isLx(song?.source)) {
                originalPlaybackSources[dataSpec.uri] ?: runBlocking(Dispatchers.IO) {
                    LxSourceRuntime.sourceSnapshot().sources.firstOrNull()
                }
            } else null
            songUrlCache[mediaId]?.takeIf {
                it.second > SystemClock.elapsedRealtime() &&
                    it.sourceItem?.script == activeSourceItem?.script &&
                    (!QmcFormatDetector.isQmcV2Path(it.first) || QmcMemoryKeyStore.default.touch(it.first))
            }?.let {
                QmcMemoryKeyStore.default.touch(it.first)
                it.sourceItem?.let { item -> originalPlaybackSources[dataSpec.uri] = item }
                Log.d(TAG, "PLAYING: remote song (temp cache)")
                offloadScope.launch { recoverSong(mediaId) }
                return@Factory dataSpec.buildUpon().setUri(it.first.toUri())
                    .apply { if (bypassRejectedCache) setCustomData(EphemeralOnlinePlayback) }.build()
            }

            Log.d(TAG, "PLAYING: remote song (online fetch)")

            if (song?.source != null) {
                var resolvedItem: LxSourceItem? = null
                val streamUrl = try {
                    // Media3 丢弃该加载时会中断加载线程，runBlocking 将取消传给当前取流任务。
                    runBlocking(Dispatchers.IO) {
                        if (SourceCapabilities.isLx(song.source)) {
                            resolvedItem = activeSourceItem
                            resolvedItem?.let { item -> originalPlaybackSources[dataSpec.uri] = item }
                        }
                        SourceResolver.resolve(song, resolvedItem)
                    }
                } catch (_: InterruptedException) {
                    throw InterruptedIOException("播放取流已取消")
                } catch (_: CancellationException) {
                    throw InterruptedIOException("播放取流已取消")
                }
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException("播放取流已取消")
                songUrlCache[mediaId] = SongStreamCache(
                    streamUrl,
                    SystemClock.elapsedRealtime() + SONG_URL_CACHE_TTL_MS,
                    resolvedItem,
                )
                return@Factory dataSpec.buildUpon().setUri(streamUrl.toUri())
                    .apply { if (bypassRejectedCache) setCustomData(EphemeralOnlinePlayback) }.build()
            }

            throw PlaybackException(
                "未配置可用的洛雪音源",
                null,
                PlaybackException.ERROR_CODE_DRM_UNSPECIFIED
            )
        }
        return DataSource.Factory {
            val resolving = resolvingFactory.createDataSource()
            object : DataSource by resolving {
                override fun open(dataSpec: DataSpec): Long {
                    // 加载线程只读取窗口快照，不访问 Player；唯一 locator 防止下一首预加载串入当前曲目。
                    val detailsTarget = audioDetailsTarget?.takeIf {
                        it.target.mediaId == dataSpec.key && it.target.locator == dataSpec.uri && it.target.locator.playbackTraceNumber() != null
                    }
                    val length = try {
                        resolving.open(dataSpec)
                    } catch (error: IOException) {
                        val serverError = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<ServerStreamException>().firstOrNull()
                        if (serverError != null) {
                            AppLogManager.w(TAG, "playback window=${dataSpec.uri.playbackTraceNumber()} source=MUSIC_SERVER " +
                                "stage=open result=rejected ${serverError.diagnosticFields()}")
                        }
                        throw error
                    }
                    if (SourceCapabilities.isSubsonicMediaId(dataSpec.key) && dataSpec.position == 0L) {
                        val headers = resolving.responseHeaders
                        val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }
                            ?.value?.firstOrNull()?.substringBefore(';')?.trim()?.lowercase()
                        val type = when {
                            contentType == null -> "unspecified"
                            contentType.startsWith("audio/") || contentType == "video/mp4" -> "media"
                            contentType.contains("json") || contentType.contains("xml") || contentType.startsWith("text/") -> "text"
                            else -> "other"
                        }
                        AppLogManager.i(TAG, "playback window=${dataSpec.uri.playbackTraceNumber()} source=MUSIC_SERVER " +
                            "stage=open result=ok content=$type partial=${headers.keys.any { it.equals("Content-Range", true) }}")
                    }
                    if (detailsTarget != null) {
                        val size = audioResourceSize(resolving.responseHeaders, dataSpec.position, dataSpec.length, length)
                        scope.launch {
                            if (!isShuttingDownForExit && !playbackHandoff.isRadioSelected && player.playbackState != STATE_IDLE &&
                                audioDetailsTarget === detailsTarget && currentMusicTarget() == detailsTarget.target) {
                                if (size != null || dataSpec.position == 0L) audioDetailsTracker.size(detailsTarget.target, size)
                            }
                        }
                    }
                    return length
                }
            }
        }
    }

    private fun scheduleNextTrackPreload() {
        val target = resolveNextTrackPreloadTarget()
        if (target == null) {
            cancelNextTrackPreload()
            return
        }
        if (target.matches(nextTrackPreloadTarget)) return
        nextTrackPreloadJob?.cancel()
        nextTrackPreloadTarget = target
        nextTrackPreloadJob = scope.launch {
            try {
                withContext(Dispatchers.IO) { preloadNextTrack(target) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // 预加载失败静默丢弃，正式播放仍走原有取流、缓存与自动换源流程。
            }
        }
    }

    private fun serverPreloadDir(): File = File(cacheDir, SERVER_PRELOAD_DIR).apply { mkdirs() }

    private fun clearServerPreloadDir() {
        serverPreloadReady = null
        serverPreloadActive = null
        runCatching { File(cacheDir, SERVER_PRELOAD_DIR).deleteRecursively() }
    }

    private fun deleteServerPreloadReady() {
        val ready = serverPreloadReady ?: return
        serverPreloadReady = null
        if (ready.file != serverPreloadActive?.file) {
            runCatching { ready.file.delete() }
        }
    }

    private fun deleteServerPreloadActiveIfChanged(currentMediaId: String?) {
        val active = serverPreloadActive ?: return
        if (active.mediaId == currentMediaId) return
        serverPreloadActive = null
        if (active.file != serverPreloadReady?.file) {
            runCatching { active.file.delete() }
        }
    }

    private fun resolveServerPreloadFile(mediaId: String, song: MediaMetadata): File? {
        val scope = SourceResolver.serverAccountScope(song) ?: return null
        val active = serverPreloadActive
        if (active != null && active.mediaId == mediaId && active.accountScope == scope &&
            active.file.isFile && active.file.length() > 0L
        ) return active.file
        val ready = serverPreloadReady
        if (ready != null && ready.mediaId == mediaId && ready.accountScope == scope &&
            ready.file.isFile && ready.file.length() > 0L
        ) {
            serverPreloadReady = null
            val previousActive = serverPreloadActive
            serverPreloadActive = ready
            if (previousActive != null && previousActive.file != ready.file) {
                runCatching { previousActive.file.delete() }
            }
            return ready.file
        }
        return null
    }

    private fun cancelNextTrackPreload() {
        nextTrackPreloadJob?.cancel()
        nextTrackPreloadJob = null
        nextTrackPreloadTarget = null
        deleteServerPreloadReady()
    }

    private fun resolveNextTrackPreloadTarget(): NextTrackPreloadTarget? {
        if (isShuttingDownForExit || playbackHandoff.isRadioSelected) return null
        if (!player.playWhenReady || !player.isPlaying) return null
        val nextIndex = NextTrackPreloadPolicy.nextIndexForPreload(
            currentIndex = player.currentMediaItemIndex,
            itemCount = player.mediaItemCount,
            repeatMode = player.repeatMode,
            nextIndex = player.nextMediaItemIndex,
        ) ?: return null
        val nextItem = player.getMediaItemAt(nextIndex)
        val nextSong = nextItem.metadata ?: return null
        if (!NextTrackPreloadPolicy.isPreloadableSource(nextSong.source, nextSong.isLocal)) return null
        val timeline = player.currentTimeline
        if (nextIndex !in 0 until timeline.windowCount) return null
        val windowUid = timeline.getWindow(nextIndex, Timeline.Window()).uid
        return NextTrackPreloadTarget(windowUid, nextItem.mediaId, nextSong.source, nextSong.sourceData, nextSong)
    }

    private suspend fun preloadNextTrack(target: NextTrackPreloadTarget) {
        val song = target.song
        if (!NextTrackPreloadPolicy.isPreloadableSource(song.source, song.isLocal)) return
        if (!hasNetwork()) return
        // 提前预热歌词到内存/数据库缓存，切歌后立即展示。
        runCatching { lyricsHelper.getLyrics(song) }
            .onFailure { if (it is CancellationException) throw it }
        // 已有下载副本时播放优先使用本地文件，不消耗在线预加载。
        if (downloadUtil.localMgr.getFilePathIfExists(target.mediaId) != null) return
        when {
            SourceCapabilities.isSubsonic(song.source) -> preloadServerStream(target.mediaId, song)
            SourceCapabilities.isConcept(song.source) -> preloadConceptStream(target.mediaId, song)
            SourceCapabilities.isLx(song.source) -> preloadLxStream(target.mediaId, song)
        }
    }

    /** 音乐服务器整首预加载到独立的单槽临时文件（绕过通用缓存，切走或停止即删）。 */
    private suspend fun preloadServerStream(mediaId: String, song: MediaMetadata) {
        val accountScope = SourceResolver.serverAccountScope(song) ?: return
        val existing = serverPreloadReady
        if (existing != null && existing.mediaId == mediaId && existing.accountScope == accountScope &&
            existing.file.isFile && existing.file.length() > 0L
        ) return
        val streamUrl = try {
            SourceResolver.resolveServerStream(song)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return
        }
        val request = okhttp3.Request.Builder().url(streamUrl).get().build()
        val call = serverPreloadHttpClient.newCall(request)
        val tempFile = try {
            File.createTempFile("srv_", ".tmp", serverPreloadDir())
        } catch (_: Exception) {
            return
        }
        var committed = false
        try {
            val response = kotlinx.coroutines.suspendCancellableCoroutine<okhttp3.Response> { cont ->
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : okhttp3.Callback {
                    override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                        if (cont.isActive) cont.resumeWith(Result.failure(e))
                    }
                    override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                        if (cont.isActive) cont.resumeWith(Result.success(response))
                        else response.close()
                    }
                })
            }
            response.use { res ->
                if (!res.isSuccessful) return
                val contentLength = res.body.contentLength()
                if (contentLength > PRELOAD_MAX_BYTES) return
                val input = res.body.byteStream()
                val header = ByteArray(PRELOAD_HEADER_BYTES)
                var headerSize = 0
                while (headerSize < header.size) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(header, headerSize, header.size - headerSize)
                    if (read <= 0) break
                    headerSize += read
                }
                if (headerSize < 4 || !AudioFormatDetector.hasAudioMagic(header.copyOf(headerSize))) return
                var written = 0L
                FileOutputStream(tempFile).use { out ->
                    out.write(header, 0, headerSize)
                    written = headerSize.toLong()
                    val buffer = ByteArray(PRELOAD_READ_BUFFER_BYTES)
                    while (written <= PRELOAD_MAX_BYTES) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        written += read
                        if (written > PRELOAD_MAX_BYTES) return
                        out.write(buffer, 0, read)
                    }
                }
                if (written <= 0L) return
                currentCoroutineContext().ensureActive()
                if (SourceResolver.serverAccountScope(song) != accountScope) return
                val previous = serverPreloadReady
                serverPreloadReady = ServerPreloadFile(mediaId, accountScope, tempFile)
                committed = true
                if (previous != null && previous.file != tempFile && previous.file != serverPreloadActive?.file) {
                    runCatching { previous.file.delete() }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // 预加载失败不影响正常直连播放。
        } finally {
            if (!committed) runCatching { tempFile.delete() }
        }
    }

    private fun ConceptStreamCache.isReusable() = accountScope == KugouConcept.accountState.value.accountScope &&
        stream.sessionVersion == KugouConcept.sessionVersion.value &&
        stream.expiresAt > System.currentTimeMillis() + 10_000L

    private suspend fun resolveConceptPlayback(locator: Uri, song: MediaMetadata): ConceptStreamCache {
        KugouConcept.awaitRestored()
        val account = KugouConcept.accountState.value
        check(account.status == KugouAccountStatus.SIGNED_IN) { "请前往设置登录酷狗账号" }
        val (revision, previous, quality) = synchronized(conceptRouteLock) {
            val active = conceptStreams[locator]?.takeIf { it.accountScope == account.accountScope }
            if (active?.isReusable() == true) return active
            val standard = account.accountScope?.let { conceptStandardRoutes[locator] == it } == true
            // 已建立的文件即使续址也沿用原档位；只在释放旧加载后切换编码。
            val requestedQuality = if (standard) KugouPlaybackProtocol.DEFAULT_QUALITY
                else KugouPlaybackProtocol.qualityForLoad(conceptPreferredQuality, active?.quality)
            Triple(conceptQualityRevision, active, requestedQuality)
        }
        val warmed = synchronized(conceptRouteLock) {
            conceptPreload?.takeIf { it.matches(song) && it.route.quality == quality && it.route.isReusable() }?.route
        }
        val selection = KugouPlaybackProtocol.resolveWithFallback(quality, canChangeQuality = previous == null) { requested ->
            warmed?.takeIf { it.quality == requested }?.stream ?: KugouConcept.resolveStream(song, requested)
        }
        val route = ConceptStreamCache(selection.stream, selection.quality, account.accountScope)
        synchronized(conceptRouteLock) {
            if (revision != conceptQualityRevision || account.accountScope != KugouConcept.accountState.value.accountScope ||
                route.stream.sessionVersion != KugouConcept.sessionVersion.value
            ) throw InterruptedIOException("酷狗播放配置已变化")
            conceptStreams.put(locator, route)
            if (route.quality == KugouPlaybackProtocol.DEFAULT_QUALITY && quality != KugouPlaybackProtocol.DEFAULT_QUALITY) {
                account.accountScope?.let { conceptStandardRoutes.put(locator, it) }
            }
        }
        if (route.quality != quality) AppLogManager.i(TAG, "酷狗高音质仅返回试听，改用标准音质")
        if (route.stream.access == KugouPlaybackAccess.PREVIEW) scope.launch {
            if (currentMusicTarget()?.locator == locator && conceptStreams[locator] === route &&
                route.stream.sessionVersion == KugouConcept.sessionVersion.value
            ) Toast.makeText(this@MusicService, "这首歌当前仅有试听权限，无法播放完整歌曲", Toast.LENGTH_LONG).show()
        }
        return route
    }

    /** 预加载和原生窗口使用不同缓存，避免重复曲目或迟到任务覆盖当前音频。 */
    private suspend fun preloadConceptStream(mediaId: String, song: MediaMetadata) {
        KugouConcept.awaitRestored()
        val account = KugouConcept.accountState.value
        if (account.status != KugouAccountStatus.SIGNED_IN) return
        val (revision, quality) = synchronized(conceptRouteLock) {
            if (conceptPreload?.let { it.matches(song) && it.route.quality == conceptPreferredQuality && it.route.isReusable() } == true) return
            conceptQualityRevision to conceptPreferredQuality
        }
        val stream = KugouConcept.resolveStream(song, quality)
        currentCoroutineContext().ensureActive()
        synchronized(conceptRouteLock) {
            if (revision == conceptQualityRevision && account.accountScope == KugouConcept.accountState.value.accountScope &&
                stream.sessionVersion == KugouConcept.sessionVersion.value
            ) conceptPreload = ConceptPreload(mediaId, song.sourceData, ConceptStreamCache(stream, quality, account.accountScope))
        }
    }

    private fun resetConceptRoutes(quality: String? = null) = synchronized(conceptRouteLock) {
        if (quality != null) conceptPreferredQuality = quality
        conceptQualityRevision++
        conceptStandardRoutes.evictAll()
        conceptStreams.evictAll()
        conceptRetries.evictAll()
        conceptPreload = null
    }

    /** 设置改变后释放旧 MediaPeriod，避免当前歌曲继续沿用旧音质的签名地址。 */
    private fun reloadCurrentKugouPlaybackForQualityChange(quality: String) {
        if (synchronized(conceptRouteLock) { conceptPreferredQuality == quality } || isShuttingDownForExit) return
        val activeConcept = SourceCapabilities.isConcept(player.currentMetadata?.source)
        val ended = player.playbackState == Player.STATE_ENDED
        val shouldPrepare = !playbackHandoff.isRadioSelected && player.playWhenReady && !ended
        val playlistId = queuePlaylistId
        val index = player.currentMediaItemIndex
        val historySession = if (activeConcept && !ended) currentMusicTarget()?.let { playbackHistoryTracker.sessionForContinuation(it) } else null
        val replacements = (0 until player.mediaItemCount).mapNotNull { itemIndex ->
            val item = player.getMediaItemAt(itemIndex)
            if (SourceCapabilities.isConcept(item.metadata?.source)) itemIndex to item.buildUpon()
                .setUri(playbackLocatorUri(item.mediaId, item.metadata?.source)).build() else null
        }
        if (activeConcept) {
            cancelIncompleteAudioCheck()
            cancelNextTrackPreload()
            clearNetworkWait()
            player.stop()
            if (ended) player.pause()
        }
        resetConceptRoutes(quality)
        // Media3 也可能已经缓冲下一首；仅清除应用预热缓存不能释放其旧 MediaPeriod。
        for ((itemIndex, item) in replacements) exoPlayer.replaceMediaItem(itemIndex, item)
        if (SourceCapabilities.isConcept(nextTrackPreloadTarget?.source)) {
            cancelNextTrackPreload()
            if (!activeConcept) scheduleNextTrackPreload()
        }
        queuePlaylistId = playlistId
        if (!activeConcept) return
        AppLogManager.i(TAG, "酷狗播放音质已切换为 $quality，重新加载当前歌曲")
        exoPlayer.seekTo(index, 0L)
        seekedCompletenessTarget = null
        currentMusicTarget()?.let { playbackHistoryTracker.continueSession(historySession, it) }
        queuePlaylistId = playlistId
        if (shouldPrepare) player.prepare()
    }

    private suspend fun preloadLxStream(mediaId: String, song: MediaMetadata) {
        if (rejectedPlaybackCache.contains(mediaId)) return
        val snapshot = try {
            LxSourceRuntime.sourceSnapshot()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return
        }
        val sourceItem = snapshot.sources.firstOrNull() ?: return
        val now = SystemClock.elapsedRealtime()
        val cachedUrl = songUrlCache[mediaId]?.takeIf {
            it.second > now &&
                it.sourceItem?.script == sourceItem.script &&
                (!QmcFormatDetector.isQmcV2Path(it.first) || QmcMemoryKeyStore.default.touch(it.first))
        }?.first
        val url = cachedUrl ?: run {
            val resolvedUrl = try {
                SourceResolver.resolve(song, sourceItem)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return
            }
            if (!LxSourceRuntime.isSnapshotCurrent(snapshot)) return
            songUrlCache[mediaId] = SongStreamCache(
                resolvedUrl,
                SystemClock.elapsedRealtime() + SONG_URL_CACHE_TTL_MS,
                sourceItem,
            )
            resolvedUrl
        }
        val cacheEnabled = cacheManager.isCacheEnabled()
        val alreadyFullyCached = try {
            val contentLength = androidx.media3.datasource.cache.ContentMetadata
                .getContentLength(playerCache.getContentMetadata(mediaId))
            contentLength != C.LENGTH_UNSET.toLong() &&
                contentLength > 0L &&
                playerCache.isCached(mediaId, 0L, minOf(contentLength, PRELOAD_MAX_BYTES))
        } catch (_: Exception) {
            false
        }
        if (!NextTrackPreloadPolicy.shouldPrefetchAudio(song.source, cacheEnabled, alreadyFullyCached)) return
        prefetchOnlineAudio(mediaId, url)
    }

    /**
     * 预取洛雪在线音频整首（按 CHUNK_LENGTH 分片提交至播放器磁盘缓存，上限 120 MB）。
     * 使用非阻塞缓存范围锁：若播放器已切到该曲并正在读写同一分片，直接放弃而不阻塞起播；
     * 首片校验音频头通过后才提交缓存，取消或失败不留下半成品分片。
     */
    private suspend fun prefetchOnlineAudio(mediaId: String, url: String) {
        if (rejectedPlaybackCache.contains(mediaId)) return
        var position = 0L
        while (position < PRELOAD_MAX_BYTES) {
            currentCoroutineContext().ensureActive()
            val alreadyCached = try {
                playerCache.isCached(mediaId, position, CHUNK_LENGTH)
            } catch (_: Exception) {
                return
            }
            if (!alreadyCached) break
            position += CHUNK_LENGTH
        }
        if (position >= PRELOAD_MAX_BYTES) return

        val dataSource = QmcDecryptingDataSource(
            DefaultDataSource(this, OkHttpDataSource.Factory(preloadHttpClient).createDataSource()),
            QmcMemoryKeyStore.default,
        )
        var reachedEnd = false
        try {
            dataSource.open(DataSpec.Builder().setUri(url.toUri()).setPosition(position).build())
            while (!reachedEnd && position < PRELOAD_MAX_BYTES) {
                currentCoroutineContext().ensureActive()
                val hole = try {
                    playerCache.startReadWriteNonBlocking(mediaId, position, CHUNK_LENGTH)
                } catch (_: Exception) {
                    return
                } ?: return
                if (hole.isCached) {
                    val skip = hole.length.coerceAtLeast(1L)
                    runCatching { dataSource.close() }
                    position += skip
                    if (position >= PRELOAD_MAX_BYTES) return
                    dataSource.open(DataSpec.Builder().setUri(url.toUri()).setPosition(position).build())
                    continue
                }
                var file: File? = null
                var committed = false
                try {
                    val targetLength = minOf(CHUNK_LENGTH, hole.length, PRELOAD_MAX_BYTES - position)
                    if (targetLength <= 0L) return

                    var header: ByteArray? = null
                    var headerSize = 0
                    if (position == 0L) {
                        val buf = ByteArray(PRELOAD_HEADER_BYTES)
                        while (headerSize < buf.size) {
                            currentCoroutineContext().ensureActive()
                            val read = dataSource.read(buf, headerSize, buf.size - headerSize)
                            if (read == C.RESULT_END_OF_INPUT || read <= 0) {
                                reachedEnd = true
                                break
                            }
                            headerSize += read
                        }
                        // 拒绝错误页、JSON 或无法识别的流，避免把非音频写入缓存。
                        if (headerSize < 4 || !AudioFormatDetector.hasAudioMagic(buf.copyOf(headerSize))) return
                        header = buf
                    }

                    val cacheFile = playerCache.startFile(mediaId, position, targetLength)
                    file = cacheFile
                    var written = 0L
                    FileOutputStream(cacheFile).use { out ->
                        if (header != null && headerSize > 0) {
                            out.write(header, 0, headerSize)
                            written = headerSize.toLong()
                        }
                        val buffer = ByteArray(PRELOAD_READ_BUFFER_BYTES)
                        while (written < targetLength) {
                            currentCoroutineContext().ensureActive()
                            val want = minOf(buffer.size.toLong(), targetLength - written).toInt()
                            val read = dataSource.read(buffer, 0, want)
                            if (read == C.RESULT_END_OF_INPUT || read <= 0) {
                                reachedEnd = true
                                break
                            }
                            out.write(buffer, 0, read)
                            written += read
                        }
                    }
                    if (rejectedPlaybackCache.contains(mediaId)) return
                    if (written > 0L) {
                        playerCache.commitFile(cacheFile, written)
                        committed = true
                        position += written
                    } else {
                        reachedEnd = true
                    }
                } finally {
                    if (!committed) file?.let { f -> runCatching { f.delete() } }
                    runCatching { playerCache.releaseHoleSpan(hole) }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // 网络或缓存异常只放弃本次预取，已提交的分片仍可加速起播。
        } finally {
            runCatching { dataSource.close() }
        }
    }

    private fun ServerStreamException.diagnosticFields(): String =
        "response=${failure.name.lowercase()} http=$httpCode subsonicCode=$subsonicCode"

    private fun createRenderersFactory(gaplessOffloadAllowed: Boolean): DefaultRenderersFactory {
        if (ENABLE_FFMETADATAEX) {
            return object : NextRenderersFactory(this@MusicService) {
                override fun buildAudioSink(
                    context: Context,
                    pcmEncodingRestrictionLifted: Boolean,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink? {
                    return DefaultAudioSink.Builder(this@MusicService)
                        .setPcmEncodingRestrictionLifted(pcmEncodingRestrictionLifted)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessorChain(
                            DefaultAudioSink.DefaultAudioProcessorChain(
                                emptyArray(),
                                SilenceSkippingAudioProcessor(),
                                SonicAudioProcessor()
                            )
                        )
                        .setAudioOffloadSupportProvider(
                            MyAudioOffloadSupportProvider(
                                DefaultAudioOffloadSupportProvider(context),
                                !gaplessOffloadAllowed
                            )
                        )
                        .build()
                }
            }
                .setEnableDecoderFallback(true)
                .setExtensionRendererMode(audioDecoder)
        } else {
            return object : DefaultRenderersFactory(this) {
                override fun buildAudioSink(
                    context: Context,
                    pcmEncodingRestrictionLifted: Boolean,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink? {
                    return DefaultAudioSink.Builder(this@MusicService)
                        .setPcmEncodingRestrictionLifted(pcmEncodingRestrictionLifted)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessorChain(
                            DefaultAudioSink.DefaultAudioProcessorChain(
                                emptyArray(),
                                SilenceSkippingAudioProcessor(),
                                SonicAudioProcessor()
                            )
                        )
                        .setAudioOffloadSupportProvider(
                            MyAudioOffloadSupportProvider(
                                DefaultAudioOffloadSupportProvider(context),
                                !gaplessOffloadAllowed
                            )
                        )
                        .build()
                }
            }
        }
    }


// Misc

    fun updateNotification() {
        mediaSession.setCustomLayout(
            listOf(
                CommandButton.Builder(ICON_UNDEFINED)
                    .setDisplayName(getString(if (player.shuffleModeEnabled) R.string.action_shuffle_off else R.string.action_shuffle_on))
                    .setSessionCommand(CommandToggleShuffle)
                    .setCustomIconResId(if (player.shuffleModeEnabled) R.drawable.shuffle_on else R.drawable.shuffle_off)
                    .build(),
                CommandButton.Builder(ICON_UNDEFINED)
                    .setDisplayName(
                        getString(
                            when (player.repeatMode) {
                                REPEAT_MODE_OFF -> R.string.repeat_mode_off
                                REPEAT_MODE_ONE -> R.string.repeat_mode_one
                                REPEAT_MODE_ALL -> R.string.repeat_mode_all
                                else -> throw IllegalStateException()
                            }
                        )
                    )
                    .setCustomIconResId(
                        when (player.repeatMode) {
                            REPEAT_MODE_OFF -> R.drawable.repeat_off
                            REPEAT_MODE_ONE -> R.drawable.repeat_one
                            REPEAT_MODE_ALL -> R.drawable.repeat_on
                            else -> throw IllegalStateException()
                        }
                    )
                    .setSessionCommand(CommandToggleRepeatMode)
                    .build(),
                CommandButton.Builder(if (currentSong.value?.song?.liked == true) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
                    .setDisplayName(getString(if (currentSong.value?.song?.liked == true) R.string.action_remove_like else R.string.action_like))
                    .setSessionCommand(CommandToggleLike)
                    .setEnabled(currentSong.value != null)
                    .build(),
            )
        )
    }

    private fun currentMusicTarget(): MusicTarget? {
        val item = player.currentMediaItem ?: return null
        val timeline = player.currentTimeline
        val index = player.currentMediaItemIndex
        if (index !in 0 until timeline.windowCount) return null
        return MusicTarget(timeline.getWindow(index, Timeline.Window()).uid, item.mediaId, item.localConfiguration?.uri)
    }

    private fun beginAudioDetails(target: MusicTarget) {
        // 停播后即使重用同一窗口，也产生新快照，拒绝上一轮 open 的迟到结果。
        if (audioDetailsTarget?.target != target) audioDetailsTarget = AudioDetailsTarget(target)
        audioDetailsTracker.begin(target, target.mediaId)
    }

    private fun audioDetailsEventTarget(eventTime: AnalyticsListener.EventTime): MusicTarget? {
        if (!::player.isInitialized || isShuttingDownForExit || playbackHandoff.isRadioSelected || player.playbackState == STATE_IDLE) return null
        val target = currentMusicTarget() ?: return null
        if (eventTime.windowIndex !in 0 until eventTime.timeline.windowCount) return null
        val window = eventTime.timeline.getWindow(eventTime.windowIndex, Timeline.Window())
        return target.takeIf { window.uid == it.windowUid && window.mediaItem.mediaId == it.mediaId }
    }

    private fun refreshAudioDetails(readTrackFormat: Boolean) {
        if (!::player.isInitialized) return
        val target = currentMusicTarget()
        if (target == null || isShuttingDownForExit || playbackHandoff.isRadioSelected || player.playbackState == STATE_IDLE) {
            audioDetailsTarget = null
            audioDetailsTracker.clear()
            return
        }
        // 状态变化和普通 seek 不应以轨道快照覆盖更新、更完整的输入格式。
        if (!readTrackFormat && audioDetailsTarget?.target == target) return
        beginAudioDetails(target)
        val group = exoPlayer.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
        val format = group?.let { audio ->
            (0 until audio.length).firstOrNull(audio::isTrackSelected)?.let(audio::getTrackFormat)
        }
        audioDetailsTracker.format(target, format?.toAudioStreamDetails() ?: AudioStreamDetails())
    }

    private fun MusicTarget.usesOnlineStream(): Boolean = locator?.let { onlinePlaybackRoutes.get(it) } == true

    private fun ensurePlaybackPath(target: MusicTarget) {
        playbackPathTracker.begin(target, target.mediaId, originalPlaybackPlatform(target))
    }

    private fun originalPlaybackPlatform(target: MusicTarget): PlaybackPlatform {
        if (SourceCapabilities.isSubsonicMediaId(target.mediaId)) return PlaybackPlatform.MUSIC_SERVER
        val song = player.currentMetadata
        return PlaybackPlatform.fromSource(song?.source, song?.isLocal == true)
    }

    /** 加载线程只发布平台类别，主线程核对当前窗口后接收；不发布地址或账号数据。 */
    private fun reportPlaybackPathLoad(locator: Uri, platform: PlaybackPlatform, item: LxSourceItem? = null) {
        scope.launch {
            val target = currentMusicTarget()?.takeIf { it.locator == locator } ?: return@launch
            if (playbackHandoff.isRadioSelected || isShuttingDownForExit) return@launch
            ensurePlaybackPath(target)
            val previous = playbackPath.value.steps.firstOrNull { it.platform == platform && it.sourceId == item?.id }
            if (player.isPlaying && platform in setOf(PlaybackPlatform.LOCAL, PlaybackPlatform.DOWNLOADED, PlaybackPlatform.CONCEPT)) {
                playbackPathTracker.step(target, platform, PlaybackPathStatus.PLAYING)
                return@launch
            }
            if (previous?.status !in setOf(PlaybackPathStatus.PLAYING, PlaybackPathStatus.PAUSED)) {
                playbackPathTracker.step(target, platform, PlaybackPathStatus.LOADING, sourceId = item?.id)
            }
        }
    }

    private fun playbackPlatform(target: MusicTarget): PlaybackPlatform =
        target.locator?.let { fallbackPlaybackRoutes[it]?.song?.source }?.let { PlaybackPlatform.fromSource(it) }
            ?: playbackPath.value.currentPlatform
            ?: playbackPath.value.steps.lastOrNull { it.status in setOf(PlaybackPathStatus.LOADING, PlaybackPathStatus.PAUSED) }?.platform
            ?: originalPlaybackPlatform(target)

    private fun recordPlaybackPathFailure(target: MusicTarget, failure: PlaybackPathFailure) {
        ensurePlaybackPath(target)
        stepPlaybackPath(target, PlaybackPathStatus.FAILED, failure)
    }

    private fun stepPlaybackPath(target: MusicTarget, status: PlaybackPathStatus, failure: PlaybackPathFailure? = null) {
        val item = target.locator?.let { fallbackPlaybackRoutes[it]?.sourceItem ?: originalPlaybackSources[it] }
        playbackPathTracker.step(target, playbackPlatform(target), status, failure, item?.id)
    }

    private suspend fun reportFallbackPathStage(target: MusicTarget, item: LxSourceItem, source: String?, stage: LxPlaybackFallbackStage) {
        withContext(Dispatchers.Main) {
            val recovery = sourceRecovery ?: return@withContext
            if (recovery.token.target != target || !recovery.ownsCurrentPlayback()) return@withContext
            ensurePlaybackPath(target)
            if (stage == LxPlaybackFallbackStage.INITIALIZING) playbackPathTracker.failPending(target)
            if (stage == LxPlaybackFallbackStage.INITIALIZING && recovery.sourceItems.firstOrNull()?.id == item.id) {
                playbackPathTracker.attachOriginalSource(target, item.id, "音源 1")
            }
            if (stage == LxPlaybackFallbackStage.INITIALIZING) return@withContext
            val status = when (stage) {
                LxPlaybackFallbackStage.INITIALIZING -> PlaybackPathStatus.RESOLVING
                LxPlaybackFallbackStage.SEARCHING -> PlaybackPathStatus.SEARCHING
                LxPlaybackFallbackStage.RESOLVING -> PlaybackPathStatus.RESOLVING
                LxPlaybackFallbackStage.READY -> PlaybackPathStatus.LOADING
                LxPlaybackFallbackStage.NO_MATCH -> PlaybackPathStatus.NO_MATCH
                else -> PlaybackPathStatus.FAILED
            }
            val failure = when (stage) {
                LxPlaybackFallbackStage.SEARCH_FAILED -> PlaybackPathFailure.SEARCH
                LxPlaybackFallbackStage.RESOLVE_FAILED -> PlaybackPathFailure.RESOLVE
                LxPlaybackFallbackStage.INITIALIZE_FAILED -> PlaybackPathFailure.INITIALIZE
                else -> null
            }
            playbackPathTracker.step(target, PlaybackPlatform.fromSource(source), status, failure, item.id,
                "音源 ${recovery.sourceItems.indexOfFirst { it.id == item.id }.plus(1)}")
        }
    }

    private fun hasNetwork(): Boolean = connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    private fun waitOnNetworkError(target: MusicTarget) {
        if (waitingNetworkTarget == target) return
        waitingNetworkTarget = target
        waitingForNetworkConnection.value = true
        Toast.makeText(this@MusicService, getString(R.string.wait_to_reconnect), Toast.LENGTH_LONG).show()
    }

    private fun clearNetworkWait() {
        waitingNetworkTarget = null
        waitingForNetworkConnection.value = false
    }

    private fun stopPendingSourceRecovery(recovery: SourceRecoveryAttempt) {
        if (sourceRecovery !== recovery) return
        // 已起播的音频仍需使用原来的字节路由，不因关闭开关而中断。
        val stopLoading = !recovery.confirmedPlayback && recovery.ownsCurrentPlayback()
        cancelSourceRecovery(clearRoutes = stopLoading)
        if (stopLoading) {
            cancelMusicWatchdog()
            player.stop()
            player.pause()
        }
    }

    private fun cancelSourceRecovery(clearRoutes: Boolean = false) {
        sourceRecoveryGuard.invalidate()
        sourceRecovery?.promotionJob?.cancel()
        sourceRecovery?.selectionJob?.cancel()
        sourceRecovery = null
        sourceRecoveryJob?.cancel()
        sourceRecoveryJob = null
        sourceRecoveryDeadlineJob?.cancel()
        sourceRecoveryDeadlineJob = null
        if (clearRoutes) fallbackPlaybackRoutes.clear()
        LxSourceRuntime.releasePlaybackSources()
    }

    private fun SourceRecoveryAttempt.ownsCurrentPlayback(): Boolean = !isShuttingDownForExit &&
        sourceRecovery === this && sourceRecoveryGuard.owns(
            token, currentMusicTarget(), player.playWhenReady, playbackHandoff.isRadioSelected,
        )

    private fun suspendSourceRecoveryForFocus(target: MusicTarget) {
        playbackPathTracker.pause(target)
        // 不 stop：Media3 需要保留焦点监听以接收 GAIN；也不能更换现有 MediaPeriod 的路由。
        if (sourceRecovery?.confirmedPlayback != true) cancelSourceRecovery()
        cancelMusicWatchdog()
        suppressedRecoveryTarget = target
    }

    /** 原曲失败后先耗尽同脚本的平台，再尝试其他已导入脚本；不改原队列条目。 */
    private fun startSourceRecovery(target: MusicTarget, error: PlaybackException): Boolean {
        if (!autoSwitchSource) return false
        val song = player.currentMetadata ?: return false
        if (SourceCapabilities.isSubsonicMediaId(target.mediaId) || song.isLocal || song.localPath != null ||
            !SourceCapabilities.isLx(song.source) || !target.usesOnlineStream() || !player.playWhenReady || playbackHandoff.isRadioSelected ||
            player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
            !hasNetwork() || isShuttingDownForExit
        ) return false

        var recovery = sourceRecovery?.takeIf { it.token.target == target }
        if (recovery == null) {
            cancelSourceRecovery()
            recovery = SourceRecoveryAttempt(
                sourceRecoveryGuard.begin(target, SystemClock.elapsedRealtime()),
                error,
            ).also { sourceRecovery = it }
        }
        val active = recovery
        if (sourceRecoveryJob?.isActive == true) return true
        if (!sourceRecoveryGuard.canApply(active.token, currentMusicTarget(), player.playWhenReady,
                playbackHandoff.isRadioSelected, SystemClock.elapsedRealtime())) {
            if (active.ownsCurrentPlayback()) finishSourceRecovery(active)
            return true
        }

        cancelMusicWatchdog()
        active.confirmedPlayback = false
        scheduleSourceRecoveryDeadline(active)
        // stop 释放失败的加载和旧音频缓冲，但不清空队列或改变 playWhenReady。
        player.stop()
        if (!active.ownsCurrentPlayback()) {
            cancelSourceRecovery(clearRoutes = true)
            return true
        }
        AppLogManager.i(TAG, "在线播放失败，依次尝试平台与备用音源 window=${target.locator.playbackTraceNumber()}")
        sourceRecoveryJob = scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    if (active.client == null) {
                        val snapshot = LxSourceRuntime.sourceSnapshot()
                        active.snapshot = snapshot
                        active.sourceItems = snapshot.sources
                        active.client = LxPlaybackSourceRecoveryClient(
                            original = song,
                            items = snapshot.sources,
                            supportedSources = LxSourceRuntime::supportedPlaybackSources,
                            searchSongs = { query, source -> LxSearchClient.search(query, source).getOrThrow() },
                            resolveSong = { candidate, item -> LxSourceRuntime.resolveForSource(candidate, item) },
                            nowMs = SystemClock::elapsedRealtime,
                            deadlineMs = active.token.deadlineMs,
                            initiallyFailedPlatform = target.locator?.let { locator ->
                                val failedItem = fallbackPlaybackRoutes[locator]?.sourceItem ?: originalPlaybackSources[locator]
                                if (failedItem == null || failedItem.id == snapshot.sources.firstOrNull()?.id &&
                                    failedItem.script == snapshot.sources.firstOrNull()?.script)
                                    fallbackPlaybackRoutes[locator]?.song?.source ?: song.source else null
                            },
                            onStage = { item, source, stage -> reportFallbackPathStage(target, item, source, stage) },
                        )
                    }
                    val snapshot = active.snapshot ?: return@withContext null
                    if (!LxSourceRuntime.isSnapshotCurrent(snapshot)) return@withContext null
                    active.client?.next()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            ensureActive()
            if (!active.ownsCurrentPlayback()) return@launch
            sourceRecoveryJob = null
            val snapshot = active.snapshot
            if (snapshot == null || !LxSourceRuntime.isSnapshotCurrent(snapshot)) {
                stopPendingSourceRecovery(active)
                return@launch
            }
            observeRecoverySourceSelection(active)
            if (player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                suspendSourceRecoveryForFocus(target)
                return@launch
            }
            if (prepareDownloadedCopyForRecovery(target) { active.ownsCurrentPlayback() }) return@launch
            if (!LxSourceRuntime.isSnapshotCurrent(snapshot)) {
                stopPendingSourceRecovery(active)
                return@launch
            }
            if (!hasNetwork()) {
                cancelSourceRecovery(clearRoutes = true)
                waitOnNetworkError(target)
                return@launch
            }
            if (result == null || !sourceRecoveryGuard.canApply(active.token, currentMusicTarget(),
                    player.playWhenReady, playbackHandoff.isRadioSelected, SystemClock.elapsedRealtime())) {
                finishSourceRecovery(active)
                return@launch
            }
            if ((active.client?.timeLeftMs ?: 0L) <= 0L) {
                startSourceRecovery(target, active.error)
                return@launch
            }
            val locator = target.locator ?: run { finishSourceRecovery(active); return@launch }
            fallbackPlaybackRoutes[locator] = result
            onlineAttempt = OnlineAttempt(target, SystemClock.elapsedRealtime(), player.currentPosition, fallback = true,
                startupBudgetMs = minOf(8_000L, active.client?.timeLeftMs ?: 0L).coerceAtLeast(1L))
            // 仅 prepare，不调用 play；暂停、切歌和切电台均会作废这个结果。
            player.prepare()
        }
        return true
    }

    private fun scheduleSourceRecoveryDeadline(recovery: SourceRecoveryAttempt) {
        if (sourceRecoveryDeadlineJob?.isActive == true) return
        sourceRecoveryDeadlineJob = scope.launch {
            delay((recovery.token.deadlineMs - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            if (recovery.ownsCurrentPlayback()) {
                // 截止后不能用新的进度采样把迟到起播当成预算内成功。
                if (recovery.confirmedPlayback) confirmSourceRecovery(recovery)
                else finishSourceRecovery(recovery)
            } else if (sourceRecovery === recovery) cancelSourceRecovery(clearRoutes = true)
        }
    }

    private fun finishSourceRecovery(recovery: SourceRecoveryAttempt) {
        if (!recovery.ownsCurrentPlayback()) return
        val target = recovery.token.target
        if (player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
            suspendSourceRecoveryForFocus(target)
            return
        }
        playbackPathTracker.failPending(target)
        cancelSourceRecovery()
        cancelMusicWatchdog()
        player.stop()
        fallbackPlaybackRoutes.clear()
        if (currentMusicTarget() != target || !player.playWhenReady || playbackHandoff.isRadioSelected) return
        if (!hasNetwork()) {
            waitOnNetworkError(target)
            return
        }
        handlePlaybackFailure(recovery.error, "已尝试的平台和音源均无法播放，或自动恢复已超时，请稍后重试。")
    }

    private fun confirmSourceRecovery(recovery: SourceRecoveryAttempt) {
        if (!recovery.ownsCurrentPlayback()) return
        recovery.confirmedPlayback = true
        ensurePlaybackPath(recovery.token.target)
        stepPlaybackPath(recovery.token.target, PlaybackPathStatus.PLAYING)
        // 起播后不强行截断有效音频；仍保留本条目的已尝试平台和原 deadline，禁止 A/B 无限互换。
        sourceRecoveryDeadlineJob?.cancel()
        sourceRecoveryDeadlineJob = null
        consecutivePlaybackErr = 0
        playbackErrorDialogInfo.value = null
        promoteCompleteRecoverySource(recovery)
    }

    private fun promoteCompleteRecoverySource(recovery: SourceRecoveryAttempt) {
        if (!recovery.ownsCurrentPlayback() || !recovery.confirmedPlayback ||
            player.duration <= 0L || checkCurrentStreamCompleteness()) return
        val item = recovery.token.target.locator?.let { fallbackPlaybackRoutes[it]?.sourceItem } ?: return
        if (recovery.promotedSourceId == item.id || recovery.promotionJob?.isActive == true) return
        recovery.promotionJob = scope.launch {
            val snapshot = recovery.snapshot ?: return@launch
            recovery.promotingDefault = true
            try {
                val saved = LxSourceRuntime.promoteDefault(snapshot, item) {
                    recovery.ownsCurrentPlayback() && recovery.confirmedPlayback &&
                        recovery.token.target.locator?.let { fallbackPlaybackRoutes[it]?.sourceItem?.id } == item.id
                }
                if (saved && recovery.ownsCurrentPlayback()) {
                    recovery.snapshot = LxSourceRuntime.sourceSnapshot()
                    recovery.promotedSourceId = item.id
                    playbackPathTracker.defaultSaved(recovery.token.target)
                    AppLogManager.i(TAG, "已确认备用音源起播并保存默认音源 window=${recovery.token.target.locator.playbackTraceNumber()}")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (recovery.ownsCurrentPlayback()) playbackPathTracker.defaultSaveFailed(recovery.token.target)
                AppLogManager.w(TAG, "备用音源已起播，但保存默认音源失败")
            } finally {
                recovery.promotingDefault = false
                val currentSnapshot = recovery.snapshot
                if (sourceRecovery === recovery && currentSnapshot != null &&
                    !LxSourceRuntime.isSnapshotCurrent(currentSnapshot)) {
                    cancelSourceRecovery()
                }
            }
        }
    }

    private fun observeRecoverySourceSelection(recovery: SourceRecoveryAttempt) {
        if (recovery.selectionJob?.isActive == true) return
        recovery.selectionJob = scope.launch {
            dataStore.data.map { Triple(it[LxActiveSourceIdKey], it[LxSourceListKey], it[LxSourceSelectionRevisionKey]) }
                .distinctUntilChanged().collect {
                    val snapshot = recovery.snapshot ?: return@collect
                    if (!recovery.promotingDefault && sourceRecovery === recovery &&
                        !LxSourceRuntime.isSnapshotCurrent(snapshot)) {
                        // 手动改源作废未确认的加载；已经起播的音频不因设置变化中断。
                        stopPendingSourceRecovery(recovery)
                    }
                }
        }
    }

    private fun cancelMusicWatchdog() {
        musicWatchdog?.cancel()
        musicWatchdog = null
        onlineAttempt = null
    }

    private fun cancelIncompleteAudioCheck() {
        incompleteAudioGuard.invalidate()
        incompleteAudioJob?.cancel()
        incompleteAudioJob = null
        incompleteAudioCheck = null
    }

    /** 只在失败媒体已经释放后切换；正在读取的 MediaPeriod 不改变字节路由。 */
    private suspend fun prepareDownloadedCopyForRecovery(target: MusicTarget, stillOwns: () -> Boolean): Boolean {
        val downloaded = withContext(Dispatchers.IO) { downloadUtil.localMgr.getFilePathIfExists(target.mediaId) != null }
        if (!stillOwns() || !player.playWhenReady || playbackHandoff.isRadioSelected || isShuttingDownForExit ||
            player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) return true
        if (!downloaded) return false
        player.stop()
        cancelSourceRecovery()
        cancelMusicWatchdog()
        target.locator?.let(fallbackPlaybackRoutes::remove)
        player.prepare()
        return true
    }

    private fun isIncompleteOnlineStream(
        target: MusicTarget,
        song: MediaMetadata?,
        window: Timeline.Window,
        isFinal: Boolean = false,
        endPositionMs: Long = 0L,
    ): Boolean {
        if (song == null || song.isLocal || song.localPath != null || window.isPlaceholder) return false
        val isLxOnline = SourceCapabilities.isLx(song.source) && target.usesOnlineStream()
        val isKugouConcept = SourceCapabilities.isConcept(song.source) && target.conceptRoute() != null
        return (isLxOnline || isKugouConcept) && OnlinePlaybackCompleteness.isIncomplete(
            expectedDurationSeconds = song.duration,
            durationMs = window.durationMs,
            isFinal = isFinal,
            endPositionMs = endPositionMs,
            wasSeeked = seekedCompletenessTarget == target,
            isDynamic = window.isDynamic || window.isLive,
        )
    }

    private fun MusicTarget.conceptRoute(): ConceptStreamCache? = locator?.let(conceptStreams::get)
        ?.takeIf { it.accountScope == KugouConcept.accountState.value.accountScope }

    /** 在起播确认之前检查，不能用片段的少量进度把备用源晋升成默认源。 */
    private fun checkCurrentStreamCompleteness(): Boolean {
        if (handlingIncompleteAudio || incompleteAudioJob != null) return true
        if (isShuttingDownForExit || playbackHandoff.isRadioSelected || !player.playWhenReady || player.isPlayingAd ||
            player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
            player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_ENDED
        ) return false
        val target = currentMusicTarget() ?: return false
        val window = player.currentTimeline.getWindow(player.currentMediaItemIndex, Timeline.Window())
        if (!isIncompleteOnlineStream(target, player.currentMetadata, window,
                isFinal = player.playbackState == Player.STATE_ENDED, endPositionMs = player.currentPosition)) return false
        return scheduleIncompleteAudioRecovery(target)
    }

    /** 离开当前 Media3 事件批次再 stop/seek；自动切曲时按原窗口恢复，不按歌曲 ID 猜索引。 */
    private fun scheduleIncompleteAudioRecovery(target: MusicTarget): Boolean {
        if (handlingIncompleteAudio) return true
        if (!player.playWhenReady || playbackHandoff.isRadioSelected || isShuttingDownForExit ||
            player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) return false
        val observedTarget = currentMusicTarget() ?: return false
        incompleteAudioCheck?.takeIf { incompleteAudioJob != null && it.target == target }?.let { pending ->
            // READY 检查排队后也可能已自然切到下一首，更新本批事件的观察窗口而不重置恢复轮次。
            if (pending.token.target != observedTarget) pending.token = incompleteAudioGuard.begin(observedTarget, SystemClock.elapsedRealtime())
            return true
        }
        cancelIncompleteAudioCheck()
        val check = IncompleteAudioCheck(target, incompleteAudioGuard.begin(observedTarget, SystemClock.elapsedRealtime()))
        incompleteAudioCheck = check
        sourceRecovery?.promotionJob?.cancel()
        incompleteAudioJob = scope.launch {
            var applied = false
            try {
                if (incompleteAudioCheck !== check) return@launch
                incompleteAudioJob = null
                incompleteAudioCheck = null
                if (!incompleteAudioGuard.canApply(check.token, currentMusicTarget(), player.playWhenReady,
                        playbackHandoff.isRadioSelected, SystemClock.elapsedRealtime()) || isShuttingDownForExit ||
                    player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) return@launch
                val timeline = player.currentTimeline
                val index = (0 until timeline.windowCount).firstOrNull {
                    val window = timeline.getWindow(it, Timeline.Window())
                    window.uid == target.windowUid && window.mediaItem.mediaId == target.mediaId &&
                        window.mediaItem.localConfiguration?.uri == target.locator
                } ?: return@launch
                val failedSong = timeline.getWindow(index, Timeline.Window()).mediaItem.metadata
                val concept = SourceCapabilities.isConcept(failedSong?.source)
                val failedRoute = if (concept) target.conceptRoute() ?: return@launch else null
                val retryStandard = failedRoute != null && KugouPlaybackProtocol.incompleteAction(failedRoute.quality) ==
                    KugouPlaybackProtocol.IncompleteAction.RETRY_STANDARD
                val standardItem = if (retryStandard) timeline.getWindow(index, Timeline.Window()).mediaItem.let { item ->
                    item.buildUpon().setUri(playbackLocatorUri(item.mediaId, failedSong?.source)).build()
                } else null
                var recoveryTarget = target
                val playlistId = queuePlaylistId
                val historySession = if (concept) playbackHistoryTracker.sessionForContinuation(target) else null
                applied = true
                handlingIncompleteAudio = true
                try {
                    cancelNextTrackPreload()
                    cancelMusicWatchdog()
                    player.stop()
                    // 备用音频绕过磁盘缓存，只淘汰实际出问题的原曲在线缓存。
                    if (!concept && target.locator?.let(fallbackPlaybackRoutes::containsKey) != true) {
                        songUrlCache.remove(target.mediaId)
                        rejectedPlaybackCache.reject(target.mediaId)
                    }
                    if (concept && target.locator != null) synchronized(conceptRouteLock) {
                        conceptQualityRevision++
                        conceptStreams.remove(target.locator)
                        conceptRetries.remove(target.locator)
                        if (conceptPreload?.mediaId == target.mediaId) conceptPreload = null
                        standardItem?.localConfiguration?.uri?.let { locator ->
                            KugouConcept.accountState.value.accountScope?.let { conceptStandardRoutes.put(locator, it) }
                        }
                    }
                    if (standardItem != null) exoPlayer.replaceMediaItem(index, standardItem)
                    exoPlayer.seekTo(index, 0L)
                    recoveryTarget = currentMusicTarget() ?: target
                    if (concept && recoveryTarget != target) playbackHistoryTracker.continueSession(historySession, recoveryTarget)
                    seekedCompletenessTarget = null
                    currentMediaMetadata.value = player.currentMetadata
                    queuePlaylistId = playlistId
                } finally {
                    handlingIncompleteAudio = false
                }
                if (currentMusicTarget() != recoveryTarget || !player.playWhenReady || playbackHandoff.isRadioSelected) return@launch
                if (failedRoute != null) {
                    incompleteAudioGuard.invalidate()
                    recordPlaybackPathFailure(recoveryTarget, PlaybackPathFailure.INCOMPLETE)
                    if (retryStandard) {
                        AppLogManager.i(TAG, "酷狗高音质流不完整，尝试标准音质 128k")
                        Toast.makeText(this@MusicService, "高音质播放不完整，正在尝试标准音质", Toast.LENGTH_SHORT).show()
                        if (hasNetwork()) player.prepare() else waitOnNetworkError(recoveryTarget)
                    } else {
                        val detail = if (failedRoute.stream.access == KugouPlaybackAccess.PREVIEW) "这首歌当前仅有试听权限，无法播放完整歌曲"
                        else "酷狗标准音质返回的音频不完整，请在官方客户端确认这首歌的播放情况。"
                        AppLogManager.w(TAG, "酷狗标准音质流不完整 access=${failedRoute.stream.access.name}")
                        handlePlaybackFailure(PlaybackException(detail, null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED), detail)
                    }
                    return@launch
                }
                val restoredToken = incompleteAudioGuard.begin(target, SystemClock.elapsedRealtime())
                if (prepareDownloadedCopyForRecovery(target) { incompleteAudioGuard.canApply(restoredToken, currentMusicTarget(),
                        player.playWhenReady, playbackHandoff.isRadioSelected, SystemClock.elapsedRealtime()) }) return@launch
                incompleteAudioGuard.invalidate()
                recordPlaybackPathFailure(target, PlaybackPathFailure.INCOMPLETE)
                AppLogManager.w(TAG, "在线音频不完整 stage=media_incomplete autoSwitch=$autoSwitchSource")
                val error = PlaybackException(LxTrialAudioException.DETAIL, null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)
                if (startSourceRecovery(target, error)) return@launch
                if (!hasNetwork()) {
                    waitOnNetworkError(target)
                    return@launch
                }
                handlePlaybackFailure(error, LxTrialAudioException.DETAIL)
            } finally {
                // 延迟恢复作废时不能把已自动切到下一首的 UI/队列收尾永远吞掉。
                if (!applied && !isShuttingDownForExit && incompleteAudioJob == null &&
                    !handlingIncompleteAudio && currentMusicTarget()?.let { it != target } == true
                ) {
                    onMediaItemTransition(player.currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
                    syncCurrentPlaybackPresentation()
                    refreshAudioDetails(true)
                    reconcileMusicWatchdog()
                }
            }
        }
        return true
    }

    private fun syncCurrentPlaybackPresentation() {
        currentMediaMetadata.value = player.currentMetadata
        if (player.currentMediaItem != null) queueBoard.value.setCurrQueuePosIndex(player.currentMediaItemIndex)
        updateNotification()
    }

    private fun reconcileMusicWatchdog() {
        if (checkCurrentStreamCompleteness()) return
        val target = currentMusicTarget()
        val song = player.currentMetadata
        if (target == null || song == null || song.isLocal || !SourceCapabilities.isLx(song.source) ||
            playbackHandoff.isRadioSelected || !player.playWhenReady ||
            player.playbackState != Player.STATE_BUFFERING && player.playbackState != Player.STATE_READY
        ) {
            cancelMusicWatchdog()
            return
        }
        if (onlineAttempt?.target != target) cancelMusicWatchdog()
        val now = SystemClock.elapsedRealtime()
        val attempt = onlineAttempt ?: OnlineAttempt(target, now, player.currentPosition,
            fallback = target.locator?.let(fallbackPlaybackRoutes::containsKey) == true).also { onlineAttempt = it }
        if (player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
            attempt.progress.suspendClock(now)
        } else {
            attempt.progress.resumeClock(now, player.currentPosition)
        }
        if (musicWatchdog != null) return
        musicWatchdog = scope.launch {
            while (onlineAttempt === attempt && player.playWhenReady &&
                !playbackHandoff.isRadioSelected && currentMusicTarget() == target
            ) {
                if (target.usesOnlineStream() &&
                    player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                    (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
                ) {
                    if (checkCurrentStreamCompleteness()) return@launch
                    val recovery = sourceRecovery?.takeIf { it.token.target == target }
                    if (recovery != null && !recovery.confirmedPlayback && (recovery.client?.timeLeftMs ?: 0L) <= 0L) {
                        onMusicTimeout(attempt, OnlinePlaybackProgress.Timeout.STARTUP)
                        return@launch
                    }
                    val hadProgress = attempt.progress.hasPlayed
                    val timeout = attempt.progress.sample(SystemClock.elapsedRealtime(), player.currentPosition, player.isPlaying)
                    if (!hadProgress && attempt.progress.hasPlayed) {
                        ensurePlaybackPath(target)
                        stepPlaybackPath(target, PlaybackPathStatus.PLAYING)
                        consecutivePlaybackErr = 0
                        playbackErrorDialogInfo.value = null
                        // 原生时间轴真正推进后才算换源成功，保留当前内存路由。
                        sourceRecovery?.takeIf { it.token.target == target }?.let(::confirmSourceRecovery)
                        recordPlaybackStartedIfNeeded(target)
                    }
                    sourceRecovery?.takeIf { it.confirmedPlayback }?.let { confirmed ->
                        // 未知总时长的片段可能先有进度再正常 EOF，不能只凭短暂出声保存默认音源。
                        promoteCompleteRecoverySource(confirmed)
                        if (attempt.progress.hasStablePlayback(SystemClock.elapsedRealtime()) && confirmed.promotionJob?.isActive != true) {
                            cancelSourceRecovery()
                        }
                    }
                    if (timeout != null) {
                        onMusicTimeout(attempt, timeout)
                        return@launch
                    }
                }
                delay(500)
            }
        }
    }

    private fun onMusicTimeout(attempt: OnlineAttempt, timeout: OnlinePlaybackProgress.Timeout) {
        if (onlineAttempt !== attempt || currentMusicTarget() != attempt.target || !player.playWhenReady) return
        val detail = when (timeout) {
            OnlinePlaybackProgress.Timeout.STARTUP -> "歌曲起播超时，点击播放可重新取流。"
            OnlinePlaybackProgress.Timeout.STALL -> "歌曲播放长时间没有进展，点击播放可从断点重试。"
        }
        AppLogManager.w(TAG, "在线歌曲播放超时 stage=${timeout.name}")
        songUrlCache.remove(attempt.target.mediaId)
        val error = PlaybackException(detail, null, PlaybackException.ERROR_CODE_TIMEOUT)
        recordPlaybackPathFailure(attempt.target, when (timeout) {
            OnlinePlaybackProgress.Timeout.STARTUP -> PlaybackPathFailure.STARTUP_TIMEOUT
            OnlinePlaybackProgress.Timeout.STALL -> PlaybackPathFailure.STALL_TIMEOUT
        })
        if (startSourceRecovery(attempt.target, error)) return
        // 停止当前加载但保留原生队列和断点；仅 pause 不会释放卡住的加载任务。
        player.stop()
        if (currentMusicTarget() != attempt.target || !player.playWhenReady || playbackHandoff.isRadioSelected) return
        if (!hasNetwork()) {
            waitOnNetworkError(attempt.target)
            return
        }
        handlePlaybackFailure(error, detail)
    }

    private fun handlePlaybackFailure(error: PlaybackException, detail: String? = null) {
        if (dataStore.get(SkipOnErrorKey, false)) skipOnError(error, detail)
        else stopOnError(error, detail)
    }

    private fun skipOnError(error: PlaybackException, detail: String?) {
        /**
         * Auto skip to the next media item on error.
         *
         * To prevent a "runaway diesel engine" scenario, force the user to take action after
         * too many errors come up too quickly. Pause to show player "stopped" state
         */
        consecutivePlaybackErr += 2
        val nextWindowIndex = player.nextMediaItemIndex

        if (consecutivePlaybackErr <= MAX_PLAYER_CONSECUTIVE_ERR && nextWindowIndex != C.INDEX_UNSET) {
            player.seekTo(nextWindowIndex, C.TIME_UNSET)
            player.prepare()
            player.play()

            Toast.makeText(this@MusicService, getString(R.string.err_play_next_on_error), Toast.LENGTH_SHORT).show()
            return
        }

        player.pause()
        consecutivePlaybackErr = 0
        notifyPlaybackError(error, detail)
    }

    private fun stopOnError(error: PlaybackException, detail: String?) {
        player.pause()
        notifyPlaybackError(error, detail)
    }


// Player overrides

    override fun onPlayerError(error: PlaybackException) {
        super.onPlayerError(error)
        val currentError = exoPlayer.playerError ?: return
        if (playbackHandoff.isRadioSelected || currentError !== error) return
        val target = currentMusicTarget() ?: return
        val errorPeriod = currentError.mediaPeriodId?.periodUid
        if (errorPeriod != null) {
            val timeline = player.currentTimeline
            val index = player.currentPeriodIndex
            if (index !in 0 until timeline.periodCount || timeline.getUidOfPeriod(index) != errorPeriod) return
        }

        val metadata = player.currentMetadata
        val causes = generateSequence<Throwable>(error) { it.cause }
        val resolveError = causes.filterIsInstance<PlaybackUrlResolutionException>().firstOrNull()
        val serverResolveError = causes.filterIsInstance<ServerPlaybackResolutionException>().firstOrNull()
        val serverStreamError = causes.filterIsInstance<ServerStreamException>().firstOrNull()
        val qmcError = causes.filterIsInstance<QmcKeyException>().firstOrNull()
        val failureStage = when {
            resolveError?.trialAudio == true -> PlaybackPathFailure.INCOMPLETE
            resolveError != null || serverResolveError != null -> PlaybackPathFailure.RESOLVE
            else -> PlaybackPathFailure.MEDIA
        }
        recordPlaybackPathFailure(target, failureStage)
        val httpError = causes.filterIsInstance<HttpDataSourceException>().firstOrNull()
        val invalidResponse = httpError as? InvalidResponseCodeException
        val originalPlatform = originalPlaybackPlatform(target)
        val serverTrack = originalPlatform == PlaybackPlatform.MUSIC_SERVER
        AppLogManager.e(TAG, "播放器错误 window=${target.locator.playbackTraceNumber()} " +
            "source=${originalPlatform.name} code=${error.errorCode} stage=${failureStage.name.lowercase()} " +
            "${serverStreamError?.diagnosticFields() ?: "http=${invalidResponse?.responseCode}"} reason=${serverResolveError?.reason} " +
            "autoSwitch=$autoSwitchSource recovery=${if (serverTrack) "excluded" else "evaluate"}")
        val wmaError = causes.filterIsInstance<WmaException>().firstOrNull()
        if (wmaError != null) {
            if (player.playWhenReady && wmaError.failure != WmaFailure.CANCELLED) {
                handlePlaybackFailure(error, wmaError.failure.message)
            }
            return
        }
        val conceptLocator = target.locator.takeIf { !serverTrack && SourceCapabilities.isConcept(metadata?.source) }
        val lxSong = !serverTrack && metadata != null && !metadata.isLocal && SourceCapabilities.isLx(metadata.source)
        val expiredLink = invalidResponse?.takeIf {
            lxSong && it.dataSpec.key == target.mediaId && isExpiredLxLink(it.responseCode, target.mediaId)
        }
        // 即使刷新次数用尽或已经暂停，也不让同一个失败地址被手动重试重新使用。
        if (expiredLink != null) {
            songUrlCache[target.mediaId]?.takeIf { it.first == expiredLink.dataSpec.uri.toString() }?.let {
                songUrlCache.remove(target.mediaId, it)
            }
        }
        if (!player.playWhenReady) return
        val connected = hasNetwork()

        if (conceptLocator != null && error.errorCode in 2000..2999) {
            AppLogManager.w(TAG, "酷狗概念版播放错误 code=${error.errorCode}")
            val retry = synchronized(conceptRouteLock) {
                val cached = conceptStreams[conceptLocator]?.takeIf {
                    it.accountScope == KugouConcept.accountState.value.accountScope
                }
                val attempts = conceptRetries[conceptLocator] ?: 0
                if (cached == null || attempts >= 2 || !connected ||
                    KugouConcept.accountState.value.status != KugouAccountStatus.SIGNED_IN
                ) false else {
                    conceptRetries.put(conceptLocator, attempts + 1)
                    val nextCandidate = KugouPlaybackProtocol.nextCandidateForRetry(
                        cached.stream, cached.candidate, KugouConcept.sessionVersion.value,
                    )
                    val next = if (nextCandidate != null) {
                        AppLogManager.i(TAG, "酷狗概念版播放失败，切换备用地址重试")
                        cached.copy(candidate = nextCandidate)
                    } else {
                        AppLogManager.i(TAG, "酷狗概念版播放失败，沿用原音质重新解析播放地址")
                        cached.copy(stream = cached.stream.copy(expiresAt = 0L), candidate = 0)
                    }
                    conceptPreload = null
                    conceptStreams.put(conceptLocator, next)
                    true
                }
            }
            if (retry) {
                player.prepare()
                return
            }
        }

        val attempt = onlineAttempt?.takeIf { it.target == target }
        val usesOnlineStream = lxSong && (target.usesOnlineStream() || resolveError != null)
        val mediaTimedOut = usesOnlineStream && (error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        if (mediaTimedOut) {
            songUrlCache[target.mediaId]?.takeIf { httpError == null || it.first == httpError.dataSpec.uri.toString() }?.let {
                songUrlCache.remove(target.mediaId, it)
            }
        }
        if (!connected && (conceptLocator != null || usesOnlineStream || expiredLink != null)) {
            waitOnNetworkError(target)
            return
        }
        if (usesOnlineStream && player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
            suspendSourceRecoveryForFocus(target)
            return
        }

        if (expiredLink != null && refreshedLxTarget != target && target.locator?.let(fallbackPlaybackRoutes::containsKey) != true &&
            player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
            val now = SystemClock.elapsedRealtime()
            val position = player.currentPosition
            val active = attempt ?: OnlineAttempt(target, now, position).also { onlineAttempt = it }
            if (active.progress.tryRefresh(now, position)) {
                refreshedLxTarget = target
                AppLogManager.w(TAG, "在线播放直链失效，重新取流 http=${expiredLink.responseCode}")
                // 准备同一原生条目会保留当前断点；不要再次调用 play 覆盖用户意图。
                player.prepare()
                return
            }
        }

        if (conceptLocator != null) synchronized(conceptRouteLock) {
            conceptStreams[conceptLocator]?.takeIf { it.accountScope == KugouConcept.accountState.value.accountScope }?.let { cached ->
                conceptStreams.put(conceptLocator, cached.copy(stream = cached.stream.copy(expiresAt = 0L), candidate = 0))
            }
            conceptPreload = null
        }
        val detail = when {
            serverResolveError?.reason in setOf("missing_metadata", "identity") -> "请返回音乐服务器曲库重新选择这首歌。"
            serverResolveError != null || serverStreamError?.httpCode in setOf(401, 403) ||
                serverStreamError?.subsonicCode in setOf(40, 41, 42, 43, 44, 45, 50) ->
                "请在设置中检查音乐服务器地址、账号和权限。"
            serverStreamError?.subsonicCode == 70 -> "服务器上找不到这首歌，请刷新曲库后重试。"
            serverStreamError?.httpCode == 404 -> "服务器的播放地址不存在，请检查音乐服务器地址和代理配置。"
            serverStreamError?.failure == ServerStreamFailure.HTML ->
                "服务器返回了网页而不是音频，请检查服务器地址和反向代理。"
            serverStreamError?.subsonicCode != null -> "音乐服务器拒绝了播放请求（错误码 ${serverStreamError.subsonicCode}）。"
            serverStreamError?.failure == ServerStreamFailure.HTTP -> "音乐服务器取流失败（HTTP ${serverStreamError.httpCode}）。"
            serverStreamError != null -> "服务器返回了非音频响应，请检查服务器连接和代理配置。"
            serverTrack -> "请检查音乐服务器连接，或重新播放这首歌。"
            resolveError?.trialAudio == true -> LxTrialAudioException.DETAIL
            resolveError?.timedOut == true -> "音源取流超时，请稍后重试。"
            resolveError?.unsupportedSource == true -> "当前音源脚本不支持这个平台，请更换或更新音源后重试。"
            resolveError != null -> "无法获取有效的播放地址，请检查音源后重试。"
            qmcError != null -> "加密音频解密失败或缺少解密密钥，请更换音源后重试。"
            mediaTimedOut && attempt?.progress?.hasPlayed == true -> "歌曲缓冲超时，点击播放可从断点重试。"
            mediaTimedOut -> "歌曲起播超时，点击播放可重新取流。"
            else -> null
        }
        if (usesOnlineStream && (resolveError != null || isPlaybackSourceFailure(error.errorCode))) {
            songUrlCache[target.mediaId]?.takeIf { httpError == null || it.first == httpError.dataSpec.uri.toString() }?.let {
                songUrlCache.remove(target.mediaId, it)
            }
            if (startSourceRecovery(target, error)) return
        }
        handlePlaybackFailure(error, detail)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        val pathTarget = currentMusicTarget()
        if (pathTarget != null && !playbackHandoff.isRadioSelected) {
            ensurePlaybackPath(pathTarget)
            if (isPlaying && pathTarget.usesOnlineStream() != true) {
                val platform = playbackPlatform(pathTarget)
                playbackPathTracker.step(pathTarget, platform, PlaybackPathStatus.PLAYING)
                if (originalPlaybackPlatform(pathTarget) == PlaybackPlatform.MUSIC_SERVER) {
                    AppLogManager.i(TAG, "playback window=${pathTarget.locator.playbackTraceNumber()} " +
                        "source=${platform.name} stage=native_playing")
                }
                recordPlaybackStartedIfNeeded(pathTarget)
            } else if (!isPlaying) {
                if (pathTarget.usesOnlineStream() == true) {
                    val attempt = onlineAttempt?.takeIf { it.target == pathTarget }
                    if (attempt != null && !attempt.progress.hasPlayed) {
                        attempt.progress.sample(SystemClock.elapsedRealtime(), player.currentPosition, true)
                        if (attempt.progress.hasPlayed) {
                            recordPlaybackStartedIfNeeded(pathTarget)
                        }
                    }
                }
                if (!player.playWhenReady) playbackPathTracker.pause(pathTarget)
            }
        }
        // 普通在线项等时间轴推进后再清除失败状态。
        if (isPlaying && currentMusicTarget()?.usesOnlineStream() != true) {
            playbackErrorDialogInfo.value = null
        }
        if (!isPlaying && player.currentMediaItem != null) {
            val pos = player.currentPosition
            val q = queueBoard.value.getCurrentQueue()
            q?.lastSongPos = pos
        }
        if (isPlaying) scheduleNextTrackPreload() else cancelNextTrackPreload()
        super.onIsPlayingChanged(isPlaying)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady && !player.playWhenReady) {
            cancelIncompleteAudioCheck()
            currentMusicTarget()?.let { playbackPathTracker.pause(it) }
            val wasRecovering = sourceRecovery?.confirmedPlayback == false
            val attempt = onlineAttempt
            val target = currentMusicTarget()
            if (wasRecovering || target?.usesOnlineStream() == true &&
                player.playbackState == Player.STATE_BUFFERING &&
                (attempt?.progress?.hasPlayed != true || attempt.progress.refreshing)
            ) player.stop()
            // 已起播的路由没有在途匹配任务，暂停保留其已尝试平台，避免短播/暂停反复重置预算。
            if (sourceRecovery?.confirmedPlayback != true) cancelSourceRecovery(clearRoutes = wasRecovering)
            refreshedLxTarget = null
            suppressedRecoveryTarget = null
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) queueLoadJob?.cancel()
            clearNetworkWait()
            cancelMusicWatchdog()
            cancelNextTrackPreload()
        }
        if (playWhenReady && player.playWhenReady &&
            player.currentMediaItem != null
        ) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                playbackHandoff.selectMusic()
            }
            if (!playbackHandoff.isRadioSelected) {
                maybeAutoLoadKugouRadio()
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST && player.playbackState == STATE_IDLE) {
                    player.prepare()
                }
            }
        }
    }

    private fun maybeAutoLoadKugouRadio(reason: Int = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
        if (isShuttingDownForExit || queueLoadJob?.isActive == true) return
        val board = queueBoard.value
        val queue = board.getCurrentQueue() ?: return
        val count = player.mediaItemCount
        val index = player.currentMediaItemIndex
        val mode = shouldAutoLoadKugouRadio(
            autoLoadMoreEnabled = dataStore.get(AutoLoadMoreKey, true),
            playWhenReady = player.playWhenReady,
            isBroadcastRadioSelected = playbackHandoff.isRadioSelected,
            transitionReason = reason,
            mediaItemCount = count,
            currentMediaItemIndex = index,
            playlistId = queue.playlistId,
            title = queue.title,
            currentSource = player.currentMetadata?.source,
            prefetchRemaining = KUGOU_RADIO_PREFETCH_REMAINING,
        ) ?: return
        if (com.dd3boh.outertune.source.kugou.KugouConcept.accountState.value.status !=
            com.dd3boh.outertune.source.kugou.KugouAccountStatus.SIGNED_IN
        ) return

        val revision = board.queueRevision
        val queueSize = queue.getSize()
        val loadKey = KugouRadioLoadKey(queue.id, revision, mode)
        if (kugouRadioAutoLoadJob?.isActive == true) {
            if (kugouRadioActiveLoadKey == loadKey) return
            kugouRadioAutoLoadJob?.cancel()
        }
        val lastAttempt = kugouRadioLastAttempt
        val nowMs = SystemClock.elapsedRealtime()
        if (lastAttempt != null &&
            lastAttempt.queueId == queue.id &&
            lastAttempt.queueRevision == revision &&
            lastAttempt.mode == mode &&
            lastAttempt.queueSize == queueSize &&
            lastAttempt.currentIndex == index &&
            lastAttempt.addedCount == 0 &&
            nowMs - lastAttempt.completedAtMs in 0 until KUGOU_RADIO_RETRY_COOLDOWN_MS
        ) {
            return
        }

        val sessionVersion = com.dd3boh.outertune.source.kugou.KugouConcept.sessionVersion.value
        val initialExistingIds = queue.queue.mapTo(HashSet(queue.queue.size)) { it.id }
        kugouRadioActiveLoadKey = loadKey
        kugouRadioAutoLoadJob = scope.launch {
            var addedCount = 0
            try {
                val fetched = withContext(Dispatchers.IO) {
                    com.dd3boh.outertune.source.kugou.KugouConcept.radioSongs(mode)
                }
                val candidateNew = fetched.distinctBy { it.id }.filter { it.id !in initialExistingIds }
                val songsToInsert = candidateNew.ifEmpty { fetched.distinctBy { it.id } }
                if (songsToInsert.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        songsToInsert.forEach { database.insert(it) }
                    }
                }
                ensureActive()
                val stillValid = !isShuttingDownForExit &&
                    board === queueBoard.value &&
                    board.getCurrentQueue() === queue &&
                    board.queueRevision == revision &&
                    queueLoadJob?.isActive != true &&
                    com.dd3boh.outertune.source.kugou.KugouConcept.sessionVersion.value == sessionVersion &&
                    com.dd3boh.outertune.source.kugou.KugouConcept.accountState.value.status ==
                        com.dd3boh.outertune.source.kugou.KugouAccountStatus.SIGNED_IN &&
                    com.dd3boh.outertune.source.kugou.KugouRadioMode.fromQueue(
                        queue.playlistId,
                        queue.title,
                        player.currentMetadata?.source,
                    ) == mode &&
                    player.mediaItemCount > 0 &&
                    player.currentMediaItemIndex >= 0 &&
                    player.mediaItemCount - player.currentMediaItemIndex <= KUGOU_RADIO_PREFETCH_REMAINING
                if (stillValid && songsToInsert.isNotEmpty()) {
                    val appended = board.appendToCurrentQueue(queue, songsToInsert)
                    addedCount = appended.size
                    if (addedCount > 0) {
                        AppLogManager.i(TAG, "酷狗${mode.title}已自动追加 $addedCount 首推荐歌曲")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogManager.w(TAG, "酷狗${mode.title}自动加载更多歌曲失败：${e.message ?: "未知原因"}")
            } finally {
                kugouRadioLastAttempt = KugouRadioAutoLoadState(
                    queueId = queue.id,
                    queueRevision = revision,
                    mode = mode,
                    queueSize = queueSize,
                    currentIndex = index,
                    completedAtMs = SystemClock.elapsedRealtime(),
                    addedCount = addedCount,
                )
                if (kugouRadioAutoLoadJob === coroutineContext[Job]) {
                    kugouRadioActiveLoadKey = null
                    kugouRadioAutoLoadJob = null
                }
            }
        }
    }

    private fun pauseForRadio() {
        cancelIncompleteAudioCheck()
        currentMusicTarget()?.let { playbackPathTracker.pause(it) }
        val hadFallback = fallbackPlaybackRoutes.isNotEmpty()
        // 保留已建 MediaPeriod 的路由；若要清除路由必须先释放这个加载。
        cancelSourceRecovery()
        suppressedRecoveryTarget = null
        queueLoadJob?.cancel()
        kugouRadioAutoLoadJob?.cancel()
        cancelNextTrackPreload()
        audioFadeController.cancelForImmediateStop()
        exoPlayer.pause()
        if (hadFallback) exoPlayer.stop()
        clearNetworkWait()
        cancelMusicWatchdog()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        super.onMediaItemTransition(mediaItem, reason)
        if (handlingIncompleteAudio) {
            if (mediaItem != null) queueBoard.value.setCurrQueuePosIndex(player.currentMediaItemIndex)
            return
        }
        if (incompleteAudioJob != null && incompleteAudioCheck?.token?.target == currentMusicTarget() &&
            (reason == MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
            syncCurrentPlaybackPresentation()
            return
        }
        cancelIncompleteAudioCheck()
        seekedCompletenessTarget = null
        playbackHistoryTracker.onTransition(
            currentKey = currentMusicTarget(),
            resetCurrentSession = reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
        )
        playbackPathTracker.clear()
        currentMusicTarget()?.let(::ensurePlaybackPath)
        cancelSourceRecovery()
        // 单曲循环可能复用同一 MediaPeriod 和 seek map，保留当前 locator 已选的音频路由。
        val currentLocator = currentMusicTarget()?.locator
        fallbackPlaybackRoutes.keys.removeIf { it != currentLocator }
        originalPlaybackSources.keys.removeIf { it != currentLocator }
        refreshedLxTarget = null
        suppressedRecoveryTarget = null
        val wasWaitingForNetwork = waitingNetworkTarget != null
        clearNetworkWait()
        cancelMusicWatchdog()
        playbackErrorDialogInfo.value = null
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) mediaItem?.localConfiguration?.uri?.let { conceptRetries.remove(it) }
        if (mediaItem?.mediaId != previousTransitionId) {
            deleteServerPreloadActiveIfChanged(mediaItem?.mediaId)
            previousTransitionId = mediaItem?.mediaId
        }
        // +2 when and error happens, and -1 when transition. Thus when error, number increments by 1, else doesn't change
        if (consecutivePlaybackErr > 0) {
            consecutivePlaybackErr--
        }

        if (mediaItem != null && player.playWhenReady && reason == MEDIA_ITEM_TRANSITION_REASON_SEEK &&
            wasWaitingForNetwork && player.playbackState == STATE_IDLE && !playbackHandoff.isRadioSelected
        ) {
            // 断网等待时用户主动切曲，按新条目独立加载，让下一首离线副本也能立即播放。
            player.prepare()
        }

        // 清空播放器的空媒体回调不能在最终保存后把歌曲索引和队列顺序写回旧值。
        val q = queueBoard.value.getCurrentQueue()
        if (mediaItem != null) {
            queueBoard.value.setCurrQueuePosIndex(player.currentMediaItemIndex)
            maybeAutoLoadKugouRadio(reason)
        }

        // reshuffle queue when shuffle AND repeat all are enabled
        // no, when repeat mode is on, player does not "STATE_ENDED"
        if (q != null && player.mediaItemCount > 1 && player.currentMediaItemIndex == player.mediaItemCount - 1 &&
            (reason == MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == MEDIA_ITEM_TRANSITION_REASON_SEEK) &&
            player.shuffleModeEnabled && player.repeatMode == REPEAT_MODE_ALL
        ) {
            scope.launch(SilentHandler) {
                // or else race condition: Assertions.checkArgument(eventTime.realtimeMs >= currentPlaybackStateStartTimeMs) fails in updatePlaybackState()
                delay(200)
                val board = queueBoard.value
                if (board.getCurrentQueue() === q && player.shuffleModeEnabled && player.repeatMode == REPEAT_MODE_ALL &&
                    player.currentMediaItemIndex == player.mediaItemCount - 1
                ) {
                    val startOrder = if (player.mediaItemCount > 2) QueueStartOrder.SELECTED else QueueStartOrder.RANDOM
                    board.loadQueue(q, true, startOrder)
                }
            }
        }

        scheduleNextTrackPreload()
        updateNotification() // also updates when queue changes
    }

    override fun onPlaybackStateChanged(@Player.State playbackState: Int) {
        if (playbackState == STATE_IDLE) {
            queuePlaylistId = null
        }
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (handlingIncompleteAudio) return
        val completedWindow = oldPosition.windowUid != newPosition.windowUid ||
            oldPosition.contentPositionMs > 0L && newPosition.contentPositionMs == 0L && player.repeatMode != REPEAT_MODE_OFF
        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && completedWindow &&
            oldPosition.adGroupIndex == C.INDEX_UNSET && !player.isPlayingAd) {
            val oldItem = oldPosition.mediaItem
            val timeline = player.currentTimeline
            val oldIndex = (0 until timeline.windowCount).firstOrNull {
                timeline.getWindow(it, Timeline.Window()).uid == oldPosition.windowUid
            }
            if (oldItem != null && oldIndex != null) {
                val window = timeline.getWindow(oldIndex, Timeline.Window())
                val target = MusicTarget(window.uid, oldItem.mediaId, oldItem.localConfiguration?.uri)
                if (isIncompleteOnlineStream(target, oldItem.metadata, window, true, oldPosition.contentPositionMs) &&
                    scheduleIncompleteAudioRecovery(target)) return
            }
        }
        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            cancelIncompleteAudioCheck()
            seekedCompletenessTarget = currentMusicTarget()
        }
        if (reason == Player.DISCONTINUITY_REASON_SEEK && sourceRecovery != null) {
            val target = currentMusicTarget()
            target?.let { playbackPathTracker.pause(it) }
            // prepare 对 READY/BUFFERING 是 no-op；先释放旧 extractor，不能复用备用文件的字节偏移。
            player.stop()
            cancelSourceRecovery(clearRoutes = true)
            cancelMusicWatchdog()
            if (target != null && player.playWhenReady && !playbackHandoff.isRadioSelected) player.prepare()
        }
        val attempt = onlineAttempt ?: return
        if (attempt.target == currentMusicTarget()) {
            attempt.progress.rebase(SystemClock.elapsedRealtime(), newPosition.positionMs, reason == Player.DISCONTINUITY_REASON_SEEK)
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (handlingIncompleteAudio) return
        if (incompleteAudioJob != null) {
            syncCurrentPlaybackPresentation()
            return
        }
        if (checkCurrentStreamCompleteness()) return
        if (events.containsAny(Player.EVENT_TRACKS_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                EVENT_TIMELINE_CHANGED, EVENT_POSITION_DISCONTINUITY, Player.EVENT_PLAYBACK_STATE_CHANGED)) {
            refreshAudioDetails(events.containsAny(Player.EVENT_TRACKS_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION))
        }
        currentMusicTarget()?.let(::ensurePlaybackPath)
        if (sourceRecovery?.token?.target?.let { it != currentMusicTarget() } == true) {
            cancelSourceRecovery(clearRoutes = true)
        }
        if (events.contains(Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED)) {
            if (player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE && sourceRecovery != null) {
                currentMusicTarget()?.let(::suspendSourceRecoveryForFocus)
            } else if (player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                val target = suppressedRecoveryTarget
                suppressedRecoveryTarget = null
                if (target != null && currentMusicTarget() == target && player.playWhenReady &&
                    !playbackHandoff.isRadioSelected && player.playbackState == STATE_IDLE) player.prepare()
            }
        }
        if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
            val isBufferingOrReady =
                player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY
            if (isBufferingOrReady && player.playWhenReady) {
                openAudioEffectSession()
            } else {
                closeAudioEffectSession()
            }
        }
        if (events.containsAny(EVENT_TIMELINE_CHANGED, EVENT_POSITION_DISCONTINUITY)) {
            currentMediaMetadata.value = player.currentMetadata
        }
        if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, EVENT_TIMELINE_CHANGED)
        ) reconcileMusicWatchdog()
        // 切歌、队列追加/重排与播放状态变化都重新评估下一首预加载目标。
        scheduleNextTrackPreload()
    }

    private fun recordPlaybackStartedIfNeeded(target: MusicTarget) {
        if (isShuttingDownForExit || playbackHandoff.isRadioSelected) return
        val currentItem = player.currentMediaItem ?: return
        if (currentItem.mediaId != target.mediaId) return
        val session = playbackHistoryTracker.claimStartRecord(target, target.mediaId) ?: return
        val metadata = currentItem.metadata
            ?: queueBoard.value.getCurrentQueue()?.findSong(target.mediaId)
        offloadScope.launch(historyDispatcher) {
            if (dataStore.get(PauseListenHistoryKey, false)) return@launch
            database.withTransaction {
                metadata?.let { database.insert(it) }
                val id = try {
                    database.insertEvent(
                        Event(
                            songId = target.mediaId,
                            timestamp = LocalDateTime.now(),
                            playTime = 0L,
                        )
                    )
                } catch (_: SQLException) {
                    -1L
                }
                if (id > 0L) {
                    session.eventId = id
                }
            }
        }
    }

    override fun onPlaybackStatsReady(eventTime: AnalyticsListener.EventTime, playbackStats: PlaybackStats) {
        if (eventTime.windowIndex !in 0 until eventTime.timeline.windowCount) return
        val window = eventTime.timeline.getWindow(eventTime.windowIndex, Timeline.Window())
        val mediaItem = window.mediaItem
        val target = MusicTarget(window.uid, mediaItem.mediaId, mediaItem.localConfiguration?.uri)
        val trackedSession = playbackHistoryTracker.consumeForStats(target, mediaItem.mediaId)
        val metadata = mediaItem.metadata
            ?: queueBoard.value.getCurrentQueue()?.findSong(mediaItem.mediaId)
        val timelineDurationMs = window.durationMs.takeIf { it > 0 }
        offloadScope.launch(historyDispatcher) {
            var minPlaybackDur = (dataStore.get(minPlaybackDurKey, 30).toFloat() / 100)
            // ensure within bounds
            if (minPlaybackDur >= 1f) {
                minPlaybackDur = 0.99f // Ehhh 99 is good enough to avoid any rounding errors
            } else if (minPlaybackDur < 0.01f) {
                minPlaybackDur = 0.01f // Still want "spam skipping" to not count as plays
            }

            val totalPlayTimeMs = trackedSession?.addPlayTime(playbackStats.totalPlayTimeMs) ?: playbackStats.totalPlayTimeMs
            val metadataDurationMs = metadata?.duration
                ?.takeIf { it > 0 }
                ?.times(1000L)
            val playRatio = metadataDurationMs?.let { totalPlayTimeMs.toFloat() / it }
                ?: timelineDurationMs?.let { totalPlayTimeMs.toFloat() / it }
                ?: 1f
            Log.d(TAG, "Playback ratio: $playRatio Min threshold: $minPlaybackDur")
            if (dataStore.get(PauseListenHistoryKey, false)) return@launch

            val existingEventId = trackedSession?.eventId
            if (existingEventId != null) {
                database.withTransaction {
                    database.updateEventPlayTime(existingEventId, totalPlayTimeMs)
                    if (playRatio >= minPlaybackDur && !trackedSession.playCountIncremented) {
                        trackedSession.playCountIncremented = true
                        try {
                            database.incrementPlayCount(mediaItem.mediaId)
                        } catch (_: SQLException) {
                        }
                    }
                }
            } else if (playRatio >= minPlaybackDur) {
                database.withTransaction {
                    metadata?.let { database.insert(it) }
                    try {
                        database.incrementPlayCount(mediaItem.mediaId)
                    } catch (_: SQLException) {
                    }
                    try {
                        database.insertEvent(
                            Event(
                                songId = mediaItem.mediaId,
                                timestamp = LocalDateTime.now(),
                                playTime = totalPlayTimeMs,
                            )
                        )
                    } catch (_: SQLException) {
                    }
                }
            }
        }
    }

    override fun onRepeatModeChanged(repeatMode: Int) {
        updateNotification()
        offloadScope.launch {
            dataStore.edit { settings ->
                settings[RepeatModeKey] = repeatMode
            }
        }
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
        val board = queueBoard.value
        val q = board.getCurrentQueue()
        if (q != null && q.shuffled != shuffleModeEnabled) {
            val index = player.currentMediaItemIndex
            val currentId = player.currentMediaItem?.mediaId
            if (currentId != null && q.getCurrentQueueShuffled().getOrNull(index)?.id == currentId) {
                q.setCurrentQueuePos(index)
                q.lastSongPos = player.currentPosition
                board.setCurrQueue(q)
            }
        }
        updateNotification()
        scope.launch {
            try {
                dataStore.edit { settings -> settings[ShuffleModeKey] = shuffleModeEnabled }
            } catch (_: IOException) {
                AppLogManager.w(TAG, "保存随机播放设置失败")
            }
        }
    }


    override fun onUpdateNotification(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ) {
        if (isShuttingDownForExit) return
        // FG keep alive
        if (player.isPlaying || !dataStore.get(KeepAliveKey, false)) {
            super.onUpdateNotification(session, startInForegroundRequired)
        }
    }

    private fun releaseSelfController() {
        val future = selfControllerFuture ?: return
        selfControllerFuture = null
        runCatching { MediaController.releaseFuture(future) }
    }

    /**
     * 用户主动触发彻底退出应用时调用：
     * 先持久化队列与播放断点，再停止播放、释放内部绑定、移除前台通知并结束服务，
     * 避免服务以 START_STICKY 状态残留或被系统自动拉起。
     */
    fun shutdownForAppExit() {
        if (isShuttingDownForExit) return
        isShuttingDownForExit = true
        kugouQualityJob?.cancel()
        cancelIncompleteAudioCheck()
        Log.i(TAG, "shutdownForAppExit() called")
        playbackHandoff.onRadioSelected = null
        playbackPathTracker.clear()
        cancelSourceRecovery(clearRoutes = true)
        suppressedRecoveryTarget = null
        cancelMusicWatchdog()
        clearNetworkWait()
        networkWatchJob?.cancel()
        audioFocusJob?.cancel()
        queueLoadJob?.cancel()
        kugouRadioAutoLoadJob?.cancel()
        cancelNextTrackPreload()
        clearServerPreloadDir()

        if (::audioFadeController.isInitialized) {
            audioFadeController.cancelForImmediateStop()
        }
        exoPlayer.playWhenReady = false
        exoPlayer.pause()
        // 清空媒体项前先落盘，保留当前队列与播放进度。
        deInitQueue()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        closeAudioEffectSession()
        if (::equalizerController.isInitialized) {
            equalizerController.release()
        }
        releaseSelfController()

        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        (getSystemService(NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(NOTIFICATION_ID)
        pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        Log.i(TAG, "Terminating MusicService.")
        cancelIncompleteAudioCheck()
        autoSwitchJob?.cancel()
        kugouQualityJob?.cancel()
        playbackHandoff.onRadioSelected = null
        playbackPathTracker.clear()
        cancelSourceRecovery(clearRoutes = true)
        suppressedRecoveryTarget = null
        cancelMusicWatchdog()
        clearNetworkWait()
        networkWatchJob?.cancel()
        if (::connectivityObserver.isInitialized) connectivityObserver.unregister()
        audioFocusJob?.cancel()
        queueLoadJob?.cancel()
        kugouRadioAutoLoadJob?.cancel()
        cancelNextTrackPreload()
        clearServerPreloadDir()
        deInitQueue()

        if (::equalizerController.isInitialized) {
            equalizerController.release()
        }
        if (::exoPlayer.isInitialized) {
            exoPlayer.removeListener(this)
            exoPlayer.stop()
        }
        if (::bluetoothAudioMonitor.isInitialized) {
            bluetoothAudioMonitor.stop()
        }
        if (::mediaSession.isInitialized) {
            mediaSession.release()
        }
        if (::bluetoothLyricsController.isInitialized) {
            bluetoothLyricsController.release()
        }
        if (::audioFadeController.isInitialized) {
            audioFadeController.release()
        }
        if (::exoPlayer.isInitialized) {
            exoPlayer.release()
        }
        if (::rejectedPlaybackCache.isInitialized) rejectedPlaybackCache.release()
        playbackHistoryTracker.clear()
        audioDetailsTarget = null
        audioDetailsTracker.clear()
        releaseSelfController()
        super.onDestroy()
        Log.i(TAG, "Terminated MusicService.")
    }

    override fun onBind(intent: Intent?) = super.onBind(intent) ?: binder

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.i(TAG, "onTaskRemoved called")
        if (dataStore.get(StopMusicOnTaskClearKey, true) && !dataStore.get(KeepAliveKey, false)) {
            Log.i(TAG, "onTaskRemoved kill")
            pauseAllPlayersAndStopSelf()
        } else {
            Log.i(TAG, "onTaskRemoved def")
            super.onTaskRemoved(rootIntent)
        }
    }

    fun notifyBluetoothLyricsOverride(
        mediaId: String,
        lyrics: org.akanework.gramophone.logic.utils.SemanticLyrics?,
    ) {
        scope.launch {
            if (::bluetoothLyricsController.isInitialized) {
                bluetoothLyricsController.onLyricsOverridden(mediaId, lyrics)
            }
        }
    }

    fun reloadBluetoothLyrics(mediaId: String) {
        scope.launch {
            if (::bluetoothLyricsController.isInitialized) {
                bluetoothLyricsController.reloadLyricsFor(mediaId)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = mediaSession

    inner class MusicBinder : Binder() {
        val service: MusicService
            get() = this@MusicService
    }

    companion object {
        const val ROOT = "root"
        const val SONG = "song"
        const val ARTIST = "artist"
        const val ALBUM = "album"
        const val PLAYLIST = "playlist"
        const val SEARCH = "search"

        const val CHANNEL_ID = "music_channel_01"
        const val CHANNEL_NAME = "fgs_workaround"
        const val NOTIFICATION_ID = 888
        const val ERROR_CODE_NO_STREAM = 1000001
        const val CHUNK_LENGTH = 512 * 1024L

        const val COMMAND_GET_BINDER = "GET_BINDER"
        private const val SONG_URL_CACHE_TTL_MS = 30 * 60 * 1000L
        private const val PRELOAD_HEADER_BYTES = 16
        private const val PRELOAD_READ_BUFFER_BYTES = 64 * 1024
        private const val PRELOAD_MAX_BYTES = 120L * 1024 * 1024
        private const val SERVER_PRELOAD_DIR = "next_server_preload"
        private const val KUGOU_RADIO_PREFETCH_REMAINING = 2
        private const val KUGOU_RADIO_RETRY_COOLDOWN_MS = 10_000L
    }
}

class MyAudioOffloadSupportProvider(
    private val default: DefaultAudioOffloadSupportProvider,
    private val disableGaplessOffload: Boolean
) : DefaultAudioSink.AudioOffloadSupportProvider by default {
    override fun getAudioOffloadSupport(
        format: Format,
        audioAttributes: AudioAttributes
    ): AudioOffloadSupport {
        val defaultResult = default.getAudioOffloadSupport(format, audioAttributes)
        val audioOffloadSupport = AudioOffloadSupport.Builder()
        return audioOffloadSupport
            .setIsFormatSupported(defaultResult.isFormatSupported)
            .setIsGaplessSupported(defaultResult.isGaplessSupported && !disableGaplessOffload)
            .setIsSpeedChangeSupported(defaultResult.isSpeedChangeSupported)
            .build()
    }
}

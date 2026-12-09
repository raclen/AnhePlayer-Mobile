/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.playback

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.SQLException
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.net.ConnectivityManager
import android.os.Binder
import android.util.Log
import android.widget.Toast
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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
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
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.CommandButton
import androidx.media3.session.CommandButton.ICON_UNDEFINED
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import com.dd3boh.outertune.MainActivity
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AudioDecoderKey
import com.dd3boh.outertune.constants.AudioGaplessOffloadKey
import com.dd3boh.outertune.constants.AudioNormalizationKey
import com.dd3boh.outertune.constants.AudioOffloadKey
import com.dd3boh.outertune.constants.AutoLoadMoreKey
import com.dd3boh.outertune.constants.ENABLE_FFMETADATAEX
import com.dd3boh.outertune.constants.KeepAliveKey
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
import com.dd3boh.outertune.extensions.setOffloadEnabled
import com.dd3boh.outertune.lyrics.LyricsHelper
import com.dd3boh.outertune.models.HybridCacheDataSinkFactory
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.playback.queues.Queue
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.CoilBitmapLoader
import com.dd3boh.outertune.utils.NetworkConnectivityObserver
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.enumPreference
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.playerCoroutine
import com.dd3boh.outertune.utils.reportException
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.AndroidEntryPoint
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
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
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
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
    private var audioFocusJob: Job? = null
    private var queueLoadJob: Job? = null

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

    lateinit var player: ExoPlayer
    lateinit var equalizerController: EqualizerController
    private lateinit var mediaSession: MediaLibrarySession

    // Player components
    lateinit var connectivityObserver: NetworkConnectivityObserver
    val waitingForNetworkConnection = MutableStateFlow(false)
    private val isNetworkConnected = MutableStateFlow(true)

    lateinit var sleepTimer: SleepTimer

    // Player vars
    val currentMediaMetadata = MutableStateFlow<MediaMetadata?>(null)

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
        val version: Long,
        val stream: com.dd3boh.outertune.source.kugou.KugouResolvedStream,
        val candidate: Int = 0,
    )
    private val conceptStreams = java.util.concurrent.ConcurrentHashMap<String, ConceptStreamCache>()
    private val conceptRetries = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** 在线歌曲解析出的流地址缓存（30 分钟），过期由 onPlayerError 清理后重新解析 */
    private val songUrlCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

    /** 直链过期后重新解析地址的次数（每首歌一次，防止死循环） */
    private val sourceUrlRetries = java.util.concurrent.ConcurrentHashMap<String, Int>()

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

    private fun notifyPlaybackError(error: PlaybackException? = null) {
        val dismissedDay = playbackErrorDialogDismissedDay
            ?: dataStore.get(PlaybackErrorDialogDismissedDayKey, Long.MIN_VALUE).also {
                playbackErrorDialogDismissedDay = it
            }
        // 每次错误都按设备本地自然日判断，跨天无需重启即可恢复提醒。
        if (dismissedDay == LocalDate.now().toEpochDay()) return

        val currentSong = currentMediaMetadata.value
            ?: player.currentMetadata
            ?: player.currentMediaItem?.mediaId?.let { id ->
                queueBoard.value.getCurrentQueue()?.findSong(id)
            }
            ?: queueBoard.value.getCurrentQueue()?.getCurrentSong()

        val isLocal = currentSong?.isLocal == true
        val source = currentSong?.source
        val platformName = when {
            isLocal -> "本地音乐"
            com.dd3boh.outertune.source.SourceCapabilities.isConcept(source) -> "酷狗概念版"
            source == "kg" -> "酷狗音乐"
            source == "wy" -> "网易云音乐"
            source == "tx" -> "QQ 音乐"
            source == "kw" -> "酷我音乐"
            source == "qs" -> "汽水音乐"
            !source.isNullOrBlank() -> source
            else -> "当前平台"
        }

        val detail = if (com.dd3boh.outertune.source.SourceCapabilities.isConcept(source) && error != null) {
            com.dd3boh.outertune.source.kugou.KugouPlaybackProtocol.safeFailure(error)
        } else null

        playbackErrorDialogInfo.value = com.dd3boh.outertune.models.PlaybackErrorDialogInfo(
            songTitle = currentSong?.title,
            artistName = currentSong?.artists?.joinToString(", ") { it.name },
            platformName = platformName,
            source = source,
            isLocal = isLocal,
            detailMessage = detail,
            errorCode = error?.errorCode,
            errorMessage = error?.message,
        )
    }

    override fun onCreate() {
        Log.i(TAG, "Starting MusicService")
        super.onCreate()

        // Service 构造时尚未绑定 Context，持久化设置必须在 onCreate 中读取，并先于播放器初始化。
        audioDecoder = dataStore.get(AudioDecoderKey, DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
        isGaplessOffloadAllowed = dataStore.get(AudioGaplessOffloadKey, false)
        playerVolume.value = dataStore.get(PlayerVolumeKey, 1f).coerceIn(0f, 1f)
        val handleAudioFocus = handlesAudioFocus()

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(createDataSourceFactory()))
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
                sleepTimer = SleepTimer(scope, this)
                addListener(sleepTimer)
                addAnalyticsListener(PlaybackStatsListener(false, this@MusicService))

                // misc
                setOffloadEnabled(dataStore.get(AudioOffloadKey, false))
            }
        audioFocusJob = observeAudioFocus(player, handleAudioFocus)
        playbackHandoff.onRadioSelected = ::pauseForRadio

        mediaLibrarySessionCallback.apply {
            service = this@MusicService
            toggleLike = ::toggleLike
            toggleLibrary = ::toggleLibrary
        }

        mediaSession = MediaLibrarySession.Builder(this, player, mediaLibrarySessionCallback)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            // TODO: do i even want to have smaller art for media notification
            .setBitmapLoader(CoilBitmapLoader(this))
            .build()

        player.repeatMode = dataStore.get(RepeatModeKey, REPEAT_MODE_OFF)

        scope.launch {
            val initialAccount = com.dd3boh.outertune.source.kugou.KugouConcept.accountState.value
            var previousAccount: String? = initialAccount.userId
            var restoredAccountObserved = initialAccount.status != com.dd3boh.outertune.source.kugou.KugouAccountStatus.RESTORING
            com.dd3boh.outertune.source.kugou.KugouConcept.accountState.collect { account ->
                if (account.status != com.dd3boh.outertune.source.kugou.KugouAccountStatus.RESTORING) {
                    if (restoredAccountObserved && previousAccount != account.userId) {
                        AppLogManager.i(TAG, "酷狗账号变化，清空概念版播放缓存")
                        conceptStreams.clear()
                        conceptRetries.clear()
                        if (com.dd3boh.outertune.source.SourceCapabilities.isConcept(currentMediaMetadata.value?.source)) {
                            player.stop()
                        }
                    }
                    if (account.status == com.dd3boh.outertune.source.kugou.KugouAccountStatus.EXPIRED &&
                        com.dd3boh.outertune.source.SourceCapabilities.isConcept(currentMediaMetadata.value?.source)) {
                        AppLogManager.i(TAG, "酷狗登录已失效，停止概念版播放")
                        conceptStreams.clear()
                        player.stop()
                    }
                    previousAccount = account.userId
                    restoredAccountObserved = true
                }
            }
        }

        // 应用内均衡器：绑定播放器音频会话，设置变化由 DataStore 驱动
        equalizerController = EqualizerController(this, player, scope)
        equalizerController.start()

        // Keep a connected controller so that notification works
        val sessionToken = SessionToken(this, ComponentName(this, MusicService::class.java))
        val controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
        controllerFuture.addListener({ controllerFuture.get() }, MoreExecutors.directExecutor())

        connectivityManager = getSystemService()!!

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
                    player.volume = it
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
                        player.skipSilenceEnabled = it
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


            // network connectivity
            try {
                connectivityObserver.unregister()
            } catch (e: UninitializedPropertyAccessException) {
                // lol
            }
            connectivityObserver = NetworkConnectivityObserver(this@MusicService)

            offloadScope.launch {
                connectivityObserver.networkStatus.collect { isConnected ->
                    isNetworkConnected.value = isConnected

                    if (isConnected && waitingForNetworkConnection.value) {
                        withContext(Dispatchers.Main) {
                            if (waitingForNetworkConnection.value && !playbackHandoff.isRadioSelected) {
                                waitingForNetworkConnection.value = false
                                player.prepare()
                                player.play()
                            }
                        }
                    }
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
        if (playWhenReady) playbackHandoff.selectMusic()
        queueLoadJob?.cancel()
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

    suspend fun initQueue() {
        Log.i(TAG, "+initQueue()")
        val persistQueue = dataStore.get(PersistentQueueKey, true)
        val maxQueues = dataStore.get(MaxQueuesKey, 19)
        val queues = if (persistQueue) database.readQueue() else emptyList()
        queueBoard.value = QueueBoard(this, queues, maxQueues)
        Log.d(TAG, "Queue with $maxQueues queue limit. Persist queue = $persistQueue. Queues loaded = ${queueBoard.value.masterQueues.size}")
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
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, player.audioSessionId)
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
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, player.audioSessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            }
        )
    }

    private fun createCacheDataSource(): CacheDataSource.Factory {
        return CacheDataSource.Factory()
            .setCache(playerCache)
            .setUpstreamDataSourceFactory(
                DefaultDataSource.Factory(
                    this,
                    OkHttpDataSource.Factory(OkHttpClient.Builder().build())
                )
            )
            .setCacheWriteDataSinkFactory(
                HybridCacheDataSinkFactory(playerCache) { dataSpec ->
                    val isLocal = queueBoard.value.getCurrentQueue()?.findSong(dataSpec.key ?: "")?.isLocal == true
                    Log.d(TAG, "SONG CACHE: ${!isLocal}")
                    !isLocal
                }
            )
            .setFlags(FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private fun createDataSourceFactory(): DataSource.Factory {
        val cacheFactory = createCacheDataSource()
        val onlineFactory = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(OkHttpClient.Builder().build()))
        val routingFactory = DataSource.Factory {
            KugouRoutingDataSource(cacheFactory.createDataSource(), onlineFactory.createDataSource())
        }
        return ResolvingDataSource.Factory(routingFactory) { dataSpec ->
            val mediaId = dataSpec.key ?: error("No media id")
            Log.d(TAG, "PLAYING: song id = $mediaId")

            var song = queueBoard.value.getCurrentQueue()?.findSong(dataSpec.key ?: "")
            if (song == null) { // in the case of resumption, queueBoard may not be ready yet
                song = runBlocking { database.song(dataSpec.key).first()?.toMediaMetadata() }
            }
            if (com.dd3boh.outertune.source.SourceCapabilities.isConcept(song?.source)) {
                val conceptSong = checkNotNull(song)
                check(mediaId.startsWith(com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_ID_PREFIX)) { "概念版歌曲标识不正确" }
                runBlocking(Dispatchers.IO) { com.dd3boh.outertune.source.kugou.KugouConcept.awaitRestored() }
                val account = com.dd3boh.outertune.source.kugou.KugouConcept.accountState.value
                check(account.status == com.dd3boh.outertune.source.kugou.KugouAccountStatus.SIGNED_IN) { "请前往设置登录酷狗账号" }
                val version = com.dd3boh.outertune.source.kugou.KugouConcept.sessionVersion.value
                val existing = conceptStreams[mediaId]?.takeIf {
                    it.version == version && it.stream.expiresAt > System.currentTimeMillis() + 10_000
                }
                val cached = existing ?: runBlocking(Dispatchers.IO) {
                    val stream = com.dd3boh.outertune.source.kugou.KugouConcept.resolveStream(conceptSong)
                    if (stream.access == com.dd3boh.outertune.source.kugou.KugouPlaybackAccess.PREVIEW) {
                        AppLogManager.i(TAG, "酷狗概念版歌曲仅有试听权限，mediaId=$mediaId")
                        scope.launch(Dispatchers.Main) {
                            if (stream.sessionVersion == com.dd3boh.outertune.source.kugou.KugouConcept.sessionVersion.value) {
                                Toast.makeText(this@MusicService, "这首歌当前仅有试听权限", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    ConceptStreamCache(stream.sessionVersion, stream)
                }.also { conceptStreams[mediaId] = it }
                check(cached.version == com.dd3boh.outertune.source.kugou.KugouConcept.sessionVersion.value) { "酷狗账号已变化，请重新播放" }
                return@Factory dataSpec.buildUpon().setUri(cached.stream.urls[cached.candidate])
                    .setHttpRequestHeaders(cached.stream.headers).build()
            }
            downloadUtil.localMgr.getFilePathIfExists(mediaId)?.let { downloadedFile ->
                Log.d(TAG, "PLAYING: downloaded file")
                return@Factory dataSpec.withUri(downloadedFile)
            }
            // local song
            if (song?.localPath != null) {
                if (song.isLocal) {
                    Log.d(TAG, "PLAYING: local song")
                    val file = File(song.localPath)
                    if (!file.exists()) {
                        throw PlaybackException(
                            "File not found",
                            Throwable(),
                            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
                        )
                    }

                    return@Factory dataSpec.withUri(file.toUri())
                }
            }

            val isCache = playerCache.isCached(mediaId, dataSpec.position, CHUNK_LENGTH)
            if (isCache) {
                Log.d(TAG, "PLAYING: remote song (cache = true)")
                offloadScope.launch { recoverSong(mediaId) }
                return@Factory dataSpec
            }

            songUrlCache[mediaId]?.takeIf { it.second > System.currentTimeMillis() }?.let {
                Log.d(TAG, "PLAYING: remote song (temp cache)")
                offloadScope.launch { recoverSong(mediaId) }
                return@Factory dataSpec.withUri(it.first.toUri())
            }

            Log.d(TAG, "PLAYING: remote song (online fetch)")

            if (song?.source != null) {
                val streamUrl = runBlocking(Dispatchers.IO) {
                    com.dd3boh.outertune.source.SourceResolver.resolve(song)
                }
                songUrlCache[mediaId] = streamUrl to System.currentTimeMillis() + 30 * 60 * 1000L
                return@Factory dataSpec.withUri(streamUrl.toUri())
            }

            throw PlaybackException(
                "未配置可用的洛雪音源",
                null,
                PlaybackException.ERROR_CODE_DRM_UNSPECIFIED
            )
        }
    }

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

    fun waitOnNetworkError() {
        waitingForNetworkConnection.value = true
        Toast.makeText(this@MusicService, getString(R.string.wait_to_reconnect), Toast.LENGTH_LONG).show()
    }

    fun skipOnError(error: PlaybackException? = null) {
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
        notifyPlaybackError(error)
    }

    fun stopOnError(error: PlaybackException? = null) {
        player.pause()
        notifyPlaybackError(error)
    }


// Player overrides

    override fun onPlayerError(error: PlaybackException) {
        super.onPlayerError(error)
        if (playbackHandoff.isRadioSelected) return

        val conceptId = currentMediaMetadata.value?.takeIf {
            com.dd3boh.outertune.source.SourceCapabilities.isConcept(it.source)
        }?.id
        if (conceptId != null && error.errorCode in 2000..2999) {
            AppLogManager.w(TAG, "酷狗概念版播放错误（${error.errorCode}）：${error.message ?: "未知错误"}")
            val cached = conceptStreams[conceptId]
            val attempts = conceptRetries[conceptId] ?: 0
            if (cached != null && attempts < 2 && isNetworkConnected.value &&
                com.dd3boh.outertune.source.kugou.KugouConcept.accountState.value.status == com.dd3boh.outertune.source.kugou.KugouAccountStatus.SIGNED_IN) {
                conceptRetries[conceptId] = attempts + 1
                if (cached.candidate + 1 < cached.stream.urls.size) {
                    AppLogManager.i(TAG, "酷狗概念版播放失败，切换备用地址重试（第 ${attempts + 1} 次）")
                    conceptStreams[conceptId] = cached.copy(candidate = cached.candidate + 1)
                } else {
                    AppLogManager.i(TAG, "酷狗概念版播放失败，备用地址已用尽，重新解析播放地址")
                    conceptStreams.remove(conceptId)
                }
                player.prepare()
                player.play()
                return
            }
        }

        // 洛雪在线歌曲直链过期（401/403/410）：清除缓存的过期地址并重新解析一次
        val invalidResponse = generateSequence(error.cause) { it.cause }
            .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
        val errorMetadata = currentMediaMetadata.value
        val errorMediaId = errorMetadata?.id
        if (invalidResponse != null &&
            invalidResponse.responseCode in EXPIRED_DIRECT_LINK_CODES &&
            errorMediaId != null &&
            errorMetadata != null &&
            errorMetadata.source != null &&
            !com.dd3boh.outertune.source.SourceCapabilities.isConcept(errorMetadata.source)
        ) {
            val attempts = sourceUrlRetries[errorMediaId] ?: 0
            if (attempts < 1) {
                sourceUrlRetries[errorMediaId] = attempts + 1
                AppLogManager.w(
                    TAG,
                    "在线播放直链过期（${invalidResponse.responseCode}），重新解析播放地址：$errorMediaId",
                )
                songUrlCache.remove(errorMediaId)
                val position = player.currentPosition.coerceAtLeast(0L)
                player.prepare()
                player.seekTo(position)
                player.play()
                return
            }
        }

        // wait for reconnection
        val isConnectionError = (error.cause?.cause is PlaybackException)
                && (error.cause?.cause as PlaybackException).errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        if (!isNetworkConnected.value || isConnectionError) {
            waitOnNetworkError()
            return
        }
        if (dataStore.get(SkipOnErrorKey, false)) {
            skipOnError(error)
        } else {
            stopOnError(error)
        }

        if (conceptId != null) conceptStreams.remove(conceptId)
        AppLogManager.e(
            TAG,
            "播放器错误（${error.errorCode}）：${error.message ?: "未知错误"}，原因：${error.cause?.message ?: "无"}",
            error
        )
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
            playbackErrorDialogInfo.value = null
            // 真正出声后清除该曲的直链重试计数，下次过期可再次自动恢复
            currentMediaMetadata.value?.id?.let { sourceUrlRetries.remove(it) }
        }
        if (!isPlaying && player.currentMediaItem != null) {
            val pos = player.currentPosition
            val q = queueBoard.value.getCurrentQueue()
            q?.lastSongPos = pos
        }
        super.onIsPlayingChanged(isPlaying)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST &&
            player.currentMediaItem != null
        ) {
            playbackHandoff.selectMusic()
        }
    }

    private fun pauseForRadio() {
        queueLoadJob?.cancel()
        waitingForNetworkConnection.value = false
        player.pause()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        super.onMediaItemTransition(mediaItem, reason)
        playbackErrorDialogInfo.value = null
        if (mediaItem?.mediaId != previousTransitionId) {
            mediaItem?.mediaId?.let { conceptRetries.remove(it) }
            previousTransitionId = mediaItem?.mediaId
        }
        // +2 when and error happens, and -1 when transition. Thus when error, number increments by 1, else doesn't change
        if (consecutivePlaybackErr > 0) {
            consecutivePlaybackErr--
        }

        if (player.isPlaying && reason == MEDIA_ITEM_TRANSITION_REASON_SEEK) {
            player.prepare()
            player.play()
        }

        // Auto load more songs
        val q = queueBoard.value.getCurrentQueue()
        val songCount = q?.getSize() ?: -1
        if (dataStore.get(AutoLoadMoreKey, true) &&
            reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
            player.mediaItemCount - player.currentMediaItemIndex <= 5 &&
            false
        ) {
        }

        // 清空播放器的空媒体回调不能在最终保存后把歌曲索引和队列顺序写回旧值。
        if (mediaItem != null) {
            queueBoard.value.setCurrQueuePosIndex(player.currentMediaItemIndex)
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

        updateNotification() // also updates when queue changes
    }

    override fun onPlaybackStateChanged(@Player.State playbackState: Int) {
        if (playbackState == STATE_IDLE) {
            queuePlaylistId = null
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
            val isBufferingOrReady =
                player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY
            if (isBufferingOrReady && player.playWhenReady) {
                openAudioEffectSession()
            } else {
                closeAudioEffectSession()
                if (!player.playWhenReady) {
                    waitingForNetworkConnection.value = false
                }
            }
        }
        if (events.containsAny(EVENT_TIMELINE_CHANGED, EVENT_POSITION_DISCONTINUITY)) {
            currentMediaMetadata.value = player.currentMetadata
        }
    }

    override fun onPlaybackStatsReady(eventTime: AnalyticsListener.EventTime, playbackStats: PlaybackStats) {
        offloadScope.launch {
            val mediaItem = eventTime.timeline.getWindow(eventTime.windowIndex, Timeline.Window()).mediaItem
            var minPlaybackDur = (dataStore.get(minPlaybackDurKey, 30).toFloat() / 100)
            // ensure within bounds
            if (minPlaybackDur >= 1f) {
                minPlaybackDur = 0.99f // Ehhh 99 is good enough to avoid any rounding errors
            } else if (minPlaybackDur < 0.01f) {
                minPlaybackDur = 0.01f // Still want "spam skipping" to not count as plays
            }

            val metadataDurationMs = mediaItem.metadata?.duration
                ?.takeIf { it > 0 }
                ?.times(1000L)
            val timelineDurationMs = eventTime.timeline
                .getWindow(eventTime.windowIndex, Timeline.Window())
                .durationMs
                .takeIf { it > 0 }
            val playRatio = metadataDurationMs?.let { playbackStats.totalPlayTimeMs.toFloat() / it }
                ?: timelineDurationMs?.let { playbackStats.totalPlayTimeMs.toFloat() / it }
                ?: 1f
            Log.d(TAG, "Playback ratio: $playRatio Min threshold: $minPlaybackDur")
            if (playRatio >= minPlaybackDur && !dataStore.get(PauseListenHistoryKey, false)) {
                database.query {
                    mediaItem.metadata?.let { insert(it) }
                    incrementPlayCount(mediaItem.mediaId)
                    try {
                        insert(
                            Event(
                                songId = mediaItem.mediaId,
                                timestamp = LocalDateTime.now(),
                                playTime = playbackStats.totalPlayTimeMs
                            )
                        )
                    } catch (_: SQLException) {
                    }
                }

                // TODO: support playlist id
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
        // FG keep alive
        if (player.isPlaying || !dataStore.get(KeepAliveKey, false)) {
            super.onUpdateNotification(session, startInForegroundRequired)
        }
    }

    override fun onDestroy() {
        Log.i(TAG, "Terminating MusicService.")
        playbackHandoff.onRadioSelected = null
        audioFocusJob?.cancel()
        queueLoadJob?.cancel()
        deInitQueue()

        if (::equalizerController.isInitialized) {
            equalizerController.release()
        }
        mediaSession.player.stop()
        mediaSession.release()
        mediaSession.player.release()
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

        /** 直链过期的状态码：清缓存并重新解析，而不是按普通播放错误处理 */
        private val EXPIRED_DIRECT_LINK_CODES = setOf(401, 403, 410)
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

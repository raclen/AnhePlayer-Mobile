package com.dd3boh.outertune.radio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionResult
import com.dd3boh.outertune.MainActivity
import com.dd3boh.outertune.constants.GlobalRadioRecentHistoryKey
import com.dd3boh.outertune.constants.RadioAutoReconnectKey
import com.dd3boh.outertune.constants.RadioRecentHistoryKey
import com.dd3boh.outertune.playback.handlesAudioFocus
import com.dd3boh.outertune.playback.observeAudioFocus
import com.dd3boh.outertune.playback.playbackHandoff
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.CoilBitmapLoader
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

enum class RadioPlaybackState {
    IDLE,
    BUFFERING,
    PLAYING,
    PAUSED,
    ERROR
}

/**
 * 电台音频流播放器。
 *
 * 说明：电台流大多为 http/https 音频流（MP3/AAC）或 HLS(.m3u8)。
 * HLS 依赖 media3-exoplayer-hls 模块，已通过 composite build 依赖替换接入；
 * 数据源统一走 OkHttp 并带上 User-Agent，避免部分电台服务端拒绝默认 UA。
 * 配合 [RadioPlaybackService] 在后台提供前台服务保活与通知栏媒体控制。
 */
object RadioPlayerManager {
    private const val TAG = "RadioPlayerManager"
    private const val USER_AGENT = "AnhePlayer-Mobile/2.0 (Android)"

    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var appContext: Context? = null
    private var audioFocusJob: Job? = null

    val session: MediaSession?
        get() = mediaSession

    private val _currentStation = MutableStateFlow<RadioStation?>(null)
    val currentStation: StateFlow<RadioStation?> = _currentStation.asStateFlow()

    private val _playbackState = MutableStateFlow(RadioPlaybackState.IDLE)
    val playbackState: StateFlow<RadioPlaybackState> = _playbackState.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    var onSkipNext: (() -> Unit)? = null
    var onSkipPrevious: (() -> Unit)? = null

    private var stationList: List<RadioStation> = emptyList()
    private var currentIndex: Int = -1

    private var retryCount = 0
    private const val MAX_RETRIES = 5
    private var retryJob: Job? = null
    private var stallWatchdogJob: Job? = null
    private var streamLookupJob: Job? = null
    private var lastRecordedStation: String? = null
    private var activeStationIsGlobal: Boolean = false

    fun updateStationList(list: List<RadioStation>, index: Int) {
        stationList = list
        currentIndex = index
    }

    fun skipNext() {
        if (_currentStation.value == null) return
        if (onSkipNext != null) {
            onSkipNext?.invoke()
        } else if (stationList.isNotEmpty()) {
            val nextIndex = (currentIndex + 1) % stationList.size
            currentIndex = nextIndex
            play(stationList[nextIndex])
        }
    }

    fun skipPrev() {
        if (_currentStation.value == null) return
        if (onSkipPrevious != null) {
            onSkipPrevious?.invoke()
        } else if (stationList.isNotEmpty()) {
            val prevIndex = if (currentIndex - 1 < 0) stationList.size - 1 else currentIndex - 1
            currentIndex = prevIndex
            play(stationList[prevIndex])
        }
    }

    fun initialize(context: Context) {
        val app = context.applicationContext
        appContext = app

        if (exoPlayer == null) {
            val handleAudioFocus = app.handlesAudioFocus()
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()

            val httpClient = OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .followSslRedirects(true)
                .addInterceptor(RadioStreamPolicy.initializeRequest)
                .addNetworkInterceptor(RadioStreamPolicy)
                .build()

            val okHttpDataSourceFactory = OkHttpDataSource.Factory(httpClient)
                .setUserAgent(USER_AGENT)

            val dataSourceFactory = DefaultDataSource.Factory(app, okHttpDataSourceFactory)
            val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 15_000,
                    /* maxBufferMs = */ 60_000,
                    /* bufferForPlaybackMs = */ 1_500,
                    /* bufferForPlaybackAfterRebufferMs = */ 3_000
                )
                .setBackBuffer(10_000, true)
                .build()

            val player = ExoPlayer.Builder(app)
                .setMediaSourceFactory(mediaSourceFactory)
                .setLoadControl(loadControl)
                .setAudioAttributes(audioAttributes, handleAudioFocus)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build()

            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    when (state) {
                        Player.STATE_BUFFERING -> {
                            _playbackState.value = RadioPlaybackState.BUFFERING
                            _errorMessage.value = null
                            startStallWatchdog()
                        }
                        Player.STATE_READY -> {
                            stopStallWatchdog()
                            when {
                                player.isPlaying -> {
                                    _playbackState.value = RadioPlaybackState.PLAYING
                                    retryCount = 0
                                    retryJob?.cancel()
                                }
                                // 已就绪但尚未真正出声：保持缓冲态，等 onIsPlayingChanged 确认起播后再算成功
                                player.playWhenReady -> _playbackState.value = RadioPlaybackState.BUFFERING
                                else -> _playbackState.value = RadioPlaybackState.PAUSED
                            }
                            _errorMessage.value = null
                        }
                        Player.STATE_ENDED -> {
                            stopStallWatchdog()
                            _playbackState.value = RadioPlaybackState.IDLE
                        }
                        Player.STATE_IDLE -> {
                            stopStallWatchdog()
                            if (_playbackState.value != RadioPlaybackState.ERROR) {
                                _playbackState.value = RadioPlaybackState.IDLE
                            }
                        }
                    }
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST &&
                        player.currentMediaItem != null
                    ) {
                        playbackHandoff.selectRadio()
                    }
                    if (player.playbackState == Player.STATE_READY) {
                        // 已就绪但尚未真正出声：保持缓冲态，等 onIsPlayingChanged 确认起播后再算成功
                        _playbackState.value =
                            if (playWhenReady) RadioPlaybackState.BUFFERING else RadioPlaybackState.PAUSED
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) {
                        // 真正开始出声才确认起播成功并清零重试预算，
                        // 避免「已就绪但音频未起播」时提前重置预算造成无限重连
                        _playbackState.value = RadioPlaybackState.PLAYING
                        retryCount = 0
                        retryJob?.cancel()
                        _errorMessage.value = null
                    } else if (_playbackState.value == RadioPlaybackState.PLAYING) {
                        _playbackState.value = RadioPlaybackState.PAUSED
                    }
                }

                override fun onEvents(player: Player, events: Player.Events) {
                    if (!events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                        !player.isPlaying) return
                    val station = _currentStation.value ?: return
                    // 切台取流期间不把上一台的播放状态记到新台；同一次收听的自动重连不刷新记录。
                    if (player.currentMediaItem?.mediaId != station.stationUuid || lastRecordedStation == station.stationUuid) return
                    lastRecordedStation = station.stationUuid
                    val playedAt = System.currentTimeMillis()
                    val recordAsGlobal = activeStationIsGlobal && station.stationUuid.isRadioStationUuid() &&
                        !DomesticRadioCatalog.isStationId(station.stationUuid)
                    CoroutineScope(Dispatchers.Main).launch {
                        try {
                            app.dataStore.edit { prefs ->
                                if (recordAsGlobal) {
                                    RadioRecentHistory.recordGlobal(prefs[GlobalRadioRecentHistoryKey], station, playedAt)?.let {
                                        prefs[GlobalRadioRecentHistoryKey] = it
                                    }
                                } else {
                                    RadioRecentHistory.record(prefs[RadioRecentHistoryKey], station, playedAt)?.let {
                                        prefs[RadioRecentHistoryKey] = it
                                    }
                                }
                            }
                        } catch (e: java.io.IOException) {
                            AppLogManager.w(TAG, "保存最近电台失败: ${e.javaClass.simpleName}")
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!playbackHandoff.isRadioSelected || !player.playWhenReady) return
                    AppLogManager.e(TAG, "Radio player error: ${error.errorCodeName}")
                    handlePlaybackError(error)
                }
            })

            exoPlayer = player
            audioFocusJob = app.observeAudioFocus(player, handleAudioFocus)
        }

        val player = exoPlayer ?: return

        if (mediaSession == null) {
            // 创建 MediaSession 以接入系统媒体控制体系（锁屏/耳机按键/Quick Settings）
            val sessionActivityIntent = PendingIntent.getActivity(
                app,
                0,
                Intent(app, MainActivity::class.java).apply {
                    action = Intent.ACTION_MAIN
                    addCategory(Intent.CATEGORY_LAUNCHER)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val sessionCallback = object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult {
                    val availableCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                        .add(Player.COMMAND_SEEK_TO_NEXT)
                        .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                        .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                        .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                        .build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailablePlayerCommands(availableCommands)
                        .build()
                }

                @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
                override fun onPlayerCommandRequest(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    playerCommand: Int
                ): Int {
                    when (playerCommand) {
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> {
                            skipNext()
                            return SessionResult.RESULT_SUCCESS
                        }
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> {
                            skipPrev()
                            return SessionResult.RESULT_SUCCESS
                        }
                    }
                    return super.onPlayerCommandRequest(session, controller, playerCommand)
                }
            }

            try {
                mediaSession = MediaSession.Builder(app, player)
                    .setId("RadioPlaybackSession")
                    .setBitmapLoader(CoilBitmapLoader(app))
                    .setSessionActivity(sessionActivityIntent)
                    .setCallback(sessionCallback)
                    .build()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize MediaSession for radio", e)
            }
        }
    }

    fun play(station: RadioStation, isRetry: Boolean = false, isGlobalMode: Boolean = activeStationIsGlobal) {
        val player = exoPlayer ?: return
        if (isRetry && !playbackHandoff.isRadioSelected) return
        val isDomesticId = DomesticRadioCatalog.isStationId(station.stationUuid)
        val allowGlobal = isGlobalMode && !isDomesticId && RadioBrowserClient.canPlayGlobal(station)
        if (!allowGlobal && !DomesticRadioCatalog.canPlay(station)) return
        activeStationIsGlobal = allowGlobal
        streamLookupJob?.cancel()
        streamLookupJob = null
        if (!isRetry) {
            retryCount = 0
            lastRecordedStation = null
            retryJob?.cancel()
            stopStallWatchdog()
        }
        if (!isDomesticId && (!allowGlobal || (!isRetry && station.playUrl.isNotBlank()))) {
            playbackHandoff.selectRadio()
            playResolved(player, if (allowGlobal) RadioStreamPolicy.prepareGlobalStation(station) else station, isRetry)
            return
        }
        // 目录和收藏只有来源 ID；切台、退出和停播都会取消旧解析，重试重新取流。
        playbackHandoff.selectRadio()
        player.pause()
        player.stop()
        player.clearMediaItems()
        _currentStation.value = station.copy(url = "", urlResolved = "", hls = 0)
        _playbackState.value = RadioPlaybackState.BUFFERING
        _errorMessage.value = null
        streamLookupJob = CoroutineScope(Dispatchers.Main).launch {
            try {
                if (isDomesticId) {
                    val resolved = withTimeoutOrNull(8_000L) {
                        DomesticRadioClient.resolveStream(station.stationUuid)
                    }
                    ensureActive()
                    if (resolved == null) {
                        _playbackState.value = RadioPlaybackState.ERROR
                        _errorMessage.value = "电台连接超时，直播需要联网，请稍后重试"
                    } else {
                        playResolved(player, station.copy(url = "", urlResolved = resolved, hls = 0), isRetry)
                    }
                } else {
                    val resolvedStation = try {
                        withTimeoutOrNull(8_000L) {
                            RadioBrowserClient.resolveStreamByUuid(station.stationUuid)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    } ?: station.takeIf { RadioBrowserClient.isSafeStreamUrl(it.playUrl) }
                    ensureActive()
                    if (resolvedStation == null) {
                        _playbackState.value = RadioPlaybackState.ERROR
                        _errorMessage.value = "全球电台直播地址获取失败，请尝试切换电台"
                    } else {
                        playResolved(player, RadioStreamPolicy.prepareGlobalStation(resolvedStation), isRetry)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                _playbackState.value = RadioPlaybackState.ERROR
                _errorMessage.value = "无法获取直播地址，请检查网络或切换电台"
            }
        }
    }

    private fun playResolved(player: ExoPlayer, station: RadioStation, isRetry: Boolean) {
        AppLogManager.i(TAG, if (isRetry) "Reconnecting radio, attempt: $retryCount" else "Starting radio playback")
        _currentStation.value = station
        _playbackState.value = RadioPlaybackState.BUFFERING
        if (!isRetry) {
            _errorMessage.value = null
        }

        // 启动前台服务，保持后台运行与通知栏控制，避免约 3 分钟后被系统终止
        appContext?.let { ctx ->
            RadioPlaybackService.start(ctx)
        }

        try {
            // 上一次播放失败时先重置，避免带着错误状态复用播放器
            if (player.playerError != null) {
                player.stop()
            }

            val mediaMetadata = MediaMetadata.Builder()
                .setTitle(station.displayTitle)
                .setArtist(station.displaySubtitle)
                .setAlbumTitle(station.displayCodecAndBitrate)
                .setArtworkUri(station.favicon?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) })
                .build()

            val uri = Uri.parse(station.playUrl)
            val builder = MediaItem.Builder()
                .setUri(uri)
                .setMediaId(station.stationUuid)
                .setMediaMetadata(mediaMetadata)

            // 部分电台地址不带 .m3u8 后缀（或是重定向后的短链接），
            // 用接口返回的 hls 标记显式指定 HLS 类型，避免被当成普通音频流解析
            if (station.isHlsStream) {
                builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }

            player.setMediaItem(builder.build())
            player.prepare()
            player.playWhenReady = true
        } catch (e: Exception) {
            Log.e(TAG, "Error starting radio playback: ${e.javaClass.simpleName}")
            _playbackState.value = RadioPlaybackState.ERROR
            _errorMessage.value = e.toFriendlyMessage()
        }
    }

    fun togglePlay() {
        val player = exoPlayer ?: return
        if (player.isPlaying || _playbackState.value == RadioPlaybackState.BUFFERING) {
            pause()
        } else {
            val station = _currentStation.value ?: return
            if (player.playbackState == Player.STATE_IDLE || player.playerError != null) {
                play(station)
            } else {
                playbackHandoff.selectRadio()
                appContext?.let { ctx ->
                    RadioPlaybackService.start(ctx)
                }
                player.play()
            }
        }
    }

    fun retry() {
        _currentStation.value?.let { play(it) }
    }

    fun pause() {
        val waiting = streamLookupJob?.isActive == true || retryJob?.isActive == true
        streamLookupJob?.cancel()
        streamLookupJob = null
        retryJob?.cancel()
        stopStallWatchdog()
        exoPlayer?.pause()
        if (waiting || _playbackState.value == RadioPlaybackState.BUFFERING) _playbackState.value = RadioPlaybackState.PAUSED
    }

    fun stop() {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { stop() }
            return
        }
        playbackHandoff.clearRadioSelection()
        streamLookupJob?.cancel()
        streamLookupJob = null
        retryJob?.cancel()
        stopStallWatchdog()
        retryCount = 0
        try {
            exoPlayer?.let { player ->
                player.pause()
                player.stop()
                player.clearMediaItems()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to stop ExoPlayer", e)
        }
        _playbackState.value = RadioPlaybackState.IDLE
        _currentStation.value = null
        _errorMessage.value = null
        stationList = emptyList()
        currentIndex = -1
        lastRecordedStation = null
        activeStationIsGlobal = false
    }

    fun release() {
        audioFocusJob?.cancel()
        audioFocusJob = null
        stop()
        retryJob?.cancel()
        stopStallWatchdog()
        try {
            mediaSession?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release MediaSession", e)
        }
        mediaSession = null
        try {
            exoPlayer?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release ExoPlayer", e)
        }
        exoPlayer = null
    }

    private fun handlePlaybackError(error: PlaybackException) {
        stopStallWatchdog()
        val restrictionMessage = RadioStreamPolicy.restrictionMessage(error)
        if (restrictionMessage != null) {
            retryJob?.cancel()
            _playbackState.value = RadioPlaybackState.ERROR
            _errorMessage.value = restrictionMessage
            return
        }
        val station = _currentStation.value
        val canRetry = appContext?.dataStore?.get(RadioAutoReconnectKey, true) ?: true
        if (canRetry && station != null && retryCount < MAX_RETRIES) {
            retryCount++
            val delayMs = when (retryCount) {
                1 -> 1500L
                2 -> 3000L
                3 -> 6000L
                4 -> 10000L
                else -> 15000L
            }
            AppLogManager.w(TAG, "Radio player error: ${error.errorCodeName}. Auto-retrying in ${delayMs}ms (attempt $retryCount/$MAX_RETRIES)...")
            _playbackState.value = RadioPlaybackState.BUFFERING
            _errorMessage.value = "网络中断，正在尝试重连 ($retryCount/$MAX_RETRIES)..."
            retryJob?.cancel()
            retryJob = CoroutineScope(Dispatchers.Main).launch {
                delay(delayMs)
                if (_currentStation.value?.stationUuid == station.stationUuid) {
                    play(station, isRetry = true)
                }
            }
        } else {
            _playbackState.value = RadioPlaybackState.ERROR
            _errorMessage.value = toFriendlyMessage(error)
        }
    }

    private fun startStallWatchdog() {
        stallWatchdogJob?.cancel()
        val station = _currentStation.value ?: return
        val canRetry = appContext?.dataStore?.get(RadioAutoReconnectKey, true) ?: true
        if (!canRetry) return

        stallWatchdogJob = CoroutineScope(Dispatchers.Main).launch {
            // 处于缓冲状态持续超过 25 秒，通常说明底层 TCP socket 已假死（如息屏断网或弱网挂起）
            delay(25_000L)
            if (_playbackState.value == RadioPlaybackState.BUFFERING && exoPlayer?.playWhenReady == true) {
                // 看门狗重连与错误重试共用同一预算，防止反复缓冲-重连无限循环
                if (retryCount >= MAX_RETRIES) {
                    _playbackState.value = RadioPlaybackState.ERROR
                    _errorMessage.value = "多次重连失败，请检查网络或切换电台"
                    return@launch
                }
                retryCount++
                AppLogManager.w(TAG, "Radio buffering stalled for 25s, recovering connection (attempt $retryCount/$MAX_RETRIES)...")
                _errorMessage.value = "缓冲超时，正在重连 ($retryCount/$MAX_RETRIES)..."
                play(station, isRetry = true)
            }
        }
    }

    private fun stopStallWatchdog() {
        stallWatchdogJob?.cancel()
        stallWatchdogJob = null
    }

    /** 把底层异常翻译成用户能看懂的中文提示 */
    private fun toFriendlyMessage(error: PlaybackException): String {
        val httpCode = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                if (httpCode != null) "电台服务器返回 $httpCode，可能已停播" else "电台服务器拒绝连接，可能已停播"

            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_TIMEOUT -> "网络连接超时，请检查网络后重试"

            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "电台流地址已失效"

            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
                "该电台的流格式暂不支持"

            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                "电台流数据异常，可能需要换一台"

            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED ->
                "该电台的音频编码不受支持"

            else -> {
                // 兜底：不把异常类名直接抛给用户，只做粗略归类
                val cause = generateSequence(error as Throwable) { it.cause }.lastOrNull()
                if (cause is ClassNotFoundException) {
                    "播放内核缺少该电台所需的解码模块"
                } else {
                    "该电台暂时无法播放，试试下一台"
                }
            }
        }
    }

    private fun Throwable.toFriendlyMessage(): String {
        val cause = generateSequence(this) { it.cause }.lastOrNull()
        return when {
            cause is ClassNotFoundException -> "播放内核缺少该电台所需的解码模块"
            this is HttpDataSource.InvalidResponseCodeException -> "电台服务器返回 ${this.responseCode}，可能已停播"
            else -> "该电台暂时无法播放，试试下一台"
        }
    }
}

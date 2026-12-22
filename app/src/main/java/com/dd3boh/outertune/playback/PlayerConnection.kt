/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 O​u​t​er​Tu​ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.playback

import android.util.Log
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM
import androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
import androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.STATE_ENDED
import androidx.media3.common.Timeline
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.uninitializedLyric
import com.dd3boh.outertune.extensions.currentMetadata
import com.dd3boh.outertune.extensions.getCurrentQueueIndex
import com.dd3boh.outertune.extensions.getQueueWindows
import com.dd3boh.outertune.extensions.metadata
import com.dd3boh.outertune.lyrics.PlayerLyrics
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.Queue
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.lx.LxTrackMatcher
import com.dd3boh.outertune.utils.LocalArtworkHelper
import com.dd3boh.outertune.utils.OfflineMediaAssetStore
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.outertune.utils.scanners.LocalMediaScanner
import com.dd3boh.outertune.utils.scanners.TagLibScanner
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections
import org.akanework.gramophone.logic.utils.SemanticLyrics
import kotlin.coroutines.cancellation.CancellationException

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerConnection(
    binder: MediaControllerViewModel,
    val database: MusicDatabase,
) : Player.Listener {
    val TAG = PlayerConnection::class.simpleName.toString()

    val service = binder.getService()!!
    val queueBoard = service.queueBoard
    val player = service.player
    val scope = binder.viewModelScope

    val playbackState = MutableStateFlow(player.playbackState)
    private val playWhenReady = MutableStateFlow(player.playWhenReady)
    val isPlaying = combine(playbackState, playWhenReady) { playbackState, playWhenReady ->
        playWhenReady && playbackState != STATE_ENDED
    }.stateIn(scope, SharingStarted.Lazily, player.playWhenReady && player.playbackState != STATE_ENDED)
    val waitingForNetworkConnection: StateFlow<Boolean> = service.waitingForNetworkConnection.asStateFlow()
    val playbackErrorDialogInfo = service.playbackErrorDialogInfo.asStateFlow()
    val playbackPath = service.playbackPath
    internal val currentAudioDetails = service.currentAudioDetails
    private val actualPlaying = MutableStateFlow(player.isPlaying)
    val isActuallyPlaying = actualPlaying.asStateFlow()

    fun dismissPlaybackErrorDialog() {
        service.dismissPlaybackErrorDialog()
    }

    fun dismissPlaybackErrorDialogForToday() {
        service.dismissPlaybackErrorDialogForToday()
    }
    val mediaMetadata = MutableStateFlow(player.currentMetadata)
    val currentSong = mediaMetadata.flatMapLatest {
        database.song(it?.id)
    }

    // 最近一次加载结果：重新展开播放器时直接复用，避免歌词区域重复闪烁加载状态
    @Volatile
    private var lastLoadedLyrics: PlayerLyrics? = null

    // 歌词菜单中编辑、搜索或刷新得到的歌词，仅对对应歌曲生效
    private val lyricsOverride = MutableStateFlow<PlayerLyrics?>(null)

    /**
     * 当前歌曲歌词。null 表示正在加载；[PlayerLyrics.lyrics] 为 null 表示未找到。
     *
     * 歌词读取包含 TagLib JNI、文件与网络 IO，放在 IO 线程执行，避免切歌时阻塞主线程。
     * 切歌时先发出 null，避免短暂显示上一首歌曲的歌词。
     */
    val currentLyrics: StateFlow<PlayerLyrics?> = combine(
        mediaMetadata
            .distinctUntilChangedBy { it?.id }
            .transformLatest { metadata ->
                if (metadata == null) {
                    emit(null)
                    return@transformLatest
                }
                lastLoadedLyrics?.takeIf { it.mediaId == metadata.id }?.let {
                    emit(it)
                    return@transformLatest
                }
                emit(null)
                val loaded = try {
                    service.lyricsHelper.getLyricsWithSource(metadata)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportException(e)
                    null
                }
                val result = PlayerLyrics(
                    mediaId = metadata.id,
                    lyrics = loaded?.lyrics?.takeUnless { it == uninitializedLyric },
                    source = loaded?.source,
                )
                lastLoadedLyrics = result
                emit(result)
            }
            .flowOn(Dispatchers.IO),
        lyricsOverride,
    ) { loaded, override ->
        if (override != null && override.mediaId == loaded?.mediaId) override else loaded
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    private val currentMediaItemIndex = MutableStateFlow(-1)

    val queueWindows = MutableStateFlow<List<Timeline.Window>>(emptyList())

    var queuePlaylistId = MutableStateFlow<String?>(null)
    val currentWindowIndex = MutableStateFlow(-1)

    val shuffleModeEnabled = MutableStateFlow(false)
    val repeatMode = MutableStateFlow(REPEAT_MODE_OFF)

    val canSkipPrevious = MutableStateFlow(true)
    val canSkipNext = MutableStateFlow(true)

    val error = MutableStateFlow<PlaybackException?>(null)

    // 本地缺封面曲目的内存负缓存，避免切歌反复联网
    private val missedCoverCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
                size > 64
        }
    )

    init {
        player.addListener(this)

        playbackState.value = player.playbackState
        playWhenReady.value = player.playWhenReady
        queuePlaylistId.value = service.queuePlaylistId
        queueWindows.value = player.getQueueWindows()
        currentWindowIndex.value = player.getCurrentQueueIndex()
        currentMediaItemIndex.value = player.currentMediaItemIndex
        shuffleModeEnabled.value = player.shuffleModeEnabled
        repeatMode.value = player.repeatMode

        scope.launch {
            mediaMetadata.value = player.currentMetadata ?: database.getResumptionQueue()?.getCurrentSong()
        }

        scope.launch {
            mediaMetadata
                .distinctUntilChangedBy { it?.id to it?.localPath }
                .collectLatest { metadata ->
                    if (metadata == null || !metadata.isLocal) return@collectLatest
                    val path = metadata.localPath?.takeIf { it.isNotBlank() } ?: return@collectLatest

                    // 本地音乐优先使用音频文件内嵌标签中的全部元数据（标题/音乐人/专辑/流派/年份/轨道等），及时纠正旧队列快照或 MediaStore 缓存。
                    val embedded = withContext(Dispatchers.IO) {
                        TagLibScanner.readEmbeddedMetadataFromFile(File(path))
                    }
                    if (embedded.hasAnyValue) {
                        val dbSong = withContext(Dispatchers.IO) {
                            runCatching { database.song(metadata.id).first() }.getOrNull()
                        }
                        val applied = if (dbSong != null && LocalMediaScanner.metadataNeedsSync(dbSong, embedded)) {
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    LocalMediaScanner.applyEmbeddedLocalMetadata(database, metadata.id, path, embedded)
                                }.getOrNull()
                            }
                        } else {
                            null
                        }

                        val resolvedTitle = applied?.title ?: embedded.title ?: metadata.title
                        val resolvedArtists = applied?.artists?.map { MediaMetadata.Artist(it.id, it.name, it.isLocal) }
                            ?: if (embedded.artists.isNotEmpty()) {
                                if (dbSong != null && !LocalMediaScanner.artistsNeedSync(dbSong.artists.map { it.name }, embedded.artists)) {
                                    dbSong.artists.map { MediaMetadata.Artist(it.id, it.name, it.isLocal) }
                                } else {
                                    embedded.artists.map { MediaMetadata.Artist(null, it, isLocal = true) }
                                }
                            } else {
                                metadata.artists
                            }
                        val resolvedAlbum = applied?.album?.let { MediaMetadata.Album(it.id, it.title, it.isLocal) }
                            ?: if (embedded.album != null) {
                                dbSong?.album?.takeIf { it.title.equals(embedded.album, ignoreCase = true) }
                                    ?.let { MediaMetadata.Album(it.id, it.title, it.isLocal) }
                                    ?: metadata.album?.copy(title = embedded.album)
                                    ?: MediaMetadata.Album(
                                        id = dbSong?.song?.albumId ?: metadata.album?.id.orEmpty(),
                                        title = embedded.album,
                                        isLocal = true,
                                    )
                            } else {
                                metadata.album
                            }
                        val resolvedGenres = applied?.genres?.map { MediaMetadata.Genre(it.id, it.title, it.isLocal) }
                            ?: if (embedded.genres.isNotEmpty()) {
                                if (dbSong != null && !LocalMediaScanner.artistsNeedSync(dbSong.genre?.map { it.title }.orEmpty(), embedded.genres)) {
                                    dbSong.genre?.map { MediaMetadata.Genre(it.id, it.title, it.isLocal) }
                                } else {
                                    embedded.genres.map { MediaMetadata.Genre(null, it, isLocal = true) }
                                }
                            } else {
                                metadata.genre
                            }
                        val resolvedYear = applied?.year ?: embedded.year ?: embedded.date?.year ?: metadata.year
                        val resolvedDate = applied?.date ?: embedded.date
                        val resolvedTrack = applied?.trackNumber ?: embedded.trackNumber ?: metadata.trackNumber
                        val resolvedDisc = applied?.discNumber ?: embedded.discNumber ?: metadata.discNumber

                        val needsLiveUpdate =
                            resolvedTitle != metadata.title ||
                                LocalMediaScanner.artistsNeedSync(metadata.artists.map { it.name }, resolvedArtists.map { it.name }) ||
                                (metadata.artists.any { it.id == null } && resolvedArtists.all { it.id != null }) ||
                                resolvedAlbum?.title != metadata.album?.title ||
                                LocalMediaScanner.artistsNeedSync(metadata.genre?.map { it.title }.orEmpty(), resolvedGenres?.map { it.title }.orEmpty()) ||
                                resolvedYear != metadata.year ||
                                resolvedTrack != metadata.trackNumber ||
                                resolvedDisc != metadata.discNumber

                        if (needsLiveUpdate) {
                            mediaMetadata.update { current ->
                                if (current != null && current.id == metadata.id && current.localPath == path && current.isLocal) {
                                    val updated = current.copy(
                                        title = resolvedTitle,
                                        artists = resolvedArtists,
                                        album = resolvedAlbum,
                                        genre = resolvedGenres,
                                        year = resolvedYear,
                                        trackNumber = resolvedTrack,
                                        discNumber = resolvedDisc,
                                    )
                                    if (resolvedDate != null) updated.copy(date = resolvedDate) else updated
                                } else {
                                    current
                                }
                            }
                        }
                        if (resolvedArtists.isNotEmpty()) return@collectLatest
                    }

                    if (metadata.artists.isNotEmpty()) return@collectLatest
                    // 文件无内嵌音乐人且旧队列快照为空时，等待扫描回填数据库后刷新当前曲目显示。
                    val song = database.song(metadata.id).first {
                        it != null && it.song.isLocal && it.song.localPath == path && it.artists.isNotEmpty()
                    } ?: return@collectLatest
                    val artists = song.artists.map { MediaMetadata.Artist(it.id, it.name, it.isLocal) }
                    mediaMetadata.update { current ->
                        if (current != null && current.id == metadata.id && current.localPath == path &&
                            current.isLocal && current.artists.isEmpty()
                        ) current.copy(artists = artists) else current
                    }
                }
        }

        scope.launch {
            mediaMetadata
                .distinctUntilChangedBy { it?.id }
                .collectLatest { metadata ->
                    if (metadata == null || !metadata.isLocal) return@collectLatest
                    val localPath = metadata.localPath ?: return@collectLatest

                    withContext(Dispatchers.IO) {
                        if (LocalArtworkHelper.hasLocalArtwork(localPath)) {
                            // 本地文件存在内嵌封面或同目录封面图时，优先切回本地路径，避免旧在线封面覆盖本地封面
                            if (metadata.thumbnailUrl != localPath) {
                                runCatching { database.query { updateThumbnailUrl(metadata.id, localPath) } }
                                mediaMetadata.update { current ->
                                    if (current?.id == metadata.id && current.localPath == localPath) {
                                        current.copy(thumbnailUrl = localPath)
                                    } else {
                                        current
                                    }
                                }
                            }
                            return@withContext
                        }

                        // 优先复用或补全应用私有离线目录中持久化的封面文件
                        val existingOffline = OfflineMediaAssetStore.findCoverFile(service, metadata.id, localPath)
                        if (existingOffline != null) {
                            val offlinePath = existingOffline.absolutePath
                            if (metadata.thumbnailUrl != offlinePath) {
                                runCatching { database.query { updateThumbnailUrl(metadata.id, offlinePath) } }
                                mediaMetadata.update { current ->
                                    if (current?.id == metadata.id) current.copy(thumbnailUrl = offlinePath) else current
                                }
                            }
                            return@withContext
                        }

                        val currentThumb = metadata.thumbnailUrl?.takeIf {
                            it.startsWith("http://") || it.startsWith("https://")
                        }
                        val dbCover = currentThumb ?: runCatching {
                            database.song(metadata.id).first()?.song?.thumbnailUrl
                        }.getOrNull()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

                        if (dbCover != null) {
                            val downloaded = OfflineMediaAssetStore.downloadAndSaveCover(
                                context = service,
                                songId = metadata.id,
                                localPath = localPath,
                                coverUrl = dbCover,
                            )
                            val resolvedCover = downloaded?.absolutePath ?: dbCover
                            if (resolvedCover != metadata.thumbnailUrl) {
                                runCatching { database.query { updateThumbnailUrl(metadata.id, resolvedCover) } }
                                mediaMetadata.update { current ->
                                    if (current?.id == metadata.id) current.copy(thumbnailUrl = resolvedCover) else current
                                }
                            }
                            return@withContext
                        }

                        val missedAt = synchronized(missedCoverCache) { missedCoverCache[metadata.id] }
                        if (missedAt != null && System.currentTimeMillis() - missedAt < COVER_MISS_TTL_MS) {
                            return@withContext
                        }

                        val matchedCover = runCatching { LxTrackMatcher.matchCover(metadata) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull()
                        if (matchedCover != null) {
                            synchronized(missedCoverCache) { missedCoverCache.remove(metadata.id) }
                            val savedOffline = OfflineMediaAssetStore.downloadAndSaveCover(
                                context = service,
                                songId = metadata.id,
                                localPath = localPath,
                                coverUrl = matchedCover,
                            )
                            val finalCover = savedOffline?.absolutePath ?: matchedCover
                            runCatching {
                                database.query { updateThumbnailUrl(metadata.id, finalCover) }
                            }
                            mediaMetadata.update { current ->
                                if (current?.id == metadata.id) current.copy(thumbnailUrl = finalCover) else current
                            }
                        } else {
                            synchronized(missedCoverCache) {
                                missedCoverCache[metadata.id] = System.currentTimeMillis()
                            }
                        }
                    }
                }
        }
    }

    fun playQueue(
        queue: Queue,
        shouldResume: Boolean = false,
        replace: Boolean = true,
        isRadio: Boolean = false,
        title: String? = null
    ) {
        service.playQueue(
            queue = queue,
            shouldResume = shouldResume,
            replace = replace,
            title = title,
            isRadio = isRadio
        )
    }

    /**
     * 将单曲插播到当前队列并立即播放；当前无队列时自动新建单曲队列。
     */
    fun playSingleInCurrentQueue(
        item: MediaMetadata,
        playWhenReady: Boolean = true,
        fallbackTitle: String? = null,
    ) {
        service.playSingleInCurrentQueue(
            item = item,
            playWhenReady = playWhenReady,
            fallbackTitle = fallbackTitle,
        )
    }

    /**
     * Add item to queue, right after current playing item
     */
    fun enqueueNext(item: MediaItem) = enqueueNext(listOf(item))

    /**
     * Add items to queue, right after current playing item
     */
    fun enqueueNext(items: List<MediaItem>) {
        service.enqueueNext(items)
    }

    /**
     * Add item to end of current queue
     */
    fun enqueueEnd(item: MediaItem) = enqueueEnd(listOf(item))

    /**
     * Add items to end of current queue
     */
    fun enqueueEnd(items: List<MediaItem>) {
        service.enqueueEnd(items)
    }

    fun toggleLike() {
        service.toggleLike()
    }

    fun toggleLibrary() {
        service.toggleLibrary()
    }

    /**
     * 封面菜单选择或本地内嵌保存后调用，立即更新当前歌曲封面地址。
     */
    fun updateLocalCover(mediaId: String, thumbnailUrl: String) {
        synchronized(missedCoverCache) { missedCoverCache.remove(mediaId) }
        mediaMetadata.update { current ->
            if (current?.id == mediaId) current.copy(thumbnailUrl = thumbnailUrl) else current
        }
    }

    /** 标签文件写入成功后刷新本地曲库与当前播放器信息。 */
    fun refreshLocalMetadata(mediaId: String) {
        val current = mediaMetadata.value ?: return
        if (current.id != mediaId || !current.isLocal) return
        val localPath = current.localPath?.takeIf(String::isNotBlank) ?: return

        scope.launch {
            try {
                val embedded = withContext(Dispatchers.IO) {
                    TagLibScanner.readEmbeddedMetadataFromFile(File(localPath))
                }
                if (!embedded.hasAnyValue) return@launch

                val updatedSong = withContext(Dispatchers.IO) {
                    LocalMediaScanner.applyEmbeddedLocalMetadata(
                        database = database,
                        songId = mediaId,
                        localPath = localPath,
                        target = embedded,
                    )
                    database.song(mediaId).first()
                } ?: return@launch

                mediaMetadata.update { latest ->
                    if (latest?.id == mediaId && latest.localPath == localPath && latest.isLocal) {
                        updatedSong.toMediaMetadata()
                    } else {
                        latest
                    }
                }
                service.reloadBluetoothLyrics(mediaId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "无法刷新本地音乐标签", error)
            }
        }
    }

    /**
     * 删除本地歌曲后同步从播放器和所有队列移除对应条目，避免切歌或续播访问已删除文件。
     */
    fun removeSongsFromQueues(songIds: Set<String>) {
        if (songIds.isEmpty()) return
        synchronized(missedCoverCache) { songIds.forEach(missedCoverCache::remove) }

        val qb = queueBoard.value
        val emptyQueues = ArrayList<com.dd3boh.outertune.models.MultiQueueObject>()
        qb.masterQueues.toList().forEach { queue ->
            val shuffledItems = queue.getCurrentQueueShuffled()
            for (index in shuffledItems.indices.reversed()) {
                if (shuffledItems[index].id in songIds) {
                    qb.removeSong(queue, index)
                }
            }
            if (queue.queue.isEmpty()) {
                emptyQueues.add(queue)
            }
        }
        emptyQueues.forEach { qb.deleteQueue(it) }

        for (index in player.mediaItemCount - 1 downTo 0) {
            val mediaId = player.getMediaItemAt(index).mediaId
            if (mediaId in songIds) {
                player.removeMediaItem(index)
            }
        }

        if (mediaMetadata.value?.id in songIds) {
            if (player.mediaItemCount == 0) {
                player.stop()
                mediaMetadata.value = null
            } else {
                mediaMetadata.value = player.currentMediaItem?.metadata
            }
        }
    }

    /**
     * 歌词菜单编辑、搜索或刷新后调用，立即替换指定歌曲的显示歌词。
     */
    fun overrideLyrics(mediaId: String, lyrics: SemanticLyrics?) {
        val cleaned = lyrics?.takeUnless { it == uninitializedLyric }
        lyricsOverride.value = PlayerLyrics(
            mediaId = mediaId,
            lyrics = cleaned,
            source = null,
        )
        service.notifyBluetoothLyricsOverride(mediaId, cleaned)
    }

    override fun onPlaybackStateChanged(state: Int) {
        playbackState.value = state
        error.value = player.playerError
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        actualPlaying.value = isPlaying
    }

    override fun onPlayWhenReadyChanged(newPlayWhenReady: Boolean, reason: Int) {
        playWhenReady.value = newPlayWhenReady
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        mediaMetadata.value = mediaItem?.metadata
        currentMediaItemIndex.value = player.currentMediaItemIndex
        currentWindowIndex.value = player.getCurrentQueueIndex()
        updateCanSkipPreviousAndNext()
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        queueWindows.value = player.getQueueWindows()
        queuePlaylistId.value = service.queuePlaylistId
        currentMediaItemIndex.value = player.currentMediaItemIndex
        currentWindowIndex.value = player.getCurrentQueueIndex()
        updateCanSkipPreviousAndNext()
    }

    /**
     * Shuffles the queue
     */
    fun triggerShuffle() {
        player.shuffleModeEnabled = !player.shuffleModeEnabled
        updateCanSkipPreviousAndNext()
    }

    override fun onShuffleModeEnabledChanged(enabled: Boolean) {
        shuffleModeEnabled.value = enabled
        updateCanSkipPreviousAndNext()
    }

    override fun onRepeatModeChanged(mode: Int) {
        repeatMode.value = mode
        updateCanSkipPreviousAndNext()
    }

    override fun onPlayerErrorChanged(playbackError: PlaybackException?) {
        if (playbackError != null && !SourceCapabilities.isSubsonicMediaId(player.currentMediaItem?.mediaId) &&
            !SourceCapabilities.isSubsonic(player.currentMetadata?.source)) {
            reportException(playbackError)
        }
        // 音乐服务器由播放服务统一记录脱敏错误，避免多个界面连接重复上报底层堆栈。
        error.value = playbackError
    }

    private fun updateCanSkipPreviousAndNext() {
        if (!player.currentTimeline.isEmpty) {
            val window = player.currentTimeline.getWindow(player.currentMediaItemIndex, Timeline.Window())
            canSkipPrevious.value = player.isCommandAvailable(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    || !window.isLive()
                    || player.isCommandAvailable(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            canSkipNext.value = window.isLive() && window.isDynamic
                    || player.isCommandAvailable(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        } else {
            canSkipPrevious.value = false
            canSkipNext.value = false
        }
    }

    fun dispose() {
        player.removeListener(this)
    }

    fun softKillPlayer() {
        Log.i(TAG, "Stopping player and uninitializing queue")
        // 清空播放器会重置播放位置，必须先保存断点。
        service.deInitQueue()
        player.clearMediaItems()
    }

    private companion object {
        const val COVER_MISS_TTL_MS = 5 * 60 * 1000L
    }
}

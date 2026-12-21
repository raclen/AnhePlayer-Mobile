package com.dd3boh.outertune.playback

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.DownloadExtraPathKey
import com.dd3boh.outertune.constants.DownloadPathKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.downloadManager.DownloadDirectoryManagerOt
import com.dd3boh.outertune.playback.downloadManager.DownloadEvent
import com.dd3boh.outertune.playback.downloadManager.DownloadHttpException
import com.dd3boh.outertune.playback.downloadManager.DownloadInvalidContentException
import com.dd3boh.outertune.playback.downloadManager.DownloadManagerOt
import com.dd3boh.outertune.playback.downloadManager.DownloadStorageException
import com.dd3boh.outertune.playback.downloadManager.StagedDownload
import com.dd3boh.outertune.playback.downloadManager.canReconcileDownloadScan
import com.dd3boh.outertune.playback.downloadManager.withDownloadStorageAccess
import com.dd3boh.outertune.playback.qmc.QmcCipherFactory
import com.dd3boh.outertune.playback.qmc.QmcKeyException
import com.dd3boh.outertune.playback.qmc.QmcMemoryKeyStore
import com.dd3boh.outertune.playback.qmc.QmcStreamCipher
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.source.kugou.KugouLxDownloadAdapter
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.dlCoroutine
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.outertune.utils.scanners.fileFromUri
import com.dd3boh.outertune.utils.scanners.uriListFromString
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** 一次下载失败（带可读原因，用于提示用户） */
data class DownloadFailure(
    val songId: String,
    val title: String,
    val reason: String,
    val retryable: Boolean = true,
)

data class DownloadMetadataNotice(val title: String, val warning: DownloadMetadataWarning)

/** 下载音质反馈：未知可选音质时在完成后告知实际音质，指定音质降档时提示实际保存档位。 */
data class DownloadQualityNotice(
    val title: String,
    val requestedQuality: String,
    val actualQuality: String,
    val displayQuality: String = downloadQualityDisplayName(actualQuality),
    val isUnknownSelection: Boolean = false,
)

/** 直接将洛雪解析后的音频写入用户选择的下载目录，不使用 Media3 下载缓存。 */
@Singleton
class DownloadUtil @Inject constructor(
    @ApplicationContext private val context: Context,
    val database: MusicDatabase,
    private val metadataWriter: DownloadedMetadataWriter,
) {
    private val tag = DownloadUtil::class.simpleName.orEmpty()
    val downloads = MutableStateFlow<Map<String, LocalDateTime>>(emptyMap())
    var isProcessingDownloads = MutableStateFlow(false)
    private val pendingDownloadRequests = ConcurrentHashMap<String, PendingDownloadRequest>()
    // 取消、替换与终态事件在同一锁内对账，避免已排队的旧事件恢复已删除的下载。
    private val downloadStateLock = Any()

    private data class FailedDownloadRequest(
        val song: MediaMetadata,
        val qualities: List<String>,
        val qualitySelectionKnown: Boolean,
    )

    /** 失败歌曲的歌信息缓存，供「重试」使用（不依赖数据库里一定存在） */
    private val failedDownloadRequests = ConcurrentHashMap<String, FailedDownloadRequest>()

    private val _downloadFailures = MutableSharedFlow<DownloadFailure>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val downloadFailures = _downloadFailures.asSharedFlow()
    private val _downloadMetadataNotices = MutableSharedFlow<DownloadMetadataNotice>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val downloadMetadataNotices = _downloadMetadataNotices.asSharedFlow()
    private val _downloadQualityNotices = MutableSharedFlow<DownloadQualityNotice>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val downloadQualityNotices = _downloadQualityNotices.asSharedFlow()

    var localMgr = DownloadDirectoryManagerOt(
        context,
        context.dataStore.get(DownloadPathKey, "").toUri(),
        uriListFromString(context.dataStore.get(DownloadExtraPathKey, "")),
    )
    val downloadMgr = DownloadManagerOt(
        local = localMgr,
        stagingDir = File(context.cacheDir, "download_staging"),
        prepareDownloadedFile = ::prepareDownloadedFile,
    )

    fun getDownload(songId: String): Flow<LocalDateTime?> = downloads.map { it[songId] }

    internal suspend fun readAudioDetails(mediaId: String, localPath: String?): DownloadedAudioDetails? =
        withContext(Dispatchers.IO) {
            val storedUri = localPath?.let {
                if (it.startsWith("content://")) it.toUri() else File(it).takeIf(File::isAbsolute)?.let(Uri::fromFile)
            }
            // 优先使用当前下载 URI，兼容没有可还原物理路径的 SAF 文档。
            val downloadUri = runCatching { downloadMgr.getFilePath(mediaId) ?: localMgr.isExists(mediaId)?.uri }.getOrNull()
            listOfNotNull(downloadUri, storedUri).distinct().firstNotNullOfOrNull { readDownloadedAudioDetails(context, it) }
        }

    fun download(
        song: MediaMetadata,
        selectedQuality: String? = null,
        qualitySelectionKnown: Boolean = selectedQuality != null,
    ) {
        enqueueDownload(song, selectedQuality, qualitySelectionKnown)
    }

    /** 生成独立 kg_ 下载任务，原 kgc_ 条目的播放、喜欢和歌单关联保持不变。 */
    fun downloadViaLx(
        song: MediaMetadata,
        selectedQuality: String? = null,
        qualitySelectionKnown: Boolean = selectedQuality != null,
    ) {
        val target = try {
            KugouLxDownloadAdapter.toDownloadSong(song)
        } catch (error: IOException) {
            reportDownloadFailure(song.id, song.title, error.message.orEmpty(), retryable = false)
            return
        }
        enqueueDownload(target, selectedQuality, qualitySelectionKnown)
    }

    fun download(
        song: SongEntity,
        selectedQuality: String? = null,
        qualitySelectionKnown: Boolean = selectedQuality != null,
    ) {
        CoroutineScope(dlCoroutine).launch {
            database.song(song.id).first()?.toMediaMetadata()?.let {
                enqueueDownload(it, selectedQuality, qualitySelectionKnown)
            }
        }
    }

    /** 直接下载无需恢复 Media3 任务；未完成任务由应用本次进程管理。 */
    fun resumeDownloadsOnStart() = Unit

    fun delete(song: PlaylistSong) = deleteSong(song.song.id)

    fun delete(song: Song) = deleteSong(song.song.id)

    fun delete(song: SongEntity) = deleteSong(song.id)

    fun delete(song: MediaMetadata) = deleteSong(song.id)

    fun delete(songId: String) = deleteSong(songId)

    fun clearDownloads() = synchronized(downloadStateLock) {
        val pending = pendingDownloadRequests.values.toList()
        pendingDownloadRequests.clear()
        pending.forEach { it.cancelResolution() }
        failedDownloadRequests.clear()
        downloadMgr.cancelAll()
        val cancelledIds = downloads.value.filterValues { it == STATE_DOWNLOADING }.keys
        downloads.update(::completedDownloadStates)
        database.transaction { cancelledIds.forEach { updateDownloadStatus(it, null) } }
        val files = try {
            localMgr.getAvailableFiles(false)
        } catch (error: DownloadStorageException) {
            Log.w(tag, error.message.orEmpty())
            return@synchronized
        }
        files.keys.forEach(localMgr::deleteFile)
        downloads.value = emptyMap()
        database.transaction {
            removeAllDownloadedSongs()
        }
    }

    fun cd() {
        localMgr.doInit(
            context,
            context.dataStore.get(DownloadPathKey, "").toUri(),
            uriListFromString(context.dataStore.get(DownloadExtraPathKey, "")),
        )
    }

    /** 根据所选目录重新发现离线文件。 */
    suspend fun scanDownloads() {
        if (isProcessingDownloads.value) return
        isProcessingDownloads.value = true
        try {
            val now = LocalDateTime.now()
            val discovered = mutableMapOf<String, LocalDateTime>()
            val existingBeforeScan = database.downloadedOrQueuedSongs().first()
            val availableFiles = localMgr.getAvailableFiles(false)

            // 扫描结果为空通常意味着 SAF 临时权限/IO 异常；保留已有记录等待下次扫描。
            if (!canReconcileDownloadScan(availableFiles.keys, existingBeforeScan.map { it.song.id }.toSet())) {
                restoreDownloadRecords()
                return
            }

            availableFiles.forEach { (mediaId, uri) ->
                val localPath = withDownloadStorageAccess {
                    // 车机 provider 不一定有可还原的物理路径，保留已扫描到的文档 URI。
                    fileFromUri(context, uri)?.absolutePath ?: uri.toString()
                }
                database.registerDownloadSong(mediaId, now, localPath)
                discovered[mediaId] = now
            }

            val activeDownloads = downloads.value
                .filterValues { it == STATE_DOWNLOADING }
            val existing = database.downloadedOrQueuedSongs().first()
            database.transaction {
                existing
                    .filter { it.song.dateDownload != null && it.song.id !in discovered && it.song.id !in activeDownloads }
                    .forEach { removeDownloadSong(it.song.id) }
            }
            downloads.value = activeDownloads + discovered
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(tag, "下载扫描未完成，保留已有记录")
            restoreDownloadRecords()
        } finally {
            isProcessingDownloads.value = false
        }
    }

    suspend fun rescanDownloads() {
        if (isProcessingDownloads.value) return
        isProcessingDownloads.value = true
        try {
            val activeDownloads = downloads.value.filterValues { it == STATE_DOWNLOADING }
            val databaseDownloads = database.downloadedOrQueuedSongs().first()
            val foundIds = localMgr.getAvailableFiles(false).keys
            if (!canReconcileDownloadScan(foundIds, databaseDownloads.map { it.song.id }.toSet())) {
                restoreDownloadRecords()
                return
            }
            val missing = databaseDownloads.filter {
                it.song.dateDownload != null && it.song.id !in foundIds && downloads.value[it.song.id] != STATE_DOWNLOADING
            }
            database.transaction { missing.forEach { removeDownloadSong(it.song.id) } }
            downloads.value = activeDownloads + databaseDownloads
                .filter { it.song.dateDownload != null && it.song.id in foundIds }
                .associate { it.song.id to it.song.dateDownload!! }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(tag, "下载重扫未完成，保留已有记录")
            restoreDownloadRecords()
        } finally {
            isProcessingDownloads.value = false
        }
    }

    private suspend fun restoreDownloadRecords() {
        val stored = database.downloadedOrQueuedSongs().first()
            .mapNotNull { song -> song.song.dateDownload?.let { song.song.id to it } }
            .toMap()
        downloads.update { stored + it.filterValues { date -> date == STATE_DOWNLOADING } }
    }

    private fun enqueueDownload(
        song: MediaMetadata,
        selectedQuality: String? = null,
        qualitySelectionKnown: Boolean = selectedQuality != null,
    ) {
        val qualities = downloadQualityFallbacks(selectedQuality ?: DEFAULT_DOWNLOAD_QUALITY)
        enqueueDownloadWithQualities(song, qualities, qualitySelectionKnown)
    }

    private fun enqueueDownloadWithQualities(
        song: MediaMetadata,
        qualities: List<String>,
        qualitySelectionKnown: Boolean,
    ) = synchronized(downloadStateLock) {
        if (com.dd3boh.outertune.source.SourceCapabilities.isConcept(song.source) || song.id.startsWith(com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_ID_PREFIX)) {
            pendingDownloadRequests.remove(song.id)
            failedDownloadRequests.remove(song.id)
            reportDownloadFailure(song.id, song.title, "已跳过：酷狗概念版歌曲仅支持在线播放，不支持下载", retryable = false)
            return@synchronized
        }
        if (downloads.value.containsKey(song.id)) return@synchronized
        if (song.source == null) {
            // 没有可用的音源信息：以前这里是静默 return，用户点下载毫无反应
            failedDownloadRequests[song.id] = FailedDownloadRequest(song, qualities, qualitySelectionKnown)
            reportDownloadFailure(
                mediaId = song.id,
                title = song.title,
                reason = context.getString(R.string.download_error_no_source),
            )
            return@synchronized
        }

        failedDownloadRequests.remove(song.id)
        pendingDownloadRequests[song.id] = PendingDownloadRequest(song, qualities, qualitySelectionKnown)
        downloads.update { it + (song.id to STATE_DOWNLOADING) }
        startDownload(song.id)
    }

    private fun startDownload(mediaId: String) {
        val pending = synchronized(downloadStateLock) { pendingDownloadRequests[mediaId] } ?: return
        val requestId = UUID.randomUUID().toString()
        val job = CoroutineScope(dlCoroutine).launch(start = CoroutineStart.LAZY) {
            try {
                check(com.dd3boh.outertune.source.SourceCapabilities.canDownload(pending.song)) { "该来源不支持下载" }
                // provider 可写性检查只在 IO 协程中执行，保存时仍再次检查拔盘/权限变化。
                localMgr.ensureWritable()
                currentCoroutineContext().ensureActive()
                database.transaction { insert(pending.song) }
                val quality = pending.currentQuality
                val resolvedDownload = if (com.dd3boh.outertune.source.SourceCapabilities.isSubsonic(pending.song.source)) {
                    val serverId = com.dd3boh.outertune.source.SourceCapabilities.subsonicServerId(pending.song.source)
                        ?: error("音乐服务器配置不存在")
                    val account = com.dd3boh.outertune.source.subsonic.SubsonicServerStore.get(context).getServer(serverId)
                        ?: error("音乐服务器配置不存在")
                    val songId = pending.song.sourceId?.takeIf(String::isNotBlank)
                        ?: error("服务器歌曲编号缺失")
                    val extension = pending.song.sourceData
                        ?.trim()
                        ?.removePrefix(".")
                        ?.takeIf { it.matches(Regex("[A-Za-z0-9]{1,8}")) }
                        ?.let { ".$it" }
                        ?: ".mp3"
                    ResolvedDownload(
                        url = com.dd3boh.outertune.source.subsonic.SubsonicClient(account).downloadUrl(songId),
                        extension = extension,
                        quality = null,
                    )
                } else {
                    val audio = LxSourceRuntime.resolveAudio(
                        pending.song,
                        qualityOverride = quality,
                        allowAnyQualityIfUnknown = !pending.qualitySelectionKnown,
                    )
                    // 仅在进程内存中持有派生后的解密器，不将 ekey 写入任何状态或存储。
                    val cipher = audio.ekey?.let { QmcCipherFactory.fromEkey(it) }
                        ?: QmcMemoryKeyStore.default.findCipher(audio.url)
                    ResolvedDownload(
                        url = audio.url,
                        extension = downloadFileExtension(audio.quality),
                        quality = audio.quality,
                        qmcCipher = cipher,
                    )
                }
                // 记录实际解析到的音质，成功后与请求音质对比，降档时提示用户
                synchronized(downloadStateLock) {
                    // 用户可在脚本解析期间取消；旧解析不能重新启动已取消或替换的下载。
                    if (pendingDownloadRequests[mediaId] === pending && pending.matchesRequest(requestId)) {
                        ensureActive()
                        pending.actualQuality = resolvedDownload.quality
                        downloadMgr.enqueue(
                            mediaId = mediaId,
                            url = resolvedDownload.url,
                            displayName = pending.song.title,
                            fileExtension = resolvedDownload.extension,
                            requestId = requestId,
                            qmcCipher = resolvedDownload.qmcCipher,
                        )
                    }
                }
            } catch (error: Throwable) {
                if (error is CancellationException && error !is TimeoutCancellationException) throw error
                synchronized(downloadStateLock) {
                    if (pendingDownloadRequests[mediaId] === pending && pending.matchesRequest(requestId)) {
                        // 存储异常的 cause 可能携带 provider 路径或私有 hints，不发往诊断日志。
                        if (error !is DownloadStorageException && error !is SecurityException) reportException(error)
                        if (!retryDownload(mediaId, error)) markDownloadFailed(mediaId, error)
                    }
                }
            }
        }
        synchronized(downloadStateLock) {
            if (pendingDownloadRequests[mediaId] !== pending) job.cancel()
            else {
                pending.startResolution(job, requestId)
            }
        }
    }

    private fun deleteSong(id: String): Boolean = synchronized(downloadStateLock) {
        val wasPending = downloads.value[id] == STATE_DOWNLOADING
        val pending = pendingDownloadRequests.remove(id)
        failedDownloadRequests.remove(id)
        pending?.cancelResolution()
        downloadMgr.cancel(id)
        val deleted = localMgr.deleteFile(id)
        downloads.update { it - id }
        database.transaction { removeDownloadSong(id) }
        deleted || wasPending
    }

    private suspend fun prepareDownloadedFile(mediaId: String, file: File): StagedDownload {
        val song = pendingDownloadRequests[mediaId]?.song
            ?: database.song(mediaId).first()?.toMediaMetadata()
            ?: return StagedDownload(file, DownloadMetadataWarning.PREPARATION)
        return metadataWriter.write(file, song)
    }

    private fun handleDownloadSuccess(event: DownloadEvent.Success) {
        val (mediaId, uri, metadataWarning) = event
        val downloadedAt = LocalDateTime.now()
        // 保存已经成功，物理路径还原失败不能让事件收集协程退出。
        val localPath = runCatching { fileFromUri(context, uri)?.absolutePath }.getOrNull() ?: uri.toString()
        val pending = checkNotNull(pendingDownloadRequests.remove(mediaId))
        database.transaction {
            registerDownloadSong(mediaId, downloadedAt, localPath)
        }
        downloads.update { it + (mediaId to downloadedAt) }
        // 未知可选音质时下载完成后告知实际音质；指定音质降档时提示实际保存档位。
        if (!pending.qualitySelectionKnown) {
            val resolvedQuality = pending.actualQuality ?: pending.requestedQuality
            val songTitle = pending.song.title
            val requestedQuality = pending.requestedQuality
            CoroutineScope(dlCoroutine).launch {
                val details = runCatching { readAudioDetails(mediaId, localPath) }.getOrNull()
                val displayQuality = formatDetectedDownloadQuality(resolvedQuality, details)
                _downloadQualityNotices.tryEmit(
                    DownloadQualityNotice(
                        title = songTitle,
                        requestedQuality = requestedQuality,
                        actualQuality = resolvedQuality,
                        displayQuality = displayQuality,
                        isUnknownSelection = true,
                    ),
                )
            }
        } else {
            val actual = pending.actualQuality
            if (actual != null && actual != pending.requestedQuality) {
                _downloadQualityNotices.tryEmit(
                    DownloadQualityNotice(
                        title = pending.song.title,
                        requestedQuality = pending.requestedQuality,
                        actualQuality = actual,
                        displayQuality = downloadQualityDisplayName(actual),
                        isUnknownSelection = false,
                    ),
                )
            }
        }
        // 只有实际保存成功，才反馈「音频已保存但附加信息未写入」。
        if (metadataWarning != null) {
            _downloadMetadataNotices.tryEmit(DownloadMetadataNotice(pending.song.title, metadataWarning))
        }
    }

    /**
     * 重新下载一首之前失败的歌曲（供失败提示的「重试」按钮使用）
     */
    fun retryFailedDownload(songId: String) {
        if (downloads.value[songId] == STATE_DOWNLOADING) return
        CoroutineScope(dlCoroutine).launch {
            val failed = failedDownloadRequests[songId]
            if (failed != null) {
                enqueueDownloadWithQualities(failed.song, failed.qualities, failed.qualitySelectionKnown)
                return@launch
            }
            val metadata = database.song(songId).first()?.toMediaMetadata()
            if (metadata == null) {
                reportDownloadFailure(
                    mediaId = songId,
                    title = songId,
                    reason = context.getString(R.string.download_error_no_song),
                )
            } else {
                enqueueDownload(metadata, selectedQuality = null, qualitySelectionKnown = false)
            }
        }
    }

    private fun markDownloadFailed(mediaId: String, error: Throwable?) {
        val pending = pendingDownloadRequests[mediaId]
        val title = pending?.song?.title
        pending?.let {
            failedDownloadRequests[mediaId] = FailedDownloadRequest(it.song, it.allQualities, it.qualitySelectionKnown)
        }
        pendingDownloadRequests.remove(mediaId)
        downloads.update { it - mediaId }
        database.transaction { updateDownloadStatus(mediaId, null) }

        reportDownloadFailure(
            mediaId = mediaId,
            title = title ?: mediaId,
            reason = describeDownloadError(error),
        )
    }

    /** 把异常翻译成用户能看懂的原因 */
    private fun describeDownloadError(error: Throwable?): String = when {
        error == null -> context.getString(R.string.download_error_unknown)
        error is DownloadStorageException -> error.message.orEmpty()
        error is SecurityException -> DownloadStorageException.PERMISSION_MESSAGE
        error.message?.contains("Source not supported: kg") == true ->
            "当前洛雪音源不支持酷狗，请在设置中切换支持酷狗的音源"
        error.message?.contains("Action not supported: musicUrl") == true ->
            "当前洛雪音源不支持音频解析，请切换可用的音源"
        error is DownloadHttpException ->
            if (error.responseCode == HTTP_NOT_FOUND) {
                // 已经把所有音质都试过了
                context.getString(R.string.download_error_not_found)
            } else {
                context.getString(R.string.download_error_http, error.responseCode)
            }

        error is DownloadInvalidContentException ->
            context.getString(R.string.download_error_invalid_content)

        error is TimeoutCancellationException -> context.getString(R.string.download_error_resolve_timeout)
        error is SocketTimeoutException -> context.getString(R.string.download_error_timeout)
        error is UnknownHostException -> context.getString(R.string.download_error_network)
        error is IOException &&
                (error.message?.contains("Invalid directory", true) == true ||
                        error.message?.contains("Failed to initiate download manager", true) == true) ->
            context.getString(R.string.download_error_no_directory)

        error is IOException &&
                error.message?.let { it.contains("save file", true) || it.contains("output stream", true) } == true ->
            context.getString(R.string.download_error_save)

        else -> error.message?.takeIf { it.isNotBlank() }
            ?: error::class.simpleName
            ?: context.getString(R.string.download_error_unknown)
    }

    private fun reportDownloadFailure(mediaId: String, title: String, reason: String, retryable: Boolean = true) {
        Log.w(tag, "下载失败：$title ($mediaId) - $reason")
        _downloadFailures.tryEmit(DownloadFailure(mediaId, title, reason, retryable))
    }

    /**
     * 失利降级：HTTP 404（某音质没资源）时换下一档音质重试；
     * HTTP 401/403/410（直链过期）时保持音质、重新解析地址后重试一次。
     */
    private fun retryDownload(mediaId: String, error: Throwable): Boolean {
        if (error is DownloadStorageException || error is SecurityException) return false
        val pending = pendingDownloadRequests[mediaId] ?: return false

        if (error is DownloadHttpException && error.responseCode in EXPIRED_DIRECT_LINK_CODES) {
            if (!pending.canRetryDirectLink()) return false
            pending.markDirectLinkRetry()
            Log.w(tag, "下载直链过期（${error.responseCode}），重新取址重试：$mediaId")
            startDownload(mediaId)
            return true
        }

        if (!isRetryableDownloadError(error)) return false
        if (!pending.moveToNextQuality()) return false

        Log.w(tag, "下载失败，改用 ${pending.currentQuality} 重试：$mediaId（${error.message}）")
        startDownload(mediaId)
        return true
    }

    private fun isRetryableDownloadError(error: Throwable): Boolean {
        // 配置类错误重试多少次都没用
        val message = error.message.orEmpty()
        if (message.contains("尚未初始化") || message.contains("缺少洛雪") || message.contains("尚未导入洛雪") ||
            message.contains("Source not supported") || message.contains("Action not supported")) return false

        return when (error) {
            is SocketTimeoutException -> false
            is DownloadHttpException -> error.responseCode == HTTP_NOT_FOUND
            is QmcKeyException -> true
            is IllegalStateException, is IllegalArgumentException -> true
            is IOException -> false
            else -> false
        }
    }

    private data class ResolvedDownload(
        val url: String,
        val extension: String,
        val quality: String?,
        val qmcCipher: QmcStreamCipher? = null,
    )

    init {
        CoroutineScope(dlCoroutine).launch {
            downloadMgr.events.collect { event ->
                synchronized(downloadStateLock) {
                    if (pendingDownloadRequests[event.mediaId]?.matchesRequest(event.requestId) != true) return@synchronized
                    when (event) {
                        is DownloadEvent.Progress -> {
                            downloads.update { current ->
                                if (current[event.mediaId] == null) current + (event.mediaId to STATE_DOWNLOADING) else current
                            }
                        }
                        is DownloadEvent.Success -> handleDownloadSuccess(event)
                        is DownloadEvent.Failure -> {
                            if (!retryDownload(event.mediaId, event.error)) {
                                markDownloadFailed(event.mediaId, event.error)
                            }
                        }
                    }
                }
            }
        }
        CoroutineScope(dlCoroutine).launch { rescanDownloads() }
    }

    companion object {
        val STATE_DOWNLOADING: LocalDateTime = Instant.ofEpochMilli(1).atZone(ZoneOffset.UTC).toLocalDateTime()
        private const val HTTP_NOT_FOUND = 404
    }
}

private const val DEFAULT_DOWNLOAD_QUALITY = "320k"

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
private const val HTTP_GONE = 410

/** 直链过期的状态码：保持音质重新解析地址，而不是降档 */
private val EXPIRED_DIRECT_LINK_CODES = setOf(HTTP_UNAUTHORIZED, HTTP_FORBIDDEN, HTTP_GONE)

/** 音质键的展示名 */
internal fun downloadQualityDisplayName(quality: String): String = when (quality) {
    "flac24bit" -> "Hi-Res"
    "flac" -> "无损"
    "320k" -> "320k"
    "128k" -> "128k"
    else -> quality
}

internal class PendingDownloadRequest(
    val song: MediaMetadata,
    private val qualities: List<String>,
    val qualitySelectionKnown: Boolean = true,
) {
    val allQualities: List<String>
        get() = qualities
    private var resolutionJob: Job? = null
    private var resolutionRequestId: String? = null

    @Synchronized fun startResolution(job: Job, requestId: String = UUID.randomUUID().toString()) {
        resolutionJob?.cancel()
        resolutionJob = job
        resolutionRequestId = requestId
        job.start()
    }

    @Synchronized fun cancelResolution() {
        resolutionRequestId = null
        resolutionJob?.cancel()
    }

    @Synchronized fun matchesRequest(requestId: String): Boolean = requestId.isNotBlank() && resolutionRequestId == requestId
    private var qualityIndex = 0
    private var directLinkRetries = 0

    /** 实际解析到的音质（成功后用于降档提示） */
    var actualQuality: String? = null

    val currentQuality: String
        get() = qualities[qualityIndex]

    /** 用户最初请求的音质（用于对比是否发生降档） */
    val requestedQuality: String
        get() = qualities.first()

    @Synchronized
    fun moveToNextQuality(): Boolean {
        if (qualityIndex >= qualities.lastIndex) return false
        qualityIndex++
        return true
    }

    /** 直链过期后重建地址的机会（每任务一次，防止死循环） */
    @Synchronized
    fun canRetryDirectLink(): Boolean = directLinkRetries < 1

    @Synchronized
    fun markDirectLinkRetry() {
        directLinkRetries++
    }
}

/** 存储扫描失败也必须移除已取消的下载中状态，完成文件的记录仍保留。 */
internal fun completedDownloadStates(states: Map<String, LocalDateTime>): Map<String, LocalDateTime> =
    states.filterValues { it != DownloadUtil.STATE_DOWNLOADING }

private fun downloadQualityFallbacks(quality: String): List<String> = when (quality) {
    "flac24bit" -> listOf("flac24bit", "flac", "320k", "128k")
    "flac" -> listOf("flac", "320k", "128k")
    "320k" -> listOf("320k", "128k")
    else -> listOf("128k")
}

private fun downloadFileExtension(quality: String): String =
    if (quality == "flac" || quality == "flac24bit") ".flac" else ".mp3"

package com.dd3boh.outertune.playback.downloadManager

import android.net.Uri
import com.dd3boh.outertune.playback.DownloadMetadataWarning
import com.dd3boh.outertune.playback.qmc.QmcDownloadDecryptor
import com.dd3boh.outertune.playback.qmc.QmcFormatDetector
import com.dd3boh.outertune.playback.qmc.QmcKeyException
import com.dd3boh.outertune.playback.qmc.QmcMemoryKeyStore
import com.dd3boh.outertune.playback.qmc.QmcStreamCipher
import com.dd3boh.outertune.utils.reportException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.UUID


sealed class DownloadEvent {
    abstract val mediaId: String
    abstract val requestId: String

    data class Progress(
        override val mediaId: String,
        val bytesRead: Long,
        val contentLength: Long,
        override val requestId: String,
    ) : DownloadEvent()

    data class Success(
        override val mediaId: String,
        val file: Uri,
        val metadataWarning: DownloadMetadataWarning? = null,
        override val requestId: String,
    ) : DownloadEvent()

    data class Failure(
        override val mediaId: String,
        val error: Throwable,
        override val requestId: String,
    ) : DownloadEvent()
}

class DownloadHttpException(val responseCode: Int) : IOException("HTTP $responseCode")

/** 下载内容不是可识别的音频：错误页、加密容器或空文件 */
class DownloadInvalidContentException(message: String) : IOException(message)

internal fun buildDownloadRequest(url: String, userAgent: String): Request = try {
    Request.Builder()
        .url(url)
        .header("User-Agent", userAgent)
        .header("Accept", "*/*")
        .build()
} catch (_: IllegalArgumentException) {
    // 原始 URL 可能带 QMC ekey 或账号凭据，异常消息只保留固定提示，避免进入日志。
    throw DownloadInvalidContentException("音频地址无效")
}

class DownloadManagerOt(
    private val local: DownloadDirectoryManagerOt,
    private val stagingDir: File,
    private val prepareDownloadedFile: (suspend (mediaId: String, file: File) -> StagedDownload)? = null,
    private val httpClient: OkHttpClient = OkHttpClient(),
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO)
) {
    // 进度事件可能非常多：缓冲区满时丢弃最旧的，保证 Success/Failure 这种终态事件能送达
    private val _events = MutableSharedFlow<DownloadEvent>(
        extraBufferCapacity = 100,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events = _events.asSharedFlow()
    private val tasks = DownloadTaskRegistry()

    fun enqueue(
        mediaId: String,
        url: String,
        displayName: String? = null,
        abort: Boolean = false,
        fileExtension: String = ".mka",
        requestId: String = UUID.randomUUID().toString(),
        qmcCipher: QmcStreamCipher? = null,
    ) {
        launch(mediaId, requestId) { task ->
            runUrlDownload(task, url, displayName, abort, fileExtension, qmcCipher)
        }
    }

    fun enqueue(
        mediaId: String,
        data: ByteArray,
        displayName: String? = null,
        fileExtension: String = ".mka",
        requestId: String = UUID.randomUUID().toString(),
    ) {
        launch(mediaId, requestId) { task -> runByteDownload(task, data, displayName, fileExtension) }
    }

    fun cancel(mediaId: String) {
        tasks.cancel(mediaId)
    }

    fun cancelAll() = tasks.cancelAll()

    fun getFilePath(mediaId: String): Uri? = local.getFilePathIfExists(mediaId)

    private fun launch(mediaId: String, requestId: String, action: suspend (DownloadTaskState) -> Unit) {
        val task = DownloadTaskState(mediaId, requestId)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            execute(task, action)
        }
        tasks.install(task, job)
        tasks.start(task)
    }

    private suspend fun execute(task: DownloadTaskState, action: suspend (DownloadTaskState) -> Unit) {
        val job = checkNotNull(currentCoroutineContext()[Job])
        try {
            ensureTaskActive(task)
            action(task)
        } catch (_: CancellationException) {
            // 取消和替换属于任务生命周期，不作为失败回调给调用方。
        } catch (error: Throwable) {
            if (tasks.isCurrent(task)) {
                if (error !is DownloadStorageException && error !is SecurityException) reportException(error)
                tasks.publishIfCurrent(task) {
                    _events.tryEmit(DownloadEvent.Failure(task.mediaId, error, task.requestId))
                }
            }
        } finally {
            tasks.finish(task, job)
        }
    }

    private suspend fun runUrlDownload(
        task: DownloadTaskState,
        url: String,
        displayName: String?,
        abort: Boolean,
        fileExtension: String,
        qmcCipher: QmcStreamCipher? = null,
    ) {
        local.ensureWritable()
        ensureTaskActive(task)
        local.requireFilePathIfExists(task.mediaId)?.let {
            publishSuccess(task, it)
            return
        }
        if (abort) throw IOException("Could not resolve download: $displayName")

        val request = buildDownloadRequest(url, DOWNLOAD_USER_AGENT)
        val urlPath = request.url.encodedPath.lowercase(java.util.Locale.ROOT)
        val resolvedCipher = qmcCipher ?: QmcMemoryKeyStore.default.findCipher(url)
        val isQmcV2 = QmcFormatDetector.isQmcV2Path(urlPath)
        val isQmcV1 = QmcFormatDetector.isQmcV1Path(urlPath)
        if (ENCRYPTED_EXTENSIONS.any { urlPath.endsWith(it) } && !isQmcV2 && !isQmcV1) {
            throw DownloadInvalidContentException("音源返回加密格式，已拒绝下载")
        }
        if (isQmcV2 && resolvedCipher == null) {
            throw DownloadInvalidContentException("音源返回加密格式且缺少解密密钥，已拒绝下载")
        }

        var rawTempFile: File? = null
        var decryptedTempFile: File? = null
        var stagedFile: File? = null
        var taggedFile: File? = null
        try {
            val call = httpClient.newCall(request)
            val handle = DownloadCallHandle { call.cancel() }
            if (!tasks.attachCall(task, handle)) {
                call.cancel()
                throw CancellationException("下载任务已替换")
            }

            val response = call.execute()
            val (contentType, finalUrl) = response.use { resp ->
                ensureTaskActive(task)
                if (!resp.isSuccessful) throw DownloadHttpException(resp.code)
                val body = resp.body
                val total = body.contentLength()
                stagingDir.mkdirs()
                ensureTaskActive(task)
                val tempFile = File.createTempFile("dl_", ".tmp", stagingDir).also { rawTempFile = it }
                ensureTaskActive(task)
                val input = CancellableCountingInputStream(body.byteStream(), task, total) { read, length ->
                    tasks.publishIfCurrent(task) {
                        _events.tryEmit(DownloadEvent.Progress(task.mediaId, read, length, task.requestId))
                    }
                }
                tempFile.outputStream().use { output -> input.use { it.copyTo(output) } }
                ensureTaskActive(task)
                resp.header("Content-Type") to resp.request.url.toString()
            }

            ensureTaskActive(task)
            val downloadedFile = rawTempFile ?: throw IOException("Missing temporary download file")
            if (downloadedFile.length() < 4L) throw DownloadInvalidContentException("下载文件为空或过短")

            var tempFile = downloadedFile
            val needsQmcCheck = isQmcV2 || isQmcV1 || resolvedCipher != null || QmcFormatDetector.isQmcPath(finalUrl)
            if (needsQmcCheck) {
                val candidateDecrypted = File.createTempFile("dl_dec_", ".tmp", stagingDir)
                val didDecrypt = try {
                    QmcDownloadDecryptor.decryptFileIfNeeded(
                        encryptedFile = downloadedFile,
                        outputFile = candidateDecrypted,
                        requestUrl = if (QmcFormatDetector.isQmcPath(finalUrl)) finalUrl else url,
                        contentType = contentType,
                        explicitCipher = resolvedCipher,
                        checkCancelled = {
                            task.ensureActive()
                            if (!tasks.isCurrent(task)) throw CancellationException("下载任务已替换")
                        },
                    )
                } catch (error: QmcKeyException) {
                    runCatching { candidateDecrypted.delete() }
                    throw DownloadInvalidContentException(error.message ?: "加密音频解密失败")
                } catch (error: Throwable) {
                    runCatching { candidateDecrypted.delete() }
                    throw error
                }
                if (didDecrypt) {
                    decryptedTempFile = candidateDecrypted
                    tempFile = candidateDecrypted
                    runCatching { downloadedFile.delete() }
                } else {
                    runCatching { candidateDecrypted.delete() }
                }
            }

            ensureTaskActive(task)
            if (tempFile.length() < 4L) throw DownloadInvalidContentException("下载文件为空或过短")
            val header = tempFile.inputStream().use { input ->
                ensureTaskActive(task)
                val buffer = ByteArray(16)
                val read = input.read(buffer)
                ensureTaskActive(task)
                if (read > 0) buffer.copyOf(read) else ByteArray(0)
            }
            if (!AudioFormatDetector.hasAudioMagic(header, contentType)) {
                throw DownloadInvalidContentException("下载内容不是有效音频（可能是加密格式或错误页）")
            }
            val fallbackExt = QmcFormatDetector.decryptedFallbackExtension(finalUrl)
                ?: QmcFormatDetector.decryptedFallbackExtension(url)
                ?: fileExtension
            val realExtension = AudioFormatDetector.detectExtension(
                headerBytes = header,
                contentType = contentType,
                requestUrl = finalUrl,
                fallbackExtension = fallbackExt,
            )
            ensureTaskActive(task)
            val preparedFile = File(stagingDir, "${tempFile.nameWithoutExtension}$realExtension")
                .takeIf { tempFile.renameTo(it) }
                ?: tempFile
            stagedFile = preparedFile
            ensureTaskActive(task)

            val (readyFile, metadataWarning) = prepareDownloadedFile?.let { prepare ->
                try {
                    prepare(task.mediaId, preparedFile)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    StagedDownload(preparedFile, DownloadMetadataWarning.PREPARATION)
                }
            } ?: StagedDownload(preparedFile, null)
            if (readyFile != preparedFile) taggedFile = readyFile
            ensureTaskActive(task)
            if (taggedFile != null) preparedFile.delete()

            val saved = readyFile.inputStream().use { input ->
                ensureTaskActive(task)
                local.saveFile(
                    task.mediaId,
                    CancellableCountingInputStream(input, task, readyFile.length()) { read, length ->
                        tasks.publishIfCurrent(task) {
                            _events.tryEmit(DownloadEvent.Progress(task.mediaId, read, length, task.requestId))
                        }
                    },
                    displayName = displayName,
                    fileExtension = realExtension,
                )
            }
            ensureTaskActive(task)
            if (saved == null) throw DownloadStorageException()
            publishSuccess(task, saved, metadataWarning)
        } finally {
            runCatching { rawTempFile?.delete() }
            runCatching { decryptedTempFile?.delete() }
            runCatching { stagedFile?.delete() }
            runCatching { taggedFile?.delete() }
        }
    }

    private suspend fun runByteDownload(
        task: DownloadTaskState,
        data: ByteArray,
        displayName: String?,
        fileExtension: String,
    ) {
        local.ensureWritable()
        ensureTaskActive(task)
        local.requireFilePathIfExists(task.mediaId)?.let {
            publishSuccess(task, it)
            return
        }
        val input = CancellableCountingInputStream(data.inputStream(), task, data.size.toLong()) { read, length ->
            tasks.publishIfCurrent(task) {
                _events.tryEmit(DownloadEvent.Progress(task.mediaId, read, length, task.requestId))
            }
        }
        val saved = input.use {
            ensureTaskActive(task)
            local.saveFile(task.mediaId, it, displayName = displayName, fileExtension = fileExtension)
        }
        ensureTaskActive(task)
        if (saved == null) throw DownloadStorageException()
        publishSuccess(task, saved)
    }

    private suspend fun ensureTaskActive(task: DownloadTaskState) {
        currentCoroutineContext().ensureActive()
        task.ensureActive()
        if (!tasks.isCurrent(task)) throw CancellationException("下载任务已替换")
    }

    private fun publishSuccess(
        task: DownloadTaskState,
        file: Uri,
        metadataWarning: DownloadMetadataWarning? = null,
    ) {
        tasks.publishIfCurrent(task) {
            _events.tryEmit(DownloadEvent.Success(task.mediaId, file, metadataWarning, task.requestId))
        }
    }

    companion object {
        /** 进度事件最小间隔 */
        private const val PROGRESS_EMIT_INTERVAL_MS = 200L

        private const val DOWNLOAD_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        /** 平台加密容器扩展名：无可用解密能力时拒绝写入用户目录 */
        private val ENCRYPTED_EXTENSIONS = listOf(
            ".mflac", ".mflac0", ".mgg", ".mgg0", ".mgg1", ".mggl", ".mmp4", ".mmp3",
            ".qmcflac", ".qmcogg", ".qmc0", ".qmc2", ".qmc3", ".qmc4", ".qmc6", ".qmc8",
            ".ncm", ".kwm",
        )
    }
}

data class StagedDownload(val file: File, val warning: DownloadMetadataWarning?)

internal suspend fun stageDownloadMetadata(
    original: File,
    extension: String,
    prepare: suspend (File) -> DownloadMetadataWarning?,
): StagedDownload {
    var copy: File? = null
    var keepCopy = false
    try {
        // TagLib 会原地修改文件，即使返回失败也可能已写入部分内容。失败时提交原音频。
        val tagged = File.createTempFile("tags_", extension, original.parentFile).also { copy = it }
        original.copyTo(tagged, overwrite = true)
        currentCoroutineContext().ensureActive()
        val warning = prepare(tagged)
        currentCoroutineContext().ensureActive()
        if (warning != null) return StagedDownload(original, warning)
        keepCopy = true
        return StagedDownload(tagged, null)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        return StagedDownload(original, DownloadMetadataWarning.PREPARATION)
    } finally {
        if (!keepCopy) copy?.delete()
    }
}

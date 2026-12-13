package com.dd3boh.outertune.playback.downloadManager

import android.net.Uri
import com.dd3boh.outertune.playback.DownloadMetadataWarning
import com.dd3boh.outertune.utils.reportException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap


sealed class DownloadEvent {
    data class Progress(val mediaId: String, val bytesRead: Long, val contentLength: Long) : DownloadEvent()
    data class Success(
        val mediaId: String,
        val file: Uri,
        val metadataWarning: DownloadMetadataWarning? = null,
    ) : DownloadEvent()
    data class Failure(val mediaId: String, val error: Throwable) : DownloadEvent()
}

class DownloadHttpException(val responseCode: Int) : IOException("HTTP $responseCode")

/** 下载内容不是可识别的音频：错误页、加密容器或空文件 */
class DownloadInvalidContentException(message: String) : IOException(message)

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
    private val jobs = ConcurrentHashMap<String, Job>()
    private val calls = ConcurrentHashMap<String, Call>()

    fun enqueue(
        mediaId: String,
        url: String,
        displayName: String? = null,
        abort: Boolean = false,
        fileExtension: String = ".mka",
    ) {

        try {
            local.ensureWritable()
            // 查询目录和已有文件也可能遇到 provider 故障，必须进入失败事件而非冒泡。
            local.requireFilePathIfExists(mediaId)?.let {
                _events.tryEmit(DownloadEvent.Success(mediaId, it))
                return
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            _events.tryEmit(DownloadEvent.Failure(mediaId, error))
            return
        }

        if (abort) {
            _events.tryEmit(DownloadEvent.Failure(mediaId, Exception("Could not resolve download: $displayName")))
            return
        }

        jobs.remove(mediaId)?.cancel()
        jobs[mediaId] = scope.launch {
            var rawTempFile: File? = null
            var stagedFile: File? = null
            var taggedFile: File? = null
            try {
                // 部分音源 CDN 会根据 UA 拒绝请求，这里用常见浏览器 UA 避免 403
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", DOWNLOAD_USER_AGENT)
                    .header("Accept", "*/*")
                    .build()
                // 拒绝平台加密容器直链（下载回来无法播放，也无法写入标签）
                val urlPath = request.url.encodedPath.lowercase(java.util.Locale.ROOT)
                if (ENCRYPTED_EXTENSIONS.any { urlPath.endsWith(it) }) {
                    throw DownloadInvalidContentException("音源返回加密格式，已拒绝下载")
                }
                val call = httpClient.newCall(request)
                calls[mediaId] = call
                val (contentType, finalUrl) = call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw DownloadHttpException(resp.code)
                    }
                    val body = resp.body
                    val total = body.contentLength()
                    var downloaded = 0L

                    // 先落到应用私有缓存目录，探测真实格式并写完封面/歌词，再写入 MediaStore / SAF
                    stagingDir.mkdirs()
                    val tempFile = File.createTempFile("dl_", ".tmp", stagingDir).also { rawTempFile = it }
                    val source = body.byteStream()
                    val countingStream = object : InputStream() {
                        private var lastEmitAt = 0L

                        private fun emitProgress() {
                            // 限频，避免大量小读把事件队列刷满
                            val now = System.currentTimeMillis()
                            if (now - lastEmitAt < PROGRESS_EMIT_INTERVAL_MS) return
                            lastEmitAt = now
                            _events.tryEmit(DownloadEvent.Progress(mediaId, downloaded, total))
                        }

                        override fun read(): Int {
                            val byte = source.read()
                            if (byte >= 0) {
                                downloaded++
                                emitProgress()
                            }
                            return byte
                        }

                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            val count = source.read(b, off, len)
                            if (count > 0) {
                                downloaded += count
                                emitProgress()
                            }
                            return count
                        }

                        override fun close() {
                            source.close()
                        }
                    }

                    tempFile.outputStream().use { out ->
                        countingStream.use { input -> input.copyTo(out) }
                    }
                    resp.header("Content-Type") to resp.request.url.toString()
                }

                val tempFile = rawTempFile ?: throw IOException("Missing temporary download file")
                if (tempFile.length() < 4L) {
                    throw DownloadInvalidContentException("下载文件为空或过短")
                }
                val header = tempFile.inputStream().use { input ->
                    val buf = ByteArray(16)
                    val read = input.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
                // 严格校验：只接受已知音频魔数，拒绝错误页、加密数据与空文件
                if (!AudioFormatDetector.hasAudioMagic(header, contentType)) {
                    throw DownloadInvalidContentException("下载内容不是有效音频（可能是加密格式或错误页）")
                }
                val realExtension = AudioFormatDetector.detectExtension(
                    headerBytes = header,
                    contentType = contentType,
                    requestUrl = finalUrl,
                    fallbackExtension = fileExtension,
                )
                val preparedFile = File(stagingDir, "${tempFile.nameWithoutExtension}$realExtension")
                    .takeIf { tempFile.renameTo(it) }
                    ?: tempFile
                stagedFile = preparedFile

                val (readyFile, metadataWarning) = prepareDownloadedFile?.let { prepare ->
                    try {
                        prepare(mediaId, preparedFile)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        StagedDownload(preparedFile, DownloadMetadataWarning.PREPARATION)
                    }
                } ?: StagedDownload(preparedFile, null)
                if (readyFile != preparedFile) taggedFile = readyFile
                ensureActive()
                if (taggedFile != null) preparedFile.delete()

                val saved = readyFile.inputStream().use { input ->
                    local.saveFile(
                        mediaId,
                        input,
                        displayName = displayName,
                        fileExtension = realExtension,
                    )
                }
                if (saved != null) {
                    _events.tryEmit(DownloadEvent.Success(mediaId, saved, metadataWarning))
                } else {
                    throw DownloadStorageException()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (e !is DownloadStorageException && e !is SecurityException) reportException(e)
                _events.tryEmit(DownloadEvent.Failure(mediaId, e))
            } finally {
                runCatching { rawTempFile?.delete() }
                runCatching { stagedFile?.delete() }
                runCatching { taggedFile?.delete() }
                calls.remove(mediaId)
                jobs.remove(mediaId)
            }
        }
    }

    fun enqueue(
        mediaId: String,
        data: ByteArray,
        displayName: String? = null,
        fileExtension: String = ".mka",
    ) {
        try {
            local.ensureWritable()
            // if already exists, immediately emit success
            local.requireFilePathIfExists(mediaId)?.let {
                _events.tryEmit(DownloadEvent.Success(mediaId, it))
                return
            }
            val total = data.size.toLong()
            var downloaded = 0L

            // wrap the source to track progress
            val source = data.inputStream()
            val countingStream = object : InputStream() {
                override fun read(): Int {
                    val byte = source.read()
                    if (byte >= 0) {
                        downloaded++
                        _events.tryEmit(DownloadEvent.Progress(mediaId, downloaded, total))
                    }
                    return byte
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val count = source.read(b, off, len)
                    if (count > 0) {
                        downloaded += count
                        _events.tryEmit(DownloadEvent.Progress(mediaId, downloaded, total))
                    }
                    return count
                }

                override fun close() {
                    source.close()
                }
            }

            // save to disk
            val saved = countingStream.use { input ->
                local.saveFile(mediaId, input, displayName = displayName, fileExtension = fileExtension)
            }
            if (saved != null) {
                _events.tryEmit(DownloadEvent.Success(mediaId, saved))
            } else {
                throw DownloadStorageException()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (e: Throwable) {
            _events.tryEmit(DownloadEvent.Failure(mediaId, e))
        }
    }

    fun cancel(mediaId: String) {
        calls.remove(mediaId)?.cancel()
        jobs.remove(mediaId)?.cancel()
    }

    fun cancelAll() {
        (calls.keys + jobs.keys).forEach(::cancel)
    }

    fun getFilePath(mediaId: String): Uri? = local.getFilePathIfExists(mediaId)

    companion object {
        /** 进度事件最小间隔 */
        private const val PROGRESS_EMIT_INTERVAL_MS = 200L

        private const val DOWNLOAD_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        /** 平台加密容器扩展名：即使服务器忽略请求直接返回，也拒绝写入用户目录 */
        private val ENCRYPTED_EXTENSIONS = listOf(
            ".mflac", ".mflac0", ".mgg", ".mgg1", ".mggl", ".mmp4",
            ".qmcflac", ".qmcogg", ".qmc0", ".qmc2", ".qmc3", ".ncm", ".kwm",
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

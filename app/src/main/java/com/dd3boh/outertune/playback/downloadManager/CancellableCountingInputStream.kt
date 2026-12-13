package com.dd3boh.outertune.playback.downloadManager

import java.io.FilterInputStream
import java.io.InputStream

/** 每个复制块都检查任务状态，减少取消后继续读写暂存文件或用户目录的窗口。 */
internal class CancellableCountingInputStream(
    input: InputStream,
    private val task: DownloadTaskState,
    private val contentLength: Long,
    private val onProgress: (bytesRead: Long, contentLength: Long) -> Unit,
) : FilterInputStream(input) {
    private var bytesRead = 0L
    private var lastEmitAt = 0L

    override fun read(): Int {
        task.ensureActive()
        val value = `in`.read()
        task.ensureActive()
        if (value >= 0) {
            bytesRead++
            emitProgress()
        }
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        task.ensureActive()
        val count = `in`.read(buffer, offset, length)
        task.ensureActive()
        if (count > 0) {
            bytesRead += count
            emitProgress()
        }
        return count
    }

    override fun close() = `in`.close()

    private fun emitProgress() {
        val now = System.currentTimeMillis()
        if (now - lastEmitAt < PROGRESS_EMIT_INTERVAL_MS) return
        lastEmitAt = now
        onProgress(bytesRead, contentLength)
    }

    private companion object {
        const val PROGRESS_EMIT_INTERVAL_MS = 200L
    }
}

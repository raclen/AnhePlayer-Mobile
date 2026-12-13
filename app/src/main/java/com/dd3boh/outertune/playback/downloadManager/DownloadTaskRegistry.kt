package com.dd3boh.outertune.playback.downloadManager

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.util.concurrent.ConcurrentHashMap

/** 单次下载实例的取消状态；迟到的 HTTP 错误不能把取消变成失败事件。 */
internal class DownloadTaskState(
    val mediaId: String,
    val requestId: String,
) {
    private val lock = Any()
    @Volatile private var cancelled = false
    @Volatile var job: Job? = null
        private set
    @Volatile var call: DownloadCallHandle? = null
        private set

    internal fun installJob(value: Job) = synchronized(lock) {
        job = value
    }

    internal fun start() {
        val value = synchronized(lock) {
            if (cancelled) null else job
        }
        value?.start()
        if (value == null) job?.cancel()
    }

    internal fun attachCall(value: DownloadCallHandle): Boolean = synchronized(lock) {
        if (cancelled) false else {
            call = value
            true
        }
    }

    internal fun isCancelled(): Boolean = cancelled

    internal fun ensureActive() {
        if (cancelled) throw CancellationException("下载任务已取消")
        job?.ensureActive()
    }

    internal fun cancel() {
        val (jobToCancel, callToCancel) = synchronized(lock) {
            cancelled = true
            job to call
        }
        jobToCancel?.cancel()
        callToCancel?.cancel()
    }
}

/** 避免下载执行层的任务并发管理依赖 Android API，便于 JVM 非 UI 回归测试。 */
internal fun interface DownloadCallHandle {
    fun cancel()
}

internal class DownloadTaskRegistry {
    private val locks = Array(64) { Any() }
    private val tasks = ConcurrentHashMap<String, DownloadTaskState>()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val calls = ConcurrentHashMap<String, DownloadCallHandle>()

    fun install(task: DownloadTaskState, job: Job) {
        val previous = synchronized(lockFor(task.mediaId)) {
            val old = tasks.put(task.mediaId, task)
            old?.job?.let { jobs.remove(task.mediaId, it) }
            old?.call?.let { calls.remove(task.mediaId, it) }
            task.installJob(job)
            jobs[task.mediaId] = job
            job.invokeOnCompletion { finish(task, job) }
            old
        }
        previous?.cancel()
    }

    fun start(task: DownloadTaskState) {
        if (isCurrent(task)) task.start() else task.cancel()
    }

    fun attachCall(task: DownloadTaskState, call: DownloadCallHandle): Boolean =
        synchronized(lockFor(task.mediaId)) {
            if (tasks[task.mediaId] !== task || task.isCancelled() || !task.attachCall(call)) {
                false
            } else {
                calls[task.mediaId] = call
                true
            }
        }

    fun isCurrent(task: DownloadTaskState): Boolean =
        tasks[task.mediaId] === task && !task.isCancelled()

    /** 事件发布与取消/替换串行化，已失效请求不会发布迟到事件。 */
    fun publishIfCurrent(task: DownloadTaskState, publish: () -> Unit): Boolean =
        synchronized(lockFor(task.mediaId)) {
            if (tasks[task.mediaId] !== task || task.isCancelled()) false
            else {
                publish()
                true
            }
        }

    fun cancel(mediaId: String) {
        val task = synchronized(lockFor(mediaId)) {
            val removed = tasks.remove(mediaId)
            removed?.job?.let { jobs.remove(mediaId, it) }
            removed?.call?.let { calls.remove(mediaId, it) }
            removed
        }
        task?.cancel()
    }

    fun cancelAll() = (tasks.keys + jobs.keys + calls.keys).toSet().forEach(::cancel)

    fun finish(task: DownloadTaskState, job: Job) {
        synchronized(lockFor(task.mediaId)) {
            tasks.remove(task.mediaId, task)
            jobs.remove(task.mediaId, job)
            task.call?.let { calls.remove(task.mediaId, it) }
        }
    }

    internal fun isRegistered(task: DownloadTaskState): Boolean =
        tasks[task.mediaId] === task && jobs[task.mediaId] === task.job

    private fun lockFor(mediaId: String): Any = locks[(mediaId.hashCode() and Int.MAX_VALUE) % locks.size]
}

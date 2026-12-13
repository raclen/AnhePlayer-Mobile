package com.dd3boh.outertune.playback

/** 当前队列条目的实际播放进展；仅在播放服务主线程使用。 */
internal class OnlinePlaybackProgress(
    nowMs: Long,
    positionMs: Long,
    private val startupTimeoutMs: Long = STARTUP_TIMEOUT_MS,
) {
    enum class Timeout { STARTUP, STALL }

    var hasPlayed = false
        private set
    var refreshing = false
        private set

    private var refreshed = false
    private var lastProgressAt = nowMs
    private var positionBaseline = positionMs
    private var firstProgressAt: Long? = null
    private var suspendedAt: Long? = null

    fun sample(nowMs: Long, positionMs: Long, isPlaying: Boolean): Timeout? {
        if (suspendedAt != null) return null
        if (!isPlaying) {
            positionBaseline = positionMs
        } else if (positionMs - positionBaseline >= MIN_PROGRESS_MS) {
            hasPlayed = true
            if (firstProgressAt == null) firstProgressAt = nowMs
            refreshing = false
            positionBaseline = positionMs
            lastProgressAt = nowMs
        }
        return timeout(nowMs)
    }

    fun rebase(nowMs: Long, positionMs: Long, explicitSeek: Boolean = false) {
        positionBaseline = positionMs
        if (explicitSeek) lastProgressAt = suspendedAt ?: nowMs
    }

    fun suspendClock(nowMs: Long) {
        if (suspendedAt == null) suspendedAt = nowMs
    }

    fun resumeClock(nowMs: Long, positionMs: Long) {
        val since = suspendedAt ?: return
        lastProgressAt += nowMs - since
        firstProgressAt = firstProgressAt?.plus(nowMs - since)
        suspendedAt = null
        rebase(nowMs, positionMs)
    }

    /** 达到连续稳定播放窗口后才允许下一轮恢复，短播失败不重置平台遍历记录。 */
    fun hasStablePlayback(nowMs: Long): Boolean = hasPlayed && suspendedAt == null &&
        firstProgressAt?.let { nowMs - it >= 30_000L && nowMs - lastProgressAt <= 1_000L } == true

    /** 每次播放意图至多刷新一次，播放器报 READY 或重新缓冲不会重置计时。 */
    fun tryRefresh(nowMs: Long, positionMs: Long): Boolean {
        if (refreshed || timeout(nowMs) != null) return false
        refreshed = true
        refreshing = true
        rebase(nowMs, positionMs)
        return true
    }

    private fun timeout(nowMs: Long): Timeout? {
        val timeWithoutProgress = (suspendedAt ?: nowMs) - lastProgressAt
        return if (hasPlayed) Timeout.STALL.takeIf { timeWithoutProgress >= STALL_TIMEOUT_MS }
        else Timeout.STARTUP.takeIf { timeWithoutProgress >= startupTimeoutMs }
    }

    companion object {
        const val STARTUP_TIMEOUT_MS = 18_000L
        const val STALL_TIMEOUT_MS = 25_000L
        private const val MIN_PROGRESS_MS = 250L
    }
}

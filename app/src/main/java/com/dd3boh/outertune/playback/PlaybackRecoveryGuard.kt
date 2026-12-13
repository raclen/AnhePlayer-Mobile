package com.dd3boh.outertune.playback

/** 主线程上的恢复所有权；暂停后即使回到同一个条目，旧结果也不能重新生效。 */
internal class PlaybackRecoveryGuard<T>(private val budgetMs: Long = 30_000L) {
    class Token<T> internal constructor(val target: T, val deadlineMs: Long)

    private var active: Token<T>? = null

    fun begin(target: T, nowMs: Long): Token<T> =
        Token(target, nowMs + budgetMs).also { active = it }

    fun owns(token: Token<T>, target: T?, playWhenReady: Boolean, radioSelected: Boolean): Boolean =
        active === token && token.target == target && playWhenReady && !radioSelected

    fun canApply(token: Token<T>, target: T?, playWhenReady: Boolean, radioSelected: Boolean, nowMs: Long): Boolean =
        owns(token, target, playWhenReady, radioSelected) && nowMs < token.deadlineMs

    fun invalidate() { active = null }
}

/** 替代平台的音频仅在线缓冲，不能与原曲的磁盘缓存混合。 */
internal object EphemeralOnlinePlayback

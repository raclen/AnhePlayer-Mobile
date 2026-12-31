package com.dd3boh.outertune.playback

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan

/** 隔离被判定不完整的在线播放缓存键，并异步清理其残留分片。 */
internal class RejectedPlaybackCache(
    private val cache: Cache,
    private val scheduleEviction: (() -> Unit) -> Unit,
) {
    private val lock = Any()
    private val rejectedKeys = HashSet<String>()
    private val pendingEvictions = HashSet<String>()
    private var evictionScheduled = false
    private var released = false

    private val listener = object : Cache.Listener {
        override fun onSpanAdded(cache: Cache, span: CacheSpan) {
            scheduleEvictionIfRejected(span.key)
        }

        override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
            // 移除事件不解除隔离，防止同一键的迟到提交重新落盘。
        }

        override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
            scheduleEvictionIfRejected(oldSpan.key)
            scheduleEvictionIfRejected(newSpan.key)
        }
    }

    fun reject(key: String) {
        val action = synchronized(lock) {
            if (released) {
                null
            } else {
                val shouldRegister = rejectedKeys.add(key)
                val shouldSchedule = requestEvictionLocked(key)
                shouldRegister to shouldSchedule
            }
        } ?: return

        if (action.first) {
            try {
                cache.addListener(key, listener)
            } catch (ignored: Exception) {
            }
            val shouldDetach = synchronized(lock) { released }
            if (shouldDetach) {
                try {
                    cache.removeListener(key, listener)
                } catch (ignored: Exception) {
                }
            }
        }
        if (action.second) dispatchEviction()
    }

    fun contains(key: String): Boolean = synchronized(lock) { key in rejectedKeys }

    fun release() {
        val keys = synchronized(lock) {
            if (released) {
                emptyList<String>()
            } else {
                released = true
                rejectedKeys.toList()
            }
        }
        for (key in keys) {
            try {
                cache.removeListener(key, listener)
            } catch (ignored: Exception) {
            }
        }
    }

    private fun scheduleEvictionIfRejected(key: String) {
        val shouldSchedule = synchronized(lock) {
            if (key in rejectedKeys) {
                requestEvictionLocked(key)
            } else {
                false
            }
        }
        if (shouldSchedule) dispatchEviction()
    }

    private fun requestEvictionLocked(key: String): Boolean {
        pendingEvictions.add(key)
        if (evictionScheduled) return false
        evictionScheduled = true
        return true
    }

    private fun dispatchEviction() {
        try {
            scheduleEviction(::drainPendingEvictions)
        } catch (ignored: Exception) {
            synchronized(lock) { evictionScheduled = false }
        }
    }

    private fun drainPendingEvictions() {
        val keys = synchronized(lock) {
            val snapshot = pendingEvictions.toList()
            pendingEvictions.clear()
            evictionScheduled = false
            snapshot
        }
        for (key in keys) {
            try {
                cache.removeResource(key)
            } catch (ignored: Exception) {
                // 保留隔离标记，后续回调仍可再次调度清理。
            }
        }
    }
}

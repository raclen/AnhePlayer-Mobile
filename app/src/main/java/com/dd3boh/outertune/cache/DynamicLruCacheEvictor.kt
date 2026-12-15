package com.dd3boh.outertune.cache

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.util.TreeSet

/**
 * 支持运行期动态调整容量上限的 LRU 缓存淘汰器，超出时自动按最近最少使用顺序清理旧片段。
 */
@OptIn(UnstableApi::class)
internal class DynamicLruCacheEvictor(
    private val budgetProvider: () -> Long,
    private val onCacheChanged: (() -> Unit)? = null,
) : CacheEvictor {

    private val lock = Any()
    private val leastRecentlyUsed = TreeSet(::compareSpans)
    private var currentSize: Long = 0L

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) {
            evictCache(cache, requiredSpace = length, limitBytes = budgetProvider())
        }
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        synchronized(lock) {
            if (leastRecentlyUsed.add(span)) {
                currentSize += span.length
            }
        }
        evictCache(cache, requiredSpace = 0L, limitBytes = budgetProvider())
        onCacheChanged?.invoke()
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        synchronized(lock) {
            if (leastRecentlyUsed.remove(span)) {
                currentSize = (currentSize - span.length).coerceAtLeast(0L)
            }
        }
        onCacheChanged?.invoke()
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        synchronized(lock) {
            if (leastRecentlyUsed.remove(oldSpan)) {
                currentSize = (currentSize - oldSpan.length).coerceAtLeast(0L)
            }
            if (leastRecentlyUsed.add(newSpan)) {
                currentSize += newSpan.length
            }
        }
        evictCache(cache, requiredSpace = 0L, limitBytes = budgetProvider())
    }

    /** 将歌曲缓存主动缩减到指定字节上限；调用 cache.removeSpan 前不持有内部锁以避免死锁。 */
    fun trimTo(cache: Cache, targetBytes: Long) {
        evictCache(cache, requiredSpace = 0L, limitBytes = targetBytes)
    }

    fun trackedSize(): Long = synchronized(lock) { currentSize }

    private fun evictCache(cache: Cache, requiredSpace: Long, limitBytes: Long) {
        if (limitBytes == Long.MAX_VALUE || limitBytes < 0L) return

        var previousSpan: CacheSpan? = null
        while (true) {
            val candidate = synchronized(lock) {
                if (currentSize + requiredSpace <= limitBytes || leastRecentlyUsed.isEmpty()) {
                    null
                } else {
                    leastRecentlyUsed.first()
                }
            } ?: break

            // 保护性防循环：若同一片段连续两次都未能被移除，终止本轮避免死循环。
            if (candidate === previousSpan) break
            previousSpan = candidate

            cache.removeSpan(candidate)
        }
    }

    private companion object {
        fun compareSpans(lhs: CacheSpan, rhs: CacheSpan): Int {
            val timestampDelta = lhs.lastTouchTimestamp - rhs.lastTouchTimestamp
            if (timestampDelta == 0L) {
                return lhs.compareTo(rhs)
            }
            return if (timestampDelta < 0L) -1 else 1
        }
    }
}

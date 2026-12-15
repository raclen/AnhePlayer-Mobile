package com.dd3boh.outertune.cache

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.DefaultContentMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.NavigableSet
import java.util.TreeSet

@OptIn(UnstableApi::class)
class DynamicLruCacheEvictorTest {

    @Test
    fun `新增缓存超出动态上限时按最久未使用顺序自动淘汰`() {
        var budget = 250L
        val evictor = DynamicLruCacheEvictor(budgetProvider = { budget })
        val cache = FakeCache(evictor)

        cache.addSpan(span("song1", length = 100L, touchTime = 10L))
        cache.addSpan(span("song2", length = 100L, touchTime = 20L))
        assertEquals(200L, evictor.trackedSize())

        // 写入 100 字节导致总大小 300 > 250，应先淘汰 touchTime 最小的 song1。
        cache.addSpan(span("song3", length = 100L, touchTime = 30L))
        assertEquals(200L, evictor.trackedSize())
        assertFalse(cache.hasKey("song1"))
        assertTrue(cache.hasKey("song2"))
        assertTrue(cache.hasKey("song3"))
    }

    @Test
    fun `运行时调小上限后调用 trimTo 会立即清理多余缓存`() {
        var budget = 500L
        val evictor = DynamicLruCacheEvictor(budgetProvider = { budget })
        val cache = FakeCache(evictor)

        cache.addSpan(span("old", length = 150L, touchTime = 1L))
        cache.addSpan(span("mid", length = 150L, touchTime = 2L))
        cache.addSpan(span("new", length = 150L, touchTime = 3L))
        assertEquals(450L, evictor.trackedSize())

        budget = 200L
        evictor.trimTo(cache, budget)

        assertEquals(150L, evictor.trackedSize())
        assertFalse(cache.hasKey("old"))
        assertFalse(cache.hasKey("mid"))
        assertTrue(cache.hasKey("new"))
    }

    @Test
    fun `无限制配额不会触发淘汰且关闭配额会清空缓存`() {
        var budget = Long.MAX_VALUE
        val evictor = DynamicLruCacheEvictor(budgetProvider = { budget })
        val cache = FakeCache(evictor)

        cache.addSpan(span("a", length = 300L, touchTime = 1L))
        cache.addSpan(span("b", length = 300L, touchTime = 2L))
        assertEquals(600L, evictor.trackedSize())

        budget = 0L
        evictor.trimTo(cache, 0L)
        assertEquals(0L, evictor.trackedSize())
        assertFalse(cache.hasKey("a"))
        assertFalse(cache.hasKey("b"))
    }

    private fun span(key: String, length: Long, touchTime: Long): CacheSpan =
        CacheSpan(key, 0L, length, touchTime, File("${key}_0_$touchTime.v3.exo"))

    private class FakeCache(private val evictor: DynamicLruCacheEvictor) : Cache {
        private val spansByKey = linkedMapOf<String, TreeSet<CacheSpan>>()
        private var totalBytes = 0L

        fun addSpan(span: CacheSpan) {
            spansByKey.getOrPut(span.key) { TreeSet() }.add(span)
            totalBytes += span.length
            evictor.onSpanAdded(this, span)
        }

        fun hasKey(key: String): Boolean = spansByKey[key]?.isNotEmpty() == true

        override fun removeSpan(span: CacheSpan) {
            val set = spansByKey[span.key] ?: return
            if (set.remove(span)) {
                totalBytes -= span.length
                if (set.isEmpty()) spansByKey.remove(span.key)
                evictor.onSpanRemoved(this, span)
            }
        }

        override fun getUid(): Long = 1L
        override fun release() = Unit
        override fun addListener(key: String, listener: Cache.Listener): NavigableSet<CacheSpan> = TreeSet()
        override fun removeListener(key: String, listener: Cache.Listener) = Unit
        override fun getCachedSpans(key: String): NavigableSet<CacheSpan> = TreeSet(spansByKey[key].orEmpty())
        override fun getKeys(): Set<String> = spansByKey.keys.toSet()
        override fun getCacheSpace(): Long = totalBytes
        override fun startReadWrite(key: String, position: Long, length: Long): CacheSpan = error("unused")
        override fun startReadWriteNonBlocking(key: String, position: Long, length: Long): CacheSpan? = null
        override fun startFile(key: String, position: Long, length: Long): File = error("unused")
        override fun commitFile(file: File, length: Long) = Unit
        override fun releaseHoleSpan(holeSpan: CacheSpan) = Unit
        override fun removeResource(key: String) {
            spansByKey[key]?.toList()?.forEach(::removeSpan)
        }
        override fun isCached(key: String, position: Long, length: Long): Boolean = false
        override fun getCachedLength(key: String, position: Long, length: Long): Long = 0L
        override fun getCachedBytes(key: String, position: Long, length: Long): Long = 0L
        override fun applyContentMetadataMutations(key: String, mutations: ContentMetadataMutations) = Unit
        override fun getContentMetadata(key: String): ContentMetadata = DefaultContentMetadata.EMPTY
    }
}

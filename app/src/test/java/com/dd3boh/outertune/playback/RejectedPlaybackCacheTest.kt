package com.dd3boh.outertune.playback

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.ArrayDeque
import java.util.TreeSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RejectedPlaybackCacheTest {
    @Test
    fun rejectIsolatesOnlyTargetKeyAndEvictsAsynchronously() {
        val cache = FakeCache()
        val queue = FakeEvictionQueue()
        val rejected = RejectedPlaybackCache(cache.proxy, queue)

        rejected.reject("bad")

        assertTrue(rejected.contains("bad"))
        assertFalse(rejected.contains("good"))
        assertEquals(1, cache.listenerCount("bad"))
        assertEquals(0, cache.listenerCount("good"))
        assertTrue(cache.removeCalls.isEmpty())
        assertEquals(1, queue.size)

        queue.runNext()

        assertEquals(listOf("bad"), cache.removeCalls)
        assertTrue(rejected.contains("bad"))
        assertEquals(0, queue.size)
    }

    @Test
    fun lateSpanAddedSchedulesCleanupWithoutRemovingInsideCallback() {
        val cache = FakeCache()
        val queue = FakeEvictionQueue()
        val rejected = RejectedPlaybackCache(cache.proxy, queue)
        rejected.reject("bad")
        queue.runAll()
        cache.removeCalls.clear()

        cache.emitSpanAdded("bad")

        assertTrue(cache.removeCalls.isEmpty())
        assertEquals(1, queue.size)

        queue.runNext()

        assertEquals(listOf("bad"), cache.removeCalls)
        assertTrue(rejected.contains("bad"))
    }

    @Test
    fun lateSpanTouchedSchedulesCleanupWithoutRemovingInsideCallback() {
        val cache = FakeCache()
        val queue = FakeEvictionQueue()
        val rejected = RejectedPlaybackCache(cache.proxy, queue)
        rejected.reject("bad")
        queue.runAll()
        cache.removeCalls.clear()

        cache.emitSpanTouched("bad")

        assertTrue(cache.removeCalls.isEmpty())
        assertEquals(1, queue.size)

        queue.runNext()

        assertEquals(listOf("bad"), cache.removeCalls)
        assertTrue(rejected.contains("bad"))
    }

    @Test
    fun duplicateRejectCoalescesListenerAndEviction() {
        val cache = FakeCache()
        val queue = FakeEvictionQueue()
        val rejected = RejectedPlaybackCache(cache.proxy, queue)

        rejected.reject("bad")
        rejected.reject("bad")
        rejected.reject("bad")

        assertEquals(1, cache.addListenerCalls)
        assertEquals(1, cache.listenerCount("bad"))
        assertEquals(1, queue.size)

        queue.runNext()

        assertEquals(listOf("bad"), cache.removeCalls)
    }

    @Test
    fun multipleRejectedKeysShareScheduledEviction() {
        val cache = FakeCache()
        val queue = FakeEvictionQueue()
        val rejected = RejectedPlaybackCache(cache.proxy, queue)

        rejected.reject("bad-1")
        rejected.reject("bad-2")

        assertEquals(1, queue.size)
        assertTrue(rejected.contains("bad-1"))
        assertTrue(rejected.contains("bad-2"))
        assertEquals(1, cache.listenerCount("bad-1"))
        assertEquals(1, cache.listenerCount("bad-2"))

        queue.runNext()

        assertEquals(2, cache.removeCalls.size)
        assertEquals(setOf("bad-1", "bad-2"), cache.removeCalls.toSet())
    }

    @Test
    fun releaseRemovesOnlyOwnedListenersAndLeavesOtherKeysAlone() {
        val cache = FakeCache()
        val queue = FakeEvictionQueue()
        val rejected = RejectedPlaybackCache(cache.proxy, queue)
        val otherListener = NoOpCacheListener
        cache.proxy.addListener("other", otherListener)
        rejected.reject("bad-1")
        rejected.reject("bad-2")

        rejected.release()
        rejected.release()

        assertEquals(0, cache.listenerCount("bad-1"))
        assertEquals(0, cache.listenerCount("bad-2"))
        assertEquals(1, cache.listenerCount("other"))
        assertTrue(cache.listeners["other"]?.contains(otherListener) == true)
        assertEquals(0, cache.cacheReleaseCalls)
        assertTrue(cache.removeCalls.isEmpty())

        queue.runAll()

        assertEquals(setOf("bad-1", "bad-2"), cache.removeCalls.toSet())
        assertFalse(cache.removeCalls.contains("other"))
    }

    @Test
    fun removalFailureKeepsKeyIsolated() {
        val cache = FakeCache()
        cache.failingRemoveKeys.add("bad")
        val queue = FakeEvictionQueue()
        val rejected = RejectedPlaybackCache(cache.proxy, queue)

        rejected.reject("bad")
        queue.runNext()

        assertTrue(rejected.contains("bad"))
        assertEquals(listOf("bad"), cache.removeCalls)

        cache.emitSpanAdded("bad")
        assertEquals(1, queue.size)
        queue.runNext()

        assertTrue(rejected.contains("bad"))
        assertEquals(listOf("bad", "bad"), cache.removeCalls)
    }

    @Test
    fun listenerRegistrationFailureStillIsolatesAndSchedulesEviction() {
        val cache = FakeCache()
        cache.failingAddKeys.add("bad")
        val queue = FakeEvictionQueue()
        val rejected = RejectedPlaybackCache(cache.proxy, queue)

        rejected.reject("bad")

        assertTrue(rejected.contains("bad"))
        assertEquals(1, queue.size)
        queue.runNext()
        assertEquals(listOf("bad"), cache.removeCalls)
    }

    @Test
    fun scheduleFailureKeepsIsolationAndAllowsRetry() {
        val cache = FakeCache()
        val queue = FakeEvictionQueue()
        var failSchedule = true
        val rejected = RejectedPlaybackCache(cache.proxy) { task ->
            if (failSchedule) {
                failSchedule = false
                throw IllegalStateException("schedule failed")
            }
            queue(task)
        }

        rejected.reject("bad")

        assertTrue(rejected.contains("bad"))
        assertTrue(cache.removeCalls.isEmpty())
        assertEquals(0, queue.size)

        cache.emitSpanAdded("bad")
        assertEquals(1, queue.size)
        queue.runNext()
        assertEquals(listOf("bad"), cache.removeCalls)
    }

    private object NoOpCacheListener : Cache.Listener {
        override fun onSpanAdded(cache: Cache, span: CacheSpan) = Unit
        override fun onSpanRemoved(cache: Cache, span: CacheSpan) = Unit
        override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) = Unit
    }

    private class FakeEvictionQueue : (() -> Unit) -> Unit {
        private val tasks = ArrayDeque<() -> Unit>()

        val size: Int get() = tasks.size

        override fun invoke(task: () -> Unit) {
            tasks.addLast(task)
        }

        fun runNext() {
            tasks.removeFirst().invoke()
        }

        fun runAll() {
            while (tasks.isNotEmpty()) runNext()
        }
    }

    private class FakeCache : InvocationHandler {
        val listeners = linkedMapOf<String, MutableList<Cache.Listener>>()
        val removeCalls = mutableListOf<String>()
        val failingAddKeys = mutableSetOf<String>()
        val failingRemoveKeys = mutableSetOf<String>()
        var addListenerCalls = 0
        var cacheReleaseCalls = 0

        val proxy: Cache = Proxy.newProxyInstance(
            Cache::class.java.classLoader,
            arrayOf(Cache::class.java),
            this,
        ) as Cache

        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
            if (method.name == "equals") return proxy === args?.getOrNull(0)
            if (method.name == "hashCode") return System.identityHashCode(proxy)
            if (method.name == "toString") return "FakeCache"

            val arguments = args ?: emptyArray<Any?>()
            return when (method.name) {
                "addListener" -> {
                    addListenerCalls++
                    val key = arguments[0] as String
                    val listener = arguments[1] as Cache.Listener
                    if (key in failingAddKeys) throw IllegalStateException("add failed")
                    listeners.getOrPut(key) { mutableListOf() }.add(listener)
                    TreeSet<CacheSpan>()
                }
                "removeListener" -> {
                    val key = arguments[0] as String
                    val listener = arguments[1] as Cache.Listener
                    val keyListeners = listeners[key]
                    keyListeners?.remove(listener)
                    if (keyListeners?.isEmpty() == true) listeners.remove(key)
                    null
                }
                "removeResource" -> {
                    val key = arguments[0] as String
                    removeCalls.add(key)
                    if (key in failingRemoveKeys) throw IllegalStateException("remove failed")
                    true
                }
                "release" -> {
                    cacheReleaseCalls++
                    null
                }
                else -> defaultValue(method.returnType)
            }
        }

        fun listenerCount(key: String): Int = listeners[key]?.size ?: 0

        fun emitSpanAdded(key: String, span: CacheSpan = CacheSpan(key, 0L, 1L)) {
            listeners[key]?.toList()?.forEach { it.onSpanAdded(proxy, span) }
        }

        fun emitSpanTouched(
            key: String,
            oldSpan: CacheSpan = CacheSpan(key, 0L, 1L),
            newSpan: CacheSpan = CacheSpan(key, 1L, 1L),
        ) {
            listeners[key]?.toList()?.forEach { it.onSpanTouched(proxy, oldSpan, newSpan) }
        }

        private fun defaultValue(type: Class<*>): Any? = when (type) {
            Boolean::class.javaPrimitiveType -> false
            Byte::class.javaPrimitiveType -> 0.toByte()
            Short::class.javaPrimitiveType -> 0.toShort()
            Int::class.javaPrimitiveType -> 0
            Long::class.javaPrimitiveType -> 0L
            Float::class.javaPrimitiveType -> 0f
            Double::class.javaPrimitiveType -> 0.0
            Char::class.javaPrimitiveType -> '\u0000'
            else -> null
        }
    }
}

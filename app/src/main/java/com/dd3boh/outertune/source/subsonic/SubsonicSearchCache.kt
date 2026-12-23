package com.dd3boh.outertune.source.subsonic

/**
 * 进程内有界短时 LRU 缓存，使用单调时钟避免系统校时影响有效期。
 *
 * 所有读写在内部同步，网络请求必须在锁外执行以保持调用方独立取消。
 */
internal class SubsonicTimedCache<K, V>(
    private val capacity: Int,
    private val ttlMs: Long,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private data class Entry<V>(val value: V, val createdAt: Long)

    private val entries = LinkedHashMap<K, Entry<V>>(capacity.coerceAtLeast(1), 0.75f, true)

    fun get(key: K): V? = synchronized(entries) {
        val now = nowMillis()
        purgeExpiredLocked(now)
        entries[key]?.value
    }

    fun put(key: K, value: V) = synchronized(entries) {
        val now = nowMillis()
        purgeExpiredLocked(now)
        entries[key] = Entry(value, now)
        trimLocked()
    }

    fun putIfAbsent(key: K, value: V) = synchronized(entries) {
        val now = nowMillis()
        purgeExpiredLocked(now)
        if (key !in entries) {
            entries[key] = Entry(value, now)
            trimLocked()
        }
    }

    fun remove(key: K) = synchronized(entries) {
        entries.remove(key)
        Unit
    }

    fun removeWhere(predicate: (K) -> Boolean) = synchronized(entries) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            if (predicate(iterator.next().key)) {
                iterator.remove()
            }
        }
    }

    fun clear() = synchronized(entries) {
        entries.clear()
    }

    private fun purgeExpiredLocked(now: Long) {
        entries.entries.removeAll { now - it.value.createdAt !in 0 until ttlMs }
    }

    private fun trimLocked() {
        while (entries.size > capacity) {
            val eldest = entries.keys.firstOrNull() ?: break
            entries.remove(eldest)
        }
    }
}

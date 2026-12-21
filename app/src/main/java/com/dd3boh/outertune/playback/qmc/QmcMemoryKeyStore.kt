package com.dd3boh.outertune.playback.qmc

/**
 * 进程内存态 QMC 解密密钥注册表。
 *
 * 安全约束：
 * - 密钥及派生后的 cipher 仅保存在本机进程内存中，绝不写入数据库、DataStore、文件、备份或日志；
 * - 内部采用有界 LRU + TTL 自动淘汰，且不保留原始 ekey 字符串，只持有派生后的只读 [QmcStreamCipher]。
 */
class QmcMemoryKeyStore(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class Entry(
        val cipher: QmcStreamCipher,
        var expiresAtMs: Long,
    )

    private val entries = object : LinkedHashMap<String, Entry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > maxEntries
    }

    /**
     * 派生并登记指定播放地址对应的内存解密器。
     * 若 ekey 非法，立即抛出 [QmcKeyException] 且不污染内存表。
     */
    fun register(url: String, ekey: String): QmcStreamCipher {
        val normalizedUrl = url.trim()
        if (normalizedUrl.isEmpty()) throw QmcKeyException("QMC 注册地址为空")
        val cipher = QmcCipherFactory.fromEkey(ekey)
        val now = clockMs()
        synchronized(entries) {
            pruneExpiredLocked(now)
            entries[normalizedUrl] = Entry(cipher = cipher, expiresAtMs = now + ttlMs)
        }
        return cipher
    }

    /**
     * 查找指定 URL 当前有效的内存解密器，过期项会自动移除并返回 null。
     */
    fun findCipher(url: String): QmcStreamCipher? {
        val normalizedUrl = url.trim()
        if (normalizedUrl.isEmpty()) return null
        val now = clockMs()
        synchronized(entries) {
            val entry = entries[normalizedUrl] ?: return null
            if (entry.expiresAtMs <= now) {
                entries.remove(normalizedUrl)
                return null
            }
            return entry.cipher
        }
    }

    /**
     * 刷新已存在内存密钥的 TTL（例如复用 songUrlCache 时避免中途过期）。
     * 返回 true 表示密钥存在且仍有效。
     */
    fun touch(url: String): Boolean {
        val normalizedUrl = url.trim()
        if (normalizedUrl.isEmpty()) return false
        val now = clockMs()
        synchronized(entries) {
            val entry = entries[normalizedUrl] ?: return false
            if (entry.expiresAtMs <= now) {
                entries.remove(normalizedUrl)
                return false
            }
            entry.expiresAtMs = now + ttlMs
            return true
        }
    }

    fun remove(url: String) {
        val normalizedUrl = url.trim()
        if (normalizedUrl.isEmpty()) return
        synchronized(entries) {
            entries.remove(normalizedUrl)
        }
    }

    fun clear() {
        synchronized(entries) {
            entries.clear()
        }
    }

    internal fun size(): Int {
        val now = clockMs()
        synchronized(entries) {
            pruneExpiredLocked(now)
            return entries.size
        }
    }

    private fun pruneExpiredLocked(now: Long) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value.expiresAtMs <= now) {
                iterator.remove()
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 128
        // 有效期高于 MusicService.songUrlCache（30 分钟），避免单曲续播或 Seek 时密钥先于 URL 过期。
        const val DEFAULT_TTL_MS = 60L * 60L * 1000L

        /** 全局单进程内存密钥表 */
        val default: QmcMemoryKeyStore = QmcMemoryKeyStore()
    }
}

package com.dd3boh.outertune.playback

/**
 * 跟踪单次播放窗口的最近播放入库状态，避免同一播放会话重复插入，并在统计结束时回写播放时长。
 * 仅在播放服务主线程访问会话集合；会话内 [eventId] 与 [playCountIncremented] 由串行历史写入协程读写。
 */
internal class PlaybackHistoryTracker<K : Any>(
    private val maxTrackedSessions: Int = 16,
) {
    data class Session<K : Any>(
        val key: K,
        val songId: String,
        var recordStartedDispatched: Boolean = false,
        @Volatile var eventId: Long? = null,
        @Volatile var playCountIncremented: Boolean = false,
    )

    private var activeSession: Session<K>? = null
    private val sessionsByKey = LinkedHashMap<K, ArrayDeque<Session<K>>>()
    private var totalSessions = 0

    /** 切换或重播媒体条目时重置当前活跃会话，同时保留待统计回写的历史会话。 */
    fun onTransition(currentKey: K?, resetCurrentSession: Boolean) {
        if (resetCurrentSession || activeSession?.key != currentKey) {
            activeSession = null
        }
    }

    /** 为当前播放窗口申请一次入库会话；同一窗口暂停后恢复不会重复创建。 */
    fun claimStartRecord(key: K, songId: String): Session<K>? {
        val existing = activeSession
        if (existing != null && existing.key == key && existing.songId == songId) {
            return if (existing.recordStartedDispatched) null else existing.also {
                it.recordStartedDispatched = true
            }
        }
        val created = Session(
            key = key,
            songId = songId,
            recordStartedDispatched = true,
        )
        activeSession = created
        enqueue(created)
        return created
    }

    /** 取出与本次统计对应的最早未消费会话，用于回写播放时长与播放次数。 */
    fun consumeForStats(key: K, songId: String): Session<K>? {
        val queue = sessionsByKey[key] ?: return null
        val iterator = queue.iterator()
        while (iterator.hasNext()) {
            val session = iterator.next()
            if (session.songId == songId) {
                iterator.remove()
                totalSessions--
                if (queue.isEmpty()) sessionsByKey.remove(key)
                if (activeSession === session) activeSession = null
                return session
            }
        }
        return null
    }

    fun clear() {
        activeSession = null
        sessionsByKey.clear()
        totalSessions = 0
    }

    private fun enqueue(session: Session<K>) {
        sessionsByKey.getOrPut(session.key) { ArrayDeque() }.addLast(session)
        totalSessions++
        while (totalSessions > maxTrackedSessions) {
            val oldestEntry = sessionsByKey.entries.firstOrNull() ?: break
            val oldestQueue = oldestEntry.value
            val removed = oldestQueue.removeFirstOrNull()
            if (removed != null) totalSessions--
            if (oldestQueue.isEmpty()) sessionsByKey.remove(oldestEntry.key)
            if (activeSession === removed) activeSession = null
        }
    }
}

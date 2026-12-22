/*
 * Copyright (C) 2025 O⁠ute⁠rTu⁠ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.playback

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.util.fastForEachIndexed
import androidx.media3.common.C
import androidx.media3.common.Player
import com.dd3boh.outertune.constants.PersistentQueueKey
import com.dd3boh.outertune.constants.QUEUE_DEBUG
import com.dd3boh.outertune.db.entities.QueueEntity
import com.dd3boh.outertune.extensions.currentMetadata
import com.dd3boh.outertune.extensions.move
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.PriorityQueue
import kotlin.math.max
import kotlin.math.min


/**
 * Multiple queues manager. Methods will not automatically (re)load queues into the player unless
 * otherwise explicitly stated.
 */
class QueueBoard(
    private val player: MusicService,
    queues: List<MultiQueueObject> = emptyList(),
    private var maxQueues: Int
) {
    // 恢复完成后才发布新面板；并发恢复不能向同一份列表重复追加队列。
    val masterQueues = mutableStateListOf<MultiQueueObject>()
    private val TAG = QueueBoard::class.simpleName.toString()

    // QueueBoard 可能在 IO/offload 线程构造并修改，直接写全局 Compose 快照会让主线程组合读到
    // 失效记录并抛出 IllegalStateException；所有快照状态写入统一串行放进可变快照事务。
    private val snapshotWriteLock = Any()

    private inline fun <T> mutateSnapshotState(block: () -> T): T =
        synchronized(snapshotWriteLock) {
            Snapshot.withMutableSnapshot(block = block)
        }

    private var masterIndex: Int // current queue index
    var detachedHead = false
    var queueRevision: Long = 0L
        private set
    var removalRevision by mutableLongStateOf(0L)
        private set
    private var lastLoadedQueue: MultiQueueObject? = null

    init {
        if (maxQueues < 0) {
            maxQueues = 1
        }
        if (!queues.isEmpty()) {
            mutateSnapshotState {
                masterQueues.addAll(queues.subList((queues.size - maxQueues).coerceAtLeast(0), queues.size))
            }
        }
        masterIndex = masterQueues.size - 1
    }

    /**
     * ========================
     * Data structure management
     * ========================
     */


    /**
     * Regenerate indexes of queues to reflect their position
     */
    private fun regenerateIndexes() {
        masterQueues.fastForEachIndexed { index, q -> q.index = index }
    }

    /**
     * Push this queue to top of the master queue list, and track set this as current queue
     *
     * @param item
     */
    private fun bubbleUp(item: MultiQueueObject) = bubbleUp(masterQueues.indexOf(item))

    /**
     * Push this queue at index to top of the master queue list, and track set this as current queue.
     *
     * @param index
     */
    private fun bubbleUp(index: Int) {
        if (index < 0 || index >= masterQueues.size) {
            Log.w(TAG, "Bubble up index out of bounds")
            return
        }

        mutateSnapshotState {
            val item = masterQueues[index]
            masterQueues.remove(item)
            masterQueues.add(item)
        }
        masterIndex = masterQueues.size - 1

        regenerateIndexes()
        saveAllQueues(masterQueues)
    }

    /**
     * Add a new queue to the QueueBoard, or add to a queue if it exists.
     *
     * Depending on the circumstances, there can be varying behaviour.
     * 1. Queue does not exist: Queue is added as a new queue.
     * 2. Queue exists, and the contents are a perfect match (by songID): Current position (queuePos)
     *      index is updated. Queue itself is not modified.
     * 3. Queue exists, contents are different:
     *      delta is true: Extra items are added to the old queue. Current position is updated.
     *      delta is false: Items are added to the end of the queue, see 4.
     * 4. Items are purely added into the queue: Current position is NOT updated.
     *      When delta is false, this is "add mode". A new "+" suffix queue is spawned if it doesn't
     *      exist, and items are added to the end of the queue. We want queues with titles to represent
     *      the source (title), while the "+" suffix denotes a custom user queue where "anything goes".
     *
     * or add songs to queue it exists (and forceInsert is not true).
     *
     * @param title Title (id) of the queue
     * @param mediaList List of items to add
     * @param player Player object
     * @param forceInsert When mediaList contains one item, force an insert instead of jumping to an
     *      item if it exists
     * @param replace Replace all items in the queue. This overrides forceInsert, delta
     * @param delta Takes not effect if forceInsert is false. Setting this to true will add only new
     *      songs, false will add all songs
     * @param continuationEndpoint An endpoint and continuation separated with \n if this is a queue that supports
     *      continuation, else null
     * @param startIndex Index/position of the selected entry in the incoming list
     * @param saveToDb False if the caller will persist the entries after applying the playback order.
     *
     * @return Boolean whether a full reload of player items should be done. In some cases it may be possible to enqueue
     *      without interrupting playback. Currently this is only supported when adding to extension queues
     */
    fun addQueue(
        title: String,
        mediaList: List<MediaMetadata>,
        forceInsert: Boolean = false,
        replace: Boolean = false,
        delta: Boolean = true,
        continuationEndpoint: String? = null,
        startIndex: Int = 0,
        saveToDb: Boolean = true,
    ): MultiQueueObject? {
        if (QUEUE_DEBUG)
            Log.d(
                TAG,
                "Adding to queue \"$title\". medialist size = ${mediaList.size}. forceInsert/replace/delta/startIndex = $forceInsert/$replace/$delta/$startIndex"
            )

        if (mediaList.isEmpty()) {
            return null
        }
        val selected = startIndex.coerceIn(mediaList.indices)

        val match = masterQueues.firstOrNull { it.title == title } // look for matching queue. Title is uid
        if (match != null) { // found an existing queue
            // Titles ending in "+​" (u200B) signify a extension queue
            val anyExts = masterQueues.firstOrNull { it.title == match.title + " +\u200B" }
            if (replace) { // force replace
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: Replacing all queue items")

                match.replaceAll(mediaList.mapIndexed { index, song -> song.copy(shuffleIndex = index) })
                match.queuePos = selected
                match.shuffled = false

                match.playlistId = continuationEndpoint
                queueRevision++

                if (saveToDb) saveQueueSongs(match)
                return match
            }

            val newEntries = if (!forceInsert || delta) match.queue.findNewQueueEntries(mediaList) else emptyList()
            if (!forceInsert && match.getSize() == mediaList.size && newEntries.isEmpty()) {
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: jump only")
                // find the song in existing queue song, track the index to jump to
                match.queuePos = match.queue.findSelectedQueuePosition(mediaList, selected)

                match.playlistId = continuationEndpoint

                if (saveToDb) saveQueue(match)
                return match
            } else if (delta) {
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: delta additive")

                val previousSize = match.getSize()
                match.queue.addAll(newEntries.mapIndexed { index, song -> song.copy(shuffleIndex = previousSize + index) })
                match.queuePos = match.queue.findSelectedQueuePosition(mediaList, selected)

                match.playlistId = continuationEndpoint

                if (saveToDb) saveQueueSongs(match)
                return match
            } else if (match.title.endsWith("+\u200B") || anyExts != null) { // this queue is an already an extension queue
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: extension queue additive")
                // add items to existing queue unconditionally
                addSongsToQueue(anyExts ?: match, Int.MAX_VALUE, mediaList, saveToDb = false)

                match.playlistId = continuationEndpoint

                // rewrite queue
                if (saveToDb) saveQueueSongs(anyExts ?: match)

                return match
            } else { // make new extension queue
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: extension queue rename + extension queue additive")
                // add items to existing queue unconditionally
                addSongsToQueue(match, Int.MAX_VALUE, mediaList, saveToDb = false)

                match.title = "${match.title} +\u200B"
                match.playlistId = continuationEndpoint

                // rewrite queue
                if (saveToDb) saveQueueSongs(match)

                return match
            }
        } else {
            // add entirely new queue
            // Precondition(s): radio queues never include local songs
            val newId = generateSequence { QueueEntity.generateQueueId() }.first { id -> masterQueues.none { it.id == id } }
            if (masterQueues.size >= maxQueues) {
                deleteQueue(masterQueues.first())
            }
            val entries = mediaList.mapIndexedTo(ArrayList(mediaList.size)) { index, song ->
                song.copy(shuffleIndex = index)
            }

            val newQueue = MultiQueueObject(
                newId,
                title,
                entries,
                false,
                selected,
                -1,
                masterQueues.size,
                continuationEndpoint
            )
            mutateSnapshotState { masterQueues.add(newQueue) }
            queueRevision++

            if (saveToDb) saveQueueSongs(newQueue)
            return newQueue
        }
    }


    /**
     * 将自动续播的新歌曲追加到当前队列末尾并同步到播放器，不中断当前播放。
     */
    fun appendToCurrentQueue(
        expectedQueue: MultiQueueObject,
        mediaList: List<MediaMetadata>,
        saveToDb: Boolean = true,
    ): List<MediaMetadata> {
        if (getCurrentQueue() !== expectedQueue) return emptyList()
        val oldSize = expectedQueue.getSize()
        val appended = expectedQueue.appendRadioSongs(mediaList)
        if (appended.isEmpty()) return emptyList()

        if (player.player.mediaItemCount == oldSize) {
            val endedAtTail = player.player.playbackState == Player.STATE_ENDED &&
                player.player.playWhenReady &&
                oldSize > 0 &&
                player.player.currentMediaItemIndex == oldSize - 1
            player.player.addMediaItems(appended.map { it.toMediaItem() })
            if (endedAtTail) {
                player.player.seekToDefaultPosition(oldSize)
                player.player.prepare()
            }
        } else {
            loadQueue(expectedQueue, shouldResume = true, QueueStartOrder.RESTORE)
        }

        if (saveToDb) {
            saveQueueSongs(expectedQueue)
        }
        return appended
    }

    /**
     * 将单曲插播到当前非空队列并同步播放器定位到该条目（不重建整个队列或历史队列）。
     * 若当前队列为空则返回 null，由调用方新建单曲队列。
     */
    internal fun playSingleInCurrentQueue(
        item: MediaMetadata,
        saveToDb: Boolean = true,
    ): SingleQueueInsertResult? {
        val current = getCurrentQueue()?.takeIf { it.queue.isNotEmpty() } ?: return null
        val oldSize = current.getSize()
        val oldPlayerIndex = player.player.currentMediaItemIndex
        val timelineMatches = player.player.mediaItemCount == oldSize &&
            oldPlayerIndex in 0 until oldSize &&
            current.shuffled == player.player.shuffleModeEnabled

        if (!timelineMatches) {
            // 播放器尚未装载快照队列或随机模式已变化时，先对齐播放顺序再插播。
            current.applyPlaybackOrder(player.player.shuffleModeEnabled, QueueStartOrder.RESTORE)
        }
        val currentDisplayIndex = if (timelineMatches) oldPlayerIndex else current.getQueuePosShuffled()
        val result = current.insertOrSelectSingleSong(item, currentDisplayIndex)

        if (timelineMatches) {
            when {
                result.inserted -> {
                    player.player.addMediaItem(result.targetDisplayIndex, result.entry.toMediaItem())
                    player.player.seekToDefaultPosition(result.targetDisplayIndex)
                }
                result.updatedExisting -> {
                    player.player.replaceMediaItem(result.targetDisplayIndex, result.entry.toMediaItem())
                    player.player.seekToDefaultPosition(result.targetDisplayIndex)
                }
                result.targetDisplayIndex != oldPlayerIndex || player.player.playbackState == Player.STATE_ENDED -> {
                    player.player.seekToDefaultPosition(result.targetDisplayIndex)
                }
            }
        } else {
            loadQueue(current, shouldResume = false, QueueStartOrder.RESTORE)
        }

        if (saveToDb) {
            if (result.inserted || result.updatedExisting || !timelineMatches) {
                saveQueueSongs(current)
            } else {
                saveQueue(current)
            }
        }
        return result
    }

    /**
     * Add songs to end of CURRENT QUEUE & update it in the player
     */
    fun enqueueEnd(mediaList: List<MediaMetadata>) {
        getCurrentQueue()?.let {
            addSongsToQueue(it, Int.MAX_VALUE, mediaList)
        }
    }

    /**
     * Add songs to queue object & update it in the player, given an index to insert at
     */
    fun addSongsToQueue(
        q: MultiQueueObject,
        pos: Int,
        mediaList: List<MediaMetadata>,
        saveToDb: Boolean = true,
    ) {
        val listPos = if (pos < 0) {
            0
        } else if (pos > q.getSize()) {
            q.getSize()
        } else {
            pos
        }

        Log.d(TAG, "Inserting at position: $listPos")

        // assign new indexes to items affected by inserted items
        if (q.shuffled) {
            val songsAfter = q.getCurrentQueueShuffled()
            songsAfter.subList(listPos, songsAfter.size).forEach {
                it.shuffleIndex += mediaList.size
            }
        }

        val entries = mediaList.mapIndexed { index, song -> song.copy(shuffleIndex = listPos + index) }

        if (q.shuffled) {
            q.queue.addAll(entries)
        } else {
            q.queue.addAll(listPos, entries)
            // 随机队列只在原列表末尾追加，当前条目的原始索引不变。
            if (q.queuePos >= listPos) q.queuePos += entries.size
        }

        setCurrQueue(q, false)

        if (saveToDb) {
            saveQueueSongs(q)
        }

    }

    /**
     * Removes song from the current queue
     *
     * @param index Index of item
     */
    fun removeCurrentQueueSong(index: Int): Boolean {
        val q = getCurrentQueue()
        if (q == null) {
            return false
        }
        return removeSong(q, index)
    }


    /**
     * Removes song from the queue
     *
     * @param item Queue
     * @param index Index of item
     */
    fun removeSong(item: MultiQueueObject, index: Int): Boolean {
        val currentIndex = item.getQueuePosShuffled()
        val originalIndex = if (item.shuffled) item.queue.indexOfFirst { it.shuffleIndex == index } else index
        if (originalIndex !in item.queue.indices) return false

        item.queue.removeAt(originalIndex)
        val items = item.getCurrentQueueShuffled()
        items.fastForEachIndexed { index, s -> s.shuffleIndex = index }
        if (item.queue.isEmpty()) {
            item.queuePos = -1
        } else {
            val newIndex = if (index < currentIndex) currentIndex - 1 else currentIndex
            item.queuePos = item.queue.indexOf(items[newIndex.coerceIn(items.indices)])
        }

        saveQueueSongs(item)
        mutateSnapshotState { removalRevision++ }
        return true
    }

    fun removeSongs(item: MultiQueueObject, indices: Set<Int>): Boolean {
        if (!item.removeSongsAtDisplayIndices(indices)) return false
        saveQueueSongs(item)
        mutateSnapshotState { removalRevision++ }
        return true
    }

    /**
     * Deletes a queue
     *
     * @param item
     */
    fun deleteQueue(item: MultiQueueObject): Int {
        if (QUEUE_DEBUG)
            Log.d(TAG, "DELETING QUEUE ${item.title}")

        val match = masterQueues.firstOrNull { it.title == item.title }
        if (match != null) {
            mutateSnapshotState { masterQueues.remove(match) }
            queueRevision++
            if (masterQueues.isNotEmpty()) {
                masterIndex -= 1
            } else {
                masterIndex = -1
            }

            coroutineScope.launch {
                player.database.deleteQueue(match.id)
            }
        } else {
            Log.w(TAG, "Cannot find queue to delete: ${item.title}")
        }

        return masterQueues.size
    }


    /**
     * Move a queue in masterQueues
     *
     * @param fromIndex Song to move
     * @param toIndex Destination
     *
     * @return New current position tracker
     */
    fun move(fromIndex: Int, toIndex: Int) {
        // update current position only if the move will affect it
        if (masterIndex >= min(fromIndex, toIndex) && masterIndex <= max(fromIndex, toIndex)) {
            if (fromIndex == masterIndex) {
                masterIndex = toIndex
            } else if (masterIndex == toIndex) {
                if (masterIndex < fromIndex) {
                    masterIndex++
                } else {
                    masterIndex--
                }
            } else if (toIndex > masterIndex) {
                masterIndex--
            } else {
                masterIndex++
            }
        }

        mutateSnapshotState { masterQueues.move(fromIndex, toIndex) }
        regenerateIndexes()
        saveAllQueues(masterQueues)
    }


    /** 按播放列表显示顺序移动歌曲，并同步已加载的播放器时间线。 */
    fun moveSong(fromIndex: Int, toIndex: Int): Boolean =
        getCurrentQueue()?.let { moveSong(it, fromIndex, toIndex) } ?: false

    /** 在指定队列中移动歌曲；fromIndex 和 toIndex 均使用当前显示顺序。 */
    private fun moveSong(
        queue: MultiQueueObject,
        fromIndex: Int,
        toIndex: Int,
    ): Boolean {
        val items = queue.getCurrentQueueShuffled()
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return false
        if (queue.shuffled && items.map { it.shuffleIndex }.sorted() != items.indices.toList()) return false

        val currentMediaItemIndex = player.player.currentMediaItemIndex
        val playerQueueLoaded = getCurrentQueue() === queue && player.player.mediaItemCount == items.size
        val currentDisplayIndex = if (playerQueueLoaded && currentMediaItemIndex in items.indices) {
            currentMediaItemIndex
        } else {
            queue.getQueuePosShuffled()
        }
        if (currentDisplayIndex !in items.indices) return false
        var newQueuePos = currentDisplayIndex

        // 更新当前曲在显示顺序中的位置；底层队列或随机序号都按条目位置保留重复歌曲。
        if (currentDisplayIndex >= min(fromIndex, toIndex) && currentDisplayIndex <= max(fromIndex, toIndex)) {
            if (fromIndex == currentDisplayIndex) {
                newQueuePos = toIndex
            } else if (currentDisplayIndex == toIndex) {
                if (currentDisplayIndex < fromIndex) {
                    newQueuePos++
                } else {
                    newQueuePos--
                }
            } else if (toIndex > currentDisplayIndex) {
                newQueuePos--
            } else {
                newQueuePos++
            }
        }
        // 随机模式下 items 是列表副本，原始顺序不变。只重排索引并按条目找回当前曲。
        items.move(fromIndex, toIndex)
        items.fastForEachIndexed { index, song -> song.shuffleIndex = index }
        queue.setCurrentQueuePos(newQueuePos)
        if (playerQueueLoaded) {
            player.player.moveMediaItem(fromIndex, toIndex)
        }

        saveQueueSongs(queue)

        if (QUEUE_DEBUG)
            Log.d(TAG, "Moved item from $currentDisplayIndex to $toIndex; current=${queue.getQueuePosShuffled()}")
        return true
    }


    /**
     * =================
     * Player management
     * =================
     */

    /**
     * Get all copy of all queues
     */
    fun getAllQueues() = masterQueues.toImmutableList()

    /**
     * Retrieve the current queue
     *
     * @return Queue object (entire object)
     */
    fun getCurrentQueue(): MultiQueueObject? {
        try {
            return masterQueues[masterIndex]
        } catch (e: IndexOutOfBoundsException) {
            masterIndex = masterQueues.size - 1 // reset var if invalid
            return null
        }
    }

    fun renameQueue(queue: MultiQueueObject, newName: String) {
        val found = masterQueues.any { it == queue }
        if (found) {
            val oldIndex = masterQueues.indexOf(queue)
            mutateSnapshotState {
                val q = masterQueues.removeAt(oldIndex)
                masterQueues.add(oldIndex, q.copy(title = newName))
            }

            if (QUEUE_DEBUG)
                Log.d(TAG, "Renamed queue from \"${queue.title}\" to \"$newName\"")
        }
    }

    /**
     * Load a queue into the media player
     *
     * @param index Index of queue
     * @param shouldResume Set to true for the player should resume playing at the current song's last save position or
     * false to start from the beginning.
     * @return New current position tracker
     */
    fun setCurrQueue(index: Int, shouldResume: Boolean = true): MultiQueueObject? {
        return try {
            val q = masterQueues[index]
            setCurrQueue(q, shouldResume)
            return q
        } catch (e: IndexOutOfBoundsException) {
            null
        }
    }

    /**
     * Load the current queue into the media player
     *
     * @param shouldResume Set to true for the player should resume playing at the current song's last save position or
     * false to start from the beginning.
     * @return New current position tracker
     */
    fun setCurrQueue(shouldResume: Boolean = true): MultiQueueObject? {
        val q = getCurrentQueue()
        setCurrQueue(q, shouldResume)
        return q
    }

    /**
     * Load a queue into the media player. This should ran exclusively on the main thread.
     *
     * @param item Queue object
     * @param shouldResume Set to true for the player should resume playing at the current song's last save position or
     * false to start from the beginning.
     * @return New current position tracker
     */
    fun setCurrQueue(item: MultiQueueObject?, shouldResume: Boolean = true): Int? =
        loadQueue(item, shouldResume, QueueStartOrder.RESTORE)

    internal fun syncCurrentQueueAfterRemoval(item: MultiQueueObject) {
        if (getCurrentQueue() !== item) return
        val songs = item.getCurrentQueueShuffled()
        if (songs.isEmpty()) {
            player.player.clearMediaItems()
            return
        }
        player.player.setMediaItems(songs.map { it.toMediaItem() }, item.getQueuePosShuffled(), item.lastSongPos)
        player.player.prepare()
    }

    internal fun prepareQueueForPlayback(item: MultiQueueObject, startOrder: QueueStartOrder): Int {
        val orderChanged = item.applyPlaybackOrder(player.player.shuffleModeEnabled, startOrder)
        // 装载前更新当前队列，因为 setMediaItems 可能同步回调歌曲切换。
        bubbleUp(item)
        if (orderChanged || startOrder != QueueStartOrder.RESTORE) saveQueueSongs(item)
        return item.getQueuePosShuffled()
    }

    internal fun loadQueue(item: MultiQueueObject?, shouldResume: Boolean, startOrder: QueueStartOrder): Int? {
        Log.d(
            TAG,
            "Loading queue ${item?.title ?: "null"} into player. Shuffle state = ${item?.shuffled}"
        )

        if (item == null || item.queue.isEmpty()) {
            if (lastLoadedQueue != null) {
                lastLoadedQueue = null
                queueRevision++
            }
            player.player.setMediaItems(ArrayList())
            return null
        }

        if (item !== lastLoadedQueue) {
            lastLoadedQueue = item
            queueRevision++
        }

        val queuePos = prepareQueueForPlayback(item, startOrder)
        val lastSongPos = if (shouldResume) item.lastSongPos else C.TIME_UNSET
        val realQueuePos = item.queuePos

        val mediaItems: MutableList<MediaMetadata> = item.getCurrentQueueShuffled()
        val selected = mediaItems[queuePos]
        val current = player.player.currentMetadata

        Log.d(
            TAG, "Setting current queue. in bounds: ${queuePos >= 0 && queuePos < mediaItems.size}, " +
                    "queuePos: $queuePos, real queuePos: ${realQueuePos}, lastSongPos: $lastSongPos" +
                    "ids: ${current?.id}, ${selected.id}"
        )
        /**
         * current playing == jump target, do seamlessly
         */
        // 同一首歌出现多次时，仅凭歌曲 ID 无法确认播放器正在播的是选中的条目。
        // 按歌曲 ID 复用原生条目时，不能继续使用旧版条目中缺失的服务器封面或过时的来源参数。
        val refreshedServerMetadata = SourceCapabilities.isSubsonic(selected.source) &&
            (current?.source != selected.source || current?.sourceId != selected.sourceId ||
                (selected.thumbnailUrl != null && current?.thumbnailUrl != selected.thumbnailUrl))
        val seamlessSupported = !refreshedServerMetadata && (current === selected ||
            (current?.id == selected.id && mediaItems.none { it !== selected && it.id == selected.id }))
        if (seamlessSupported) {
            Log.d(TAG, "Trying seamless queue switch. Is first song?: ${queuePos == 0}")
            val playerIndex = player.player.currentMediaItemIndex

            if (queuePos == 0) {
                val playerItemCount = player.player.mediaItemCount
                // player.player.replaceMediaItems seems to stop playback so we
                // remove all songs except the currently playing one and then add the list of new items
                if (playerIndex < playerItemCount - 1) {
                    player.player.removeMediaItems(playerIndex + 1, playerItemCount)
                }
                if (playerIndex > 0) {
                    player.player.removeMediaItems(0, playerIndex)
                }
                // add all songs except the first one since it is already present and playing
                player.player.addMediaItems(mediaItems.drop(1).map { it.toMediaItem() })
            } else {
                // replace items up to current playing, then replace items after current
                player.player.replaceMediaItems(
                    0, playerIndex,
                    mediaItems.subList(0, queuePos).map { it.toMediaItem() })
                player.player.replaceMediaItems(
                    queuePos + 1, Int.MAX_VALUE,
                    mediaItems.subList(queuePos + 1, mediaItems.size).map { it.toMediaItem() })
            }
        } else {
            Log.d(TAG, "Seamless is not supported. Loading songs in directly")
            player.player.setMediaItems(mediaItems.map { it.toMediaItem() }, queuePos, lastSongPos)
        }

        return queuePos
    }

    /**
     * Update the current position index of the current queue
     *
     * @param index
     */
    fun setCurrQueuePosIndex(index: Int) {
        getCurrentQueue()?.let {
            it.setCurrentQueuePos(index)
            saveQueue(it)
        }
    }


    /**
     * ========================
     * Database sync management
     * ========================
     */

    class PriorityJob(val priority: Int, val job: Job) : Comparable<PriorityJob> {
        override fun compareTo(other: PriorityJob): Int = this.priority - other.priority
    }

    var queueEntity = PriorityQueue<PriorityJob>()
    var queueSongMap = PriorityQueue<PriorityJob>()
    var jobActive = Mutex()
    val coroutineScope = CoroutineScope(Dispatchers.IO)

    /**
     * Execute the most recent save request, with a 5 second delay from function call
     */
    private suspend fun databaseDispatcher() {
        Log.d(TAG, "Starting database save task")
        if (jobActive.isLocked) {
            Log.d(TAG, "Database save task is already active, aborting")
            return
        }

        jobActive.withLock {
            while (queueEntity.isNotEmpty() || queueSongMap.isNotEmpty()) {
                runBlocking {
                    delay(5000L)
                }
                Log.d(TAG, "Running database save task")

                // saving songs nukes the queue entity in the process, about it shouldn't matter since are same queue object
                if (!queueSongMap.isEmpty()) {
                    queueSongMap.last().job.start()
                    queueSongMap.clear()
                    continue
                }

                if (!queueEntity.isEmpty()) {
                    queueEntity.last().job.start()
                    queueEntity.clear()
                    continue
                }
            }
        }
        Log.d(TAG, "Exiting database save task")
    }

    fun shutdown() {
        queueSongMap.clear()
        queueEntity.clear()
    }

    suspend fun awaitPendingWrites() {
        // shutdown 只清除调度记录；已启动的写入和删除必须完成后才能保存最终快照。
        coroutineScope.coroutineContext.job.children.toList().joinAll()
    }

    private fun saveQueueSongs(mq: MultiQueueObject) {
        if (player.dataStore.get(PersistentQueueKey, true)) {
            queueSongMap.add(
                PriorityJob(
                    0,
                    coroutineScope.launch(start = CoroutineStart.DEFAULT) {
                        player.database.saveQueue(mq)
                    }
                )
            )
            CoroutineScope(Dispatchers.IO).launch {
                databaseDispatcher()
            }
        }
    }

    private fun saveQueue(mq: MultiQueueObject) {
        if (player.dataStore.get(PersistentQueueKey, true)) {
            queueEntity.add(
                PriorityJob(
                    0,
                    coroutineScope.launch(start = CoroutineStart.DEFAULT) {
                        player.database.updateQueue(mq)
                    }
                )
            )
            CoroutineScope(Dispatchers.IO).launch {
                databaseDispatcher()
            }
        }
    }

    private fun saveAllQueues(mq: MutableList<MultiQueueObject>) {
        if (player.dataStore.get(PersistentQueueKey, true)) {
            queueEntity.add(
                // we select most recent task, therefore "lowest" numeric priority at the end of the list == "highest" priority
                PriorityJob(
                    -1,
                    coroutineScope.launch(start = CoroutineStart.DEFAULT) {
                        player.database.updateAllQueues(mq)
                    }
                )
            )
            CoroutineScope(Dispatchers.IO).launch {
                databaseDispatcher()
            }
        }
    }

}

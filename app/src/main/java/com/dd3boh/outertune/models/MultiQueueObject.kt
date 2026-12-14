package com.dd3boh.outertune.models

import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.util.fastSumBy
import androidx.media3.common.C

/**
 * @param title Queue title (and UID)
 * @param queue List of media items
 */
data class MultiQueueObject(
    val id: Long,
    var title: String,
    /**
     * The order of songs are dynamic. This should not be accessed from outside QueueBoard.
     */
    val queue: MutableList<MediaMetadata>,
    var shuffled: Boolean = false,
    var queuePos: Int = -1, // position of current song
    var lastSongPos: Long = C.TIME_UNSET,
    var index: Int, // order of queue
    /**
     * Song id to start watch endpoint
     */
    var playlistId: String? = null,
) {

    /**
     * Retrieve the current queue in list form, with shuffle state taken in account
     *
     * @return A copy of the Metadata list
     */
    fun getCurrentQueueShuffled(): MutableList<MediaMetadata> {
        return if (shuffled) {
            val shuffledQueue = ArrayList<MediaMetadata>()
            shuffledQueue.addAll(queue)
            shuffledQueue.sortBy { it.shuffleIndex }
            shuffledQueue
        } else {
            queue
        }
    }

    /**
     * Retrieve the song at current position in the queue
     */
    fun getCurrentSong(): MediaMetadata? {
        validateQueuePos()
        return queue.getOrNull(queuePos)
    }

    /**
     * Retrieve a song given a song ID. Returns null if no song is found
     */
    fun findSong(mediaId: String): MediaMetadata? {
        val currentSong = getCurrentSong()
        if (currentSong?.id == mediaId) {
            return currentSong
        }

        return queue.fastFirstOrNull { it.id == mediaId }
    }

    /**
     * Returns the index of current queue position considering shuffle state
     */
    fun getQueuePosShuffled(): Int {
        if (queue.isEmpty()) return C.INDEX_UNSET
        validateQueuePos()
        return if (shuffled) {
            queue[queuePos].shuffleIndex
        } else {
            queuePos
        }
    }

    fun setCurrentQueuePos(index: Int) {
        if (getQueuePosShuffled() != index) {

            /**
             * queuePos will always track the index of the song in the unsorted queue, *even* if queue is shuffled.
             * To get the real queuePos of the song, look at the shuffleIndex value that equals the index provided
             */
            val newQueuePos = if (shuffled) {
                queue.indexOf(queue.find { it.shuffleIndex == index })
            } else {
                index
            }

            queuePos = newQueuePos
        }
    }

    fun validateQueuePos() {
        if (queue.isEmpty()) return
        if (queuePos < 0 || queuePos >= queue.size) { // I don't even...
            // possible issues with migrating some queues, notably from 0.7.4 to newer versions. Reset shuffle parts
            queue.fastForEachIndexed { index, s -> s.shuffleIndex = index }
            shuffled = false
            queuePos = 0
        }
    }

    /**
     * Retrieve the total duration of all songs
     *
     * @return Duration in seconds
     */
    fun getDuration(): Int {
        return queue.fastSumBy {
            it.duration // seconds
        }
    }

    /**
     * Get the length of the queue
     */
    fun getSize() = queue.size

    fun replaceAll(mediaList: List<MediaMetadata>) {
        queue.clear()
        queue.addAll(mediaList)
    }

    /**
     * 按播放器显示顺序批量移除队列项。无效索引、空集合或移除全部条目时不修改队列。
     * 当前项仍保留时继续其断点；当前项被移除时选紧随其后的存留项，否则选前一项并重置断点。
     */
    fun removeSongsAtDisplayIndices(indices: Set<Int>): Boolean {
        if (indices.isEmpty() || indices.size >= queue.size || indices.any { it !in queue.indices }) return false

        validateQueuePos()
        // 随机序号必须能唯一映射到显示位置；损坏的旧队列不在这里猜测顺序。
        if (shuffled && queue.map { it.shuffleIndex }.sorted() != queue.indices.toList()) return false
        val displayOrder = getCurrentQueueShuffled().toList()
        if (displayOrder.size != queue.size) return false

        val currentDisplayIndex = getQueuePosShuffled()
        val currentUnderlyingIndex = queuePos
        val currentRemoved = currentDisplayIndex in indices
        val currentLastSongPos = lastSongPos
        val displayToRetainedIndex = IntArray(displayOrder.size) { -1 }
        var retainedCount = 0
        for (displayIndex in displayOrder.indices) {
            if (displayIndex !in indices) {
                displayToRetainedIndex[displayIndex] = retainedCount++
            }
        }
        val targetDisplayIndex = if (!currentRemoved) {
            currentDisplayIndex
        } else {
            (currentDisplayIndex until displayOrder.size).firstOrNull { it !in indices }
                ?: (currentDisplayIndex - 1 downTo 0).first { it !in indices }
        }
        val targetUnderlyingIndex = if (currentRemoved) {
            if (shuffled) queue.indexOfFirst { it.shuffleIndex == targetDisplayIndex }
            else targetDisplayIndex
        } else {
            currentUnderlyingIndex
        }
        if (targetUnderlyingIndex !in queue.indices) return false

        // 单次压缩底层列表，既保留重复歌曲各自的队列位置，也压紧随机播放的显示序号。
        val retained = ArrayList<MediaMetadata>(displayOrder.size - indices.size)
        var newQueuePos = -1
        var newUnderlyingIndex = 0
        queue.forEachIndexed { underlyingIndex, song ->
            val displayIndex = if (shuffled) song.shuffleIndex else underlyingIndex
            if (displayIndex !in indices) {
                song.shuffleIndex = displayToRetainedIndex[displayIndex]
                if (underlyingIndex == targetUnderlyingIndex) newQueuePos = newUnderlyingIndex
                retained.add(song)
                newUnderlyingIndex++
            }
        }
        if (newQueuePos !in retained.indices) return false
        queue.clear()
        queue.addAll(retained)
        queuePos = newQueuePos
        lastSongPos = if (currentRemoved) C.TIME_UNSET else currentLastSongPos
        return true
    }
}

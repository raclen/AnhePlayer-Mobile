package com.dd3boh.outertune.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.source.kugou.KugouRadioMode
import kotlin.random.Random

internal enum class QueueStartOrder {
    RESTORE,
    SELECTED,
    RANDOM,
}

internal data class SingleQueueInsertResult(
    val targetDisplayIndex: Int,
    val inserted: Boolean,
    val updatedExisting: Boolean,
    val entry: MediaMetadata,
)

/**
 * 将单曲插播到当前队列中，保留队列原有顺序与随机状态：
 * - 若队列中已存在同一首歌（按歌曲 ID 匹配），直接选中该条目（必要时补全封面等最新元数据），不重复插入；
 * - 否则插入到当前播放位置的下一位（currentDisplayIndex + 1），并同步维护随机索引与当前位置。
 */
internal fun MultiQueueObject.insertOrSelectSingleSong(
    song: MediaMetadata,
    currentDisplayIndex: Int,
): SingleQueueInsertResult {
    if (shuffled && !hasValidShuffleIndices()) {
        val repaired = getCurrentQueueShuffled()
        repaired.forEachIndexed { index, item -> item.shuffleIndex = index }
    }
    val displayed = getCurrentQueueShuffled()
    val existingDisplayIndex = displayed.indexOfFirst { it.id == song.id }
    if (existingDisplayIndex >= 0) {
        val existing = displayed[existingDisplayIndex]
        val originalIndex = queue.indexOfFirst { it === existing }.takeIf { it >= 0 }
            ?: queue.indexOfFirst { it.id == existing.id }
        val merged = song.copy(
            thumbnailUrl = song.thumbnailUrl ?: existing.thumbnailUrl,
            composeUidWorkaround = existing.composeUidWorkaround,
            shuffleIndex = existing.shuffleIndex,
        )
        val updated = originalIndex in queue.indices && merged != existing
        if (updated) {
            queue[originalIndex] = merged
        }
        queuePos = originalIndex.coerceIn(queue.indices)
        lastSongPos = C.TIME_UNSET
        return SingleQueueInsertResult(
            targetDisplayIndex = existingDisplayIndex,
            inserted = false,
            updatedExisting = updated,
            entry = if (updated) merged else existing,
        )
    }

    val insertPos = if (currentDisplayIndex in displayed.indices) {
        currentDisplayIndex + 1
    } else {
        displayed.size
    }

    if (shuffled) {
        for (i in insertPos until displayed.size) {
            displayed[i].shuffleIndex += 1
        }
        val entry = song.copy(shuffleIndex = insertPos)
        queue.add(entry)
        queuePos = queue.lastIndex
        lastSongPos = C.TIME_UNSET
        return SingleQueueInsertResult(
            targetDisplayIndex = insertPos,
            inserted = true,
            updatedExisting = false,
            entry = entry,
        )
    } else {
        val entry = song.copy(shuffleIndex = insertPos)
        queue.add(insertPos, entry)
        queue.forEachIndexed { index, item -> item.shuffleIndex = index }
        queuePos = insertPos
        lastSongPos = C.TIME_UNSET
        return SingleQueueInsertResult(
            targetDisplayIndex = insertPos,
            inserted = true,
            updatedExisting = false,
            entry = entry,
        )
    }
}

internal fun MultiQueueObject.applyPlaybackOrder(
    shuffleEnabled: Boolean,
    startOrder: QueueStartOrder = QueueStartOrder.RESTORE,
    random: Random = Random.Default,
): Boolean {
    if (queue.isEmpty()) return false
    val invalidPosition = queuePos !in queue.indices
    validateQueuePos()
    if (!shuffleEnabled && startOrder != QueueStartOrder.RANDOM) {
        if (!shuffled) return invalidPosition
        shuffled = false
        return true
    }
    if (shuffled && startOrder == QueueStartOrder.RESTORE && hasValidShuffleIndices()) return false

    val order = queue.indices.shuffled(random).toMutableList()
    if (startOrder == QueueStartOrder.RANDOM) {
        queuePos = order.first()
        lastSongPos = C.TIME_UNSET
    } else {
        // 按条目位置而非歌曲 ID 锚定起点，保留歌单里重复出现的同一首歌。
        val selected = order.indexOf(queuePos)
        order[selected] = order.first()
        order[0] = queuePos
    }
    order.forEachIndexed { index, originalIndex -> queue[originalIndex].shuffleIndex = index }
    shuffled = true
    return true
}

private fun MultiQueueObject.hasValidShuffleIndices(): Boolean {
    val seen = BooleanArray(queue.size)
    return queue.all {
        val index = it.shuffleIndex
        if (index !in seen.indices || seen[index]) false else {
            seen[index] = true
            true
        }
    }
}

internal fun List<MediaMetadata>.findSelectedQueuePosition(incoming: List<MediaMetadata>, startIndex: Int): Int {
    val selectedId = incoming[startIndex].id
    var occurrence = (0 until startIndex).count { incoming[it].id == selectedId }
    return indexOfFirst { it.id == selectedId && occurrence-- == 0 }
}

internal fun List<MediaMetadata>.findNewQueueEntries(incoming: List<MediaMetadata>): List<MediaMetadata> {
    val counts = groupingBy { it.id }.eachCount().toMutableMap()
    return incoming.filter { song ->
        val remaining = counts[song.id] ?: 0
        if (remaining == 0) true else {
            counts[song.id] = remaining - 1
            false
        }
    }
}

internal fun selectNewRadioSongs(
    existingQueue: List<MediaMetadata>,
    incoming: List<MediaMetadata>,
    recentWindow: Int = 10,
): List<MediaMetadata> {
    if (incoming.isEmpty()) return emptyList()
    val distinctIncoming = incoming.distinctBy { it.id }
    val allIds = existingQueue.mapTo(HashSet(existingQueue.size)) { it.id }
    val strictlyNew = distinctIncoming.filter { it.id !in allIds }
    if (strictlyNew.isNotEmpty()) return strictlyNew
    // 长时间收听后若整批曲目都曾在早先出现，至少避开最近几首避免原地重复。
    val recentIds = existingQueue.takeLast(recentWindow).mapTo(HashSet(recentWindow)) { it.id }
    return distinctIncoming.filter { it.id !in recentIds }
}

internal fun MultiQueueObject.appendRadioSongs(incoming: List<MediaMetadata>): List<MediaMetadata> {
    val fresh = selectNewRadioSongs(queue, incoming)
    if (fresh.isEmpty()) return emptyList()
    val baseIndex = (queue.maxOfOrNull { it.shuffleIndex }?.plus(1) ?: 0).coerceAtLeast(queue.size)
    val entries = fresh.mapIndexed { index, song -> song.copy(shuffleIndex = baseIndex + index) }
    queue.addAll(entries)
    return entries
}

internal fun shouldAutoLoadKugouRadio(
    autoLoadMoreEnabled: Boolean,
    playWhenReady: Boolean,
    isBroadcastRadioSelected: Boolean,
    transitionReason: Int,
    mediaItemCount: Int,
    currentMediaItemIndex: Int,
    playlistId: String?,
    title: String?,
    currentSource: String?,
    prefetchRemaining: Int = 2,
): KugouRadioMode? {
    if (!autoLoadMoreEnabled || !playWhenReady || isBroadcastRadioSelected) return null
    if (transitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return null
    if (mediaItemCount <= 0 || currentMediaItemIndex < 0) return null
    if (mediaItemCount - currentMediaItemIndex > prefetchRemaining) return null
    return KugouRadioMode.fromQueue(playlistId, title, currentSource)
}

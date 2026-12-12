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

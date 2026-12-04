package com.dd3boh.outertune.playback

import androidx.media3.common.C
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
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

package com.dd3boh.outertune.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 只保留当前原生窗口的信息，重复歌曲和迟到的加载结果不能互相覆盖。 */
internal class PlaybackAudioDetailsTracker<T : Any> {
    private var target: T? = null
    private val mutableState = MutableStateFlow<PlaybackAudioDetails?>(null)
    val state = mutableState.asStateFlow()

    fun begin(newTarget: T, mediaId: String) {
        if (target == newTarget) return
        target = newTarget
        mutableState.value = PlaybackAudioDetails(mediaId, AudioStreamDetails())
    }

    fun format(eventTarget: T, details: AudioStreamDetails) {
        if (target != eventTarget) return
        val current = mutableState.value ?: return
        mutableState.value = current.copy(details = details.copy(sizeBytes = current.details.sizeBytes))
    }

    fun size(eventTarget: T, sizeBytes: Long?) {
        if (target != eventTarget) return
        val current = mutableState.value ?: return
        // 新资源长度未知时清除旧值，不能沿用自动换源前的文件大小。
        mutableState.value = current.copy(details = current.details.copy(sizeBytes = sizeBytes?.takeIf { it > 0 }))
    }

    fun clear() {
        target = null
        mutableState.value = null
    }
}

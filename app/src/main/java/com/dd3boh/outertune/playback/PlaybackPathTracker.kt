package com.dd3boh.outertune.playback

import com.dd3boh.outertune.models.PlaybackPathFailure
import com.dd3boh.outertune.models.PlaybackPathState
import com.dd3boh.outertune.models.PlaybackPathStatus
import com.dd3boh.outertune.models.PlaybackPathStep
import com.dd3boh.outertune.models.PlaybackPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 只在服务主线程写入；所有事件必须属于同一个原生队列窗口，重复歌曲不能串记录。 */
internal class PlaybackPathTracker<T> {
    private var target: T? = null
    private val mutableState = MutableStateFlow(PlaybackPathState())
    val state = mutableState.asStateFlow()

    fun begin(key: T, mediaId: String, platform: PlaybackPlatform) {
        if (target == key) return
        target = key
        mutableState.value = PlaybackPathState(mediaId = mediaId, originalPlatform = platform)
    }

    fun step(key: T, platform: PlaybackPlatform, status: PlaybackPathStatus, failure: PlaybackPathFailure? = null,
        sourceId: String? = null, sourceLabel: String? = null) {
        if (target != key) return
        val current = mutableState.value
        val previous = current.steps.firstOrNull { it.platform == platform && it.sourceId == sourceId }
        val failures = (previous?.failures.orEmpty() + listOfNotNull(failure)).distinct()
        val row = PlaybackPathStep(platform, status, failures, sourceId, sourceLabel ?: previous?.sourceLabel)
        val steps = if (previous == null) current.steps + row else current.steps.map {
            if (it.platform == platform && it.sourceId == sourceId) row else it
        }
        mutableState.value = current.copy(
            steps = steps,
            currentPlatform = when {
                status == PlaybackPathStatus.PLAYING -> platform
                status in setOf(PlaybackPathStatus.SEARCHING, PlaybackPathStatus.RESOLVING, PlaybackPathStatus.LOADING) -> null
                status == PlaybackPathStatus.FAILED && current.currentPlatform == platform -> null
                else -> current.currentPlatform
            },
        )
    }

    fun pause(key: T) {
        if (target != key) return
        mutableState.value = mutableState.value.copy(steps = mutableState.value.steps.map {
            when (it.status) {
                PlaybackPathStatus.PLAYING -> it.copy(status = PlaybackPathStatus.PAUSED)
                PlaybackPathStatus.SEARCHING, PlaybackPathStatus.RESOLVING, PlaybackPathStatus.LOADING -> it.copy(status = PlaybackPathStatus.CANCELLED)
                else -> it
            }
        })
    }

    fun attachOriginalSource(key: T, sourceId: String, sourceLabel: String) {
        if (target != key) return
        mutableState.value = mutableState.value.copy(steps = mutableState.value.steps.map {
            if (it.sourceId == null) it.copy(sourceId = sourceId, sourceLabel = sourceLabel) else it
        })
    }

    fun defaultSaved(key: T) {
        if (target == key) mutableState.value = mutableState.value.copy(defaultSourceSaved = true)
    }

    fun defaultSaveFailed(key: T) {
        if (target == key) mutableState.value = mutableState.value.copy(defaultSourceSaved = false)
    }

    fun failPending(key: T) {
        if (target != key) return
        val pending = mutableState.value.steps.filter {
            it.status in setOf(PlaybackPathStatus.SEARCHING, PlaybackPathStatus.RESOLVING, PlaybackPathStatus.LOADING)
        }
        pending.forEach {
            step(key, it.platform, PlaybackPathStatus.FAILED, when (it.status) {
                PlaybackPathStatus.SEARCHING -> PlaybackPathFailure.SEARCH
                PlaybackPathStatus.RESOLVING -> PlaybackPathFailure.RESOLVE
                else -> PlaybackPathFailure.STARTUP_TIMEOUT
            }, it.sourceId, it.sourceLabel)
        }
    }

    fun clear() {
        target = null
        mutableState.value = PlaybackPathState()
    }
}

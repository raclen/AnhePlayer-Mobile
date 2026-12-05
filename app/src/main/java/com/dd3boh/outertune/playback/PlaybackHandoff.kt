package com.dd3boh.outertune.playback

import com.dd3boh.outertune.radio.RadioPlayerManager

// 只在播放器主线程切换；系统音频焦点不负责应用内部的互斥。
internal class PlaybackHandoff(private val stopRadio: () -> Unit) {
    var isRadioSelected = false
        private set
    var onRadioSelected: (() -> Unit)? = null

    fun selectMusic() {
        if (!isRadioSelected) return
        isRadioSelected = false
        stopRadio()
    }

    fun selectRadio() {
        if (isRadioSelected) return
        isRadioSelected = true
        onRadioSelected?.invoke()
    }

    fun clearRadioSelection() {
        isRadioSelected = false
    }
}

internal val playbackHandoff = PlaybackHandoff { RadioPlayerManager.stop() }

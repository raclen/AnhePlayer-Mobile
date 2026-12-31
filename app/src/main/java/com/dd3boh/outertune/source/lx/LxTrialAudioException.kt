package com.dd3boh.outertune.source.lx

import java.io.IOException

/** 桥接只允许这个固定错误跨层传递，不回显音源脚本或上游响应。 */
internal class LxTrialAudioException : IOException(DETAIL) {
    companion object {
        const val BRIDGE_ERROR = "Trial audio is not supported"
        const val DETAIL = "当前音源返回了试听或不完整片段，无法播放完整歌曲，请更换音源后重试。"
    }
}

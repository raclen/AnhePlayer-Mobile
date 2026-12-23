package com.dd3boh.outertune.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import com.dd3boh.outertune.source.SourceCapabilities

/**
 * 在线播放与音乐服务器播放时预加载队列下一首的判定规则（纯逻辑，便于非 UI 回归）。
 *
 * 边界：
 * - 洛雪、酷狗概念版与音乐服务器均支持预加载；本地与下载副本不参与；
 * - 洛雪预加载整首写入播放器磁盘缓存（[shouldPrefetchAudio]）；
 * - 音乐服务器使用独立的单槽临时文件预加载整首（不进入永久缓存索引）；
 * - 概念版不得写入永久磁盘播放缓存，只预热进程内存的取流结果；
 * - 单曲循环时下一首仍是当前曲目，不需要预加载。
 */
internal object NextTrackPreloadPolicy {
    fun isPreloadableSource(source: String?, isLocal: Boolean): Boolean =
        !isLocal && (
            SourceCapabilities.isLx(source) ||
                SourceCapabilities.isConcept(source) ||
                SourceCapabilities.isSubsonic(source)
            )

    fun shouldPrefetchAudio(source: String?, cacheEnabled: Boolean, alreadyCached: Boolean): Boolean =
        cacheEnabled && !alreadyCached && SourceCapabilities.isLx(source)

    fun nextIndexForPreload(currentIndex: Int, itemCount: Int, repeatMode: Int, nextIndex: Int): Int? {
        if (repeatMode == Player.REPEAT_MODE_ONE) return null
        if (nextIndex == C.INDEX_UNSET || nextIndex == currentIndex) return null
        if (nextIndex !in 0 until itemCount) return null
        return nextIndex
    }
}

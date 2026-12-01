package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.lyrics.LyricsResult
import com.dd3boh.outertune.models.MediaMetadata

/**
 * 跨平台歌词自动匹配与搜词门面（内部统一委托给 [LxTrackMatcher]）。
 */
object LxLyricMatcher {
    suspend fun matchLyric(song: MediaMetadata): String? = LxTrackMatcher.matchLyric(song)

    suspend fun searchAllLyrics(
        title: String,
        artist: String,
        durationSeconds: Int,
        callback: suspend (LyricsResult) -> Unit,
    ) = LxTrackMatcher.searchAllLyrics(title, artist, durationSeconds, callback)
}

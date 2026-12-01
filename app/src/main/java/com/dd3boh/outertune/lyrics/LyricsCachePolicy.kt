package com.dd3boh.outertune.lyrics

import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND

internal object LyricsCachePolicy {
    fun usable(source: String?, lyrics: String?): String? = lyrics?.takeUnless {
        // 旧版在缺少公开兜底与自动匹配时写入的 LYRICS_NOT_FOUND 不应永久阻塞后续重试，
        // 空白内容同样视为无效缓存。
        it.isBlank() || it == LYRICS_NOT_FOUND
    }
}

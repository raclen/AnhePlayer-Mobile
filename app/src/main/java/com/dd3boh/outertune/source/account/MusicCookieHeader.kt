package com.dd3boh.outertune.source.account

internal fun readMusicCookieHeader(raw: String): Map<String, String> {
    if (raw.length > 32_768 || raw.any { it == '\r' || it == '\n' }) return emptyMap()
    val value = raw.trim().let { if (it.startsWith("Cookie:", ignoreCase = true)) it.drop(7) else it }
    return buildMap {
        value.splitToSequence(';').forEach { part ->
            val separator = part.indexOf('=')
            if (separator < 1) return@forEach
            val key = part.substring(0, separator).trim()
            val content = part.substring(separator + 1).trim()
            if (isMusicCookieValue(content)) putIfAbsent(key, content)
        }
    }
}

internal fun isMusicCookieValue(value: String): Boolean = value.isNotEmpty() && value.all {
    it == '!' || it in '#'..'+' || it in '-'..':' || it in '<'..'[' || it in ']'..'~'
}

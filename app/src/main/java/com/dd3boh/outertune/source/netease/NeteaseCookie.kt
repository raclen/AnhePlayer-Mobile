package com.dd3boh.outertune.source.netease

import com.dd3boh.outertune.source.account.isMusicCookieValue
import com.dd3boh.outertune.source.account.readMusicCookieHeader

internal data class NeteaseCookie(val header: String, val token: String) {
    override fun toString(): String = "NeteaseCookie([已隐藏])"
}

internal fun neteaseCookie(raw: String, allowBareToken: Boolean = false): NeteaseCookie? {
    val cookies = readMusicCookieHeader(raw)
    val musicU = cookies["MUSIC_U"] ?: raw.trim().takeIf {
        allowBareToken && it.length in 16..8192 && it.first() != '=' &&
            '=' !in it.trimEnd('=') && isMusicCookieValue(it)
    } ?: return null
    if (musicU.length > 8192) return null
    val csrf = cookies["__csrf"]
    return NeteaseCookie("MUSIC_U=$musicU" + if (csrf == null) "" else "; __csrf=$csrf", musicU)
}

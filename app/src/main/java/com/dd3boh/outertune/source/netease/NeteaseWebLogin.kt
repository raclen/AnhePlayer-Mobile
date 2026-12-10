package com.dd3boh.outertune.source.netease

import com.dd3boh.outertune.source.account.MusicWebCookie
import com.dd3boh.outertune.source.account.MusicWebSession

internal val neteaseWebLogin = MusicWebSession(
    entryUrl = "https://music.163.com/m/login",
    profileName = "anhe_netease_login",
    pages = setOf(
        "music.163.com", "y.music.163.com", "st.music.163.com", "reg.163.com", "passport.163.com", "dl.reg.163.com",
        "graph.qq.com", "xui.ptlogin2.qq.com", "ssl.ptlogin2.qq.com", "open.weibo.com", "api.weibo.com", "passport.weibo.com",
    ),
    cookieUrls = listOf(
        "https://music.163.com/", "https://y.music.163.com/",
        "https://music.163.com/m/login", "https://y.music.163.com/m/login",
    ),
    cookieDomains = setOf("music.163.com", "y.music.163.com", "163.com"),
    authCookieNames = setOf("MUSIC_U", "__csrf"),
    parse = { neteaseCookie(it)?.let { cookie -> MusicWebCookie(cookie.header, cookie.token) } },
)

package com.dd3boh.outertune.source.account

import com.dd3boh.outertune.source.netease.neteaseCookie
import com.dd3boh.outertune.source.qq.qqCookie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class MusicAccountCookieTest {
    @Test
    fun neteaseRequiresRealAccountKeyAndKeepsOnlyNecessaryCookies() {
        val cookie = neteaseCookie("Cookie: MUSIC_A=guest; unrelated=drop; MUSIC_U=fixture; __csrf=example")!!
        assertEquals("MUSIC_U=fixture; __csrf=example", cookie.header)
        assertFalse(cookie.toString().contains("fixture"))
        assertNull(neteaseCookie("MUSIC_A=guest; not_MUSIC_U=value"))
        assertNull(neteaseCookie("MUSIC_U=fixture\nOther: value"))
        assertNull(neteaseCookie("fixture-token-000000"))
        assertEquals("MUSIC_U=fixture-token-000000", neteaseCookie("fixture-token-000000", allowBareToken = true)?.header)
    }

    @Test
    fun qqRequiresMusicKeyAndNormalizesBothAccountIdFormats() {
        val qq = qqCookie("qqmusic_key=test-value; qqmusic_uin=o00054321; p_skey=ignore")!!
        assertEquals("54321", qq.uid)
        assertEquals(2, qq.loginType)
        assertEquals("qqmusic_key=test-value; qqmusic_uin=o00054321", qq.header)
        val wechat = qqCookie("qqmusic_key=test-value; uin=o00054321; wxuin=9654321; tmeLoginType=1")!!
        assertEquals("9654321", wechat.uid)
        assertEquals(1, wechat.loginType)
        assertNull(qqCookie("qqmusic_key=test-value; uin=0"))
        assertNull(qqCookie("uin=54321; unrelated_qqmusic_key=test-value"))
    }
}

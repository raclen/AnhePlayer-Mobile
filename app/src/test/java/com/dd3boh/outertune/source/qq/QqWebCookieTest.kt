package com.dd3boh.outertune.source.qq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** 只验证官方网页凭据的纯解析逻辑，不模拟 UI 或真实账号授权。 */
class QqWebCookieTest {
    @Test
    fun webLoginTypesAreOppositeToTheMusicAccountTypes() {
        val qq = qqCookie("qqmusic_key=fixture; login_type=1; qqmusic_uin=54321; wxuin=98765")!!
        assertEquals(2, qq.loginType)
        assertEquals("54321", qq.uid)
        val wechat = qqCookie("qqmusic_key=fixture; login_type=2; qqmusic_uin=54321; wxuin=98765")!!
        assertEquals(1, wechat.loginType)
        assertEquals("98765", wechat.uid)
    }

    @Test
    fun explicitMusicTypeWinsAndQqDoesNotUseAnUnrelatedWechatId() {
        val qq = qqCookie("qqmusic_key=fixture; tmeLoginType=2; login_type=2; uin=o00054321; wxuin=98765")!!
        assertEquals(2, qq.loginType)
        assertEquals("54321", qq.uid)
        assertNull(qqCookie("qqmusic_key=fixture; tmeLoginType=2; wxuin=98765"))
        val wechat = qqCookie("qqmusic_key=fixture; tmeLoginType=1; login_type=1; uin=o00054321; wxuin=98765")!!
        assertEquals(1, wechat.loginType)
        assertEquals("98765", wechat.uid)
    }

    @Test
    fun acceptsOfficialMusicKeyAliasButNotPtloginTickets() {
        val cookie = qqCookie("qm_keyst=fixture; uin=o00054321; login_type=1; p_skey=not_saved")!!
        assertEquals(2, cookie.loginType)
        assertEquals("fixture", cookie.key)
        assertEquals("54321", cookie.uid)
        assertEquals("qqmusic_key=fixture; qm_keyst=fixture; uin=o00054321; login_type=1", cookie.header)
        assertFalse(cookie.header.contains("p_skey"))
        assertNull(qqCookie("uin=o00054321; p_skey=not_saved"))
        assertNull(qqCookie("qm_keyst=fixture\nOther: invalid; uin=o00054321"))
    }

    @Test
    fun prefersTheFinalMusicKeyOverItsAliasAndDefaultsToQqForLegacyCookies() {
        val cookie = qqCookie("qqmusic_key=final_fixture; qm_keyst=older_fixture; qqmusic_uin=o00054321")!!
        assertEquals("final_fixture", cookie.key)
        assertEquals(2, cookie.loginType)
        assertEquals("54321", cookie.uid)
    }

    @Test
    fun recordsBothPreexistingKeysEvenWhenTheOldHeaderIsNotYetACompleteSession() {
        val header = "qm_keyst=older_alias; qqmusic_key=older_main"
        assertNull(qqCookie(header))
        assertEquals(listOf("older_main", "older_alias"), qqMusicKeys(header))
        assertEquals(listOf("same_fixture"), qqMusicKeys("qm_keyst=same_fixture; qqmusic_key=same_fixture"))
    }
}

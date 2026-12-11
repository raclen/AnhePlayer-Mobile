package com.dd3boh.outertune.source.qq

import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 仅验证保留的原生微信扫码协议，不访问真实账号。 */
class QqQrLoginProtocolTest {
    @Test
    fun waitingScannedExpiredAndRefusedDoNotExchangeCredentials() = runBlocking {
        suspend fun poll(code: Int) = QqQrLoginApi.handleWeChatPollResult(response(code)) {
            error("只有明确确认的扫码可以兑换凭证")
        }
        assertEquals(QqQrStatus.Waiting, poll(408))
        assertEquals(QqQrStatus.Scanned, poll(404))
        assertEquals(QqQrStatus.Expired, poll(402))
        assertEquals(QqQrStatus.Expired, poll(403))
        assertTrue(QqQrLoginApi.handleWeChatPollResult(response(405, http = 403)) {
            error("HTTP 失败不能兑换凭证")
        } is QqQrStatus.Failed)
    }

    @Test
    fun confirmedWeChatCodeIsExchangedOnceAndKeepsWeChatLoginType() = runBlocking {
        var exchanges = 0
        val status = QqQrLoginApi.handleWeChatPollResult(response(405, "fixture")) { code ->
            assertEquals("fixture", code)
            exchanges++
            QqLoginData("123456789", "music-key-fixture")
        } as QqQrStatus.Success
        assertEquals(1, exchanges)
        val parsed = qqCookie(status.cookie) ?: error("返回的微信凭证格式无效")
        assertEquals("123456789", parsed.uid)
        assertEquals(1, parsed.loginType)
        assertTrue(parsed.header.contains("wxuin=123456789"))
        assertFalse(status.toString().contains("music-key-fixture"))
    }

    @Test
    fun emptyCodeOrFailedExchangeIsNotSuccess() = runBlocking {
        assertTrue(QqQrLoginApi.handleWeChatPollResult(response(405)) {
            error("没有授权码时不能兑换凭证")
        } is QqQrStatus.Failed)
        assertTrue(QqQrLoginApi.handleWeChatPollResult(response(405, "fixture")) { null } is QqQrStatus.Failed)
    }

    @Test
    fun cookiesAreScopedToTheirHostAndExpiredCookiesAreRemoved() {
        val jar = QqLoginCookieJar()
        val origin = "https://open.weixin.qq.com/connect/qrconnect".toHttpUrl()
        val other = "https://y.qq.com/".toHttpUrl()
        val cookie = Cookie.Builder().name("wx_session").value("fixture")
            .hostOnlyDomain(origin.host).path("/connect/").secure().build()
        jar.saveFromResponse(origin, listOf(cookie))
        assertTrue(jar.loadForRequest(origin).contains(cookie))
        assertTrue(jar.loadForRequest(other).isEmpty())
        assertTrue(jar.loadForRequest("https://open.weixin.qq.com/other".toHttpUrl()).isEmpty())
        val expired = cookie.newBuilder().expiresAt(0).build()
        jar.saveFromResponse(origin, listOf(expired))
        assertNull(jar.value("wx_session"))
    }

    @Test
    fun exchangeRequiresBothBusinessCodesEvenIfCredentialsArePresent() {
        fun response(rootCode: Int, nodeCode: Int) = QqHttpResult(
            200,
            """{"code":$rootCode,"req":{"code":$nodeCode,"data":{"musicid":"123456789","musickey":"music-key-fixture"}}}""".toByteArray(),
            headersOf(),
        )
        val jar = QqLoginCookieJar()
        assertNull(QqQrLoginApi.parseLoginData(response(1, 0), "req", jar))
        assertNull(QqQrLoginApi.parseLoginData(response(0, 1), "req", jar))
        assertNotNull(QqQrLoginApi.parseLoginData(response(0, 0), "req", jar))
    }

    private fun response(code: Int, value: String = "", http: Int = 200) = QqHttpResult(
        http,
        "window.wx_errcode=$code;window.wx_code='$value';".toByteArray(),
        headersOf(),
    )
}

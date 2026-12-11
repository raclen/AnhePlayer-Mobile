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

/** 验证 QQ/微信扫码登录的纯协议逻辑；二维码生成与完整授权仍由真机验收。 */
class QqQrLoginProtocolTest {
    @Test
    fun refusedRequestsStopPollingAndOfferOtherLoginMethods() = runBlocking {
        val response = QqHttpResult(403, byteArrayOf(), headersOf())
        val status = QqQrLoginApi.handleQqPollResult(response) { error("被拒绝的请求不能继续授权") }
        assertTrue(status is QqQrStatus.Failed)
        val message = (status as QqQrStatus.Failed).message
        assertTrue(message.contains("拒绝"))
        assertTrue(message.contains("微信扫码") && message.contains("网页登录"))
    }

    @Test
    fun onlyKnownWaitingAndScannedCodesKeepPolling() = runBlocking {
        suspend fun poll(code: Int): QqQrStatus {
            val callback = "ptuiCB('$code','0','','0','','')".toByteArray()
            return QqQrLoginApi.handleQqPollResult(QqHttpResult(200, callback, headersOf())) {
                error("未授权的请求不能继续登录")
            }
        }
        assertEquals(QqQrStatus.Expired, poll(65))
        assertEquals(QqQrStatus.Waiting, poll(66))
        assertEquals(QqQrStatus.Scanned, poll(67))
        assertTrue(poll(68) is QqQrStatus.Failed)
        assertTrue(poll(123) is QqQrStatus.Failed)
    }

    @Test
    fun finalCookiesAreAcceptedByExistingAccountParser() {
        val qq = QqQrLoginApi.buildQqCookie(QqQrKind.QQ, "123456789", "QQ_KEY")
        val parsedQq = qqCookie(qq) ?: error("QQ cookie 无法解析: $qq")
        assertEquals("123456789", parsedQq.uid)
        assertEquals("QQ_KEY", parsedQq.key)
        assertEquals(2, parsedQq.loginType)
        assertTrue(parsedQq.header.contains("qqmusic_uin=123456789"))

        val wx = QqQrLoginApi.buildQqCookie(QqQrKind.WECHAT, "9876543210123456789", "W_X_KEY")
        val parsedWx = qqCookie(wx) ?: error("微信 cookie 无法解析: $wx")
        assertEquals("9876543210123456789", parsedWx.uid)
        assertEquals("W_X_KEY", parsedWx.key)
        assertEquals(1, parsedWx.loginType)
        assertTrue(parsedWx.header.contains("wxuin=9876543210123456789"))
        assertNull(qqCookie("uin=1; qqmusic_key=missing-uin"))
    }

    @Test
    fun hashesPtloginTokensWithTheSameInt32Semantics() {
        assertEquals(0, QqQrLoginApi.qqHash33(""))
        assertEquals(4282592, QqQrLoginApi.qqHash33("test"))
        assertEquals(108966, QqQrLoginApi.qqHash33("abc"))
    }

    @Test
    fun cookieJarKeepsOnlyMatchingDomainCookies() {
        val jar = QqLoginCookieJar()
        val ptlogin = "https://ssl.ptlogin2.qq.com/ptqrshow".toHttpUrl()
        val graph = "https://graph.qq.com/oauth2.0/authorize".toHttpUrl()
        val qrsig = Cookie.Builder().name("qrsig").value("abc").domain("ptlogin2.qq.com").path("/").build()
        val pskey = Cookie.Builder().name("p_skey").value("def").domain("qq.com").path("/").build()
        jar.saveFromResponse(ptlogin, listOf(qrsig))
        jar.saveFromResponse(graph, listOf(pskey))
        assertEquals("abc", jar.value("qrsig"))
        assertEquals("def", jar.value("p_skey"))
        assertTrue(jar.loadForRequest(ptlogin).any { it.name == "qrsig" })
        assertTrue(jar.loadForRequest(graph).any { it.name == "p_skey" })
        assertEquals(mapOf("qrsig" to "abc", "p_skey" to "def"), jar.values())
        assertNotNull(jar.value("p_skey"))

        val expired = Cookie.Builder().name("qrsig").value("abc").domain("ptlogin2.qq.com").path("/")
            .expiresAt(0).build()
        jar.saveFromResponse(ptlogin, listOf(expired))
        assertNull(jar.value("qrsig"))
    }

    @Test
    fun authorizedPollOnlyAcceptsOfficialCheckSigEndpoint() = runBlocking {
        suspend fun poll(url: String): QqQrStatus {
            val response = "ptuiCB('0','0','$url','0','登录成功','')".toByteArray()
            return QqQrLoginApi.handleQqPollResult(QqHttpResult(200, response, headersOf())) {
                QqQrStatus.Scanned
            }
        }
        assertEquals(QqQrStatus.Scanned, poll("https://ssl.ptlogin2.graph.qq.com/check_sig?service=login"))
        assertEquals(QqQrStatus.Scanned, poll("https://xui.ptlogin2.qq.com/ssl/check_sig?service=login"))
        for (url in listOf(
            "http://ssl.ptlogin2.graph.qq.com/check_sig",
            "https://ssl.ptlogin2.graph.qq.com.evil.example/check_sig",
            "https://graph.qq.com/check_sig",
            "https://ssl.ptlogin2.graph.qq.com:444/check_sig",
            "https://name@ssl.ptlogin2.graph.qq.com/check_sig",
            "https://ssl.ptlogin2.graph.qq.com/other/check_sig",
        )) assertTrue(poll(url) is QqQrStatus.Failed)
    }

    @Test
    fun webContinuationRetainsTransactionStateAndScopedIntermediateCookies() {
        val jar = QqLoginCookieJar()
        val origin = "https://ssl.ptlogin2.graph.qq.com/check_sig".toHttpUrl()
        val pskey = Cookie.Builder().name("p_skey").value("LOGIN_TICKET")
            .domain("graph.qq.com").path("/").secure().httpOnly().build()
        val finalKey = Cookie.Builder().name("qqmusic_key").value("OLD_FINAL_TICKET")
            .domain("qq.com").path("/").build()
        jar.saveFromResponse(origin, listOf(pskey, finalKey))
        val ticket = QqQrTicket(QqQrKind.QQ, "qr", byteArrayOf(), jar,
            oauthState = "01234567-89ab-cdef-0123-456789abcdef")
        val status = QqQrLoginApi.webContinuation(ticket) as QqQrStatus.ContinueInWeb
        val url = status.continuation.url.toHttpUrl()
        assertEquals("graph.qq.com", url.host)
        assertEquals("/oauth2.0/authorize", url.encodedPath)
        assertEquals(ticket.oauthState, url.queryParameter("state"))
        assertEquals("code", url.queryParameter("response_type"))
        assertNull(url.queryParameter("access_token"))
        val seeds = status.continuation.cookies
        assertEquals(1, seeds.size)
        assertEquals("https://ssl.ptlogin2.graph.qq.com/", seeds.single().origin)
        assertTrue(seeds.single().header.contains("domain=graph.qq.com"))
        assertTrue(seeds.single().header.contains("secure"))
        assertTrue(seeds.single().header.contains("httponly"))
        assertFalse(seeds.single().header.contains("OLD_FINAL_TICKET"))
        assertEquals("QqQrWebContinuation", status.continuation.toString())
        assertEquals("QqQrWebCookie", seeds.single().toString())
        assertEquals("QqQrStatus.ContinueInWeb", status.toString())
    }

    @Test
    fun missingOrWrongDomainLoginTicketIsNotAuthorizationSuccess() {
        val jar = QqLoginCookieJar()
        jar.saveFromResponse("https://xui.ptlogin2.qq.com/".toHttpUrl(), listOf(
            Cookie.Builder().name("p_skey").value("WRONG_DOMAIN")
                .domain("ptlogin2.qq.com").path("/").build(),
        ))
        val status = QqQrLoginApi.webContinuation(QqQrTicket(QqQrKind.QQ, "qr", byteArrayOf(), jar))
        assertTrue(status is QqQrStatus.Failed)
        assertTrue((status as QqQrStatus.Failed).message.contains("登录票据"))
    }

    @Test
    fun webSeedsDoNotBroadenDomainsPathsOrImportForeignCookies() {
        val jar = QqLoginCookieJar()
        val source = "https://xui.ptlogin2.qq.com/cgi-bin/xlogin".toHttpUrl()
        val hostCookie = Cookie.Builder().name("pt_login_sig").value("INIT_TICKET")
            .hostOnlyDomain(source.host).path("/cgi-bin/").secure().build()
        jar.saveFromResponse(source, listOf(hostCookie))
        jar.saveFromResponse("https://foreign.example/check_sig".toHttpUrl(), listOf(
            Cookie.Builder().name("p_skey").value("FOREIGN_TICKET")
                .hostOnlyDomain("foreign.example").path("/").build(),
        ))
        val seed = jar.webCookies().single()
        assertEquals("https://xui.ptlogin2.qq.com/cgi-bin/", seed.origin)
        assertTrue(seed.header.contains("path=/cgi-bin/"))
        assertFalse(seed.header.contains("domain="))
        assertFalse(seed.header.contains("FOREIGN_TICKET"))
    }

    @Test
    fun exchangeRequiresBothBusinessCodesEvenIfCredentialsArePresent() {
        fun response(rootCode: String, nodeCode: String) = QqHttpResult(
            200,
            """{"code":$rootCode,"req":{"code":$nodeCode,"data":{"musicid":"123456789","musickey":"MUSIC_TICKET"}}}""".toByteArray(),
            headersOf(),
        )
        val jar = QqLoginCookieJar()
        assertNull(QqQrLoginApi.parseLoginData(response("1", "0"), "req", jar))
        assertNull(QqQrLoginApi.parseLoginData(response("0", "1"), "req", jar))
        assertNotNull(QqQrLoginApi.parseLoginData(response("0", "0"), "req", jar))
    }
}

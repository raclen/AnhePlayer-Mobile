package com.dd3boh.outertune.source.qq

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class QqProfileVerificationTest {
    private val uid = "54321"
    private val cookie = QqCookie("qqmusic_key=fixture", "fixture", uid, 2)

    @Test
    fun requestsCurrentSessionWithoutSupplyingItsUidAndAcceptsMatchingNumericId() {
        val requests = mutableListOf<Request>()
        val profile = verify { request ->
            requests.add(request)
            account(""""uin":"o000$uid","ishost":1,"nick":"示例","headpic":"//cover.example/p.jpg"""")
        }

        val request = requests.single()
        assertEquals("GET", request.method)
        assertEquals("https", request.url.scheme)
        assertEquals("c.y.qq.com", request.url.host)
        assertEquals("/rsc/fcgi-bin/fcg_get_profile_homepage.fcg", request.url.encodedPath)
        assertEquals("0", request.url.queryParameter("userid"))
        assertEquals("0", request.url.queryParameter("hostUin"))
        assertNull(request.url.queryParameter("uin"))
        assertNull(request.url.queryParameter("loginUin"))
        assertEquals(cookie.header, request.header("Cookie"))
        assertEquals(cookie.webCsrf().toString(), request.url.queryParameter("g_tk"))
        assertEquals(QqProfile(uid, "示例", "https://cover.example/p.jpg"), profile)
    }

    @Test
    fun bindsHiddenNumericUinToTheSameServerIdentityAndOnlyDisplaysSelfProfile() {
        val ids = mutableListOf<String?>()
        val profile = verify { request ->
            val userId = request.url.queryParameter("userid")
            ids.add(userId)
            assertEquals(cookie.header, request.header("Cookie"))
            if (userId == "0") selfWithHiddenUin() else account(""""ishost":"1","encrypt_uin":"sample-marker==","nick":"仅作身份核对"""")
        }

        assertEquals(listOf("0", uid), ids)
        assertEquals(QqProfile(uid, "当前用户", null), profile)
    }

    @Test
    fun anonymousOrMalformedCurrentAccountNeverFallsBackToProfileById() {
        var calls = 0
        assertThrows(QqLoginExpired::class.java) {
            verify { calls++; json("""{"code":1000,"data":{}}""") }
        }
        assertEquals(1, calls)

        listOf(json("""{"code":0,"data":{"info":{"nick":"不是当前账号证明"}}}"""), account(""""ishost":1,"uin":0""")).forEach { fixture ->
            calls = 0
            val error = assertThrows(QqProfileVerificationError::class.java) {
                verify { calls++; fixture }
            }
            assertEquals(QqProfileFailure.RESPONSE, error.reason)
            assertEquals(1, calls)
        }
    }

    @Test
    fun wrongNumericIdentityIsRejectedEvenIfAnotherFieldAgrees() {
        var calls = 0
        val error = assertThrows(QqProfileVerificationError::class.java) {
            verify { calls++; account(""""uin":"54322","uin_web":"$uid","ishost":true,"encrypt_uin":"sample-marker=="""") }
        }
        assertEquals(QqProfileFailure.IDENTITY, error.reason)
        assertEquals(1, calls)
    }

    @Test
    fun wrongOpaqueIdOrNonOwnerResultCannotBindTheSession() {
        listOf(
            account(""""ishost":1,"encrypt_uin":"another-marker==""""),
            account(""""ishost":0,"encrypt_uin":"sample-marker==""""),
        ).forEach { second ->
            val error = assertThrows(QqProfileVerificationError::class.java) {
                verify { if (it.url.queryParameter("userid") == "0") selfWithHiddenUin() else second }
            }
            assertEquals(QqProfileFailure.IDENTITY, error.reason)
        }
    }

    @Test
    fun businessFailureKeepsOnlyTheSafeStageAndNumber() {
        val error = assertThrows(QqProfileVerificationError::class.java) {
            verify { json("""{"code":1234,"msg":"不要暴露上游正文"}""") }
        }
        assertEquals(QqProfileFailure.REJECTED, error.reason)
        assertEquals(1234, error.code)
        assertEquals(QqProfileFailure.REJECTED.hint, error.message)
    }

    private fun verify(fetch: suspend (Request) -> JsonObject): QqProfile = runBlocking { QqProfileVerification.verify(cookie, fetch) }

    private fun selfWithHiddenUin() = account(""""uin":0,"uin_web":"0","ishost":true,"encrypt_uin":"sample-marker==","nick":"当前用户"""")

    private fun account(creator: String) = json("""{"code":0,"data":{"creator":{$creator}}}""")

    private fun json(body: String) = Json.parseToJsonElement(body).jsonObject
}

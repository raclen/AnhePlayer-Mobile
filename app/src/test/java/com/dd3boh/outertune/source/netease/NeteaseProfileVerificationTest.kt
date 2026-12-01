package com.dd3boh.outertune.source.netease

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class NeteaseProfileVerificationTest {
    @Test fun `valid profile or fallback account ID confirms login`() = runBlocking {
        val profile = verifyNeteaseProfile { """{"code":200,"profile":{"userId":123,"nickname":"示例"}}""" }.getOrThrow()
        assertEquals("123", profile.userId)
        assertEquals("示例", profile.nickname)
        val fallback = verifyNeteaseProfile { """{"code":200,"profile":null,"account":{"id":"456"}}""" }
        assertEquals("456", fallback.getOrThrow().userId)
    }

    @Test fun `only explicit auth rejection marks the session expired`() = runBlocking {
        assertTrue(verifyNeteaseProfile { """{"code":301}""" }.exceptionOrNull() is NeteaseLoginExpired)
        for (body in listOf("""{"code":200,"account":{"id":0}}""", """{"code":500,"profile":{"userId":123}}""", "not json")) {
            val error = verifyNeteaseProfile { body }.exceptionOrNull()
            assertTrue(error is IOException)
            assertFalse(error is NeteaseLoginExpired)
        }
    }

    @Test fun `network failure returns a safe message`() = runBlocking {
        val result = verifyNeteaseProfile { throw IOException("private upstream detail") }
        assertEquals("未能验证网易云账号，请重试或重新登录", result.exceptionOrNull()?.message)
    }

    @Test fun `timeout releases the request and a new attempt can succeed`() = runBlocking {
        var released = false
        val result = verifyNeteaseProfile(timeoutMillis = 100) {
            try { awaitCancellation() } finally { released = true }
        }
        assertTrue(released)
        assertEquals("验证超时，请检查网络后重试", result.exceptionOrNull()?.message)
        assertTrue(verifyNeteaseProfile { """{"code":200,"account":{"id":7}}""" }.isSuccess)
    }

    @Test(expected = CancellationException::class)
    fun `leaving login does not turn cancellation into a verification error`() {
        runBlocking { verifyNeteaseProfile { throw CancellationException() } }
    }
}

package com.dd3boh.outertune.source.qq

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QqWebCallbackTest {
    private val callback = "https://y.qq.com/portal/wx_redirect.html?login_type=1&state=current_attempt&code=fixture"

    @Test
    fun requiresThisAttemptAndTheOfficialHttpsCallback() {
        assertTrue(QqWebLoginProtocol.isCallback(callback))
        assertTrue(QqWebLoginProtocol.matchesCallback(callback, "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback(callback, "previous_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback(callback, ""))
        assertFalse(QqWebLoginProtocol.matchesCallback(callback.replace("https:", "http:"), "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback(callback.replace("y.qq.com/", "y.qq.com.evil.example/"), "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback(callback.replace("y.qq.com/", "someone@y.qq.com/"), "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback(callback.replace("y.qq.com/", "y.qq.com:444/"), "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback("$callback#state=current_attempt", "current_attempt"))
    }

    @Test
    fun rejectsAmbiguousOrWrongLoginCallbacks() {
        assertFalse(QqWebLoginProtocol.matchesCallback("$callback&state=previous_attempt", "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback("$callback&code=another_fixture", "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback("$callback&login_type=2", "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback(callback.replace("login_type=1", "login_type=2"), "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback(callback.replace("code=fixture", "code="), "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback(callback.replace("/portal/wx_redirect.html", "/unrelated"), "current_attempt"))
    }

    @Test
    fun acceptsAnOfficialFragmentButRejectsConflictingQueryAndFragment() {
        val fragment = "https://y.qq.com/portal/wx_redirect.html?login_type=1#state=current_attempt&code=fixture"
        assertTrue(QqWebLoginProtocol.hasCallbackQuery(callback))
        assertFalse(QqWebLoginProtocol.hasCallbackQuery(fragment.substringBefore('#')))
        assertTrue(QqWebLoginProtocol.matchesCallback(fragment, "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback("$fragment&code=another_fixture", "current_attempt"))
        assertFalse(QqWebLoginProtocol.matchesCallback(callback + "#code=another_fixture", "current_attempt"))
    }
}

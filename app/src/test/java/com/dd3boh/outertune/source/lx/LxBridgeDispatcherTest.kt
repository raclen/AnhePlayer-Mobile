package com.dd3boh.outertune.source.lx

import com.whl.quickjs.wrapper.QuickJSException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LxBridgeDispatcherTest {
    @Test
    fun httpCallbackFailureCompletesOnlyItsOwnRequest() = runBlocking {
        val bridge = BridgeFixture()
        val failed = async(start = CoroutineStart.UNDISPATCHED) { runCatching { bridge.request("musicUrl") } }
        val parallel = async(start = CoroutineStart.UNDISPATCHED) { bridge.request("pic") }
        bridge.runPosted()

        bridge.invoke = { action, _, _ -> if (action == "response") "dispatch_error" else null }
        bridge.dispatcher.dispatch("response", "{}", bridge.keys.getValue("musicUrl"), 500)
        bridge.runPosted()

        assertEquals("洛雪音源解析失败", withTimeout(1_000) { failed.await() }.exceptionOrNull()?.message)
        assertEquals(listOf(Triple("response", "dispatch_error", 500)), bridge.logs)
        assertEquals(listOf("request", "request", "response", "discardOwner"), bridge.invocations)
        assertFalse(parallel.isCompleted)
        bridge.reply("pic")
        assertEquals("true", withTimeout(1_000) { parallel.await() }["status"]?.jsonPrimitive?.content)
    }

    @Test
    fun quickJsExceptionDoesNotEscapeThePostedCallback() = runBlocking {
        val bridge = BridgeFixture()
        bridge.invoke = { action, _, _ ->
            if (action == "request") throw QuickJSException("不应回显的原始异常")
            null
        }
        val failed = async(start = CoroutineStart.UNDISPATCHED) { runCatching { bridge.request("lyric") } }
        bridge.runPosted()

        assertEquals("洛雪音源解析失败", withTimeout(1_000) { failed.await() }.exceptionOrNull()?.message)
        assertEquals(listOf(Triple("request", "quickjs_exception", null)), bridge.logs)
        assertEquals(listOf("request", "discardOwner"), bridge.invocations)
        bridge.invoke = { _, _, _ -> null }
        val next = async(start = CoroutineStart.UNDISPATCHED) { bridge.request("lyric") }
        bridge.runPosted()
        bridge.reply("lyric")
        assertEquals("true", withTimeout(1_000) { next.await() }["status"]?.jsonPrimitive?.content)
    }

    @Test
    fun orphanTimerCannotFailAnUnrelatedRequest() = runBlocking {
        val bridge = BridgeFixture()
        val active = async(start = CoroutineStart.UNDISPATCHED) { bridge.request("musicUrl") }
        bridge.runPosted()
        bridge.invoke = { _, _, _ -> "dispatch_error" }
        bridge.dispatcher.dispatch("__set_timeout__", "1", ownerKey = null)
        bridge.runPosted()

        assertFalse(active.isCompleted)
        assertEquals(listOf(Triple("__set_timeout__", "dispatch_error", null)), bridge.logs)
        bridge.reply("musicUrl")
        assertEquals("true", withTimeout(1_000) { active.await() }["status"]?.jsonPrimitive?.content)
    }

    @Test
    fun rejectedPostFailsAndClosedRuntimeDoesNotDispatchLateCallbacks() = runBlocking {
        val unavailable = BridgeFixture().apply { acceptPosts = false }
        val refused = runCatching { withTimeout(1_000) { unavailable.request("musicUrl") } }
        assertEquals("洛雪音源解析失败", refused.exceptionOrNull()?.message)
        assertEquals(listOf(Triple("request", "queue_unavailable", null)), unavailable.logs)

        val old = BridgeFixture()
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { runCatching { old.request("pic") } }
        old.runPosted()
        old.dispatcher.dispatch("response", "{}", old.keys.getValue("pic"))
        old.dispatcher.close()
        old.runPosted()
        old.dispatcher.dispatch("__set_timeout__", "1", old.keys.getValue("pic"))
        assertEquals("洛雪音源解析失败", withTimeout(1_000) { waiting.await() }.exceptionOrNull()?.message)
        assertEquals(listOf("request"), old.invocations)
        assertTrue(old.tasks.isEmpty())
    }

    @Test
    fun cancellationBeforeDispatchDoesNotStartTheScriptRequest() = runBlocking {
        val bridge = BridgeFixture()
        val cancelled = async(start = CoroutineStart.UNDISPATCHED) { bridge.request("musicUrl") }
        cancelled.cancelAndJoin()
        bridge.runPosted()
        assertTrue(bridge.invocations.isEmpty())
    }

    @Test
    fun cancelledOwnerReleasesOnlyItsCallsAndDropsLateCallbacks() = runBlocking {
        val bridge = BridgeFixture()
        val first = async(start = CoroutineStart.UNDISPATCHED) { bridge.request("musicUrl") }
        val second = async(start = CoroutineStart.UNDISPATCHED) { bridge.request("pic") }
        bridge.runPosted()
        val client = OkHttpClient()
        val request = Request.Builder().url("https://example.invalid").build()
        val cancelledCall = client.newCall(request)
        val otherCall = client.newCall(request)
        val initCall = client.newCall(request)
        val owner = bridge.keys.getValue("musicUrl")
        assertTrue(bridge.dispatcher.trackHttpCall("1", owner, cancelledCall))
        assertTrue(bridge.dispatcher.trackHttpCall("2", bridge.keys.getValue("pic"), otherCall))
        assertTrue(bridge.dispatcher.trackHttpCall("3", null, initCall))
        bridge.dispatcher.dispatch("response", "{}", owner)
        first.cancelAndJoin()
        bridge.runPosted()
        assertTrue(cancelledCall.isCanceled())
        assertFalse(bridge.dispatcher.completeHttpCall("1", cancelledCall))
        assertFalse(bridge.dispatcher.trackHttpCall("4", owner, client.newCall(request)))
        assertFalse(otherCall.isCanceled())
        assertFalse(initCall.isCanceled())
        assertEquals(listOf("request", "request", "discardOwner"), bridge.invocations)
        bridge.dispatcher.cancelHttpCall("2")
        assertTrue(otherCall.isCanceled())
        assertFalse(second.isCompleted)
        bridge.reply("pic")
        second.await()
        bridge.dispatcher.close()
        assertTrue(initCall.isCanceled())
    }

    private class BridgeFixture {
        val tasks = ArrayDeque<Runnable>()
        val keys = mutableMapOf<String, String>()
        val logs = mutableListOf<Triple<String, String, Int?>>()
        val invocations = mutableListOf<String>()
        var acceptPosts = true
        var invoke: (String, String, String?) -> Any? = { _, _, _ -> null }
        val dispatcher = LxBridgeDispatcher(
            post = { task ->
                if (acceptPosts) tasks.addLast(task)
                acceptPosts
            },
            invoke = { action, payload, ownerKey ->
                invocations += action
                if (action == "request" && ownerKey != null) {
                    val request = lxJson.parseToJsonElement(payload).jsonObject
                    assertEquals(ownerKey, request.getValue("requestKey").jsonPrimitive.content)
                    keys[request.getValue("data").jsonObject.getValue("action").jsonPrimitive.content] = ownerKey
                }
                invoke(action, payload, ownerKey)
            },
            logFailure = { action, reason, status -> logs += Triple(action, reason, status) },
        )

        suspend fun request(action: String): JsonObject = dispatcher.request(buildJsonObject { put("action", action) })

        fun reply(action: String) = dispatcher.respond(buildJsonObject {
            put("requestKey", keys.getValue(action))
            put("status", true)
        })

        fun runPosted() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }
    }
}

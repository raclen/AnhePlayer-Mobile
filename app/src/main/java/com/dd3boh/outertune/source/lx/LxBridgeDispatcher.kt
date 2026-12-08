package com.dd3boh.outertune.source.lx

import com.whl.quickjs.wrapper.QuickJSException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import java.util.UUID

/** 每个 QuickJS 实例独立持有请求；HTTP 和定时器回调只能结束已知的所属请求。 */
internal class LxBridgeDispatcher(
    private val post: (Runnable) -> Boolean,
    private val invoke: (action: String, payload: String, ownerKey: String?) -> Any?,
    private val logFailure: (action: String, reason: String, httpStatus: Int?) -> Unit,
) {
    private class Pending(val reply: CompletableDeferred<JsonObject>, var started: Boolean = false)
    private data class HttpCall(val ownerKey: String?, val call: Call)

    private val lock = Any()
    private val pending = mutableMapOf<String, Pending>()
    private val httpCalls = mutableMapOf<String, HttpCall>()

    @Volatile
    private var closed = false

    suspend fun request(data: JsonObject): JsonObject {
        val requestKey = UUID.randomUUID().toString()
        val reply = CompletableDeferred<JsonObject>()
        synchronized(lock) {
            check(!closed) { "洛雪音源解析失败" }
            pending[requestKey] = Pending(reply)
        }
        try {
            val payload = buildJsonObject {
                put("requestKey", requestKey)
                put("data", data)
            }
            dispatch("request", payload.toString(), requestKey)
            return reply.await()
        } finally {
            finish(requestKey)
        }
    }

    fun respond(response: JsonObject) {
        val requestKey = (response["requestKey"] as? JsonPrimitive)?.contentOrNull ?: return
        finish(requestKey)?.complete(response)
    }

    fun trackHttpCall(requestKey: String, ownerKey: String?, call: Call): Boolean = synchronized(lock) {
        if (closed || ownerKey != null && ownerKey !in pending || requestKey in httpCalls) {
            false
        } else {
            httpCalls[requestKey] = HttpCall(ownerKey, call)
            true
        }
    }

    fun completeHttpCall(requestKey: String, call: Call): Boolean = synchronized(lock) {
        if (httpCalls[requestKey]?.call !== call) false else {
            httpCalls.remove(requestKey)
            true
        }
    }

    fun cancelHttpCall(requestKey: String) {
        synchronized(lock) { httpCalls.remove(requestKey) }?.call?.cancel()
    }

    fun dispatch(action: String, payload: String, ownerKey: String?, httpStatus: Int? = null) {
        if (closed) {
            fail(ownerKey)
            return
        }
        val posted = post(Runnable {
            if (closed) return@Runnable fail(ownerKey)
            if (ownerKey != null && !synchronized(lock) {
                    pending[ownerKey]?.let {
                        if (action == "request") it.started = true
                        true
                    } ?: false
                }) return@Runnable
            val reason = try {
                when (val status = invoke(action, payload, ownerKey)) {
                    null -> return@Runnable
                    "dispatch_error", "invalid_payload", "invalid_key", "unknown_action" -> status.toString()
                    else -> "unexpected_result"
                }
            } catch (_: QuickJSException) {
                "quickjs_exception"
            } catch (_: Exception) {
                "native_exception"
            }
            logFailure(action, reason, httpStatus)
            fail(ownerKey)
        })
        if (!posted) {
            logFailure(action, "queue_unavailable", httpStatus)
            fail(ownerKey)
        }
    }

    fun close() {
        val (replies, calls) = synchronized(lock) {
            closed = true
            val current = pending.values.toList() to httpCalls.values.toList()
            pending.clear()
            httpCalls.clear()
            current
        }
        calls.forEach { it.call.cancel() }
        replies.forEach { it.reply.completeExceptionally(IllegalStateException("洛雪音源解析失败")) }
    }

    private fun finish(ownerKey: String): CompletableDeferred<JsonObject>? {
        val (request, calls) = synchronized(lock) {
            val request = pending.remove(ownerKey) ?: return null
            val calls = httpCalls.values.filter { it.ownerKey == ownerKey }
            httpCalls.values.removeAll { it.ownerKey == ownerKey }
            request to calls
        }
        calls.forEach { it.call.cancel() }
        if (request.started && !closed) {
            val payload = JsonPrimitive(ownerKey).toString()
            // JS 回调表只能在所属 QuickJS 线程上清理。这里不再关联已完成的等待任务。
            dispatch("discardOwner", payload, ownerKey = null)
        }
        return request.reply
    }

    private fun fail(ownerKey: String?) {
        // 无法识别归属时不要误伤并发请求；调用方仍有自己的超时。
        if (ownerKey != null) {
            finish(ownerKey)?.completeExceptionally(IllegalStateException("洛雪音源解析失败"))
        }
    }
}

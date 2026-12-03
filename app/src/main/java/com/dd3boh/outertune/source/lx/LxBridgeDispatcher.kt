package com.dd3boh.outertune.source.lx

import com.whl.quickjs.wrapper.QuickJSException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** 每个 QuickJS 实例独立持有请求；HTTP 和定时器回调只能结束已知的所属请求。 */
internal class LxBridgeDispatcher(
    private val post: (Runnable) -> Boolean,
    private val invoke: (action: String, payload: String, ownerKey: String?) -> Any?,
    private val logFailure: (action: String, reason: String, httpStatus: Int?) -> Unit,
) {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()

    @Volatile
    private var closed = false

    suspend fun request(data: JsonObject): JsonObject {
        val requestKey = UUID.randomUUID().toString()
        val reply = CompletableDeferred<JsonObject>()
        pending[requestKey] = reply
        try {
            val payload = buildJsonObject {
                put("requestKey", requestKey)
                put("data", data)
            }
            dispatch("request", payload.toString(), requestKey)
            return reply.await()
        } finally {
            pending.remove(requestKey)
        }
    }

    fun respond(response: JsonObject) {
        val requestKey = (response["requestKey"] as? JsonPrimitive)?.contentOrNull ?: return
        pending.remove(requestKey)?.complete(response)
    }

    fun dispatch(action: String, payload: String, ownerKey: String?, httpStatus: Int? = null) {
        if (closed) {
            fail(ownerKey)
            return
        }
        val posted = post(Runnable {
            if (closed) return@Runnable fail(ownerKey)
            if (action == "request" && (ownerKey == null || !pending.containsKey(ownerKey))) return@Runnable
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
        closed = true
        pending.keys.forEach(::fail)
    }

    private fun fail(ownerKey: String?) {
        // 无法识别归属时不要误伤并发请求；调用方仍有自己的超时。
        if (ownerKey != null) {
            pending.remove(ownerKey)?.completeExceptionally(IllegalStateException("洛雪音源解析失败"))
        }
    }
}

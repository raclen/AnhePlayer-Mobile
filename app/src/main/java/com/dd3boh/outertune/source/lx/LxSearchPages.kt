package com.dd3boh.outertune.source.lx

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 搜索页缓存只保留进程内的成功结果。时钟使用单调时间，避免系统校时改变有效期。 */
internal class LxSearchPages(
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
    private val load: suspend (String, LxSearchSource, Int) -> LxPage<LxMusicInfo>,
) {
    private data class Key(val source: LxSearchSource, val query: String, val page: Int)
    private data class Entry(val value: LxPage<LxMusicInfo>, val createdAt: Long)

    private val cache = LinkedHashMap<Key, Entry>(CACHE_CAPACITY, 0.75f, true)

    suspend fun searchPage(query: String, source: LxSearchSource, page: Int): Result<LxPage<LxMusicInfo>> {
        val context = currentCoroutineContext()
        context.ensureActive()
        val normalized = query.trim()
        if (normalized.isEmpty()) return Result.failure(IllegalStateException("搜索关键词不能为空"))
        if (page <= 0) return Result.failure(IllegalArgumentException("搜索页码无效"))
        if (source == LxSearchSource.QISHUI && page != 1) {
            return Result.failure(IllegalStateException("汽水暂不支持加载更多"))
        }

        val key = Key(source, normalized, page)
        val cached = synchronized(cache) {
            context.ensureActive()
            val now = nowMillis()
            cache.entries.removeAll { now - it.value.createdAt !in 0 until CACHE_TTL_MS }
            cache[key]?.value
        }
        if (cached != null) return Result.success(cached)

        return try {
            // 网络请求在锁外执行，调用方独立取消。同键的并发成功结果保留已写入的那份。
            val result = load(normalized, source, page)
            synchronized(cache) {
                context.ensureActive()
                val now = nowMillis()
                cache.entries.removeAll { now - it.value.createdAt !in 0 until CACHE_TTL_MS }
                if (key !in cache) {
                    cache[key] = Entry(result, now)
                    if (cache.size > CACHE_CAPACITY) cache.remove(cache.keys.first())
                }
            }
            Result.success(result)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            context.ensureActive()
            // HTTP/JSON 异常可能携带完整 URL、请求参数或响应片段。
            Result.failure(IllegalStateException("${source.displayName}搜索失败，请稍后重试"))
        }
    }

    private companion object {
        const val CACHE_TTL_MS = 300_000L
        const val CACHE_CAPACITY = 20
    }
}

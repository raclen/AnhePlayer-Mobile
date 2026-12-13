package com.dd3boh.outertune.source.lx

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class LxSearchPagesTest {
    @Test
    fun keysIncludeProviderNormalizedQueryAndPage() = runBlocking {
        val calls = mutableListOf<Triple<LxSearchSource, String, Int>>()
        val search = LxSearchPages(nowMillis = { 0L }) { query, source, page ->
            calls += Triple(source, query, page)
            result(source, "${calls.size}")
        }

        val first = search.searchPage(" 夜曲 ", LxSearchSource.QQ, 1).getOrThrow()
        assertSame(first, search.searchPage("夜曲", LxSearchSource.QQ, 1).getOrThrow())
        assertEquals("wy_2", search.searchPage("夜曲", LxSearchSource.NETEASE, 1).getOrThrow().items.single().id)
        assertEquals("tx_3", search.searchPage("夜曲", LxSearchSource.QQ, 2).getOrThrow().items.single().id)
        assertEquals("tx_4", search.searchPage("七里香", LxSearchSource.QQ, 1).getOrThrow().items.single().id)
        assertEquals(
            listOf(
                Triple(LxSearchSource.QQ, "夜曲", 1),
                Triple(LxSearchSource.NETEASE, "夜曲", 1),
                Triple(LxSearchSource.QQ, "夜曲", 2),
                Triple(LxSearchSource.QQ, "七里香", 1),
            ),
            calls,
        )
    }

    @Test
    fun emptySuccessExpiresFiveMinutesAfterLoadWithoutExtendingOnHit() = runBlocking {
        var now = 0L
        var calls = 0
        val search = LxSearchPages(nowMillis = { now }) { _, source, _ ->
            if (++calls == 1) {
                now += 11L
                LxPage(emptyList(), false)
            } else {
                result(source, "fresh")
            }
        }

        assertTrue(search.searchPage("夜曲", LxSearchSource.QQ, 1).getOrThrow().items.isEmpty())
        now = 300_010L
        assertTrue(search.searchPage("夜曲", LxSearchSource.QQ, 1).getOrThrow().items.isEmpty())
        assertEquals(1, calls)
        now++
        assertEquals("tx_fresh", search.searchPage("夜曲", LxSearchSource.QQ, 1).getOrThrow().items.single().id)
        assertEquals(2, calls)
    }

    @Test
    fun keepsTwentyEntriesAndEvictsLeastRecentlyUsed() = runBlocking {
        val loads = mutableListOf<String>()
        val search = LxSearchPages(nowMillis = { 0L }) { query, source, _ ->
            loads += query
            result(source, query)
        }

        for (i in 1..20) search.searchPage("q$i", LxSearchSource.QQ, 1).getOrThrow()
        for (i in 1..20) search.searchPage("q$i", LxSearchSource.QQ, 1).getOrThrow()
        assertEquals(20, loads.size)
        search.searchPage("q1", LxSearchSource.QQ, 1).getOrThrow()
        search.searchPage("q21", LxSearchSource.QQ, 1).getOrThrow()
        search.searchPage("q1", LxSearchSource.QQ, 1).getOrThrow()
        assertEquals(21, loads.size)
        search.searchPage("q2", LxSearchSource.QQ, 1).getOrThrow()
        assertEquals(listOf("q21", "q2"), loads.takeLast(2))
    }

    @Test
    fun onlyCallsSelectedProviderAndDoesNotCacheOrExposeFailures() = runBlocking {
        val loads = mutableListOf<LxSearchSource>()
        val search = LxSearchPages(nowMillis = { 0L }) { query, source, _ ->
            loads += source
            if (source == LxSearchSource.QQ && loads.count { it == source } == 1) {
                throw IOException("https://example.com?token=secret&query=$query; response=private")
            }
            result(source, "success")
        }

        search.searchPage("私密查询", LxSearchSource.KUGOU, 1).getOrThrow()
        val error = search.searchPage("私密查询", LxSearchSource.QQ, 1).exceptionOrNull()!!
        assertEquals("QQ 音乐搜索失败，请稍后重试", error.message)
        assertNull(error.cause)
        assertTrue(error.suppressed.isEmpty())
        assertEquals(listOf(LxSearchSource.KUGOU, LxSearchSource.QQ), loads)
        val success = search.searchPage("私密查询", LxSearchSource.QQ, 1).getOrThrow()
        assertEquals("tx_success", success.items.single().id)
        assertSame(success, search.searchPage("私密查询", LxSearchSource.QQ, 1).getOrThrow())
        assertEquals(listOf(LxSearchSource.KUGOU, LxSearchSource.QQ, LxSearchSource.QQ), loads)
    }

    @Test
    fun validatesInputsBeforeLoadingIncludingQishuiSinglePage() = runBlocking {
        val search = LxSearchPages { _, _, _ -> throw AssertionError("不应请求上游") }
        assertEquals("搜索关键词不能为空", search.searchPage("  ", LxSearchSource.QQ, 1).exceptionOrNull()?.message)
        assertEquals("搜索页码无效", search.searchPage("夜曲", LxSearchSource.QQ, 0).exceptionOrNull()?.message)
        assertEquals("汽水暂不支持加载更多", search.searchPage("夜曲", LxSearchSource.QISHUI, 2).exceptionOrNull()?.message)
    }

    @Test
    fun cancelledLoadCannotPopulateCacheEvenIfLoaderReturnsAValue() = runBlocking {
        var calls = 0
        val search = LxSearchPages(nowMillis = { 0L }) { _, source, _ ->
            val id = if (++calls == 1) {
                currentCoroutineContext().cancel(CancellationException("cancelled"))
                "cancelled"
            } else {
                "fresh"
            }
            result(source, id)
        }

        val cancelled = async { search.searchPage("夜曲", LxSearchSource.QQ, 1) }
        cancelled.join()
        assertTrue(cancelled.isCancelled)
        assertEquals("tx_fresh", search.searchPage("夜曲", LxSearchSource.QQ, 1).getOrThrow().items.single().id)
        assertEquals(2, calls)
    }

    @Test
    fun concurrentRequestKeepsItsOwnCancellationAndSuccessfulCacheEntry() = runBlocking {
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val search = LxSearchPages(nowMillis = { 0L }) { _, source, _ ->
            if (calls.incrementAndGet() == 1) {
                firstStarted.complete(Unit)
                releaseFirst.await()
                result(source, "cancelled")
            } else {
                result(source, "success")
            }
        }

        val first = async(Dispatchers.Default) { search.searchPage("夜曲", LxSearchSource.QQ, 1) }
        firstStarted.await()
        val second = async(Dispatchers.Default) { search.searchPage("夜曲", LxSearchSource.QQ, 1).getOrThrow() }
        val successfulPage = second.await()
        assertFalse(first.isCompleted)
        first.cancelAndJoin()
        assertTrue(first.isCancelled)
        assertSame(successfulPage, search.searchPage("夜曲", LxSearchSource.QQ, 1).getOrThrow())
        assertEquals("tx_success", successfulPage.items.single().id)
        assertEquals(2, calls.get())
    }

    @Test
    fun propagatesThrownCancellationAndDoesNotCacheIt() = runBlocking {
        val cancelled = CancellationException("cancelled")
        var calls = 0
        val search = LxSearchPages(nowMillis = { 0L }) { _, source, _ ->
            if (++calls == 1) throw cancelled
            result(source, "fresh")
        }
        assertSame(cancelled, runCatching { search.searchPage("夜曲", LxSearchSource.QQ, 1) }.exceptionOrNull())
        assertEquals("tx_fresh", search.searchPage("夜曲", LxSearchSource.QQ, 1).getOrThrow().items.single().id)
        assertEquals(2, calls)
    }

    @Test
    fun expiresAnEntryIfTheInjectedClockMovesBackwards() = runBlocking {
        var now = 100L
        var calls = 0
        val search = LxSearchPages(nowMillis = { now }) { _, source, _ -> result(source, "${++calls}") }
        search.searchPage("夜曲", LxSearchSource.QQ, 1).getOrThrow()
        now--
        assertEquals("tx_2", search.searchPage("夜曲", LxSearchSource.QQ, 1).getOrThrow().items.single().id)
        assertEquals(2, calls)
    }

    private fun result(source: LxSearchSource, id: String) = LxPage(
        listOf(LxMusicInfo("${source.sourceId}_$id", id, "歌曲", "歌手", source.sourceId, meta = LxMusicMeta(id))),
        false,
    )
}

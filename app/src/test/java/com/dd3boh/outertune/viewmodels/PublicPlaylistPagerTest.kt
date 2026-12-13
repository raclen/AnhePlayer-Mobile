package com.dd3boh.outertune.viewmodels

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicPlaylistPagerTest {
    private fun song(id: String) = MediaMetadata(
        id = id,
        title = id,
        artists = emptyList(),
        duration = 120,
        genre = null,
    )

    private fun page(vararg ids: String, hasMore: Boolean = true) = LxPage(ids.map(::song), hasMore)

    private fun MutableStateFlow<OnlinePlaylistState>.ids() = value.songs.map { it.id }

    @Test
    fun refreshReplacesLoadedPagesAndContinuesFromTheNewFirstPage() = runBlocking {
        val state = MutableStateFlow(OnlinePlaylistState())
        val requests = mutableListOf<Pair<Int, Boolean>>()
        var refreshed = false
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { number, force ->
            requests += number to force
            if (force) refreshed = true
            when {
                force -> page("new-1", "new-1", "new-2")
                refreshed -> page("new-2", "new-3", hasMore = false)
                number == 1 -> page("old-1", "old-1")
                else -> page("old-1", "old-2")
            }
        }

        pager.loadMore()
        pager.loadMore()
        assertEquals(listOf("old-1", "old-2"), state.ids())
        assertEquals(2, state.value.page)
        val originalSongs = state.value.songs

        pager.refresh()
        assertEquals(listOf("new-1", "new-2"), state.ids())
        assertEquals(1, state.value.page)
        assertEquals(listOf("old-1", "old-2"), originalSongs.map { it.id })
        pager.loadMore()
        assertEquals(listOf("new-1", "new-2", "new-3"), state.ids())
        assertFalse(state.value.hasMore)
        assertEquals(listOf(1 to false, 2 to false, 1 to true, 2 to false), requests)
    }

    @Test
    fun failedRefreshKeepsSongsPageAndPaginationErrorAndAllowsRefreshRetry() = runBlocking {
        val previous = OnlinePlaylistState(
            songs = listOf(song("old-1"), song("old-2")),
            page = 2,
            hasMore = true,
            error = "下一页加载失败",
        )
        val state = MutableStateFlow(previous)
        var attempts = 0
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { number, force ->
            assertEquals(1, number)
            assertTrue(force)
            if (++attempts == 1) error("暂时无法刷新")
            page("fresh", hasMore = false)
        }

        pager.refresh()
        assertSame(previous.songs, state.value.songs)
        assertEquals(2, state.value.page)
        assertTrue(state.value.hasMore)
        assertEquals(previous.error, state.value.error)
        assertEquals("暂时无法刷新", state.value.refreshError)
        assertFalse(state.value.refreshing)
        assertFalse(state.value.loading)

        pager.refresh()
        assertEquals(listOf("fresh"), state.ids())
        assertNull(state.value.refreshError)
        assertNull(state.value.error)
        assertEquals(1, state.value.page)
        assertEquals(2, attempts)
    }

    @Test
    fun repeatedRefreshAndLoadMoreAreIgnoredWhileRefreshing() = runBlocking {
        val result = CompletableDeferred<LxPage<MediaMetadata>>()
        val state = MutableStateFlow(OnlinePlaylistState(songs = listOf(song("old")), page = 1, hasMore = true))
        var requests = 0
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { _, force ->
            requests++
            assertTrue(force)
            result.await()
        }

        pager.refresh()
        pager.refresh()
        pager.loadMore()
        assertEquals(1, requests)
        assertEquals(listOf("old"), state.ids())
        assertTrue(state.value.refreshing)
        assertFalse(state.value.loading)
        result.complete(page("fresh"))
        assertEquals(listOf("fresh"), state.ids())
        assertFalse(state.value.refreshing)
    }

    @Test
    fun refreshDiscardsALateCancelledPaginationResponse() = runBlocking {
        val lateResponse = CompletableDeferred<LxPage<MediaMetadata>>()
        val state = MutableStateFlow(OnlinePlaylistState(songs = listOf(song("old")), page = 1, hasMore = true))
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { number, force ->
            if (force) page("fresh") else {
                assertEquals(2, number)
                try {
                    lateResponse.await()
                } catch (_: CancellationException) {
                    // 模拟底层不配合取消，仍然迟到的网络回调。
                    withContext(NonCancellable) { lateResponse.await() }
                }
            }
        }

        pager.loadMore()
        assertTrue(state.value.loading)
        pager.refresh()
        lateResponse.complete(page("obsolete"))
        assertEquals(listOf("fresh"), state.ids())
        assertEquals(1, state.value.page)
        assertNull(state.value.error)
        assertFalse(state.value.loading)
        assertFalse(state.value.refreshing)
    }

    @Test
    fun refreshDiscardsALateCancelledPaginationError() = runBlocking {
        val failLate = CompletableDeferred<Unit>()
        val state = MutableStateFlow(OnlinePlaylistState(songs = listOf(song("old")), page = 1, hasMore = true))
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { _, force ->
            if (force) page("fresh") else {
                try {
                    failLate.await()
                } catch (_: CancellationException) {
                    withContext(NonCancellable) { failLate.await() }
                }
                error("过时的分页错误")
            }
        }

        pager.loadMore()
        pager.refresh()
        failLate.complete(Unit)
        assertEquals(listOf("fresh"), state.ids())
        assertNull(state.value.error)
        assertNull(state.value.refreshError)
    }

    @Test
    fun refreshWorksAfterTheLastPageAndSuccessfulEmptyRefreshIsACompleteList() = runBlocking {
        val state = MutableStateFlow(OnlinePlaylistState(songs = listOf(song("old")), page = 3, hasMore = false))
        var requests = 0
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { number, force ->
            requests++
            assertEquals(1, number)
            assertTrue(force)
            page(hasMore = false)
        }

        pager.loadMore()
        assertEquals(0, requests)
        pager.refresh()
        pager.loadMore()
        assertTrue(state.value.songs.isEmpty())
        assertEquals(1, state.value.page)
        assertFalse(state.value.hasMore)
        assertEquals(1, requests)
    }

    @Test
    fun paginationFailureDoesNotAdvanceThePageAndManualRetryUsesTheSamePage() = runBlocking {
        val state = MutableStateFlow(OnlinePlaylistState(songs = listOf(song("old")), page = 1, hasMore = true, refreshError = "旧刷新错误"))
        val pending = CompletableDeferred<LxPage<MediaMetadata>>()
        var requests = 0
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { number, force ->
            assertEquals(2, number)
            assertFalse(force)
            if (++requests == 1) pending.await() else page("next", hasMore = false)
        }

        pager.loadMore()
        pager.loadMore()
        assertEquals(1, requests)
        assertNull(state.value.refreshError)
        pending.completeExceptionally(IllegalStateException("分页失败"))
        assertEquals(1, state.value.page)
        assertEquals(listOf("old"), state.ids())
        assertEquals("分页失败", state.value.error)
        pager.loadMore()
        assertEquals(listOf("old", "next"), state.ids())
        assertEquals(2, state.value.page)
        assertNull(state.value.error)
        assertEquals(2, requests)
    }

    @Test
    fun loadRemainingAppendsEveryPageSoPlayAllCoversTheWholeCatalog() = runBlocking {
        val state = MutableStateFlow(OnlinePlaylistState())
        val requests = mutableListOf<Int>()
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { number, force ->
            assertFalse(force)
            requests += number
            when (number) {
                1 -> page("1", "2", hasMore = true)
                2 -> page("2", "3", hasMore = true)
                else -> page("3", "4", hasMore = false)
            }
        }

        pager.loadMore()
        val outcome = pager.loadRemaining()

        assertEquals(listOf(1, 2, 3), requests)
        assertEquals(listOf("1", "2", "3", "4"), outcome.songs.map { it.id })
        assertNull(outcome.notice)
        assertEquals(listOf("1", "2", "3", "4"), state.ids())
        assertEquals(3, state.value.page)
        assertFalse(state.value.hasMore)
        assertFalse(state.value.loading)
    }

    @Test
    fun loadRemainingKeepsLoadedSongsAndReportsNoticeWhenAPageFails() = runBlocking {
        val state = MutableStateFlow(OnlinePlaylistState())
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { number, _ ->
            when (number) {
                1 -> page("1", hasMore = true)
                else -> error("网络中断")
            }
        }

        pager.loadMore()
        val outcome = pager.loadRemaining()

        assertEquals(listOf("1"), outcome.songs.map { it.id })
        assertTrue(outcome.notice!!.contains("网络中断"))
        assertEquals(listOf("1"), state.ids())
        assertEquals(1, state.value.page)
        assertEquals("网络中断", state.value.error)
    }

    @Test
    fun loadRemainingStopsAtThePageCapAndSaysSo() = runBlocking {
        // 上游一直宣称还有下一页，补齐必须在页数上限处停下并提示用户。
        val state = MutableStateFlow(OnlinePlaylistState(songs = listOf(song("seed")), page = 1, hasMore = true))
        var requests = 0
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { number, _ ->
            requests++
            page("song-$number", hasMore = true)
        }

        val outcome = pager.loadRemaining()

        assertEquals(MAX_LOAD_ALL_PAGES, requests)
        assertEquals(MAX_LOAD_ALL_PAGES + 1, outcome.songs.size)
        assertTrue(outcome.notice!!.contains("曲目过多"))
        assertFalse(state.value.loading)
    }

    @Test
    fun loadRemainingStopsWhenARefreshRunsDuringTheFill() = runBlocking {
        val state = MutableStateFlow(OnlinePlaylistState(songs = listOf(song("old")), page = 1, hasMore = true))
        lateinit var pager: PublicPlaylistPager
        var refreshed = false
        pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { number, force ->
            if (force) {
                refreshed = true
                page("fresh", hasMore = false)
            } else {
                assertEquals(2, number)
                // 补齐途中用户下拉刷新：补齐必须让位，用刷新后的目录。
                pager.refresh()
                page("stale", hasMore = true)
            }
        }

        val outcome = pager.loadRemaining()

        assertTrue(refreshed)
        assertEquals(listOf("old"), outcome.songs.map { it.id })
        assertEquals(listOf("fresh"), state.ids())
        assertFalse(state.value.loading)
        assertFalse(state.value.refreshing)
    }

    @Test
    fun loadRemainingAfterAFinishedListRequestsNothingMore() = runBlocking {
        val state = MutableStateFlow(OnlinePlaylistState(songs = listOf(song("a")), page = 2, hasMore = false))
        var requests = 0
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { _, _ ->
            requests++
            page(hasMore = false)
        }

        val outcome = pager.loadRemaining()

        assertEquals(0, requests)
        assertEquals(listOf("a"), outcome.songs.map { it.id })
        assertNull(outcome.notice)
    }

    @Test
    fun failedRefreshDuringPaginationKeepsTheOldCommittedSnapshot() = runBlocking {
        val lateResponse = CompletableDeferred<LxPage<MediaMetadata>>()
        val state = MutableStateFlow(OnlinePlaylistState(songs = listOf(song("old")), page = 1, hasMore = true))
        val pager = PublicPlaylistPager(CoroutineScope(coroutineContext + Dispatchers.Unconfined), state, "加载失败") { _, force ->
            if (force) error("刷新失败") else {
                try {
                    lateResponse.await()
                } catch (_: CancellationException) {
                    withContext(NonCancellable) { lateResponse.await() }
                }
            }
        }

        pager.loadMore()
        pager.refresh()
        lateResponse.complete(page("obsolete"))
        assertEquals(listOf("old"), state.ids())
        assertEquals(1, state.value.page)
        assertTrue(state.value.hasMore)
        assertFalse(state.value.loading)
        assertFalse(state.value.refreshing)
        assertEquals("刷新失败", state.value.refreshError)
    }
}

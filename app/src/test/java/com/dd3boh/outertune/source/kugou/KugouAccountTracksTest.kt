package com.dd3boh.outertune.source.kugou

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class KugouAccountTracksTest {
    private fun page(positions: List<Int?>, total: Int?, start: Int = 0): KugouAccountTrackPage =
        KugouAccountPlaylistProtocol.songs(buildJsonObject {
            put("status", 1)
            put("data", buildJsonObject {
                if (total != null) put("count", total)
                put("info", buildJsonArray {
                    positions.forEachIndexed { index, position ->
                        add(buildJsonObject {
                            put("fileid", start + index)
                            put("songname", (start + index).toString())
                            put("hash", "0123456789abcdef0123456789abcdef")
                            if (position != null) {
                                if (index % 2 == 0) put("sort", position) else put("sort", position.toString())
                            }
                        })
                    }
                })
            })
        })

    @Test fun reversePagesStartAtTheRealHeadAndReuseFirstPage() = runBlocking {
        for (count in listOf(31, 60, 61, 90, 100)) {
            val pages = (count - 1 downTo 0).chunked(30).mapIndexed { i, positions -> page(positions, count, i * 30) }
            val requests = mutableListOf<Int>()
            var loaded = KugouAccountTracks()
            while (loaded.pagination.hasMore) {
                loaded = loaded.loadMore { requests.add(it); pages[it - 1] }
                assertTrue(loaded.songs.size >= 30)
                assertEquals((count - 1 downTo count - loaded.songs.size).toList(), loaded.songs.map { it.title.toInt() })
                assertEquals(loaded.songs.size.toLong(), loaded.pagination.rawCount)
            }
            assertEquals(listOf(1) + (pages.size downTo 2), requests)
            assertEquals(count, loaded.songs.size)
            assertEquals(pages.flatMap { it.items }.inPlaylistOrder(), loaded.songs)
        }
    }

    @Test fun laterPositionsMoveBeforeFirstPageWithoutMutatingPreviousQueue() = runBlocking {
        val first = page((1..30).toList(), 32)
        val last = page(listOf(0, 7), 32, 30)
        val before = KugouAccountTracks().loadMore { assertEquals(1, it); first }
        val after = before.loadMore { assertEquals(2, it); last }
        assertEquals((0..29).toList(), before.songs.map { it.title.toInt() })
        assertEquals(listOf(30) + (0..6) + 31 + (7..29), after.songs.map { it.title.toInt() })
        assertEquals(1, after.songs.distinctBy { it.id }.size)
        assertEquals(32, after.songs.size)
        assertFalse(after.pagination.hasMore)
    }

    @Test fun invalidPositionsFollowValidOnesAndTiesKeepInputOrder() {
        val tracks = page(listOf(null, 2, -1, 2, 0, null), 6).items
        assertEquals(listOf(4, 1, 3, 0, 2, 5), tracks.inPlaylistOrder().map { it.title.toInt() })
        assertTrue(tracks.all { "sort" !in it.song.sourceData.orEmpty() })
        val missing = page(listOf(null, null, null), null).items
        assertEquals(missing.map { it.song }, missing.inPlaylistOrder())
    }

    @Test fun unknownTotalDoesNotProbeAndStillOrdersAllLoadedRows() = runBlocking {
        val first = KugouAccountTracks().loadMore { assertEquals(1, it); page((30 downTo 1).toList(), null) }
        val both = first.loadMore { assertEquals(2, it); page(listOf(0), null, 30) }
        assertEquals((30 downTo 0).toList(), both.songs.map { it.title.toInt() })
        assertFalse(both.pagination.hasMore)
    }

    @Test fun ascendingAndMissingPositionsDoNotRequestTheTail() = runBlocking {
        for (positions in listOf((0..29).toList(), List<Int?>(30) { null })) {
            val loaded = KugouAccountTracks().loadMore { assertEquals(1, it); page(positions, 90) }
            assertEquals((0..29).toList(), loaded.songs.map { it.title.toInt() })
            assertTrue(loaded.pagination.hasMore)
        }
    }

    @Test fun failedOrInconsistentTailDoesNotHideFirstPage() = runBlocking {
        val first = page((69 downTo 40).toList(), 70)
        for (broken in listOf(true, false)) {
            val loaded = KugouAccountTracks().loadMore { number ->
                when (number) {
                    1 -> first
                    3 -> if (broken) throw IOException() else page((0..9).toList(), 70, 60)
                    else -> error("不应提前请求中间页")
                }
            }
            assertEquals(first.items.inPlaylistOrder(), loaded.songs)
            val next = loaded.loadMore { assertEquals(2, it); page((39 downTo 10).toList(), 70, 30) }
            assertEquals(60, next.songs.size)
        }
    }

    @Test fun expiredAccountDuringTailCheckIsNotSilenced() = runBlocking {
        try {
            KugouAccountTracks().loadMore { number ->
                if (number == 1) page((30 downTo 1).toList(), 31)
                else throw KugouApiException(null, "会话已失效", authenticationExpired = true)
            }
            fail("账号过期后不能继续使用首页")
        } catch (e: KugouApiException) { assertTrue(e.authenticationExpired) }
    }
}

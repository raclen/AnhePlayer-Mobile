package com.dd3boh.outertune.playback

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.media3.common.C
import androidx.media3.common.Player
import com.dd3boh.outertune.constants.ShuffleModeKey
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_SOURCE
import com.dd3boh.outertune.source.kugou.KugouRadioMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class QueuePlaybackOrderTest {
    @get:Rule val tempDir = TemporaryFolder()

    @Test fun `starting a selected song in shuffle mode keeps that entry first`() {
        val queue = queue(song("a"), song("b"), song("c"), song("d"), start = 2)

        assertTrue(queue.applyPlaybackOrder(true, QueueStartOrder.SELECTED, Random(8)))

        assertTrue(queue.shuffled)
        assertEquals(0, queue.getQueuePosShuffled())
        assertEquals("c", queue.getCurrentQueueShuffled().first().id)
        assertEquals(listOf("a", "b", "c", "d"), queue.queue.map { it.id })
        assertEquals(queue.queue.indices.toList(), queue.queue.map { it.shuffleIndex }.sorted())
    }

    @Test fun `turning shuffle off restores original order without moving the selected song or its breakpoint`() {
        val queue = queue(song("a"), song("b"), song("c"), start = 1)
        queue.lastSongPos = 12_000
        queue.applyPlaybackOrder(true, random = Random(8))

        assertTrue(queue.applyPlaybackOrder(false))

        assertFalse(queue.shuffled)
        assertEquals(1, queue.getQueuePosShuffled())
        assertEquals("b", queue.getCurrentSong()?.id)
        assertEquals(12_000L, queue.lastSongPos)
        assertEquals(listOf("a", "b", "c"), queue.getCurrentQueueShuffled().map { it.id })
    }

    @Test fun `resuming a shuffled queue does not reshuffle or move the resume position`() {
        val queue = queue(song("a"), song("b"), song("c"), song("d"), start = 2)
        queue.applyPlaybackOrder(true, random = Random(8))
        queue.setCurrentQueuePos(2)
        queue.lastSongPos = 45_000
        val order = queue.getCurrentQueueShuffled().map { it.id }

        assertFalse(queue.applyPlaybackOrder(true, random = Random(5)))

        assertEquals(order, queue.getCurrentQueueShuffled().map { it.id })
        assertEquals(2, queue.getQueuePosShuffled())
        assertEquals(45_000L, queue.lastSongPos)
    }

    @Test fun `loading an old queue follows global mode and repairs duplicate saved indices`() {
        val queue = queue(song("a"), song("b"), song("c"), start = 1)
        queue.shuffled = true
        queue.queue.forEach { it.shuffleIndex = 0 }
        queue.lastSongPos = 1234

        assertTrue(queue.applyPlaybackOrder(true, random = Random(8)))

        assertEquals("b", queue.getCurrentQueueShuffled().first().id)
        assertEquals(listOf(0, 1, 2), queue.queue.map { it.shuffleIndex }.sorted())
        assertEquals(1234L, queue.lastSongPos)
    }

    @Test fun `explicit random play can choose a different first song even when shuffle was off`() {
        val starts = (0..12).map { seed ->
            val queue = queue(song("a"), song("b"), song("c"), start = 0)
            queue.lastSongPos = 34_000

            assertTrue(queue.applyPlaybackOrder(false, QueueStartOrder.RANDOM, Random(seed)))
            assertTrue(queue.shuffled)
            assertEquals(0, queue.getQueuePosShuffled())
            assertEquals(C.TIME_UNSET, queue.lastSongPos)
            queue.getCurrentSong()?.id
        }
        assertTrue(starts.any { it != "a" })
    }

    @Test fun `building and replacing a queue copies repeated entries and keeps the selected occurrence`() {
        val song = song("repeat")
        val board = MusicService().queueBoard.value
        val items = listOf(song, song("other"), song)
        val queue = requireNotNull(board.addQueue("test", items, startIndex = 2, saveToDb = false))

        for (selected in listOf(2, 0)) {
            assertSame(queue, board.addQueue("test", items, startIndex = selected, replace = true, saveToDb = false))
            val entry = queue.queue[selected]
            queue.applyPlaybackOrder(true, QueueStartOrder.SELECTED, Random(9))
            assertSame(entry, queue.getCurrentQueueShuffled().first())
            assertNotSame(queue.queue[0], queue.queue[2])
            assertEquals(listOf(0, 1, 2), queue.queue.map { it.shuffleIndex }.sorted())
            assertEquals(-1, song.shuffleIndex)
        }
    }

    @Test fun `reusing and extending a queue resolves duplicates by occurrence`() {
        val board = MusicService().queueBoard.value
        val repeated = song("repeat")
        val firstItems = listOf(repeated, song("other"), repeated)
        val queue = requireNotNull(board.addQueue("test", firstItems, saveToDb = false))
        queue.applyPlaybackOrder(true, random = Random(8))

        board.addQueue("test", firstItems, startIndex = 2, saveToDb = false)
        assertEquals(2, queue.queuePos)

        val extended = firstItems + repeated
        board.addQueue("test", extended, startIndex = 3, saveToDb = false)
        assertEquals(3, queue.queuePos)
        assertEquals(3, queue.queue.count { it.id == repeated.id })
        assertEquals(listOf(0, 1, 2, 3), queue.queue.map { it.shuffleIndex }.sorted())
    }

    @Test fun `empty and single song queues do not lose the current entry`() {
        val empty = queue(start = -1)
        assertFalse(empty.applyPlaybackOrder(true))
        assertEquals(C.INDEX_UNSET, empty.getQueuePosShuffled())

        val single = queue(song("only"), start = 4)
        assertTrue(single.applyPlaybackOrder(true))
        assertEquals(0, single.getQueuePosShuffled())
        assertEquals("only", single.getCurrentSong()?.id)
    }

    @Test fun `persisted global shuffle overrides a saved queue in both directions`() = runBlocking {
        suspend fun <T> withStore(file: File, operation: suspend (DataStore<Preferences>) -> T): T {
            val job = Job()
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
            return try {
                operation(store)
            } finally {
                job.cancelAndJoin()
            }
        }

        for (enabled in listOf(true, false)) {
            // 分别写入新文件，避免依赖 Windows 上 File.renameTo 覆盖已有文件的行为。
            val file = tempDir.root.resolve("shuffle-$enabled.preferences_pb")
            withStore(file) { it.edit { settings -> settings[ShuffleModeKey] = enabled } }
            val restored = withStore(file) { it.data.first()[ShuffleModeKey] }
            val queue = queue(song("a"), song("b"), song("c"), start = 1)
            if (!enabled) queue.applyPlaybackOrder(true)

            assertEquals(enabled, restored)
            assertTrue(queue.applyPlaybackOrder(restored == true, random = Random(8)))
            assertEquals(enabled, queue.shuffled)
            assertEquals("b", queue.getCurrentSong()?.id)
        }
    }

    @Test fun `shouldAutoLoadKugouRadio triggers only on last two songs of active concept radio`() {
        assertNull(
            shouldAutoLoadKugouRadio(
                autoLoadMoreEnabled = true,
                playWhenReady = true,
                isBroadcastRadioSelected = false,
                transitionReason = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
                mediaItemCount = 5,
                currentMediaItemIndex = 2,
                playlistId = KugouRadioMode.HEART.playlistId,
                title = KugouRadioMode.HEART.title,
                currentSource = KUGOU_CONCEPT_SOURCE,
            )
        )
        listOf(3, 4).forEach { index ->
            KugouRadioMode.entries.forEach { mode ->
                assertEquals(
                    mode,
                    shouldAutoLoadKugouRadio(
                        autoLoadMoreEnabled = true,
                        playWhenReady = true,
                        isBroadcastRadioSelected = false,
                        transitionReason = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
                        mediaItemCount = 5,
                        currentMediaItemIndex = index,
                        playlistId = mode.playlistId,
                        title = mode.title,
                        currentSource = KUGOU_CONCEPT_SOURCE,
                    )
                )
            }
        }
        assertNull(
            shouldAutoLoadKugouRadio(
                autoLoadMoreEnabled = true,
                playWhenReady = false,
                isBroadcastRadioSelected = false,
                transitionReason = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
                mediaItemCount = 5,
                currentMediaItemIndex = 4,
                playlistId = KugouRadioMode.HEART.playlistId,
                title = KugouRadioMode.HEART.title,
                currentSource = KUGOU_CONCEPT_SOURCE,
            )
        )
        assertNull(
            shouldAutoLoadKugouRadio(
                autoLoadMoreEnabled = true,
                playWhenReady = true,
                isBroadcastRadioSelected = false,
                transitionReason = Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT,
                mediaItemCount = 5,
                currentMediaItemIndex = 4,
                playlistId = KugouRadioMode.HEART.playlistId,
                title = KugouRadioMode.HEART.title,
                currentSource = KUGOU_CONCEPT_SOURCE,
            )
        )
        assertNull(
            shouldAutoLoadKugouRadio(
                autoLoadMoreEnabled = true,
                playWhenReady = true,
                isBroadcastRadioSelected = false,
                transitionReason = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
                mediaItemCount = 5,
                currentMediaItemIndex = 4,
                playlistId = null,
                title = "每日推荐",
                currentSource = KUGOU_CONCEPT_SOURCE,
            )
        )
    }

    @Test fun `appendRadioSongs deduplicates and preserves order in normal and shuffled queues`() {
        val initial = (1..5).map { song("s$it") }
        val q = MultiQueueObject(1, KugouRadioMode.HEART.title, initial.mapIndexed { i, s -> s.copy(shuffleIndex = i) }.toMutableList(), queuePos = 3, index = 0, playlistId = KugouRadioMode.HEART.playlistId)
        val appended = q.appendRadioSongs(listOf(song("s4"), song("s6"), song("s7"), song("s6")))

        assertEquals(listOf("s6", "s7"), appended.map { it.id })
        assertEquals((1..7).map { "s$it" }, q.queue.map { it.id })
        assertEquals((0..6).toList(), q.queue.map { it.shuffleIndex })
        assertEquals(3, q.queuePos)

        // 随机模式下新歌也应接在当前播放顺序末尾，退出随机后仍保留在队尾。
        q.applyPlaybackOrder(true, QueueStartOrder.SELECTED, Random(8))
        val beforeAppendShuffled = q.getCurrentQueueShuffled().map { it.id }
        val appendedInShuffle = q.appendRadioSongs(listOf(song("s8"), song("s9")))
        assertEquals(listOf("s8", "s9"), appendedInShuffle.map { it.id })
        assertEquals(beforeAppendShuffled + listOf("s8", "s9"), q.getCurrentQueueShuffled().map { it.id })
        assertTrue(q.applyPlaybackOrder(false))
        assertEquals((1..9).map { "s$it" }, q.getCurrentQueueShuffled().map { it.id })
    }

    @Test fun `selectNewRadioSongs avoids recent window when older tracks repeat`() {
        val existing = (1..12).map { song("s$it") }
        val fallback = selectNewRadioSongs(existing, listOf(song("s1"), song("s2"), song("s11"), song("s12")), recentWindow = 10)
        assertEquals(listOf("s1", "s2"), fallback.map { it.id })
    }

    @Test fun `batch removal preserves repeated entries and current playback position`() {
        val entries = listOf(song("same"), song("x"), song("same"), song("y"))
        val q = MultiQueueObject(
            1, "queue", entries.mapIndexed { index, item -> item.copy(shuffleIndex = index) }.toMutableList(),
            queuePos = 2, lastSongPos = 42_000L, index = 0,
        )

        assertTrue(q.removeSongsAtDisplayIndices(setOf(0, 3)))

        assertEquals(listOf("x", "same"), q.getCurrentQueueShuffled().map { it.id })
        assertEquals("same", q.getCurrentSong()?.id)
        assertEquals(1, q.getQueuePosShuffled())
        assertEquals(42_000L, q.lastSongPos)
        assertEquals((0..1).toList(), q.getCurrentQueueShuffled().map { it.shuffleIndex })
    }

    @Test fun `shuffled batch removal compacts display order and chooses next surviving current item`() {
        // 底层顺序与随机后的显示顺序不同，且歌曲 ID 有重复。
        val entries = listOf(
            song("a").copy(shuffleIndex = 2),
            song("b").copy(shuffleIndex = 0),
            song("a").copy(shuffleIndex = 3),
            song("c").copy(shuffleIndex = 1),
        )
        val q = MultiQueueObject(1, "queue", entries.toMutableList(), shuffled = true, queuePos = 3,
            lastSongPos = 15_000L, index = 0)

        assertTrue(q.removeSongsAtDisplayIndices(setOf(1, 2)))

        assertEquals(listOf("b", "a"), q.getCurrentQueueShuffled().map { it.id })
        assertEquals("a", q.getCurrentSong()?.id)
        assertEquals(1, q.getQueuePosShuffled())
        assertEquals(C.TIME_UNSET, q.lastSongPos)
        assertEquals((0..1).toList(), q.getCurrentQueueShuffled().map { it.shuffleIndex })
    }

    @Test fun `batch removal rejects invalid empty and full selections without mutation`() {
        val q = queue(song("a"), song("b"), start = 1)
        val before = q.getCurrentQueueShuffled().map { it.id }

        assertFalse(q.removeSongsAtDisplayIndices(emptySet()))
        assertFalse(q.removeSongsAtDisplayIndices(setOf(-1)))
        assertFalse(q.removeSongsAtDisplayIndices(setOf(2)))
        assertFalse(q.removeSongsAtDisplayIndices(setOf(0, 1)))

        assertEquals(before, q.getCurrentQueueShuffled().map { it.id })
        assertEquals(1, q.getQueuePosShuffled())
        assertEquals("b", q.getCurrentSong()?.id)
    }

    @Test fun `batch removal can remove all entries after retaining a valid fallback current item`() {
        val q = queue(song("a"), song("b"), song("c"), start = 2)

        assertTrue(q.removeSongsAtDisplayIndices(setOf(2, 1)))

        assertEquals(listOf("a"), q.getCurrentQueueShuffled().map { it.id })
        assertEquals("a", q.getCurrentSong()?.id)
        assertEquals(C.TIME_UNSET, q.lastSongPos)
    }

    @Test fun `insertOrSelectSingleSong inserts right after current song in sequential queue`() {
        val q = queue(song("a"), song("b"), song("c"), start = 0)
        q.lastSongPos = 21_000L

        val result = q.insertOrSelectSingleSong(song("search_1"), currentDisplayIndex = 0)

        assertTrue(result.inserted)
        assertFalse(result.updatedExisting)
        assertEquals(1, result.targetDisplayIndex)
        assertEquals(listOf("a", "search_1", "b", "c"), q.getCurrentQueueShuffled().map { it.id })
        assertEquals("search_1", q.getCurrentSong()?.id)
        assertEquals(1, q.getQueuePosShuffled())
        assertEquals(C.TIME_UNSET, q.lastSongPos)
        assertEquals((0..3).toList(), q.queue.map { it.shuffleIndex })

        // 当前位于队尾时应插入到末尾并选中。
        val tailResult = q.insertOrSelectSingleSong(song("search_2"), currentDisplayIndex = 3)
        assertTrue(tailResult.inserted)
        assertEquals(4, tailResult.targetDisplayIndex)
        assertEquals(listOf("a", "search_1", "b", "c", "search_2"), q.getCurrentQueueShuffled().map { it.id })
        assertEquals("search_2", q.getCurrentSong()?.id)
    }

    @Test fun `insertOrSelectSingleSong preserves shuffle order and stays on inserted song when unshuffled`() {
        val q = queue(song("a"), song("b"), song("c"), song("d"), start = 1)
        q.applyPlaybackOrder(true, QueueStartOrder.SELECTED, Random(8))
        val beforeShuffled = q.getCurrentQueueShuffled().map { it.id }

        val result = q.insertOrSelectSingleSong(song("search_x"), currentDisplayIndex = 0)

        assertTrue(result.inserted)
        assertEquals(1, result.targetDisplayIndex)
        assertEquals(
            listOf(beforeShuffled[0], "search_x") + beforeShuffled.drop(1),
            q.getCurrentQueueShuffled().map { it.id },
        )
        assertEquals("search_x", q.getCurrentSong()?.id)
        assertEquals(1, q.getQueuePosShuffled())
        assertEquals((0..4).toList(), q.queue.map { it.shuffleIndex }.sorted())

        // 关闭随机播放后仍停留在刚插播的歌曲，不会跳到其他曲目。
        assertTrue(q.applyPlaybackOrder(false))
        assertEquals("search_x", q.getCurrentSong()?.id)
        assertEquals(4, q.getQueuePosShuffled())
    }

    @Test fun `insertOrSelectSingleSong jumps to existing track without duplicating and refreshes missing cover`() {
        val q = queue(
            song("a").copy(thumbnailUrl = "https://existing/a.jpg"),
            song("b"),
            song("c"),
            start = 0,
        )
        q.applyPlaybackOrder(true, QueueStartOrder.SELECTED, Random(8))
        val beforeShuffled = q.getCurrentQueueShuffled().map { it.id }
        val targetIndex = beforeShuffled.indexOf("b")
        val targetShuffleIndex = q.getCurrentQueueShuffled()[targetIndex].shuffleIndex

        val jumpResult = q.insertOrSelectSingleSong(
            song("b").copy(thumbnailUrl = "https://new/b.jpg"),
            currentDisplayIndex = 0,
        )

        assertFalse(jumpResult.inserted)
        assertTrue(jumpResult.updatedExisting)
        assertEquals(targetIndex, jumpResult.targetDisplayIndex)
        assertEquals(beforeShuffled, q.getCurrentQueueShuffled().map { it.id })
        assertEquals("b", q.getCurrentSong()?.id)
        assertEquals("https://new/b.jpg", q.getCurrentSong()?.thumbnailUrl)
        assertEquals(targetShuffleIndex, q.getCurrentSong()?.shuffleIndex)
        assertEquals(C.TIME_UNSET, q.lastSongPos)

        // 搜索结果缺少封面时不覆盖队列中已有封面。
        val keepCoverResult = q.insertOrSelectSingleSong(song("a"), currentDisplayIndex = targetIndex)
        assertFalse(keepCoverResult.inserted)
        assertFalse(keepCoverResult.updatedExisting)
        assertEquals("https://existing/a.jpg", q.getCurrentSong()?.thumbnailUrl)
    }

    @Test fun `insertOrSelectSingleSong repairs broken shuffle indices before inserting`() {
        val q = queue(song("a"), song("b"), song("c"), start = 1)
        q.shuffled = true
        q.queue.forEach { it.shuffleIndex = 0 }

        val result = q.insertOrSelectSingleSong(song("search_fix"), currentDisplayIndex = 1)

        assertTrue(result.inserted)
        assertEquals(2, result.targetDisplayIndex)
        assertEquals("search_fix", q.getCurrentSong()?.id)
        assertEquals((0..3).toList(), q.queue.map { it.shuffleIndex }.sorted())
    }

    private fun song(id: String) = MediaMetadata(id, id, emptyList(), 180, genre = null)

    private fun queue(vararg items: MediaMetadata, start: Int) =
        MultiQueueObject(1, "queue", items.toMutableList(), queuePos = start, index = 0)
}

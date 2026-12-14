package com.dd3boh.outertune.viewmodels

import com.dd3boh.outertune.db.entities.Event
import com.dd3boh.outertune.db.entities.EventWithSong
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** 仅验证最近播放去重与日期分组逻辑，不包含 UI 测试或 UI 脚手架。 */
class HistoryViewModelGroupingTest {
    private val today = LocalDate.of(2026, 12, 16) // Wednesday

    private fun eventWithSong(
        eventId: Long,
        songId: String,
        timestamp: LocalDateTime,
    ): EventWithSong {
        val entity = SongEntity(
            id = songId,
            title = "Song $songId",
            localPath = null,
        )
        return EventWithSong(
            event = Event(
                id = eventId,
                songId = songId,
                timestamp = timestamp,
                playTime = 10_000L,
            ),
            song = Song(
                song = entity,
                artists = emptyList(),
                album = null,
                genre = null,
            ),
        )
    }

    @Test
    fun `deduplicates repeated songs across days and within same day keeping newest`() {
        val events = listOf(
            eventWithSong(5L, "a", today.atTime(21, 0)),
            eventWithSong(4L, "b", today.atTime(20, 0)),
            eventWithSong(3L, "a", today.atTime(18, 0)),
            eventWithSong(2L, "a", today.minusDays(1).atTime(15, 0)),
            eventWithSong(1L, "c", today.minusDays(1).atTime(10, 0)),
        )

        val grouped = groupDistinctHistoryEvents(events, today = today)

        assertEquals(listOf(DateAgo.Today, DateAgo.Yesterday), grouped.keys.toList())
        assertEquals(listOf("a", "b"), grouped[DateAgo.Today]?.map { it.song.id })
        assertEquals(5L, grouped[DateAgo.Today]?.first()?.event?.id)
        assertEquals(listOf("c"), grouped[DateAgo.Yesterday]?.map { it.song.id })
    }

    @Test
    fun `groups across today yesterday this week last week and earlier months`() {
        val events = listOf(
            eventWithSong(5L, "s_today", today.atTime(9, 0)),
            eventWithSong(4L, "s_yesterday", today.minusDays(1).atTime(9, 0)),
            eventWithSong(3L, "s_this_week", today.minusDays(2).atTime(9, 0)), // Monday
            eventWithSong(2L, "s_last_week", today.minusDays(8).atTime(9, 0)), // Last week Tuesday
            eventWithSong(1L, "s_older", LocalDate.of(2026, 11, 20).atTime(9, 0)),
        )

        val grouped = groupDistinctHistoryEvents(events, today = today)

        assertEquals(
            listOf(
                DateAgo.Today,
                DateAgo.Yesterday,
                DateAgo.ThisWeek,
                DateAgo.LastWeek,
                DateAgo.Other(LocalDate.of(2026, 11, 1)),
            ),
            grouped.keys.toList(),
        )
    }
}

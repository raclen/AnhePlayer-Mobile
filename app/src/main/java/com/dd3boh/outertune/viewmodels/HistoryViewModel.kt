package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.EventWithSong
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel @Inject constructor(
    val database: MusicDatabase,
) : ViewModel() {
    val events: StateFlow<Map<DateAgo, List<EventWithSong>>?> = database.events()
        .map { events ->
            groupDistinctHistoryEvents(events)
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)
}

/** 按歌曲 ID 去重并保留最近一次播放记录，再按播放日期分组排序。 */
internal fun groupDistinctHistoryEvents(
    events: List<EventWithSong>,
    today: LocalDate = LocalDate.now(),
): Map<DateAgo, List<EventWithSong>> {
    val thisMonday = today.with(DayOfWeek.MONDAY)
    val lastMonday = thisMonday.minusDays(7)
    return events
        .distinctBy { it.song.id }
        .groupBy {
            val date = it.event.timestamp.toLocalDate()
            val daysAgo = ChronoUnit.DAYS.between(date, today).toInt()
            when {
                daysAgo <= 0 -> DateAgo.Today
                daysAgo == 1 -> DateAgo.Yesterday
                date >= thisMonday -> DateAgo.ThisWeek
                date >= lastMonday -> DateAgo.LastWeek
                else -> DateAgo.Other(date.withDayOfMonth(1))
            }
        }
        .toSortedMap(compareBy { dateAgo ->
            when (dateAgo) {
                DateAgo.Today -> 0L
                DateAgo.Yesterday -> 1L
                DateAgo.ThisWeek -> 2L
                DateAgo.LastWeek -> 3L
                is DateAgo.Other -> ChronoUnit.DAYS.between(dateAgo.date, today)
            }
        })
}

sealed class DateAgo {
    object Today : DateAgo()
    object Yesterday : DateAgo()
    object ThisWeek : DateAgo()
    object LastWeek : DateAgo()
    class Other(val date: LocalDate) : DateAgo() {
        override fun equals(other: Any?): Boolean {
            if (other is Other) return date == other.date
            return super.equals(other)
        }

        override fun hashCode(): Int = date.hashCode()
    }
}

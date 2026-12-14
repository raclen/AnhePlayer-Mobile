package com.dd3boh.outertune.utils

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.dd3boh.outertune.constants.HiddenSongIdsKey
import com.dd3boh.outertune.constants.HiddenSongPathsKey
import com.dd3boh.outertune.db.entities.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 本地音乐批量隐藏状态。
 * 通过 DataStore 持久化被隐藏歌曲的 ID 与本地路径，避免扫描器刷新后重新恢复显示。
 */
data class HiddenSongsState(
    val ids: Set<String> = emptySet(),
    val paths: Set<String> = emptySet(),
) {
    val isEmpty: Boolean
        get() = ids.isEmpty() && paths.isEmpty()

    fun isHidden(song: Song): Boolean =
        song.id in ids || (!song.song.localPath.isNullOrBlank() && song.song.localPath in paths)

    fun filterVisible(songs: List<Song>): List<Song> =
        if (isEmpty) songs else songs.filterNot(::isHidden)
}

fun Preferences.hiddenSongsState(): HiddenSongsState = HiddenSongsState(
    ids = this[HiddenSongIdsKey] ?: emptySet(),
    paths = this[HiddenSongPathsKey] ?: emptySet(),
)

fun Context.hiddenSongsFlow(): Flow<HiddenSongsState> =
    dataStore.data
        .map { it.hiddenSongsState() }
        .distinctUntilChanged()

suspend fun Context.hideSongs(songs: Collection<Song>) {
    if (songs.isEmpty()) return
    dataStore.edit { prefs ->
        val nextIds = (prefs[HiddenSongIdsKey] ?: emptySet()).toMutableSet()
        val nextPaths = (prefs[HiddenSongPathsKey] ?: emptySet()).toMutableSet()
        songs.forEach { song ->
            nextIds.add(song.id)
            song.song.localPath?.takeIf { it.isNotBlank() }?.let(nextPaths::add)
        }
        prefs[HiddenSongIdsKey] = nextIds
        prefs[HiddenSongPathsKey] = nextPaths
    }
}

suspend fun Context.unhideSong(songId: String, localPath: String? = null) {
    dataStore.edit { prefs ->
        val nextIds = (prefs[HiddenSongIdsKey] ?: emptySet()).toMutableSet()
        val nextPaths = (prefs[HiddenSongPathsKey] ?: emptySet()).toMutableSet()
        nextIds.remove(songId)
        if (!localPath.isNullOrBlank()) {
            nextPaths.remove(localPath)
        }
        prefs[HiddenSongIdsKey] = nextIds
        prefs[HiddenSongPathsKey] = nextPaths
    }
}

suspend fun Context.unhideAllSongs() {
    dataStore.edit { prefs ->
        prefs.remove(HiddenSongIdsKey)
        prefs.remove(HiddenSongPathsKey)
    }
}

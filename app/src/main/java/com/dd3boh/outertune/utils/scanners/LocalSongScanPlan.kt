package com.dd3boh.outertune.utils.scanners

import com.dd3boh.outertune.constants.ScannerMatchCriteria
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.models.SongTempData
import kotlin.math.abs

internal data class LocalSongScanMatch(val scanned: SongTempData, val previous: SongEntity?)

/** 增量扫描只解析新文件，但判断旧文件是否仍在时必须用整轮可读路径，不能只看增量。 */
internal fun planLocalSongScan(
    candidates: List<SongTempData>,
    existing: List<Song>,
    scannedPaths: Set<String>,
    downloadPaths: Set<String>,
    matchStrength: ScannerMatchCriteria,
    strictFileNames: Boolean,
    strictFilePaths: Boolean,
): List<LocalSongScanMatch> {
    val byPath = existing.associateBy { it.song.localPath }
    val incoming = candidates.associateBy { it.song.song.localPath }
    if (strictFilePaths) {
        return incoming.mapNotNull { (path, item) ->
            path?.let { LocalSongScanMatch(item, byPath[it]?.song) }
        }
    }
    fun currentTags(song: Song) = incoming[song.song.localPath]?.song ?: song
    val byTitle = existing.groupBy { currentTags(it).title }
    val selected = mutableMapOf<String, LocalSongScanMatch>()
    val usedIds = mutableSetOf<String>()

    // 优先选中能和下载记录按路径合并的文件；同等条件下保留在库路径，首次扫描不依赖目录顺序。
    val preference = compareBy<String> { it !in downloadPaths }
        .thenBy { byPath[it]?.song?.inLibrary == null }
        .thenBy { it }

    fun matches(a: Song, b: Song): Boolean {
        if (a.song.localPath in scannedPaths && b.song.localPath in scannedPaths) {
            // 两个独立的下载、时长明显不同的版本不应互相抢占本地记录。
            if (a.song.localPath in downloadPaths && b.song.localPath in downloadPaths) return false
            if (a.song.duration > 0 && b.song.duration > 0 && abs(a.song.duration - b.song.duration) > 2) return false
        }
        return LocalMediaScanner.compareSong(a, b, matchStrength, strictFileNames)
    }

    for ((title, group) in incoming.values.groupBy { it.song.title }) {
        val chosen = mutableListOf<Song>()
        for (candidate in group.sortedWith(compareBy(preference) { it.song.song.localPath.orEmpty() })) {
            val song = candidate.song
            val path = song.song.localPath ?: continue
            if (chosen.any { matches(song, it) }) continue

            // 同批修复的旧文件按新标签比较，避免另一首歌凭过时的标题抢走它的 ID。
            val exact = byPath[path]
            val previous = exact ?: byTitle[title].orEmpty()
                .filter { it.id !in usedIds && matches(song, currentTags(it)) }
                .minByOrNull { it.song.inLibrary == null || it.song.localPath !in scannedPaths }
            val oldPath = previous?.song?.localPath
            if (exact == null && previous?.song?.inLibrary != null && oldPath != null &&
                oldPath in scannedPaths && preference.compare(oldPath, path) <= 0
            ) continue
            if (previous != null && !usedIds.add(previous.id)) continue
            chosen += song
            selected[path] = LocalSongScanMatch(candidate, previous?.song)
        }
    }
    // 选路径的优先级不改变其他歌曲的入库顺序。
    return incoming.keys.mapNotNull { selected[it] }
}

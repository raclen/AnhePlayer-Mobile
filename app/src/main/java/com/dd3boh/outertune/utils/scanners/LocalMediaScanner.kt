/*
 * Copyright (C) 2025 O‌ute‌rTu‌ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.utils.scanners

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.database.SQLException
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.compose.ui.util.fastDistinctBy
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastMapNotNull
import androidx.datastore.preferences.core.edit
import androidx.documentfile.provider.DocumentFile
import com.dd3boh.outertune.constants.AutomaticScannerKey
import com.dd3boh.outertune.constants.ENABLE_FFMETADATAEX
import com.dd3boh.outertune.constants.SCANNER_DEBUG
import com.dd3boh.outertune.constants.SYNC_SCANNER
import com.dd3boh.outertune.constants.ScannerImpl
import com.dd3boh.outertune.constants.ScannerImplKey
import com.dd3boh.outertune.constants.ScannerM3uMatchCriteria
import com.dd3boh.outertune.constants.ScannerMatchCriteria
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.utils.LocalArtworkHelper
import com.dd3boh.outertune.utils.OfflineMediaAssetStore
import com.dd3boh.outertune.db.entities.AlbumEntity
import com.dd3boh.outertune.db.entities.Artist
import com.dd3boh.outertune.db.entities.ArtistEntity
import com.dd3boh.outertune.db.entities.FormatEntity
import com.dd3boh.outertune.db.entities.GenreEntity
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongAlbumMap
import com.dd3boh.outertune.db.entities.SongArtistMap
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.db.entities.SongGenreMap
import com.dd3boh.outertune.models.CulmSongs
import com.dd3boh.outertune.models.DirectoryTree
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.SongTempData
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.wma.DocumentWmaInput
import com.dd3boh.outertune.playback.wma.isWmaName
import com.dd3boh.outertune.ui.utils.ARTIST_SEPARATORS
import com.dd3boh.outertune.ui.utils.ARTIST_NAME_SEPARATORS
import com.dd3boh.outertune.ui.utils.MEDIA_PERMISSION_LEVEL
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.lmScannerCoroutine
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.wma.WmaException
import com.kyant.taglib.TagLib
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

private const val MIN_LOCAL_AUDIO_DURATION_SECONDS = 30

class LocalMediaScanner(val context: Context, scannerImpl: ScannerImpl) {
    private val TAG = LocalMediaScanner::class.simpleName.toString()
    private val wmaTags = TagLibScanner()
    // 只在当前扫描中保存已授权文档；持久化仍沿用原始 localPath。
    private var wmaDocuments: Map<String, Uri> = emptyMap()
    private var scanAccessGuard = LocalMediaScanGuard()
    private var advancedScannerImpl: MetadataScanner = when (scannerImpl) {
        ScannerImpl.TAGLIB -> TagLibScanner()
        ScannerImpl.FFMPEG_EXT -> if (ENABLE_FFMETADATAEX) FFmpegScanner() else TagLibScanner()
        ScannerImpl.MEDIASTORE -> MediaStoreExtractor() // unused
    }

    init {
        Log.i(
            TAG,
            "Creating scanner instance with scannerImpl:  ${advancedScannerImpl.javaClass.name}, requested: $scannerImpl"
        )
    }

    /**
     * Compiles a song with all it's necessary metadata. Unlike MediaStore,
     * this also supports multiple artists, multiple genres (TBD), and a few extra details (TBD).
     */
    suspend fun advancedScan(
        file: File,
    ): SongTempData {
        val path = file.absolutePath
        try {
            if (isWmaName(file.name)) {
                val document = wmaDocuments[path]
                return wmaTags.readMetadata(file) {
                    if (document == null) {
                        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    } else {
                        context.contentResolver.openFileDescriptor(document, "r")
                            ?: throw IOException("无法打开授权的 WMA 文件")
                    }
                }
            }
            if (!file.exists()) throw IOException("File not found")

            // decide which scanner to use
            val ffmpegData =
                if (advancedScannerImpl is TagLibScanner || (ENABLE_FFMETADATAEX && advancedScannerImpl is FFmpegScanner)) {
                    advancedScannerImpl.getAllMetadataFromFile(file)
                } else {
                    throw RuntimeException("Unsupported extractor")
                }

            return ffmpegData
        } catch (e: Exception) {
            when (e) {
                is IOException, is IllegalArgumentException, is IllegalStateException, is SecurityException -> {
                    if (SCANNER_DEBUG) {
                        e.printStackTrace()
                    }
                    throw InvalidAudioFileException("Failed to access file or not in a playable format: ${e.message} for: $path")
                }

                else -> {
                    if (SCANNER_DEBUG) {
                        Log.w(TAG, "ERROR READING METADATA: ${e.message} for: $path")
                        e.printStackTrace()
                    }

                    // we still want the song to be playable even if metadata extractor fails
                    return SongTempData(
                        Song(
                            SongEntity(
                                SongEntity.generateSongId(),
                                path.substringAfterLast('/'),
                                thumbnailUrl = null,
                                isLocal = true,
                                inLibrary = LocalDateTime.now(),
                                localPath = path
                            ),
                            artists = ArrayList()
                        ),
                        null
                    )
                }
            }
        }

    }


    /**
     * Scan the given scan paths for songs given a list of paths to scan for.
     * This will replace all data in the database for a given song.
     *
     * @param scanPaths List of whitelist paths to scan under. This assumes
     * the current directory is /storage/emulated/0/ a.k.a, /sdcard.
     * For example, to scan under Music and Documents/songs --> ("Music", Documents/songs)
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun scanLocal(
        scanPaths: String,
        excludedScanPaths: String,
    ): List<File> {
        Log.i(TAG, "------------ SCAN: Starting Full Scanner ------------")
        scannerState.value = 1
        scannerProgressProbe.value = 0
        scannerProgressTotal.value = 0
        scannerProgressCurrent.value = -1

        val scanPaths = uriListFromString(scanPaths)
        val excludedScanPaths = uriListFromString(excludedScanPaths)
        wmaDocuments = emptyMap()
        scanAccessGuard = LocalMediaScanGuard()

        // 用户没配置扫描路径时，使用内置全盘音乐索引（MediaStore 直读，包含外置存储如 U 盘）
        val files = if (scanPaths.isEmpty()) {
            Log.i(TAG, "未配置扫描路径，使用内置全盘音乐索引")
            val excluded = ExcludedFolderFilter.fromUris(context, excludedScanPaths)
            getBuiltinMediaFiles(context, scanAccessGuard, excluded)
        } else {
            val documents = getScanFiles(scanPaths, excludedScanPaths, context)
            val wmaFiles = registerWmaDocuments(documents)
            documents.mapNotNull { document ->
                fileFromUri(context, document).also {
                    if (it == null) scanAccessGuard.recordUnreadable()
                }
            } + wmaFiles
        }

        scannerState.value = 0
        Log.i(TAG, "------------ SCAN: Finished Full Scanner ------------")
        val readableFiles = files.distinct().filter {
            it.absolutePath in wmaDocuments || scanAccessGuard.readableSize(it) != null
        }
        if (readableFiles.isEmpty()) scanAccessGuard.requireComplete()
        return readableFiles
    }

    private fun registerWmaDocuments(documents: List<Uri>): List<File> {
        val readable = linkedSetOf<File>()
        val needsGrant = mutableMapOf<String, Uri>()
        for (document in documents) {
            val file = fileFromUri(context, document) ?: continue
            if (!isWmaName(file.name) || file.path.contains("${File.separator}.")) continue
            if (file.scanSizeBytes() == null) {
                try {
                    DocumentWmaInput(file.absolutePath, context.contentResolver, document).revision()
                } catch (_: WmaException) {
                    continue
                }
                needsGrant[file.absolutePath] = document
            }
            readable.add(file)
        }
        wmaDocuments = needsGrant
        return readable.toList()
    }

    /**
     * Update the Database with local files
     *
     * @param database
     * @param newSongs
     * @param matchStrength How lax should the scanner be
     * @param strictFileNames Whether to consider file names
     * @param refreshExisting Setting this this to true will updated existing songs
     * with new information, else existing song's data will not be touched, regardless
     * whether it was actually changed on disk
     *
     * Inserts a song if not found
     * Updates a song information depending on if refreshExisting value
     */
    suspend fun syncDB(
        database: MusicDatabase,
        newSongs: java.util.ArrayList<SongTempData>,
        matchStrength: ScannerMatchCriteria,
        strictFileNames: Boolean,
        strictFilePaths: Boolean,
        refreshExisting: Boolean = false,
        noDisable: Boolean = false
    ) {
        if (scannerState.value > 0) {
            Log.i(TAG, "------------ SYNC: Scanner in use. Aborting Local Library Sync ------------")
            return
        }
        Log.i(TAG, "------------ SYNC: Starting Local Library Sync ------------")
        scannerState.value = 3
        scannerProgressCurrent.value = 0
        scannerProgressProbe.value = 0
        val eligibleSongs = newSongs.filter { it.song.song.duration >= MIN_LOCAL_AUDIO_DURATION_SECONDS }
        if (eligibleSongs.size != newSongs.size) {
            Log.i(TAG, "过滤 ${newSongs.size - eligibleSongs.size} 个时长少于 ${MIN_LOCAL_AUDIO_DURATION_SECONDS} 秒的本地音频")
        }
        // deduplicate
        val finalSongs = ArrayList<SongTempData>()
        if (strictFilePaths) {
            finalSongs.addAll(eligibleSongs)
        } else {
            eligibleSongs.forEach { song ->
                if (finalSongs.none { s -> compareSong(song.song, s.song, matchStrength, strictFileNames) }) {
                    finalSongs.add(song)
                }
            }
        }
        Log.d(TAG, "Entries to process: ${eligibleSongs.size}. After dedup: ${finalSongs.size}")
        scannerProgressTotal.value = finalSongs.size
        val mod = if (eligibleSongs.size < 200) {
            30
        } else if (eligibleSongs.size < 800) {
            70
        } else {
            140
        }

        val allLocalSongs = database.allLocalDbSongs()
        // sync
        var runs = 0
        finalSongs.forEach { song ->
            Log.v(TAG, "s --> ${song.song.song.title}, ${song.song.song.localPath}")
            runs++
            if (SCANNER_DEBUG && runs % mod == 0) {
                Log.d(TAG, "------------ SYNC: Local Library Sync: $runs/${finalSongs.size} processed ------------")
            }
            if (runs % mod == 0) {
                scannerProgressCurrent.value = runs
            }

            if (scannerRequestCancel) {
                if (SCANNER_DEBUG)
                    Log.i(TAG, "WARNING: Requested to cancel Local Library Sync. Aborting.")
                throw ScannerAbortException("Scanner canceled during Local Library Sync")
            }

            // check if this song is known to the library
            val songMatch = allLocalSongs.filter {
                (it.song.localPath != null && it.song.localPath == song.song.song.localPath) ||
                    (it.song.title.contains(song.song.title, true) &&
                        compareSong(it, song.song, matchStrength, strictFileNames, strictFilePaths))
            }

            if (SCANNER_DEBUG) {
                Log.v(TAG, "Found songs that match: ${songMatch.size}")
                if (songMatch.isNotEmpty()) {
                    Log.v(TAG, "FIRST Found songs ${songMatch.first().song.title}")
                }
            }


            if (songMatch.isNotEmpty()) { // known song, update the song info in the database
                if (SCANNER_DEBUG)
                    Log.v(TAG, "Found in database, updating song: ${song.song.title} rescan = $refreshExisting")

                val oldSong = (songMatch.firstOrNull {
                    it.song.localPath != null && it.song.localPath == song.song.song.localPath
                } ?: songMatch.first()).song
                val songToUpdate = mergeScannedLocalSong(oldSong, song.song.song)

                // don't run if we will update these values in rescan anyways
                // always ensure inLibrary and local path values are valid
                if (!refreshExisting && (oldSong.inLibrary == null || oldSong.localPath == null)) {
                    database.withTransaction {
                        update(songToUpdate)

                        // update format
                        if (song.format != null) {
                            upsert(song.format.copy(id = songToUpdate.id))
                        }
                    }
                }


                if (!refreshExisting) {
                    if (oldSong.localPath != songToUpdate.localPath && oldSong.inLibrary != null) {
                        // always update the path and library path they change
                        database.updateLocalSongPath(songToUpdate.id, songToUpdate.inLibrary, songToUpdate.localPath)
                    }
                    return@forEach
                }
                // below is only for when rescan is enabled

                val artistsToDo = ArrayList<Pair<ArtistEntity?, ArtistEntity>>()
                val genreToDo = ArrayList<Pair<GenreEntity?, GenreEntity>>()
                var albumToDo: Pair<AlbumEntity?, AlbumEntity>? = null

                // update artists and genre
                database.withTransaction {
                    // 按规范化后的精确名称匹配本地音乐人，避免子串误归并到其他合辑歌手
                    song.song.artists.forEach { artist ->
                        val trimmedName = artist.name.trim()
                        if (TagLibScanner.isUnknownTagValue(trimmedName)) return@forEach
                        val dbArtist = localArtistsByNameFuzzy(trimmedName)
                            .firstOrNull { item -> item.name.equals(trimmedName, ignoreCase = true) }
                        artistsToDo.add(Pair(dbArtist, artist.copy(name = trimmedName)))
                    }
                    song.song.genre?.forEach { genre ->
                        val trimmedTitle = genre.title.trim()
                        if (TagLibScanner.isUnknownTagValue(trimmedTitle)) return@forEach
                        val dbGenre = localGenreByNameFuzzy(trimmedTitle)
                            .firstOrNull { item -> item.title.equals(trimmedTitle, ignoreCase = true) }
                        genreToDo.add(Pair(dbGenre, GenreEntity(genre.id, trimmedTitle, isLocal = genre.isLocal)))
                    }

                    song.song.album?.let { album ->
                        val trimmedTitle = album.title.trim()
                        if (!TagLibScanner.isUnknownTagValue(trimmedTitle)) {
                            val dbAlbum = localAlbumsByNameFuzzy(trimmedTitle)
                                .firstOrNull { item -> item.title.equals(trimmedTitle, ignoreCase = true) }
                            albumToDo = Pair(dbAlbum, album.copy(title = trimmedTitle))
                        }
                    }

                    val hasManagedCover = OfflineMediaAssetStore.isManagedCoverPath(context, oldSong.thumbnailUrl)
                    val hasExternalCover = oldSong.thumbnailUrl?.let { url ->
                        url.startsWith("http://") ||
                            url.startsWith("https://") ||
                            (LocalArtworkHelper.isImagePath(url) && File(url).isFile)
                    } == true
                    val preservedThumbnailUrl = when {
                        // 应用私有目录保存的自定义覆盖封面（如只读 U 盘降级保留），重扫时不得被旧内嵌封面冲掉。
                        hasManagedCover -> oldSong.thumbnailUrl
                        hasExternalCover -> {
                            val localPath = songToUpdate.localPath.orEmpty()
                            if (localPath.isNotBlank() && LocalArtworkHelper.hasLocalArtwork(localPath)) {
                                songToUpdate.thumbnailUrl
                            } else {
                                oldSong.thumbnailUrl
                            }
                        }
                        else -> songToUpdate.thumbnailUrl
                    }

                    // update song
                    update(
                        songToUpdate.copy(
                            thumbnailUrl = preservedThumbnailUrl,
                            albumId = albumToDo?.first?.id ?: albumToDo?.second?.id,
                            albumName = albumToDo?.first?.title ?: albumToDo?.second?.title
                        )
                    )
                    if (song.format != null) {
                        upsert(song.format.copy(id = songToUpdate.id))
                    }

                    // destroy existing artist links
                    unlinkSongArtists(songToUpdate.id)
                    unlinkSongAlbums(songToUpdate.id)
                    unlinkSongGenres(songToUpdate.id)

                    artistsToDo.forEachIndexed { index, item ->
                        if (item.first == null) {
                            // artist does not exist in db, add it then link it
                            insert(item.second)
                            insert(SongArtistMap(songToUpdate.id, item.second.id, index))
                        } else {
                            // artist does  exist in db, link to it
                            insert(SongArtistMap(songToUpdate.id, item.first!!.id, index))
                        }
                    }

                    genreToDo.forEachIndexed { index, item ->
                        if (item.first == null) {
                            // genre does not exist in db, add it then link it
                            insert(item.second)
                            insert(SongGenreMap(songToUpdate.id, item.second.id, index))
                        } else {
                            // genre does exist in db, link to it
                            insert(SongGenreMap(songToUpdate.id, item.first!!.id, index))
                        }
                    }

                    albumToDo?.let { album ->
                        if (album.first == null) {
                            // album does not exist in db, add it then link it
                            insert(album.second)
                            insert(SongAlbumMap(songToUpdate.id, album.second.id, 0))
                        } else {
                            // album does  exist in db, link to it
                            update(
                                album.first!!.copy(
                                    thumbnailUrl = album.second.thumbnailUrl,
                                    songCount = album.first!!.songCount + 1
                                )
                            )
                            insert(SongAlbumMap(songToUpdate.id, album.first!!.id, album.first!!.songCount))
                        }
                    }
                }
            } else { // new song
                if (SCANNER_DEBUG)
                    Log.v(TAG, "NOT found in database, adding song: ${song.song.title}")

                database.withTransaction {
                    insert(song.song.toMediaMetadata())
                    song.format?.let {
                        upsert(it.copy(id = song.song.id))
                    }
                }
            }
        }

        scannerProgressCurrent.value = scannerProgressTotal.value
        // do not delete songs from database automatically, we just disable them
        if (!noDisable) {
            disableSongsByPath(finalSongs.mapNotNull { it.song.song.localPath }.toSet(), database)
            finalize(database)
        }
        scannerState.value = 0
        Log.i(TAG, "------------ SYNC: Finished Local Library Sync ------------")
    }

    /**
     * A faster scanner implementation that adds new songs to the database,
     * and does not touch older songs entries (apart from removing
     * inacessable songs from libaray).
     *
     * No remote artist lookup is done
     *
     * WARNING: cachedDirectoryTree is not refreshed and may lead to inconsistencies.
     * It is highly recommend to rebuild the tree after scanner operation
     *
     * @param newSongs List of songs. This is expecting a barebones DirectoryTree
     * (only paths are necessary), thus you may use the output of refreshLocal().toList()
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun quickSync(
        database: MusicDatabase,
        newSongs: List<File>,
        matchCriteria: ScannerMatchCriteria,
        strictFileNames: Boolean,
        strictFilePaths: Boolean,
    ) {
        Log.i(TAG, "------------ SYNC: Starting Quick (additive delta) Library Sync ------------")
        Log.d(TAG, "Entries to process: ${newSongs.size}")
        scannerState.value = 2
        scannerProgressTotal.value = newSongs.size
        scannerProgressCurrent.value = 0
        scannerProgressProbe.value = 0

        Log.d(TAG, "Scanning for files...")
        // get list of all songs in db, then get songs unknown to the database
        // TODO: duplicate songs with different paths will cycle through paths, causing it to be synced instead of ignored...
        val existingLocalSongs = database.allLocalSongs()
        val allSongs = existingLocalSongs.fastMapNotNull { it.song.localPath }.toSet()
        val repairPaths = existingLocalSongs
            .filter { song ->
                needsMetadataEncodingRepair(song) ||
                    song.artists.isEmpty() ||
                    song.artists.any { TagLibScanner.isUnknownTagValue(it.name) }
            }
            .mapNotNull { it.song.localPath }
            .toSet()
        val converted = newSongs.map { it.absolutePath }.toSet()
        val delta = converted.minus(allSongs) + (repairPaths intersect converted)
        Log.d(TAG, "Songs found: ${delta.size}")
        val mod = if (newSongs.size < 20) {
            2
        } else if (newSongs.size < 50) {
            8
        } else {
            20
        }

        val finalSongs = ArrayList<SongTempData>()
        val scannerJobs = ArrayList<Deferred<SongTempData?>>()

        // Get song basic metadata
        delta.forEach { s ->
            if (scannerRequestCancel) {
                Log.i(TAG, "WARNING: Requested to cancel. Aborting.")
                throw ScannerAbortException("Scanner canceled during Quick (additive delta) Library Sync")
            }

            if (SCANNER_DEBUG) {
                Log.v(TAG, "PATH: $s")
            }

            if (!SYNC_SCANNER) {
                // use async scanner
                runBlocking {
                    scannerJobs.add(
                        async(lmScannerCoroutine) {
                            var ret: SongTempData?
                            if (scannerRequestCancel) {
                                Log.i(TAG, "WARNING: Canceling advanced scanner job.")
                                throw ScannerAbortException("")
                            }
                            try {
                                ret = advancedScan(File(s))
                                scannerProgressProbe.value++
                                if (SCANNER_DEBUG && scannerProgressProbe.value % mod == 0) {
                                    Log.d(
                                        TAG,
                                        "------------ SCAN: Full Scanner: ${scannerProgressProbe.value} discovered ------------"
                                    )
                                }
                                if (scannerProgressProbe.value % mod == 0) {
                                    scannerProgressCurrent.value = scannerProgressProbe.value
                                }
                            } catch (e: InvalidAudioFileException) {
                                ret = null
                            }
                            ret
                        }
                    )
                }
            } else {
                if (scannerRequestCancel) {
                    Log.i(TAG, "WARNING: Requested to cancel. Aborting.")
                    throw ScannerAbortException("Scanner canceled during Quick (additive delta) Library Sync")
                }
                // force synchronous scanning of songs. Do not catch errors
                finalSongs.add(advancedScan(File(s)))
                scannerProgressProbe.value++
                if (SCANNER_DEBUG && scannerProgressProbe.value % 5 == 0) {
                    Log.d(
                        TAG,
                        "------------ SCAN: Full Scanner: ${scannerProgressProbe.value} discovered ------------"
                    )
                }
                if (scannerProgressProbe.value % 5 == 0) {
                    scannerProgressCurrent.value = scannerProgressProbe.value
                }
            }
        }

        if (!SYNC_SCANNER) {
            // use async scanner
            scannerJobs.awaitAll()
        }

        // add to finished list
        scannerJobs.forEach {
            val song = it.getCompleted()
            song?.song?.let { finalSongs.add(song) }
        }

        if (finalSongs.isNotEmpty()) {
            scannerState.value = 0
            val songsToAdd = if (repairPaths.isEmpty()) {
                finalSongs
            } else {
                ArrayList(finalSongs.filterNot { it.song.song.localPath in repairPaths })
            }
            val songsToRepair = if (repairPaths.isEmpty()) {
                emptyList()
            } else {
                finalSongs.filter { it.song.song.localPath in repairPaths }
            }
            if (songsToAdd.isNotEmpty()) {
                syncDB(database, songsToAdd, matchCriteria, strictFileNames, strictFilePaths, noDisable = true)
            }
            if (songsToRepair.isNotEmpty()) {
                syncDB(
                    database,
                    ArrayList(songsToRepair),
                    matchCriteria,
                    strictFileNames,
                    strictFilePaths,
                    refreshExisting = true,
                    noDisable = true,
                )
            }
            scannerState.value = 2
        } else {
            Log.i(TAG, "Not syncing, no valid songs found!")
        }

        // 已有曲目若本地文件内嵌元数据与库内不一致（如旧 MediaStore 缓存），优先同步文件元数据
        syncExistingLocalMetadataFromFiles(database, existingLocalSongs, converted - delta)

        scannerProgressCurrent.value = scannerProgressProbe.value
        // we handle disabling songs here instead
        scannerState.value = 3
        disableSongsByPath(converted, database)
        finalize(database)

        scannerState.value = 0
        Log.i(TAG, "------------ SYNC: Finished Quick (additive delta) Library Sync ------------")
    }


    /**
     * Run a full scan and ful database update. This will update all song data in the
     * database of all songs, and also disable inacessable songs
     *
     * No remote artist lookup is done
     *
     * WARNING: cachedDirectoryTree is not refreshed and may lead to inconsistencies.
     * It is highly recommend to rebuild the tree after scanner operation
     *
     * @param newSongs List of songs. This is expecting a barebones DirectoryTree
     * (only paths are necessary), thus you may use the output of refreshLocal().toList()
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun fullSync(
        database: MusicDatabase,
        newSongs: List<File>,
        matchCriteria: ScannerMatchCriteria,
        strictFileNames: Boolean,
        strictFilePaths: Boolean,
    ) {
        Log.i(TAG, "------------ SYNC: Starting FULL Library Sync ------------")
        Log.d(TAG, "Entries to process: ${newSongs.size}")
        scannerState.value = 2
        scannerProgressTotal.value = newSongs.size
        scannerProgressCurrent.value = 0
        scannerProgressProbe.value = 0
        val mod = if (newSongs.size < 20) {
            2
        } else if (newSongs.size < 50) {
            8
        } else {
            20
        }

        val finalSongs = ArrayList<SongTempData>()
        val scannerJobs = ArrayList<Deferred<SongTempData?>>()

        // Get song basic metadata
        newSongs.forEach { file ->
            if (scannerRequestCancel) {
                Log.i(TAG, "WARNING: Requested to cancel. Aborting.")
                throw ScannerAbortException("Scanner canceled during FULL Library Sync")
            }

            if (SCANNER_DEBUG)
                Log.d(TAG, "PATH: $file")

            if (!SYNC_SCANNER) {
                // use async scanner
                runBlocking {
                    scannerJobs.add(
                        async(lmScannerCoroutine) {
                            if (scannerRequestCancel) {
                                Log.i(TAG, "WARNING: Canceling advanced scanner job.")
                                throw ScannerAbortException("")
                            }
                            try {
                                val ret = advancedScan(file)
                                scannerProgressProbe.value++
                                if (SCANNER_DEBUG && scannerProgressProbe.value % mod == 0) {
                                    Log.d(
                                        TAG,
                                        "------------ SCAN: Full Scanner: ${scannerProgressProbe.value} discovered ------------"
                                    )
                                }
                                if (scannerProgressProbe.value % mod == 0) {
                                    scannerProgressCurrent.value = scannerProgressProbe.value
                                }
                                ret
                            } catch (e: InvalidAudioFileException) {
                                null
                            }
                        }
                    )
                }
            } else {
                // force synchronous scanning of songs. Do not catch errors
                finalSongs.add(advancedScan(file))
            }
        }

        if (!SYNC_SCANNER) {
            // use async scanner
            scannerJobs.awaitAll()
        }

        // add to finished list
        scannerJobs.forEach {
            val song = it.getCompleted()
            song?.song?.let { finalSongs.add(song) }
        }

        scannerProgressCurrent.value = scannerProgressProbe.value
        if (finalSongs.isEmpty() && newSongs.isNotEmpty()) throw IOException("未能读取扫描到的音频元数据")
        scannerState.value = 0
        syncDB(database, finalSongs, matchCriteria, strictFileNames, strictFilePaths, refreshExisting = true)
        Log.i(TAG, "------------ SYNC: Finished FULL Library Sync ------------")
    }


    /**
     * Run a full scan and ful database update. This will update all song data in the
     * database of all songs, and also disable inacessable songs
     *
     * No remote artist lookup is done
     *
     * WARNING: cachedDirectoryTree is not refreshed and may lead to inconsistencies.
     * It is highly recommend to rebuild the tree after scanner operation
     *
     * @param newSongs List of songs. This is expecting a barebones DirectoryTree
     * (only paths are necessary), thus you may use the output of refreshLocal().toList()
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun fullMediaStoreSync(
        database: MusicDatabase,
        scanPaths: List<Uri>,
        excludedScanPaths: List<Uri>,
        matchCriteria: ScannerMatchCriteria,
        strictFileNames: Boolean,
        strictFilePaths: Boolean,
        refreshExisting: Boolean,
    ) {
        Log.i(
            TAG,
            "------------ SYNC: Starting MediaStore FULL Library Sync, refreshExisting = $refreshExisting ------------"
        )
        // 隐藏文件夹判定（MediaStore 只拿得到真实路径）
        val excludedFilter = ExcludedFolderFilter.fromUris(context, excludedScanPaths)
        scanAccessGuard = LocalMediaScanGuard()
        scannerState.value = 2
        scannerProgressCurrent.value = 0
        scannerProgressProbe.value = 0

        // Android 11/12 不认识 Android 13 的扩展版本，不能仅用 SDK >= R 保护查询。
        val hasExtendedAudio = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 15
        val projection = mediaStoreScanProjection(Build.VERSION.SDK_INT, hasExtendedAudio)

        val mediaStoreSongs = ArrayList<SongTempData>()
        val embeddedMetadataByPath = HashMap<String, TagLibScanner.EmbeddedLocalMetadata>()


        val contentResolver: ContentResolver = context.contentResolver
        val effectiveScanDirs = if (scanPaths.isEmpty()) {
            emptyList()
        } else {
            scanPaths.map { absoluteFilePathFromUri(context, it) ?: throw IOException("无法解析扫描目录") }
        }
        val (selection, selectionArgs) = buildMediaStoreScanSelection(
            scanDirs = effectiveScanDirs,
            excludedDirs = excludedFilter.absolutePathsForMediaStore(),
        )
        val indexedWma = linkedSetOf<File>()
        wmaDocuments = emptyMap()

        // Query for audio files
        fun query(columns: Array<String>) = contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, selection, selectionArgs, null
        )
        val cursor = try {
            query(projection)
        } catch (e: RuntimeException) {
            // 部分旧系统/车机的媒体提供方缺少可选列，回退基础列而不是整库扫描失败。
            if (e is CancellationException ||
                (e !is IllegalArgumentException && e !is SQLException && e !is IllegalStateException)
            ) throw e
            if (projection.contentEquals(mediaStoreScanProjection(0, false))) throw e
            query(mediaStoreScanProjection(0, false))
        } ?: throw IOException("无法读取系统音乐索引")
        cursor.use { cursor ->
            // Columns indices
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val yearColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val dateModifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)

            fun optionalColumn(name: String) = cursor.getColumnIndex(name).takeIf { it >= 0 }
            val bitrateColumn = optionalColumn(MediaStore.Audio.Media.BITRATE)
            val bitsPerSampleColumn = optionalColumn(MediaStore.Audio.Media.BITS_PER_SAMPLE)
            val sampleRateColumn = optionalColumn(MediaStore.Audio.Media.SAMPLERATE)
            val genreColumn = optionalColumn(MediaStore.Audio.Media.GENRE)
            val trackNumberColumn = optionalColumn(MediaStore.Audio.Media.CD_TRACK_NUMBER)
            val discNumberColumn = optionalColumn(MediaStore.Audio.Media.DISC_NUMBER)

            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val path = cursor.getString(pathColumn)
                if (path.isNullOrBlank()) {
                    scanAccessGuard.recordUnreadable()
                    continue
                }
                if (excludedFilter.isExcluded(path, null)) continue
                val file = File(path)
                val sizeBytes = scanAccessGuard.readableSize(file) {
                    contentResolver.isIndexedAudioReadable(cursor.getLong(idColumn))
                } ?: continue
                if (isWmaName(file.name)) {
                    indexedWma.add(file)
                    continue
                }
                val id = SongEntity.generateSongId()
                val rawName = cursor.getString(nameColumn)
                val rawTitle = cursor.getString(titleColumn)
                val rawDuration = cursor.getInt(durationColumn) / 1000
                val duration = if (rawDuration > 0) rawDuration else readDurationSecondsFallback(file) ?: 0
                val rawArtist = cursor.getString(artistColumn)
                val rawAlbum = cursor.getString(albumColumn)
                val rawYear = cursor.getString(yearColumn)
                val rawDateModified = cursor.getString(dateModifiedColumn)
                val rawMime = cursor.getString(mimeColumn)
                if (rawTitle?.contains('\uFFFD') == true ||
                    rawArtist?.contains('\uFFFD') == true ||
                    rawAlbum?.contains('\uFFFD') == true
                ) {
                    val repairedByTagLib = runCatching { wmaTags.getAllMetadataFromFile(file) }.getOrNull()
                    if (repairedByTagLib != null) {
                        val embeddedFromRepaired = embeddedMetadataFromSong(repairedByTagLib.song, file)
                        if (embeddedFromRepaired.hasAnyValue) {
                            embeddedMetadataByPath[path] = embeddedFromRepaired
                        }
                        mediaStoreSongs.add(repairedByTagLib)
                        continue
                    }
                }
                val meta = normalizeMediaStoreAudioMeta(
                    fileName = file.name,
                    fileExtension = file.extension,
                    displayName = rawName,
                    title = rawTitle,
                    artist = rawArtist,
                    album = rawAlbum,
                    mimeType = rawMime,
                )

                // extra stream info
                fun positiveInt(column: Int?) = column?.takeUnless { cursor.isNull(it) }
                    ?.let { cursor.getInt(it).takeIf { value -> value > 0 } }
                val bitrate = positiveInt(bitrateColumn)
                val bitsPerSample = positiveInt(bitsPerSampleColumn)
                val sampleRate = positiveInt(sampleRateColumn)
                val genre = genreColumn?.let { cursor.getString(it) }
                var trackNumber = positiveInt(trackNumberColumn)
                var discNumber = positiveInt(discNumberColumn)

                val mediaStoreGenres = genre?.split(ARTIST_SEPARATORS)
                    ?.mapNotNull { it.trim().takeIf { v -> !TagLibScanner.isUnknownTagValue(v) } }
                    .orEmpty()
                val mediaStoreYear = rawYear?.toIntOrNull()?.takeIf { it > 0 }

                // 本地歌曲所有元数据均优先读取文件内嵌标签，仅当标签缺失时回退到 MediaStore
                val embedded = TagLibScanner.readEmbeddedMetadataFromFile(file)
                if (embedded.hasAnyValue) {
                    embeddedMetadataByPath[path] = embedded
                }
                val preferred = resolvePreferredLocalMetadata(
                    embedded = embedded,
                    fallbackTitle = meta.title,
                    fallbackArtists = meta.artists,
                    fallbackAlbum = meta.album,
                    fallbackGenres = mediaStoreGenres,
                    fallbackYear = mediaStoreYear,
                    fallbackTrackNumber = trackNumber,
                    fallbackDiscNumber = discNumber,
                    fallbackArtistText = meta.artistText
                        ?: meta.artists.takeIf { it.isNotEmpty() }?.joinToString(" & "),
                )
                val name = meta.displayName
                val title = preferred.title
                val album = preferred.album
                val mime = meta.mimeType
                val year = preferred.year
                val date = preferred.date
                trackNumber = preferred.trackNumber
                discNumber = preferred.discNumber

                if (SCANNER_DEBUG)
                    Log.d(TAG, "ID: $id, Name: $name, ARTIST: $rawArtist, PATH: $path")

                var dateModified: LocalDateTime? = null

                try {
                    rawDateModified?.toLongOrNull()?.let {
                        dateModified = LocalDateTime.ofInstant(Instant.ofEpochSecond(it), ZoneOffset.UTC)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }

                val artistList = ArrayList<ArtistEntity>()
                val genresList = ArrayList<GenreEntity>()

                preferred.artists.forEach { artistName ->
                    artistList.add(ArtistEntity(ArtistEntity.generateArtistId(), artistName, isLocal = true))
                }

                preferred.genres.forEach { genreName ->
                    genresList.add(GenreEntity(GenreEntity.generateGenreId(), genreName, isLocal = true))
                }
                val albumID = if (album != null) AlbumEntity.generateAlbumId() else null
                val albumEntity = if (album != null && albumID != null) AlbumEntity(
                    id = albumID,
                    title = album,
                    thumbnailUrl = path,
                    songCount = 1,
                    duration = duration,
                    isLocal = true
                ) else null

                mediaStoreSongs.add(
                    SongTempData(
                        Song(
                            song = SongEntity(
                                id = id,
                                title = title,
                                duration = duration,
                                thumbnailUrl = path,
                                inLibrary = LocalDateTime.now(),
                                isLocal = true,
                                localPath = path,
                                localArtistText = preferred.artistText,
                                trackNumber = trackNumber,
                                discNumber = discNumber,
                                albumId = albumID, // this is replaced later anwyays
                                albumName = album,
                                year = year,
                                date = date,
                                dateModified = dateModified,
                            ),
                            artists = artistList,
                            // album not working
                            album = albumEntity,
                            genre = genresList
                        ),
                        FormatEntity(
                            id = id,
                            itag = -1,
                            mimeType = mime,
                            codecs = mime.substringAfter('/'),
                            bitrate = bitrate ?: -1,
                            sampleRate = sampleRate,
                            bitsPerSample = bitsPerSample,
                            contentLength = sizeBytes,
                            loudnessDb = null,
                        )
                    )
                )
            }
        }

        // 系统未归类为音乐的 WMA 仍可能在已授权目录中；只给 WMA 补这条扫描路径。
        val safAudioPaths = if (scanPaths.isNotEmpty()) {
            val safAudioFiles = getScanFiles(scanPaths, excludedScanPaths, context)
            indexedWma.addAll(registerWmaDocuments(safAudioFiles))
            safAudioFiles.mapNotNull { uri ->
                runCatching { absoluteFilePathFromUri(context, uri) }.getOrNull()
            }.map(::normalizeScanPath).toSet()
        } else {
            emptySet()
        }
        for (file in indexedWma) {
            currentCoroutineContext().ensureActive()
            try {
                val scannedWma = advancedScan(file)
                val embeddedWma = embeddedMetadataFromSong(scannedWma.song, file)
                if (embeddedWma.hasAnyValue) {
                    scannedWma.song.song.localPath?.let { wmaPath ->
                        embeddedMetadataByPath[wmaPath] = embeddedWma
                    }
                }
                mediaStoreSongs.add(scannedWma)
            } catch (_: InvalidAudioFileException) {
                // 损坏或不可读的单个文件不影响同目录的其他歌曲。
            }
        }

        // TODO: duplicate songs with different paths will cycle through paths, causing it to be synced instead of ignored...
        var repairPaths: Set<String> = emptySet()
        val finalSongs = if (!refreshExisting) {
            val existingSongs = database.allLocalSongs()
            syncExistingLocalMetadata(database, existingSongs, mediaStoreSongs, embeddedMetadataByPath)
            repairPaths = existingSongs
                .filter(::needsMetadataEncodingRepair)
                .mapNotNull { it.song.localPath }
                .toSet()
            val existingPaths = existingSongs.fastMapNotNull { it.song.localPath }.toSet()
            ArrayList(mediaStoreSongs.filter {
                val path = it.song.song.localPath
                path !in existingPaths || path in repairPaths
            })
        } else {
            mediaStoreSongs
        }

        scannerProgressCurrent.value = finalSongs.size
        if (finalSongs.isNotEmpty()) {
            /**
             * TODO: Delete all local format entity before scan
             */
            scannerState.value = 0
            if (refreshExisting || repairPaths.isEmpty()) {
                syncDB(
                    database, finalSongs, matchCriteria, strictFileNames, strictFilePaths,
                    refreshExisting = refreshExisting, noDisable = true
                )
            } else {
                val songsToAdd = ArrayList(finalSongs.filterNot { it.song.song.localPath in repairPaths })
                val songsToRepair = ArrayList(finalSongs.filter { it.song.song.localPath in repairPaths })
                if (songsToAdd.isNotEmpty()) {
                    syncDB(
                        database, songsToAdd, matchCriteria, strictFileNames, strictFilePaths,
                        refreshExisting = false, noDisable = true
                    )
                }
                if (songsToRepair.isNotEmpty()) {
                    syncDB(
                        database, songsToRepair, matchCriteria, strictFileNames, strictFilePaths,
                        refreshExisting = true, noDisable = true
                    )
                }
            }

        } else {
            Log.i(TAG, "Not syncing, no valid songs found!")
        }

        protectUnindexedExistingSongs(
            database = database,
            effectiveScanDirs = effectiveScanDirs,
            excludedFilter = excludedFilter,
            safAudioPaths = safAudioPaths,
            indexedAudioPaths = mediaStoreSongs.mapNotNull { it.song.song.localPath }
                .map(::normalizeScanPath).toSet(),
        )

        // we handle disabling songs here instead
        scannerState.value = 3
        disableSongsByPath(mediaStoreSongs.mapNotNull { it.song.song.localPath }.toSet(), database)
        finalize(database)
        scannerState.value = 0
        Log.i(TAG, "------------ SYNC: Finished MediaStore FULL Library Sync ------------")
    }

    /** MediaStore 的 DATA 目录筛选漏掉仍存在的歌曲时，禁止把索引缺口当成删除。 */
    private suspend fun protectUnindexedExistingSongs(
        database: MusicDatabase,
        effectiveScanDirs: List<String>,
        excludedFilter: ExcludedFolderFilter,
        safAudioPaths: Set<String>,
        indexedAudioPaths: Set<String>,
    ) {
        if (effectiveScanDirs.isEmpty()) return

        val normalizedScanDirs = effectiveScanDirs.map(::normalizeScanPath)
        database.allLocalSongs().forEach { song ->
            val path = song.song.localPath ?: return@forEach
            val normalizedPath = normalizeScanPath(path)
            if (normalizedPath in indexedAudioPaths) return@forEach
            if (excludedFilter.isExcluded(path, null)) return@forEach
            if (normalizedScanDirs.none { dir ->
                    normalizedPath == dir || normalizedPath.startsWith("$dir/")
                }
            ) return@forEach

            val access = File(path).scanAccess()
            if (normalizedPath in safAudioPaths ||
                access is LocalAudioScanAccess.Readable ||
                access == LocalAudioScanAccess.Unreadable
            ) {
                scanAccessGuard.recordUnindexed()
            }
        }
    }

    private fun normalizeScanPath(path: String): String =
        path.replace('\\', '/').trimEnd('/')

    private suspend fun syncExistingLocalMetadata(
        database: MusicDatabase,
        existingSongs: List<Song>,
        scannedSongs: List<SongTempData>,
        embeddedMetadataByPath: Map<String, TagLibScanner.EmbeddedLocalMetadata>,
    ) {
        val existingByPath = existingSongs.groupBy { it.song.localPath }
        for ((scanned, _) in scannedSongs) {
            val path = scanned.song.localPath ?: continue
            val matchedSongs = existingByPath[path] ?: continue
            val embedded = embeddedMetadataByPath[path]
            val scannedArtists = scanned.artists.map { it.name }
            val scannedGenres = scanned.genre?.map { it.title }.orEmpty()
            for (existing in matchedSongs) {
                currentCoroutineContext().ensureActive()
                val existingArtistNames = existing.artists.map { it.name }
                val existingGenreNames = existing.genre?.map { it.title }.orEmpty()
                val existingAlbum = existing.album?.title ?: existing.song.albumName
                val target = TagLibScanner.EmbeddedLocalMetadata(
                    // 文件内嵌标签有值时始终覆盖旧记录；无内嵌标签时仅补齐缺失或 <unknown> 字段
                    title = embedded?.title ?: scanned.song.title.takeIf {
                        TagLibScanner.isUnknownTagValue(existing.song.title) && !TagLibScanner.isUnknownTagValue(it)
                    },
                    artists = when {
                        embedded != null && embedded.artists.isNotEmpty() -> embedded.artists
                        existingArtistNames.isEmpty() || existingArtistNames.any { TagLibScanner.isUnknownTagValue(it) } -> scannedArtists
                        else -> emptyList()
                    },
                    artistText = embedded?.artistText
                        ?: scanned.song.localArtistText?.takeIf { existing.song.localArtistText.isNullOrBlank() },
                    album = embedded?.album ?: scanned.song.albumName?.takeIf {
                        TagLibScanner.isUnknownTagValue(existingAlbum) && !TagLibScanner.isUnknownTagValue(it)
                    },
                    genres = when {
                        embedded != null && embedded.genres.isNotEmpty() -> embedded.genres
                        existingGenreNames.isEmpty() || existingGenreNames.any { TagLibScanner.isUnknownTagValue(it) } -> scannedGenres
                        else -> emptyList()
                    },
                    year = embedded?.year ?: scanned.song.year?.takeIf {
                        existing.song.year == null && it > 0
                    },
                    date = embedded?.date ?: scanned.song.date?.takeIf { existing.song.date == null },
                    trackNumber = embedded?.trackNumber ?: scanned.song.trackNumber?.takeIf {
                        existing.song.trackNumber == null && it > 0
                    },
                    discNumber = embedded?.discNumber ?: scanned.song.discNumber?.takeIf {
                        existing.song.discNumber == null && it > 0
                    },
                )
                if (metadataNeedsSync(existing, target)) {
                    applyEmbeddedLocalMetadata(database, existing.song.id, path, target)
                }
            }
        }
    }

    private suspend fun syncExistingLocalMetadataFromFiles(
        database: MusicDatabase,
        existingSongs: List<Song>,
        candidatePaths: Set<String>,
    ) {
        if (candidatePaths.isEmpty()) return
        for (existing in existingSongs) {
            val path = existing.song.localPath ?: continue
            if (path !in candidatePaths) continue
            currentCoroutineContext().ensureActive()
            val embedded = TagLibScanner.readEmbeddedMetadataFromFile(File(path))
            if (!embedded.hasAnyValue) continue
            if (metadataNeedsSync(existing, embedded)) {
                applyEmbeddedLocalMetadata(database, existing.song.id, path, embedded)
            }
        }
    }

    private suspend fun disableSongsByPath(validPaths: Set<String>, database: MusicDatabase) {
        currentCoroutineContext().ensureActive()
        scanAccessGuard.requireComplete()
        check(context.checkSelfPermission(MEDIA_PERMISSION_LEVEL) == PackageManager.PERMISSION_GRANTED) {
            "缺少读取本地音乐的权限"
        }
        database.withTransaction {
            disableInvalidLocalSongs()
            for ((song) in allLocalSongs()) {
                if (song.localPath !in validPaths || song.duration < MIN_LOCAL_AUDIO_DURATION_SECONDS) {
                    disableLocalSong(song.id)
                }
            }
        }
    }

    /**
     * Remove inaccessible, and duplicate songs from the library
     */
    private suspend fun finalize(database: MusicDatabase) {
        Log.i(TAG, "Start finalize (database cleanup job)")

        // remove duplicates
        val dupes = database.duplicatedLocalSongs().toMutableList()
        var index = 0

        Log.d(TAG, "Start finalize (duplicate removal) job. Number of candidates: ${dupes.size}")
        while (index < dupes.size) {
            // collect all the duplicates
            val contenders = ArrayList<Pair<SongEntity, Int>>()
            val localPath = dupes[index].localPath
            while (index < dupes.size && dupes[index].localPath == localPath) {
                contenders.add(Pair(dupes[index], database.getLifetimePlayCount(dupes[index].id)))
                index++
            }
            // yeet the lower play count songs
            contenders.remove(contenders.maxByOrNull { it.second })
            contenders.forEach {
                if (SCANNER_DEBUG)
                    Log.v(TAG, "Deleting song ${it.first.id} (${it.first.title})")
                database.delete(it.first)
            }
        }

        // remove duplicated local artists
        val dbArtists: MutableList<Artist> = database.localArtistsByName().toMutableList()
        while (dbArtists.isNotEmpty()) {
            // gather same artists (precondition: artists are ordered by name
            val tmp = ArrayList<Artist>()
            val oldestArtist: Artist = dbArtists.removeAt(0)
            tmp.add(oldestArtist)
            while (dbArtists.isNotEmpty() && dbArtists.first().title == tmp.first().title) {
                tmp.add(dbArtists.removeAt(0))
            }

            if (tmp.size > 1) {
                try {
                    // merge all duplicate artists into the oldest one
                    tmp.removeAt(0)
                    tmp.sortBy { it.artist.bookmarkedAt }
                    tmp.forEach { swapArtists(it.artist, oldestArtist.artist, database) }
                } catch (e: Exception) {
                    reportException(e)
                }
            }
        }

        // remove duplicated local albums
        val dbAlbums: MutableList<AlbumEntity> = database.allLocalAlbumsByName().toMutableList()
        while (dbAlbums.isNotEmpty()) {
            // gather same artists (precondition: artists are ordered by name
            val tmp = ArrayList<AlbumEntity>()
            val oldestAlbum: AlbumEntity = dbAlbums.removeAt(0)
            tmp.add(oldestAlbum)
            while (dbAlbums.isNotEmpty() && dbAlbums.first().title == tmp.first().title) {
                tmp.add(dbAlbums.removeAt(0))
            }

            if (tmp.size > 1) {
                try {
                    // merge all duplicate artists into the oldest one
                    tmp.removeAt(0)
                    tmp.sortBy { it.bookmarkedAt }
                    tmp.forEach { swapAlbums(it, oldestAlbum, database) }
                } catch (e: Exception) {
                    reportException(e)
                }
            }
        }

        // remove duplicated genres
        val dbGenres: MutableList<GenreEntity> = database.allLocalGenresByName().toMutableList()
        while (dbGenres.isNotEmpty()) {
            // gather same artists (precondition: artists are ordered by name
            val tmp = ArrayList<GenreEntity>()
            val oldestGenre: GenreEntity = dbGenres.removeAt(0)
            tmp.add(oldestGenre)
            while (dbGenres.isNotEmpty() && dbGenres.first().title == tmp.first().title) {
                tmp.add(dbGenres.removeAt(0))
            }

            if (tmp.size > 1) {
                try {
                    // merge all duplicate artists into the oldest one
                    tmp.removeAt(0)
                    tmp.sortBy { it.bookmarkedAt }
                    tmp.forEach { swapGenres(it, oldestGenre, database) }
                } catch (e: Exception) {
                    reportException(e)
                }
            }
        }

        Log.i(TAG, "Finished finalize (duplicate removal) job")
    }


    companion object {
        // do not put any thing that should adhere to the scanner lock in here
        const val TAG = "LocalMediaScanner"

        private var ownerId = -1
        private var localScanner: LocalMediaScanner? = null


        var scannerRequestCancel = false

        /**
         * -1: Inactive
         * 0: Idle
         * 1: Discovering (Crawling files)
         * 2: Scanning (Extract metadata and checking playability
         * 3: Syncing (Update database)
         * 4: Scan finished
         */
        var scannerState = MutableStateFlow(-1)
        var scannerProgressTotal = MutableStateFlow(-1)
        var scannerProgressCurrent = MutableStateFlow(-1)
        var scannerProgressProbe = MutableStateFlow(-1)


        /**
         * ==========================
         * Scanner management
         * ==========================
         */

        /**
         * Trust me bro, it should never be null
         */
        fun getScanner(context: Context, scannerImpl: ScannerImpl, owner: Int): LocalMediaScanner {

            if (localScanner == null) {
                // reset to taglib if ffMetadataEx disappears
                if (scannerImpl == ScannerImpl.FFMPEG_EXT && !ENABLE_FFMETADATAEX) {
                    CoroutineScope(lmScannerCoroutine).launch {
                        context.dataStore.edit { settings ->
                            settings[ScannerImplKey] = ScannerImpl.TAGLIB.toString()
                            settings[AutomaticScannerKey] = false
                            runBlocking(Dispatchers.Main) {
                                // TODO: string resource (but will anyone even notice this...)
                                Toast.makeText(context, "FFmpeg extractors are missing", Toast.LENGTH_SHORT).show()
                                Toast.makeText(
                                    context,
                                    "Auto scanner has been disabled to prevent data conflicts. You will need to enable this in local media settings again if you want automatic scanning.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }
                localScanner = LocalMediaScanner(context, scannerImpl)
                scannerProgressTotal.value = 0
                scannerProgressCurrent.value = -1
                scannerProgressProbe.value = 0
            }

            ownerId = owner
            return localScanner!!
        }

        suspend fun destroyScanner(owner: Int) {
            if (owner != ownerId && ownerId != -1) {
                Log.w(TAG, "Scanner instance can only be destroyed by the owner. Aborting. Check your ownerId.")
                return
            }
            ownerId = -1
            localScanner = null
            scannerState.value = -1
            scannerRequestCancel = false
            scannerProgressTotal.value = -1
            scannerProgressCurrent.value = -1
            scannerProgressProbe.value = -1

            Log.i(TAG, "Scanner instance destroyed")
        }


        /**
         * ==========================
         * Scanner extra scan utils
         * ==========================
         */


        internal val BUILTIN_AUDIO_EXTENSIONS = listOf(
            "mp3", "flac", "wav", "m4a", "m4b", "aac", "ogg", "opus",
            "wma", "ape", "wv", "tta", "aiff", "aif", "amr",
            "dsf", "dff", "xm", "mod",
        )
        // IS_MUSIC 是系统分类，不是音频是否可播放；旧系统和导入文件经常未设置该标记。
        internal val BUILTIN_MEDIA_STORE_SELECTION =
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.MIME_TYPE} LIKE ?" +
                BUILTIN_AUDIO_EXTENSIONS.joinToString("") {
                    " OR LOWER(${MediaStore.Audio.Media.DATA}) LIKE ?"
                }
        internal val BUILTIN_MEDIA_STORE_SELECTION_ARGS =
            arrayOf("audio/%", *BUILTIN_AUDIO_EXTENSIONS.map { "%.$it" }.toTypedArray())
        private const val UNKNOWN_MEDIASTORE_TAG = "<unknown>"

        internal fun isSupportedAudioDocument(name: String?, mimeType: String?): Boolean {
            val extension = name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)
            val mime = mimeType?.lowercase(Locale.ROOT)
            if (extension in listOf("m3u", "m3u8") || mime?.contains("mpegurl") == true) return false
            return mime?.startsWith("audio/") == true || (extension != null && extension in BUILTIN_AUDIO_EXTENSIONS)
        }

        internal fun mediaStoreScanProjection(sdkInt: Int, hasExtendedAudio: Boolean): Array<String> =
            arrayListOf(
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.YEAR,
                MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.MIME_TYPE,
            ).apply {
                if (sdkInt >= Build.VERSION_CODES.R) {
                    add(MediaStore.Audio.Media.BITRATE)
                    add(MediaStore.Audio.Media.GENRE)
                    add(MediaStore.Audio.Media.CD_TRACK_NUMBER)
//                    add(MediaStore.Audio.Media.WRITER)
                    add(MediaStore.Audio.Media.DISC_NUMBER)
                }
                if (sdkInt >= Build.VERSION_CODES.TIRAMISU && hasExtendedAudio) {
                    add(MediaStore.Audio.Media.BITS_PER_SAMPLE)
                    add(MediaStore.Audio.Media.SAMPLERATE)
                }
            }.toTypedArray()

        internal data class MediaStoreAudioMeta(
            val displayName: String,
            val title: String,
            val artistText: String?,
            val artists: List<String>,
            val album: String?,
            val mimeType: String,
        )

        /** 构造 MediaStore 查询条件；未指定目录时全盘扫描（含 U 盘等外置存储），不限定路径前缀。 */
        internal fun buildMediaStoreScanSelection(
            scanDirs: List<String>,
            excludedDirs: List<String> = emptyList(),
        ): Pair<String, Array<String>> {
            val selectionBuilder = StringBuilder("($BUILTIN_MEDIA_STORE_SELECTION)")
            val selectionArgs = mutableListOf(*BUILTIN_MEDIA_STORE_SELECTION_ARGS)
            if (scanDirs.isNotEmpty()) {
                scanDirs.forEachIndexed { index, convertedPath ->
                    if (index == 0) {
                        selectionBuilder.append(" AND (")
                    } else {
                        selectionBuilder.append(" OR ")
                    }
                    selectionBuilder.append("${MediaStore.Audio.Media.DATA} LIKE ?")
                    selectionArgs.add("${convertedPath.trimEnd('/')}/%")
                }
                selectionBuilder.append(")")
            }

            val normalizedExcludedDirs = excludedDirs
                .asSequence()
                .map { it.replace('\\', '/').trimEnd('/') }
                .filter { it.isNotBlank() }
                .distinct()
                .toList()
            if (normalizedExcludedDirs.isNotEmpty()) {
                selectionBuilder.append(" AND (")
                normalizedExcludedDirs.forEachIndexed { index, excludedDir ->
                    if (index > 0) selectionBuilder.append(" AND ")
                    selectionBuilder.append("${MediaStore.Audio.Media.DATA} != ?")
                    selectionBuilder.append(" AND ${MediaStore.Audio.Media.DATA} NOT LIKE ? ESCAPE '\\'")
                    selectionArgs.add(excludedDir)
                    selectionArgs.add("${escapeMediaStoreLikePattern(excludedDir)}/%")
                }
                selectionBuilder.append(")")
            }
            return selectionBuilder.toString() to selectionArgs.toTypedArray()
        }

        /** 转义 MediaStore selection 中 LIKE 参数里的通配符，避免目录名改变排除范围。 */
        private fun escapeMediaStoreLikePattern(value: String): String = value
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")

        /** 规范化 Android MediaStore 返回的可空字段，避免旧系统缺省标签引发空指针或 <unknown> 脏数据，并修复 Latin-1 中文乱码。 */
        internal fun normalizeMediaStoreAudioMeta(
            fileName: String,
            fileExtension: String,
            displayName: String?,
            title: String?,
            artist: String?,
            album: String?,
            mimeType: String?,
        ): MediaStoreAudioMeta {
            val repairedName = LocalTagEncodingRepair.repairNullable(displayName)
            val repairedTitle = LocalTagEncodingRepair.repairNullable(title)
            val repairedArtist = LocalTagEncodingRepair.repairNullable(artist)
            val repairedAlbum = LocalTagEncodingRepair.repairNullable(album)
            val safeName = repairedName?.takeIf { it.isNotBlank() } ?: LocalTagEncodingRepair.repair(fileName)
            val safeTitle = if (repairedTitle.isNullOrBlank()) {
                safeName.substringBeforeLast('.').ifBlank { safeName }
            } else {
                repairedTitle
            }
            val safeArtists = if (!repairedArtist.isNullOrBlank() && repairedArtist != UNKNOWN_MEDIASTORE_TAG) {
                repairedArtist.split(ARTIST_NAME_SEPARATORS).mapNotNull { part ->
                    part.trim().takeIf { it.isNotEmpty() }
                }
            } else {
                emptyList()
            }
            val safeAlbum = repairedAlbum?.takeIf { it.isNotBlank() && it != UNKNOWN_MEDIASTORE_TAG }
            val safeMime = mimeType?.takeIf { it.isNotBlank() }
                ?: "audio/${fileExtension.lowercase().ifBlank { "*" }}"
            return MediaStoreAudioMeta(
                displayName = safeName,
                title = safeTitle,
                artistText = repairedArtist?.trim()?.takeIf {
                    it.isNotBlank() && it != UNKNOWN_MEDIASTORE_TAG
                },
                artists = safeArtists,
                album = safeAlbum,
                mimeType = safeMime,
            )
        }

        /** 合并新扫描的本地歌曲与库内既有记录，保留首次入库时间（添加日期）和收藏状态。 */
        internal fun mergeScannedLocalSong(
            oldSong: SongEntity,
            scannedSong: SongEntity,
        ): SongEntity = scannedSong.copy(
            id = oldSong.id,
            inLibrary = oldSong.inLibrary ?: scannedSong.inLibrary,
            localPath = scannedSong.localPath,
            thumbnailUrl = if (OfflineMediaAssetStore.isManagedCoverPath(oldSong.thumbnailUrl)) {
                oldSong.thumbnailUrl
            } else {
                scannedSong.thumbnailUrl
            },
            liked = oldSong.liked,
            likedDate = oldSong.likedDate,
        )

        internal fun needsMetadataEncodingRepair(song: Song): Boolean =
            LocalTagEncodingRepair.needsRepair(song.song.title) ||
                LocalTagEncodingRepair.needsRepair(song.song.albumName) ||
                song.artists.any { LocalTagEncodingRepair.needsRepair(it.name) }

        internal data class PreferredLocalMetadata(
            val title: String,
            val artistText: String?,
            val artists: List<String>,
            val album: String?,
            val genres: List<String>,
            val year: Int?,
            val date: LocalDateTime?,
            val trackNumber: Int?,
            val discNumber: Int?,
        )

        internal data class AppliedLocalMetadata(
            val title: String,
            val artists: List<ArtistEntity>?,
            val album: AlbumEntity?,
            val genres: List<GenreEntity>?,
            val year: Int?,
            val date: LocalDateTime?,
            val trackNumber: Int?,
            val discNumber: Int?,
            val thumbnailUrl: String?,
        )

        private fun sanitizeTagNames(names: List<String>): List<String> {
            val result = ArrayList<String>()
            val seen = HashSet<String>()
            names.forEach { raw ->
                val trimmed = raw.trim()
                if (!TagLibScanner.isUnknownTagValue(trimmed)) {
                    val key = trimmed.lowercase(Locale.ROOT)
                    if (seen.add(key)) {
                        result.add(trimmed)
                    }
                }
            }
            return result
        }

        private fun embeddedMetadataFromSong(song: Song, file: File): TagLibScanner.EmbeddedLocalMetadata {
            val fileStem = file.nameWithoutExtension
            val rawTitle = song.song.title.trim()
            val validTitle = rawTitle.takeIf {
                !TagLibScanner.isUnknownTagValue(it) && it != fileStem && it != file.name
            }
            val validAlbum = (song.album?.title ?: song.song.albumName)?.trim()
                ?.takeIf { !TagLibScanner.isUnknownTagValue(it) }
            return TagLibScanner.EmbeddedLocalMetadata(
                title = validTitle,
                artistText = song.song.localArtistText,
                artists = sanitizeTagNames(song.artists.map { it.name }),
                album = validAlbum,
                genres = sanitizeTagNames(song.genre?.map { it.title }.orEmpty()),
                year = song.song.year?.takeIf { it > 0 },
                date = song.song.date,
                trackNumber = song.song.trackNumber?.takeIf { it > 0 },
                discNumber = song.song.discNumber?.takeIf { it > 0 },
            )
        }

        /** 本地音频内嵌标签音乐人优先，仅当文件无有效内嵌音乐人时才回退到 MediaStore。 */
        internal fun resolvePreferredLocalArtists(
            embeddedArtists: List<String>,
            fallbackArtists: List<String>,
        ): List<String> {
            val cleanedEmbedded = sanitizeTagNames(embeddedArtists)
            return cleanedEmbedded.ifEmpty { sanitizeTagNames(fallbackArtists) }
        }

        /** 本地音频所有元数据均优先使用文件内嵌标签，仅在对应标签缺失时回退到 MediaStore。 */
        internal fun resolvePreferredLocalMetadata(
            embedded: TagLibScanner.EmbeddedLocalMetadata,
            fallbackTitle: String,
            fallbackArtists: List<String>,
            fallbackAlbum: String?,
            fallbackGenres: List<String>,
            fallbackYear: Int?,
            fallbackTrackNumber: Int?,
            fallbackDiscNumber: Int?,
            fallbackArtistText: String? = null,
        ): PreferredLocalMetadata {
            val preferredTitle = embedded.title?.trim()
                ?.takeIf { !TagLibScanner.isUnknownTagValue(it) }
                ?: fallbackTitle
            val preferredArtists = resolvePreferredLocalArtists(embedded.artists, fallbackArtists)
            val preferredAlbum = embedded.album?.trim()
                ?.takeIf { !TagLibScanner.isUnknownTagValue(it) }
                ?: fallbackAlbum?.trim()?.takeIf { !TagLibScanner.isUnknownTagValue(it) }
            val preferredGenres = sanitizeTagNames(embedded.genres)
                .ifEmpty { sanitizeTagNames(fallbackGenres) }
            val preferredDate = embedded.date
            val preferredYear = embedded.year?.takeIf { it > 0 }
                ?: preferredDate?.year
                ?: fallbackYear?.takeIf { it > 0 }
            val preferredTrack = embedded.trackNumber?.takeIf { it > 0 }
                ?: fallbackTrackNumber?.takeIf { it > 0 }
            val preferredDisc = embedded.discNumber?.takeIf { it > 0 }
                ?: fallbackDiscNumber?.takeIf { it > 0 }

            return PreferredLocalMetadata(
                title = preferredTitle,
                artistText = embedded.artistText?.trim()?.takeIf { it.isNotBlank() }
                    ?: fallbackArtistText?.trim()?.takeIf { it.isNotBlank() },
                artists = preferredArtists,
                album = preferredAlbum,
                genres = preferredGenres,
                year = preferredYear,
                date = preferredDate,
                trackNumber = preferredTrack,
                discNumber = preferredDisc,
            )
        }

        /** 判断现有标签列表（音乐人/流派）是否需要同步为目标列表（目标为空时不覆盖现有数据）。 */
        internal fun artistsNeedSync(
            existingArtists: List<String>,
            preferredArtists: List<String>,
        ): Boolean {
            val target = sanitizeTagNames(preferredArtists)
            if (target.isEmpty()) return false
            if (existingArtists.any { TagLibScanner.isUnknownTagValue(it) || it != it.trim() }) {
                return true
            }
            val current = sanitizeTagNames(existingArtists)
            if (current.size != existingArtists.size || current.size != target.size) return true
            return !current.zip(target).all { (cur, next) -> cur.equals(next, ignoreCase = true) }
        }

        internal fun metadataNeedsSync(
            existingTitle: String,
            existingArtists: List<String>,
            existingAlbum: String?,
            existingGenres: List<String>,
            existingYear: Int?,
            existingDate: LocalDateTime?,
            existingTrackNumber: Int?,
            existingDiscNumber: Int?,
            target: TagLibScanner.EmbeddedLocalMetadata,
            existingArtistText: String? = null,
        ): Boolean {
            val targetTitle = target.title?.trim()?.takeIf { !TagLibScanner.isUnknownTagValue(it) }
            if (targetTitle != null && existingTitle != targetTitle) return true
            val targetArtistText = target.artistText?.trim()?.takeIf { it.isNotBlank() }
            if (targetArtistText != null && existingArtistText?.trim() != targetArtistText) return true
            if (artistsNeedSync(existingArtists, target.artists)) return true
            val targetAlbum = target.album?.trim()?.takeIf { !TagLibScanner.isUnknownTagValue(it) }
            if (targetAlbum != null && existingAlbum?.trim() != targetAlbum) return true
            if (artistsNeedSync(existingGenres, target.genres)) return true
            val targetYear = target.year?.takeIf { it > 0 } ?: target.date?.year
            if (targetYear != null && existingYear != targetYear) return true
            if (target.date != null && existingDate != target.date) return true
            val targetTrack = target.trackNumber?.takeIf { it > 0 }
            if (targetTrack != null && existingTrackNumber != targetTrack) return true
            val targetDisc = target.discNumber?.takeIf { it > 0 }
            if (targetDisc != null && existingDiscNumber != targetDisc) return true
            return false
        }

        internal fun metadataNeedsSync(
            existing: Song,
            target: TagLibScanner.EmbeddedLocalMetadata,
        ): Boolean = metadataNeedsSync(
            existingTitle = existing.song.title,
            existingArtists = existing.artists.map { it.name },
            existingAlbum = existing.album?.title ?: existing.song.albumName,
            existingGenres = existing.genre?.map { it.title }.orEmpty(),
            existingYear = existing.song.year,
            existingDate = existing.song.date,
            existingTrackNumber = existing.song.trackNumber,
            existingDiscNumber = existing.song.discNumber,
            target = target,
            existingArtistText = existing.song.localArtistText,
        )

        /** 将本地歌曲的全部非空内嵌元数据同步写入数据库，并返回更新后的实体快照。 */
        internal suspend fun applyEmbeddedLocalMetadata(
            database: MusicDatabase,
            songId: String,
            localPath: String,
            target: TagLibScanner.EmbeddedLocalMetadata,
        ): AppliedLocalMetadata? {
            if (!target.hasAnyValue) return null
            val targetTitle = target.title?.trim()?.takeIf { !TagLibScanner.isUnknownTagValue(it) }
            val targetArtists = sanitizeTagNames(target.artists)
            val targetAlbum = target.album?.trim()?.takeIf { !TagLibScanner.isUnknownTagValue(it) }
            val targetGenres = sanitizeTagNames(target.genres)
            val targetDate = target.date
            val targetYear = target.year?.takeIf { it > 0 } ?: targetDate?.year
            val targetTrack = target.trackNumber?.takeIf { it > 0 }
            val targetDisc = target.discNumber?.takeIf { it > 0 }
            val preferLocalCover = LocalArtworkHelper.hasLocalArtwork(localPath)

            var applied: AppliedLocalMetadata? = null
            database.withTransaction {
                val entity = songEntityById(songId) ?: return@withTransaction
                if (!entity.isLocal || entity.localPath != localPath) return@withTransaction

                var resolvedArtists: List<ArtistEntity>? = null
                if (targetArtists.isNotEmpty()) {
                    val artists = targetArtists.map { name ->
                        localArtistsByNameFuzzy(name).firstOrNull { it.name.equals(name, ignoreCase = true) }
                            ?: ArtistEntity(ArtistEntity.generateArtistId(), name, isLocal = true).also { insert(it) }
                    }.distinctBy { it.id }
                    unlinkSongArtists(songId)
                    artists.forEachIndexed { position, artist ->
                        insert(SongArtistMap(songId, artist.id, position))
                    }
                    resolvedArtists = artists
                }

                var resolvedAlbum: AlbumEntity? = null
                if (targetAlbum != null) {
                    val existingAlbum = localAlbumsByNameFuzzy(targetAlbum)
                        .firstOrNull { it.title.equals(targetAlbum, ignoreCase = true) }
                    val album = if (existingAlbum != null) {
                        if (entity.albumId != existingAlbum.id) {
                            val updatedAlbum = existingAlbum.copy(
                                thumbnailUrl = existingAlbum.thumbnailUrl ?: localPath,
                                songCount = existingAlbum.songCount + 1,
                            )
                            update(updatedAlbum)
                            updatedAlbum
                        } else {
                            existingAlbum
                        }
                    } else {
                        AlbumEntity(
                            id = AlbumEntity.generateAlbumId(),
                            title = targetAlbum,
                            thumbnailUrl = localPath,
                            songCount = 1,
                            duration = entity.duration.coerceAtLeast(0),
                            isLocal = true,
                        ).also { insert(it) }
                    }
                    unlinkSongAlbums(songId)
                    insert(SongAlbumMap(songId, album.id, targetTrack ?: 0))
                    resolvedAlbum = album
                }

                var resolvedGenres: List<GenreEntity>? = null
                if (targetGenres.isNotEmpty()) {
                    val genres = targetGenres.map { title ->
                        localGenreByNameFuzzy(title).firstOrNull { it.title.equals(title, ignoreCase = true) }
                            ?: GenreEntity(GenreEntity.generateGenreId(), title, isLocal = true).also { insert(it) }
                    }.distinctBy { it.id }
                    unlinkSongGenres(songId)
                    genres.forEachIndexed { position, genre ->
                        insert(SongGenreMap(songId, genre.id, position))
                    }
                    resolvedGenres = genres
                }

                val preserveManagedCover = OfflineMediaAssetStore.isManagedCoverPath(entity.thumbnailUrl)
                val updatedEntity = entity.copy(
                    title = targetTitle ?: entity.title,
                    localArtistText = target.artistText?.trim()?.takeIf { it.isNotBlank() }
                        ?: entity.localArtistText,
                    albumId = resolvedAlbum?.id ?: entity.albumId,
                    albumName = resolvedAlbum?.title ?: entity.albumName,
                    year = targetYear ?: entity.year,
                    date = targetDate ?: entity.date,
                    trackNumber = targetTrack ?: entity.trackNumber,
                    discNumber = targetDisc ?: entity.discNumber,
                    thumbnailUrl = when {
                        preserveManagedCover -> entity.thumbnailUrl
                        preferLocalCover -> localPath
                        else -> entity.thumbnailUrl
                    },
                )
                if (updatedEntity != entity) {
                    update(updatedEntity)
                }

                applied = AppliedLocalMetadata(
                    title = updatedEntity.title,
                    artists = resolvedArtists,
                    album = resolvedAlbum,
                    genres = resolvedGenres,
                    year = updatedEntity.year,
                    date = updatedEntity.date,
                    trackNumber = updatedEntity.trackNumber,
                    discNumber = updatedEntity.discNumber,
                    thumbnailUrl = updatedEntity.thumbnailUrl,
                )
            }
            return applied
        }

        /** 将本地歌曲的音乐人关联更新为本地元数据解析出的音乐人，返回更新后的实体列表。 */
        internal suspend fun replaceLocalSongArtists(
            database: MusicDatabase,
            songId: String,
            localPath: String,
            preferredArtistNames: List<String>,
        ): List<ArtistEntity>? = applyEmbeddedLocalMetadata(
            database = database,
            songId = songId,
            localPath = localPath,
            target = TagLibScanner.EmbeddedLocalMetadata(artists = preferredArtistNames),
        )?.artists

        /** 部分车机 MediaStore 未写入音频时长时，尝试用 TagLib 补读秒数。 */
        private fun readDurationSecondsFallback(file: File): Int? = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                TagLib.getAudioProperties(pfd.dup().detachFd())?.length?.div(1000)
            }
        }.getOrNull()

        /**
         * 内置默认扫描：从 MediaStore 列出全盘音乐音频（含内部存储与 U 盘等外置卷）
         */
        private fun getBuiltinMediaFiles(
            context: Context,
            guard: LocalMediaScanGuard,
            excluded: ExcludedFolderFilter,
        ): List<File> {
            val (selection, selectionArgs) = buildMediaStoreScanSelection(
                scanDirs = emptyList(),
                excludedDirs = excluded.absolutePathsForMediaStore(),
            )
            val cursor = context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media.DATA, MediaStore.Audio.Media._ID),
                selection,
                selectionArgs,
                null,
            ) ?: throw IOException("无法读取系统音乐索引")
            return cursor.use {
                buildList {
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(0)
                        if (path.isNullOrBlank()) {
                            guard.recordUnreadable()
                            continue
                        }
                        if (excluded.isExcluded(path, null)) continue
                        val file = File(path)
                        if (guard.readableSize(file) {
                                context.contentResolver.isIndexedAudioReadable(cursor.getLong(1))
                            } != null
                        ) add(file)
                    }
                }
            }
        }

        /**
         * Build a list of files to scan, taking in hidden folders into account. Hidden folders
         * will override inclusions. All subdirectories will also be affected.
         */
        fun getScanFiles(scanPaths: List<Uri>, excludedScanPaths: List<Uri>, context: Context): List<Uri> {
            val allSongs = ArrayList<Uri>()
            val excluded = ExcludedFolderFilter.fromUris(context, excludedScanPaths)
            if (!excluded.isEmpty) {
                Log.i(TAG, "隐藏文件夹生效：$excluded")
            }

            // 解析失败不应让整个扫描崩掉
            fun absPath(uri: Uri): String? = runCatching { absoluteFilePathFromUri(context, uri) }.getOrNull()

            // 整个扫描路径被隐藏时直接跳过
            val resultingPaths = scanPaths.filterNot { incl ->
                excluded.isExcluded(absPath(incl), incl)
            }

            resultingPaths.forEach { path ->
                try {
                    val file = documentFileFromUri(context, path)
                    if (file == null || !file.isDirectory || !file.canRead()) {
                        // 已删除的目录仍可按空结果对账，失去授权的目录必须保留旧曲库。
                        if (fileFromUri(context, path)?.scanAccess() == LocalAudioScanAccess.Missing) return@forEach
                        throw LocalMediaScanAccessException("无法访问扫描目录，已保留现有曲库；请重新授权目录后重试")
                    } else {
                        val songsHere = ArrayList<DocumentFile>()
                        scanDfRecursive(
                            dir = file,
                            result = songsHere,
                            validator = { isAudioDocumentFile(it) },
                            excluded = excluded,
                        )

                        allSongs.addAll(
                            songsHere.fastFilter { song ->
                                !excluded.isExcluded(absPath(song.uri), song.uri)
                            }.map { it.uri }
                        )
                    }
                } catch (e: FileNotFoundException) {
                    throw LocalMediaScanAccessException("无法读取扫描目录，已保留现有曲库；请重新授权目录后重试")
                }
            }

            return allSongs.fastDistinctBy { it.toString() }
        }

        fun scanDfRecursive(
            dir: DocumentFile,
            result: ArrayList<DocumentFile>,
            scanHidden: Boolean = false,
            validator: ((DocumentFile) -> Boolean)? = null,
            excluded: ExcludedFolderFilter? = null,
        ): DocumentFile? {
            if (!dir.canRead()) {
                throw LocalMediaScanAccessException("无法读取扫描目录，已保留现有曲库；请重新授权目录后重试")
            }
            val files = dir.listFiles()
            for (file in files) {
                if (!scanHidden && file.name?.startsWith(".") == true) continue
                // 被隐藏的文件夹连同其子目录整个跳过
                if (excluded != null && excluded.isExcludedUri(file.uri)) continue
                if (file.isDirectory && (scanHidden || !file.listFiles().any { it.name == ".nomedia" })) {
                    // look into subdirs
                    scanDfRecursive(file, result, scanHidden, validator, excluded)
                } else {
                    // add if file matches
                    if (validator == null || validator(file)) {
                        result.add(file)
                        scannerProgressProbe.value++
                        if (scannerProgressProbe.value % 20 == 0) {
                            scannerProgressTotal.value = scannerProgressProbe.value
                        }
                    }
                }
            }
            return null
        }

        /**
         * Quickly rebuild a skeleton directory tree of local files based on the database
         *
         * Notes:
         * If files move around, that's on you to re run the scanner.
         * If the metadata changes, that's also on you to re run the scanner.
         *
         * @param scanPaths List of whitelist paths to scan under. This assumes
         * the current directory is /storage/emulated/0/ a.k.a, /sdcard.
         * For example, to scan under Music and Documents/songs --> ("Music", Documents/songs)
         * @param filter Raw file path
         */
        suspend fun refreshLocal(
            database: MusicDatabase,
            filter: String
        ): DirectoryTree {
            val newDirectoryStructure = DirectoryTree(filter.trimEnd { it == '/' }, CulmSongs(0))

            // get songs from db
            val existingSongs: List<Song> = database.localSongsInDirShallow(filter)

            Log.i(TAG, "------------ SCAN: Starting Quick Directory Rebuild ------------")

            // Build directory tree with existing files
            existingSongs.forEach { s ->
                val path = s.song.localPath ?: return@forEach
                val filterPath =
                    (if (path.startsWith(filter)) path.substringAfter(filter) else path).trimStart { it == '/' }
                newDirectoryStructure.insert(filterPath, s)
            }

            Log.i(TAG, "------------ SCAN: Finished Quick Directory Rebuild ------------")
            return newDirectoryStructure.androidStorageWorkaround()
        }


        /**
         * ==========================
         * Scanner helpers
         * ==========================
         */


        /**
         * Check if artists are the same
         *
         *  Both null == same artists
         *  Either null == different artists
         */
        fun compareArtist(a: List<ArtistEntity>, b: List<ArtistEntity>): Boolean {
            if (a.isEmpty() && b.isEmpty()) {
                return true
            } else if (a.isEmpty() || b.isEmpty()) {
                return false
            }

            // compare entries
            if (a.size != b.size) {
                return false
            }
            val matchingArtists = a.filter { artist ->
                b.any { it.name.equals(artist.name, false) }
            }

            return matchingArtists.size == a.size
        }

        /**
         * Check if albums are the same
         *
         *  Both null == same albums
         *  Either null == different albums
         */
        fun compareAlbum(a: AlbumEntity?, b: AlbumEntity?): Boolean {
            if (a == null && b == null) return true
            if (a == null || b == null) return false

            return a.title.equals(b.title, false)
        }

        /**
         * Check the similarity of a song
         *
         * @param a
         * @param b
         * @param matchStrength How lax should the scanner be
         */
        fun compareM3uSong(
            a: Song,
            b: Song,
            matchStrength: ScannerM3uMatchCriteria = ScannerM3uMatchCriteria.LEVEL_1,
        ): Boolean {
            val matchStrength = when (matchStrength) {
                ScannerM3uMatchCriteria.LEVEL_1 -> ScannerMatchCriteria.LEVEL_1
                ScannerM3uMatchCriteria.LEVEL_2 -> ScannerMatchCriteria.LEVEL_2
                else -> ScannerMatchCriteria.LEVEL_1
            }
            return compareSong(a, b, matchStrength)
        }

        /**
         * Check the similarity of a song
         *
         * @param a
         * @param b
         * @param matchStrength How lax should the scanner be
         * @param strictFileNames Whether to consider file names
         */
        fun compareSong(
            a: Song,
            b: Song,
            matchStrength: ScannerMatchCriteria = ScannerMatchCriteria.LEVEL_2,
            strictFileNames: Boolean = false,
            strictFilePaths: Boolean = false,
        ): Boolean {
            /**
             * Compare file paths
             *
             * I draw the "user error" line here
             */
            fun closeEnough(): Boolean {
                return a.song.localPath == b.song.localPath
            }
            if (strictFilePaths) {
                return closeEnough()
            }
            // if match file names
            if (strictFileNames &&
                (a.song.localPath?.substringAfterLast('/') !=
                        b.song.localPath?.substringAfterLast('/'))
            ) {
                return false
            }

            // compare songs based on scanner strength
            return when (matchStrength) {
                ScannerMatchCriteria.LEVEL_1 -> a.song.title == b.song.title
                ScannerMatchCriteria.LEVEL_2 -> closeEnough() || (a.song.title == b.song.title &&
                        compareArtist(a.artists, b.artists))

                ScannerMatchCriteria.LEVEL_3 -> closeEnough() || (a.song.title == b.song.title &&
                        compareArtist(a.artists, b.artists) && compareAlbum(a.album, b.album))
            }
        }

        /**
         * Swap all participation(s) with old artist to use new artist
         *
         * p.s. This is here instead of DatabaseDao because it won't compile there because
         * "oooga boooga error in generated code"
         */
        private suspend fun swapArtists(old: ArtistEntity, new: ArtistEntity, database: MusicDatabase) {
            database.withTransaction {
                if (artistById(old.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent old artist in database with id: ${old.id}"))
                    return@withTransaction
                }
                if (artistById(new.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent new artist in database with id: ${new.id}"))
                    return@withTransaction
                }

                // update participation(s)
                updateSongArtistMap(old.id, new.id)
                updateAlbumArtistMap(old.id, new.id)

                // nuke old artist
                safeDeleteArtist(old.id)
            }
        }

        private suspend fun swapAlbums(old: AlbumEntity, new: AlbumEntity, database: MusicDatabase) {
            database.withTransaction {
                if (albumById(old.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent old album in database with id: ${old.id}"))
                    return@withTransaction
                }
                if (albumById(new.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent new album in database with id: ${new.id}"))
                    return@withTransaction
                }

                // update participation(s)
                updateSongAlbumMap(old.id, new.id)

                // nuke old artist
                safeDeleteAlbum(old.id)
            }
        }

        private suspend fun swapGenres(old: GenreEntity, new: GenreEntity, database: MusicDatabase) {
            database.withTransaction {
                if (genreById(old.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent old album in database with id: ${old.id}"))
                    return@withTransaction
                }
                if (genreById(new.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent new album in database with id: ${new.id}"))
                    return@withTransaction
                }

                // update participation(s)
                updateSongGenreMap(old.id, new.id)

                // nuke old genre
                safeDeleteGenre(old.id)
            }
        }
    }
}

class InvalidAudioFileException(message: String) : Throwable(message)
class ScannerAbortException(message: String) : Throwable(message)

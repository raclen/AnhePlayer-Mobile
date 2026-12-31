package com.dd3boh.outertune.backup

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.dd3boh.outertune.constants.DomesticRadioFavoritesKey
import com.dd3boh.outertune.constants.LxActiveSourceIdKey
import com.dd3boh.outertune.constants.LxSourceListKey
import com.dd3boh.outertune.constants.LxSourceNameKey
import com.dd3boh.outertune.constants.LxSourceScriptKey
import com.dd3boh.outertune.constants.LxSourceSelectionRevisionKey
import com.dd3boh.outertune.constants.OnlinePlaylistFavoritesKey
import com.dd3boh.outertune.constants.PlaylistFilter
import com.dd3boh.outertune.constants.PlaylistSortType
import com.dd3boh.outertune.constants.RadioFavoriteStationsKey
import com.dd3boh.outertune.constants.RadioFavoritesKey
import com.dd3boh.outertune.constants.WebDavAutoSyncKey
import com.dd3boh.outertune.constants.WebDavSyncLxSourcesKey
import com.dd3boh.outertune.constants.WebDavSyncOnlinePlaylistsKey
import com.dd3boh.outertune.constants.WebDavSyncRadioKey
import com.dd3boh.outertune.constants.WebDavSyncSongsKey
import com.dd3boh.outertune.constants.WebDavUrlKey
import com.dd3boh.outertune.constants.WebDavUsernameKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.radio.DomesticRadioCatalog
import com.dd3boh.outertune.radio.RadioFavorites
import com.dd3boh.outertune.radio.RadioStation
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.lx.LxSourceItem
import com.dd3boh.outertune.source.lx.LxSourceSelection
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.playlist.OnlinePlaylistFavorites
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

enum class RestoreMode {
    APPEND,
    OVERWRITE,
}

enum class WebDavSyncPhase {
    IDLE,
    SYNCING,
    SUCCESS,
    ERROR,
}

data class WebDavSyncStatus(
    val phase: WebDavSyncPhase = WebDavSyncPhase.IDLE,
    val lastSyncAt: Long? = null,
    val lastDirection: SyncDirection? = null,
    val error: String? = null,
)

data class SyncSummary(
    val direction: SyncDirection,
    val sheetsCount: Int,
    val songsCount: Int,
    val radioCount: Int = 0,
    val onlinePlaylistsCount: Int = 0,
    val lxSourcesCount: Int = 0,
    val conflictsCount: Int = 0,
)

@Singleton
class WebDavSyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MusicDatabase,
) {
    private val credentialStore = WebDavCredentialStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val started = AtomicBoolean(false)
    private val applyingRemoteSync = AtomicBoolean(false)
    private val lastForegroundSyncAt = AtomicLong(0L)
    private var observerJob: Job? = null

    private val _status = MutableStateFlow(
        credentialStore.readSyncMeta().let { meta ->
            WebDavSyncStatus(
                phase = WebDavSyncPhase.IDLE,
                lastSyncAt = meta?.lastSyncAt,
                lastDirection = meta?.lastDirection,
            )
        },
    )
    val status: StateFlow<WebDavSyncStatus> = _status.asStateFlow()

    fun readPassword(): String = credentialStore.readPassword()

    fun savePassword(password: String) {
        credentialStore.writePassword(password)
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            context.dataStore.data
                .map { it[WebDavAutoSyncKey] ?: false }
                .distinctUntilChanged()
                .collect { enabled ->
                    observerJob?.cancel()
                    observerJob = null
                    if (enabled) {
                        observerJob = launchAutoSyncObserver()
                    }
                }
        }
    }

    fun onAppForeground() {
        if (!started.get()) return
        scope.launch {
            val prefs = context.dataStore.data.first()
            if (prefs[WebDavAutoSyncKey] != true) return@launch
            if (readCredentials(prefs) == null) return@launch
            val now = System.currentTimeMillis()
            if (now - lastForegroundSyncAt.get() < FOREGROUND_THROTTLE_MS) return@launch
            lastForegroundSyncAt.set(now)
            syncNow()
        }
    }

    suspend fun testConnection(
        url: String,
        username: String,
        password: String,
    ): Result<Unit> = runCatching {
        val creds = validateCredentials(url, username, password)
        val ok = WebDavClient.testConnection(creds.url, creds.username, creds.password)
        check(ok) { "WebDAV 连接失败，请检查地址与账号权限" }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun backupToWebDav(): Result<SyncSummary> = syncMutex.withLock {
        runCatching {
            val prefs = context.dataStore.data.first()
            val configuredCreds = readCredentials(prefs) ?: error("请先完整填写 WebDAV 地址、账号和密码")
            val songsEnabled = prefs[WebDavSyncSongsKey] ?: true
            val companionSections = enabledCompanionSections(prefs)
            check(songsEnabled || companionSections.isNotEmpty()) { "请至少开启一项同步内容" }
            val creds = prepareCredentials(configuredCreds, createDirectory = true)
            val serverKey = computeWebDavServerKey(creds.url, creds.username)
            val prevMeta = credentialStore.readSyncMeta()?.takeIf { it.serverKey == serverKey }

            var uploadSheetsCount = 0
            var uploadSongsCount = 0
            var uploadedHash: String? = prevMeta?.lastSyncHash
            if (songsEnabled) {
                val localData = buildLocalBackupData()
                val remoteFile = WebDavClient.getFile(creds.url, creds.username, creds.password)
                val remoteSheets = remoteFile.content?.let { raw ->
                    PlaylistBackupMapper.parseBackupJson(raw).musicSheets
                }
                val uploadSheets = if (remoteSheets != null) {
                    PlaylistBackupMapper.preparePushSheets(localData.musicSheets, remoteSheets)
                } else {
                    localData.musicSheets
                }
                val uploadData = localData.copy(musicSheets = uploadSheets)
                WebDavClient.putFile(
                    creds.url,
                    creds.username,
                    creds.password,
                    PlaylistBackupMapper.encodeBackupJson(uploadData),
                    remote = remoteFile,
                )
                uploadedHash = PlaylistBackupMapper.computeSyncSheetsHash(localData.musicSheets)
                uploadSheetsCount = uploadData.musicSheets.size
                uploadSongsCount = uploadData.musicSheets.sumOf { it.musicList.size }
            }

            val companion = backupCompanion(creds, prefs, companionSections)
            val now = System.currentTimeMillis()
            credentialStore.writeSyncMeta(
                WebDavSyncMeta(
                    serverKey = serverKey,
                    lastSyncHash = uploadedHash,
                    lastSyncAt = now,
                    lastDirection = SyncDirection.PUSH,
                    // 单向上传没有把远端并集应用到本机，不能据此推进删除判断所用的基线。
                    sectionBases = prevMeta?.sectionBases.orEmpty(),
                ),
            )
            _status.value = WebDavSyncStatus(
                phase = WebDavSyncPhase.SUCCESS,
                lastSyncAt = now,
                lastDirection = SyncDirection.PUSH,
            )
            SyncSummary(
                direction = SyncDirection.PUSH,
                sheetsCount = uploadSheetsCount,
                songsCount = uploadSongsCount,
                radioCount = companion.radioCount,
                onlinePlaylistsCount = companion.onlinePlaylistsCount,
                lxSourcesCount = companion.lxSourcesCount,
                conflictsCount = companion.conflicts,
            )
        }.onFailure { err ->
            if (err is CancellationException) throw err
            AppLogManager.w(TAG, "WebDAV 手动备份失败: ${err.message}")
        }
    }

    suspend fun restoreFromWebDav(mode: RestoreMode): Result<SyncSummary> = syncMutex.withLock {
        runCatching {
            val prefs = context.dataStore.data.first()
            val configuredCreds = readCredentials(prefs) ?: error("请先完整填写 WebDAV 地址、账号和密码")
            val songsEnabled = prefs[WebDavSyncSongsKey] ?: true
            val companionSections = enabledCompanionSections(prefs)
            check(songsEnabled || companionSections.isNotEmpty()) { "请至少开启一项同步内容" }
            val creds = prepareCredentials(
                configuredCreds,
                createDirectory = false,
                missingMessage = if (songsEnabled) "远程备份文件不存在" else "远程同步数据不存在",
            )
            val serverKey = computeWebDavServerKey(creds.url, creds.username)
            val prevMeta = credentialStore.readSyncMeta()?.takeIf { it.serverKey == serverKey }

            var remoteSheetsCount = 0
            var remoteSongsCount = 0
            var restoredHash: String? = prevMeta?.lastSyncHash
            if (songsEnabled) {
                val raw = WebDavClient.getFile(creds.url, creds.username, creds.password).content
                    ?: error("远程备份文件不存在")
                val remoteData = PlaylistBackupMapper.parseBackupJson(raw)
                applyBackupSheets(remoteData.musicSheets, mode)
                val latestLocal = buildLocalBackupData()
                restoredHash = PlaylistBackupMapper.computeSyncSheetsHash(latestLocal.musicSheets)
                remoteSheetsCount = remoteData.musicSheets.size
                remoteSongsCount = remoteData.musicSheets.sumOf { it.musicList.size }
            }

            val companion = restoreCompanion(
                creds = creds,
                prefs = prefs,
                sections = companionSections,
                mode = mode,
                previousBases = prevMeta?.sectionBases.orEmpty(),
                requireFile = !songsEnabled,
            )
            val now = System.currentTimeMillis()
            val direction = if (mode == RestoreMode.OVERWRITE) SyncDirection.PULL else SyncDirection.MERGE
            credentialStore.writeSyncMeta(
                WebDavSyncMeta(
                    serverKey = serverKey,
                    lastSyncHash = restoredHash,
                    lastSyncAt = now,
                    lastDirection = direction,
                    sectionBases = companion.bases,
                ),
            )
            _status.value = WebDavSyncStatus(
                phase = WebDavSyncPhase.SUCCESS,
                lastSyncAt = now,
                lastDirection = direction,
            )
            SyncSummary(
                direction = direction,
                sheetsCount = remoteSheetsCount,
                songsCount = remoteSongsCount,
                radioCount = companion.radioCount,
                onlinePlaylistsCount = companion.onlinePlaylistsCount,
                lxSourcesCount = companion.lxSourcesCount,
                conflictsCount = companion.conflicts,
            )
        }.onFailure { err ->
            if (err is CancellationException) throw err
            AppLogManager.w(TAG, "WebDAV 恢复失败: ${err.message}")
        }
    }

    suspend fun syncNow(): Result<SyncSummary> = syncMutex.withLock {
        val prevStatus = _status.value
        _status.value = prevStatus.copy(phase = WebDavSyncPhase.SYNCING, error = null)

        val result = runCatching {
            val prefs = context.dataStore.data.first()
            val configuredCreds = readCredentials(prefs) ?: error("请先完整填写 WebDAV 地址、账号和密码")
            val songsEnabled = prefs[WebDavSyncSongsKey] ?: true
            val companionSections = enabledCompanionSections(prefs)
            if (!songsEnabled && companionSections.isEmpty()) {
                _status.value = prevStatus.copy(phase = WebDavSyncPhase.SUCCESS, error = null)
                return@runCatching SyncSummary(SyncDirection.NOOP, 0, 0)
            }
            val creds = prepareCredentials(configuredCreds, createDirectory = true)
            val serverKey = computeWebDavServerKey(creds.url, creds.username)
            val prevMeta = credentialStore.readSyncMeta()
            val sameServer = prevMeta?.takeIf { it.serverKey == serverKey }
            val baseHash = sameServer?.lastSyncHash

            var sheetDirection = SyncDirection.NOOP
            var sheetsCount = 0
            var songsCount = 0
            var finalHash = baseHash
            if (songsEnabled) {
                val localData = buildLocalBackupData()
                val localSyncHash = PlaylistBackupMapper.computeSyncSheetsHash(localData.musicSheets)
                val remoteFile = WebDavClient.getFile(creds.url, creds.username, creds.password)
                val raw = remoteFile.content

                val finalSheets: List<BackupSheet>
                val direction: SyncDirection

                if (raw == null) {
                    WebDavClient.putFile(
                        creds.url,
                        creds.username,
                        creds.password,
                        PlaylistBackupMapper.encodeBackupJson(localData),
                        remote = remoteFile,
                    )
                    finalSheets = localData.musicSheets
                    finalHash = localSyncHash
                    direction = SyncDirection.PUSH
                } else {
                    val remoteData = PlaylistBackupMapper.parseBackupJson(raw)
                    val remoteSyncHash = PlaylistBackupMapper.computeSyncSheetsHash(remoteData.musicSheets)

                    when {
                        localSyncHash == remoteSyncHash -> {
                            finalSheets = remoteData.musicSheets
                            finalHash = localSyncHash
                            direction = SyncDirection.NOOP
                        }

                        baseHash != null && localSyncHash == baseHash -> {
                            applyBackupSheets(remoteData.musicSheets, RestoreMode.OVERWRITE)
                            val latestLocal = buildLocalBackupData()
                            finalSheets = remoteData.musicSheets
                            finalHash = PlaylistBackupMapper.computeSyncSheetsHash(latestLocal.musicSheets)
                            direction = SyncDirection.PULL
                        }

                        baseHash != null && remoteSyncHash == baseHash -> {
                            val pushSheets = PlaylistBackupMapper.preparePushSheets(
                                localData.musicSheets,
                                remoteData.musicSheets,
                            )
                            WebDavClient.putFile(
                                creds.url,
                                creds.username,
                                creds.password,
                                PlaylistBackupMapper.encodeBackupJson(
                                    BackupData(createdAt = System.currentTimeMillis(), musicSheets = pushSheets),
                                ),
                                remote = remoteFile,
                            )
                            finalSheets = pushSheets
                            finalHash = localSyncHash
                            direction = SyncDirection.PUSH
                        }

                        baseHash == null && isLocalSyncDataEmpty(localData.musicSheets) -> {
                            applyBackupSheets(remoteData.musicSheets, RestoreMode.OVERWRITE)
                            val latestLocal = buildLocalBackupData()
                            finalSheets = remoteData.musicSheets
                            finalHash = PlaylistBackupMapper.computeSyncSheetsHash(latestLocal.musicSheets)
                            direction = SyncDirection.PULL
                        }

                        else -> {
                            val mergedSheets = PlaylistBackupMapper.mergeBackupSheets(
                                localData.musicSheets,
                                remoteData.musicSheets,
                            )
                            val mergedSyncHash = PlaylistBackupMapper.computeSyncSheetsHash(mergedSheets)
                            if (mergedSyncHash != localSyncHash) {
                                applyBackupSheets(mergedSheets, RestoreMode.OVERWRITE)
                            }
                            val mergedRawHash = PlaylistBackupMapper.computeSheetsHash(mergedSheets)
                            val remoteRawHash = PlaylistBackupMapper.computeSheetsHash(remoteData.musicSheets)
                            if (mergedRawHash != remoteRawHash) {
                                WebDavClient.putFile(
                                    creds.url,
                                    creds.username,
                                    creds.password,
                                    PlaylistBackupMapper.encodeBackupJson(
                                        BackupData(createdAt = System.currentTimeMillis(), musicSheets = mergedSheets),
                                    ),
                                    remote = remoteFile,
                                )
                            }
                            val latestLocal = if (mergedSyncHash != localSyncHash) {
                                buildLocalBackupData()
                            } else {
                                localData
                            }
                            finalSheets = mergedSheets
                            finalHash = PlaylistBackupMapper.computeSyncSheetsHash(latestLocal.musicSheets)
                            direction = SyncDirection.MERGE
                        }
                    }
                }
                sheetDirection = direction
                sheetsCount = finalSheets.size
                songsCount = finalSheets.sumOf { it.musicList.size }
            }

            val companion = syncCompanion(creds, prefs, companionSections, sameServer?.sectionBases.orEmpty(), serverKey)
            val now = System.currentTimeMillis()
            val direction = combineDirections(sheetDirection, companion.direction)
            credentialStore.writeSyncMeta(
                WebDavSyncMeta(
                    serverKey = serverKey,
                    lastSyncHash = finalHash,
                    lastSyncAt = now,
                    lastDirection = direction,
                    sectionBases = companion.bases,
                ),
            )
            _status.value = WebDavSyncStatus(
                phase = WebDavSyncPhase.SUCCESS,
                lastSyncAt = now,
                lastDirection = direction,
            )
            SyncSummary(
                direction = direction,
                sheetsCount = sheetsCount,
                songsCount = songsCount,
                radioCount = companion.radioCount,
                onlinePlaylistsCount = companion.onlinePlaylistsCount,
                lxSourcesCount = companion.lxSourcesCount,
                conflictsCount = companion.conflicts,
            )
        }

        result.onFailure { err ->
            if (err is CancellationException) throw err
            val message = err.message ?: "同步失败"
            AppLogManager.w(TAG, "WebDAV 同步失败: $message")
            _status.value = prevStatus.copy(
                phase = WebDavSyncPhase.ERROR,
                error = message,
            )
        }
        result
    }

    @OptIn(FlowPreview::class)
    private fun launchAutoSyncObserver(): Job = scope.launch {
        if (readCredentials(context.dataStore.data.first()) != null) {
            syncNow()
        }

        combine(
            database.playlists(PlaylistFilter.LIBRARY, PlaylistSortType.CREATE_DATE, false, 2),
            database.playlistSongMapSignatures(),
            database.likedSongsByCreateDateAsc(),
            context.dataStore.data.map { prefs ->
                listOf<Any?>(
                    prefs[RadioFavoritesKey],
                    prefs[DomesticRadioFavoritesKey],
                    prefs[OnlinePlaylistFavoritesKey],
                    prefs[LxSourceListKey],
                    prefs[LxSourceScriptKey],
                    prefs[WebDavSyncSongsKey],
                    prefs[WebDavSyncRadioKey],
                    prefs[WebDavSyncOnlinePlaylistsKey],
                    prefs[WebDavSyncLxSourcesKey],
                )
            }.distinctUntilChanged(),
        ) { _, _, _, _ -> Unit }
            // 跳过首次订阅回放，仅在后续本地歌单/收藏发生实际变化时防抖同步
            .drop(1)
            .debounce(AUTO_SYNC_DEBOUNCE_MS)
            .collect {
                if (applyingRemoteSync.get()) return@collect
                val prefs = context.dataStore.data.first()
                if (prefs[WebDavAutoSyncKey] != true) return@collect
                if (readCredentials(prefs) == null) return@collect
                syncNow()
            }
    }

    private fun enabledCompanionSections(
        prefs: androidx.datastore.preferences.core.Preferences,
    ): List<CompanionSection> = listOfNotNull(
        CompanionSection.DOMESTIC_RADIO.takeIf { prefs[WebDavSyncRadioKey] ?: true },
        CompanionSection.ONLINE_PLAYLISTS.takeIf { prefs[WebDavSyncOnlinePlaylistsKey] ?: true },
        // 脚本可能包含私有令牌，只在用户明确开启后上传。
        CompanionSection.LX_SOURCES.takeIf { prefs[WebDavSyncLxSourcesKey] ?: false },
    )

    private fun buildCompanionLocal(
        section: CompanionSection,
        prefs: androidx.datastore.preferences.core.Preferences,
    ): ParsedSection {
        val parsed = when (section) {
            CompanionSection.DOMESTIC_RADIO -> {
                val records = RadioFavorites.restoreDomestic(prefs[DomesticRadioFavoritesKey])
                    .mapNotNull(CompanionSyncMapper::radioRecord)
                CompanionSyncMapper.parseRadio(records, ::isSupportedDomesticRadio)
            }
            CompanionSection.ONLINE_PLAYLISTS -> {
                val records = OnlinePlaylistFavorites.restore(prefs[OnlinePlaylistFavoritesKey])
                    .mapNotNull(CompanionSyncMapper::playlistRecord)
                CompanionSyncMapper.parseOnlinePlaylists(records)
            }
            CompanionSection.LX_SOURCES -> {
                val records = LxSourceSelection.readSources(prefs).mapNotNull { item ->
                    CompanionSyncMapper.lxRecord(
                        name = item.name,
                        script = item.script,
                        version = item.version,
                        url = item.url,
                        addedAt = item.addedAt,
                    )
                }
                CompanionSyncMapper.parseLxSources(records)
            }
        }
        val limit = when (section) {
            CompanionSection.DOMESTIC_RADIO -> CompanionSyncMapper.MAX_RADIO_ITEMS
            CompanionSection.ONLINE_PLAYLISTS -> CompanionSyncMapper.MAX_ONLINE_PLAYLIST_ITEMS
            CompanionSection.LX_SOURCES -> CompanionSyncMapper.MAX_LX_SOURCE_ITEMS
        }
        check(parsed.entries.size <= limit) { "要同步的条目超过数量限制，请减少后重试" }
        return parsed
    }

    private fun parseCompanionRemote(section: CompanionSection, items: List<kotlinx.serialization.json.JsonObject>): ParsedSection =
        when (section) {
            CompanionSection.DOMESTIC_RADIO -> CompanionSyncMapper.parseRadio(items, ::isSupportedDomesticRadio)
            CompanionSection.ONLINE_PLAYLISTS -> CompanionSyncMapper.parseOnlinePlaylists(items)
            CompanionSection.LX_SOURCES -> CompanionSyncMapper.parseLxSources(items)
        }

    private fun isSupportedDomesticRadio(id: String): Boolean {
        if (!DomesticRadioCatalog.isStationId(id)) return false
        val station = RadioStation(
            stationUuid = id,
            name = id,
            country = "CN",
            countryCode = "CN",
            requiresStreamLookup = true,
        )
        return DomesticRadioCatalog.canPlay(station)
    }

    private fun fingerprintMap(entries: List<SyncEntry>): Map<String, String> =
        entries.associate { it.key to it.fingerprint }

    private suspend fun syncCompanion(
        creds: WebDavCredentials,
        prefs: androidx.datastore.preferences.core.Preferences,
        sections: List<CompanionSection>,
        previousBases: Map<String, Map<String, String>>,
        serverKey: String,
    ): CompanionOutcome {
        if (sections.isEmpty()) return CompanionOutcome(bases = previousBases)
        val remoteFile = WebDavClient.getFile(
            creds.url,
            creds.username,
            creds.password,
            path = WebDavClient.WEBDAV_SYNC_DATA_PATH,
        )
        val raw = remoteFile.content
        val remoteDocument = raw?.let(CompanionDocument::parse)
        var document = remoteDocument ?: CompanionSyncMapper.emptyDocument()
        val nextBases = previousBases.toMutableMap()
        val replacements = linkedMapOf<CompanionSection, List<kotlinx.serialization.json.JsonObject>>()
        val localToApply = linkedMapOf<CompanionSection, List<SyncEntry>>()
        var conflicts = 0
        var radioCount = 0
        var onlineCount = 0
        var lxCount = 0
        var remoteChanged = false

        for (section in sections) {
            val local = buildCompanionLocal(section, prefs)
            val remoteItems = remoteDocument?.sectionItems(section)
            val remote = remoteItems?.let { parseCompanionRemote(section, it) }
            val mergedEntries: List<SyncEntry>
            val passthrough: List<kotlinx.serialization.json.JsonObject>
            if (remote == null) {
                // 分区缺失只说明另一端尚未支持该数据，不能当成远端删除。
                mergedEntries = local.entries.sortedBy(SyncEntry::key)
                passthrough = emptyList()
            } else {
                val outcome = CompanionSyncMapper.merge(
                    local = local.entries,
                    remote = remote.entries,
                    base = previousBases[section.wireName],
                )
                mergedEntries = outcome.entries
                passthrough = remote.passthrough
                conflicts += outcome.conflicts
            }
            when (section) {
                CompanionSection.DOMESTIC_RADIO -> radioCount = mergedEntries.size
                CompanionSection.ONLINE_PLAYLISTS -> onlineCount = mergedEntries.size
                CompanionSection.LX_SOURCES -> lxCount = mergedEntries.size
            }
            if (fingerprintMap(local.entries) != fingerprintMap(mergedEntries)) {
                localToApply[section] = mergedEntries
            }
            if (remote == null || fingerprintMap(remote.entries) != fingerprintMap(mergedEntries)) {
                replacements[section] = CompanionSyncMapper.entriesToItems(mergedEntries, passthrough)
                remoteChanged = true
            }
            nextBases[section.wireName] = fingerprintMap(mergedEntries)
        }

        if (remoteChanged) {
            document = document.withSections(replacements)
            WebDavClient.putFile(
                creds.url,
                creds.username,
                creds.password,
                document.encode(),
                remote = remoteFile,
                path = WebDavClient.WEBDAV_SYNC_DATA_PATH,
            )
        }
        if (localToApply.isNotEmpty()) applyCompanionEntries(localToApply)
        val direction = when {
            localToApply.isNotEmpty() && remoteChanged -> SyncDirection.MERGE
            localToApply.isNotEmpty() -> SyncDirection.PULL
            remoteChanged -> SyncDirection.PUSH
            else -> SyncDirection.NOOP
        }
        return CompanionOutcome(
            direction = direction,
            bases = nextBases,
            radioCount = radioCount,
            onlinePlaylistsCount = onlineCount,
            lxSourcesCount = lxCount,
            conflicts = conflicts,
        )
    }

    private suspend fun backupCompanion(
        creds: WebDavCredentials,
        prefs: androidx.datastore.preferences.core.Preferences,
        sections: List<CompanionSection>,
    ): CompanionOutcome {
        if (sections.isEmpty()) return CompanionOutcome(bases = emptyMap())
        val remoteFile = WebDavClient.getFile(
            creds.url,
            creds.username,
            creds.password,
            path = WebDavClient.WEBDAV_SYNC_DATA_PATH,
        )
        val raw = remoteFile.content
        val remoteDocument = raw?.let(CompanionDocument::parse)
        var document = remoteDocument ?: CompanionSyncMapper.emptyDocument()
        val replacements = linkedMapOf<CompanionSection, List<kotlinx.serialization.json.JsonObject>>()
        var conflicts = 0
        var radioCount = 0
        var onlineCount = 0
        var lxCount = 0
        var changed = remoteDocument == null

        for (section in sections) {
            val local = buildCompanionLocal(section, prefs)
            val remoteItems = remoteDocument?.sectionItems(section)
            val remote = remoteItems?.let { parseCompanionRemote(section, it) }
            val outcome = if (remote == null) {
                MergeOutcome(local.entries.sortedBy(SyncEntry::key), 0)
            } else {
                // 单向上传只取并集，不把本机没有的条目当成删除。
                CompanionSyncMapper.merge(local.entries, remote.entries, emptyMap())
            }
            val mergedEntries = outcome.entries
            conflicts += outcome.conflicts
            when (section) {
                CompanionSection.DOMESTIC_RADIO -> radioCount = mergedEntries.size
                CompanionSection.ONLINE_PLAYLISTS -> onlineCount = mergedEntries.size
                CompanionSection.LX_SOURCES -> lxCount = mergedEntries.size
            }
            val changedSection = remote == null || fingerprintMap(remote.entries) != fingerprintMap(mergedEntries)
            if (changedSection) {
                replacements[section] = CompanionSyncMapper.entriesToItems(mergedEntries, remote?.passthrough.orEmpty())
                changed = true
            }
        }

        if (changed) {
            document = document.withSections(replacements)
            WebDavClient.putFile(
                creds.url,
                creds.username,
                creds.password,
                document.encode(),
                remote = remoteFile,
                path = WebDavClient.WEBDAV_SYNC_DATA_PATH,
            )
        }
        return CompanionOutcome(
            direction = SyncDirection.PUSH,
            bases = emptyMap(),
            radioCount = radioCount,
            onlinePlaylistsCount = onlineCount,
            lxSourcesCount = lxCount,
            conflicts = conflicts,
        )
    }

    private suspend fun restoreCompanion(
        creds: WebDavCredentials,
        prefs: androidx.datastore.preferences.core.Preferences,
        sections: List<CompanionSection>,
        mode: RestoreMode,
        previousBases: Map<String, Map<String, String>>,
        requireFile: Boolean,
    ): CompanionOutcome {
        if (sections.isEmpty()) return CompanionOutcome(bases = previousBases)
        val raw = WebDavClient.getFile(
            creds.url,
            creds.username,
            creds.password,
            path = WebDavClient.WEBDAV_SYNC_DATA_PATH,
        ).content
        if (raw == null) {
            if (requireFile) error("远程同步数据不存在")
            return CompanionOutcome(bases = previousBases)
        }
        val document = CompanionDocument.parse(raw) ?: error("同步数据文件格式无效")
        val nextBases = previousBases.toMutableMap()
        val localToApply = linkedMapOf<CompanionSection, List<SyncEntry>>()
        var conflicts = 0
        var radioCount = 0
        var onlineCount = 0
        var lxCount = 0

        for (section in sections) {
            val remoteItems = document.sectionItems(section) ?: continue
            val remote = parseCompanionRemote(section, remoteItems)
            val local = buildCompanionLocal(section, prefs)
            val outcome = if (mode == RestoreMode.OVERWRITE) {
                MergeOutcome(remote.entries.sortedBy(SyncEntry::key), 0)
            } else {
                // 追加恢复不删除本机内容；远程条目全部并入，冲突时保留本机。
                CompanionSyncMapper.merge(local.entries, remote.entries, emptyMap())
            }
            conflicts += outcome.conflicts
            val mergedEntries = outcome.entries
            when (section) {
                CompanionSection.DOMESTIC_RADIO -> radioCount = mergedEntries.size
                CompanionSection.ONLINE_PLAYLISTS -> onlineCount = mergedEntries.size
                CompanionSection.LX_SOURCES -> lxCount = mergedEntries.size
            }
            if (fingerprintMap(local.entries) != fingerprintMap(mergedEntries)) {
                localToApply[section] = mergedEntries
            }
            // 基线记录远端实际内容：追加后本机多出的条目会在下次同步推给另一端。
            nextBases[section.wireName] = fingerprintMap(remote.entries)
        }

        if (localToApply.isNotEmpty()) applyCompanionEntries(localToApply)
        return CompanionOutcome(
            direction = SyncDirection.NOOP,
            bases = nextBases,
            radioCount = radioCount,
            onlinePlaylistsCount = onlineCount,
            lxSourcesCount = lxCount,
            conflicts = conflicts,
        )
    }

    private suspend fun applyCompanionEntries(entriesBySection: Map<CompanionSection, List<SyncEntry>>) {
        applyingRemoteSync.set(true)
        try {
            context.dataStore.edit { prefs ->
                entriesBySection[CompanionSection.DOMESTIC_RADIO]?.let { entries ->
                    val stations = entries
                        .mapNotNull(CompanionSyncMapper::radioStation)
                        .filter { isSupportedDomesticRadio(it.stationUuid) }
                        .distinctBy(RadioStation::stationUuid)
                    prefs[DomesticRadioFavoritesKey] = RadioFavorites.saveDomestic(stations)
                }

                entriesBySection[CompanionSection.ONLINE_PLAYLISTS]?.let { entries ->
                    val playlists = entries.mapNotNull(CompanionSyncMapper::onlinePlaylist)
                    prefs[OnlinePlaylistFavoritesKey] = OnlinePlaylistFavorites.replace(null, playlists)
                }

                entriesBySection[CompanionSection.LX_SOURCES]?.let { entries ->
                    val records = entries.mapNotNull(CompanionSyncMapper::lxPayload)
                    val current = LxSourceSelection.readSources(prefs)
                    val currentByKey = current.associateBy { item ->
                        CompanionSyncMapper.lxIdentityKey(item.name, item.version, item.url, item.script)
                    }
                    val now = System.currentTimeMillis()
                    val next = records.map { record ->
                        val existing = currentByKey[record.key]
                        LxSourceItem(
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            name = record.name,
                            script = record.script,
                            version = record.version,
                            url = record.url,
                            addedAt = existing?.addedAt ?: record.addedAt.takeIf { it > 0L } ?: now,
                        )
                    }
                    val listChanged = next != current
                    if (listChanged) prefs[LxSourceListKey] = lxJson.encodeToString(next)
                    // 旧键只用于单脚本迁移；列表显式为空时不能让它重新兜底成旧音源。
                    prefs.remove(LxSourceScriptKey)
                    prefs.remove(LxSourceNameKey)

                    val activeId = prefs[LxActiveSourceIdKey]
                    val nextActiveId = activeId?.takeIf { id -> next.any { it.id == id } }
                        ?: next.firstOrNull()?.id.orEmpty()
                    val activeChanged = nextActiveId != activeId
                    if (activeChanged) prefs[LxActiveSourceIdKey] = nextActiveId
                    if (listChanged || activeChanged) {
                        prefs[LxSourceSelectionRevisionKey] = (prefs[LxSourceSelectionRevisionKey] ?: 0L) + 1L
                    }
                }
            }
        } finally {
            applyingRemoteSync.set(false)
        }
    }

    private data class CompanionOutcome(
        val direction: SyncDirection = SyncDirection.NOOP,
        val bases: Map<String, Map<String, String>>,
        val radioCount: Int = 0,
        val onlinePlaylistsCount: Int = 0,
        val lxSourcesCount: Int = 0,
        val conflicts: Int = 0,
    )

    private fun combineDirections(first: SyncDirection, second: SyncDirection): SyncDirection = when {
        first == SyncDirection.NOOP -> second
        second == SyncDirection.NOOP -> first
        first == second -> first
        else -> SyncDirection.MERGE
    }

    private suspend fun buildLocalBackupData(): BackupData {
        val sheets = mutableListOf<BackupSheet>()

        val likedSongs = database.likedSongsByCreateDateAsc().first()
            .mapNotNull(PlaylistBackupMapper::songToBackupJson)
        sheets.add(
            BackupSheet(
                id = PlaylistBackupMapper.DEFAULT_FAVORITE_SHEET_ID,
                title = "默认收藏",
                musicList = likedSongs,
            ),
        )

        val prefs = context.dataStore.data.first()
        val radioUuids = prefs[RadioFavoritesKey] ?: emptySet()
        if (radioUuids.isNotEmpty()) {
            val radioStations = RadioFavorites.restore(radioUuids, prefs[RadioFavoriteStationsKey])
                .mapNotNull(PlaylistBackupMapper::radioStationToBackupJson)
            if (radioStations.isNotEmpty()) {
                sheets.add(
                    BackupSheet(
                        id = PlaylistBackupMapper.RADIO_FAVORITE_SHEET_ID,
                        title = "电台收藏",
                        musicList = radioStations,
                    ),
                )
            }
        }

        val playlists = database.playlists(PlaylistFilter.LIBRARY, PlaylistSortType.CREATE_DATE, false, 2)
            .first()
            .filter {
                it.id != PlaylistEntity.LIKED_PLAYLIST_ID &&
                    it.id != PlaylistEntity.DOWNLOADED_PLAYLIST_ID &&
                    it.id != PlaylistBackupMapper.DEFAULT_FAVORITE_SHEET_ID
            }

        for (playlist in playlists) {
            val songs = database.playlistSongs(playlist.id).first()
                .mapNotNull { PlaylistBackupMapper.songToBackupJson(it.song) }
            sheets.add(
                BackupSheet(
                    id = playlist.id,
                    title = playlist.playlist.name,
                    musicList = songs,
                ),
            )
        }

        return BackupData(
            version = 1,
            createdAt = System.currentTimeMillis(),
            musicSheets = sheets,
        )
    }

    private suspend fun applyBackupSheets(sheets: List<BackupSheet>, mode: RestoreMode) {
        applyingRemoteSync.set(true)
        try {
            val favoriteSheet = sheets.firstOrNull { it.id == PlaylistBackupMapper.DEFAULT_FAVORITE_SHEET_ID }
            val radioSheet = sheets.firstOrNull { it.id == PlaylistBackupMapper.RADIO_FAVORITE_SHEET_ID }
            val userSheets = sheets.filter {
                it.id != PlaylistBackupMapper.DEFAULT_FAVORITE_SHEET_ID &&
                    it.id != PlaylistBackupMapper.RADIO_FAVORITE_SHEET_ID &&
                    it.id != PlaylistEntity.LIKED_PLAYLIST_ID &&
                    it.id != PlaylistEntity.DOWNLOADED_PLAYLIST_ID
            }.filter { sheet ->
                // 全部由桌面本地音频等非 Android 条目构成的歌单不在本机创建空壳歌单
                sheet.musicList.isEmpty() ||
                    sheet.musicList.any { PlaylistBackupMapper.jsonItemToMediaMetadata(it) != null }
            }

            val existingLiked = database.likedSongsByCreateDateAsc().first()
            val existingPlaylists = database.playlists(
                PlaylistFilter.LIBRARY,
                PlaylistSortType.CREATE_DATE,
                false,
                2,
            ).first()
            val existingPlaylistSongs = buildMap {
                for (playlist in existingPlaylists) {
                    put(playlist.id, database.playlistSongs(playlist.id).first())
                }
                for (sheet in userSheets) {
                    if (!containsKey(sheet.id)) {
                        put(sheet.id, database.playlistSongs(sheet.id).first())
                    }
                }
            }

            database.withTransaction {
                if (favoriteSheet != null || mode == RestoreMode.OVERWRITE) {
                    val targetLiked = favoriteSheet?.musicList
                        ?.mapNotNull(PlaylistBackupMapper::jsonItemToMediaMetadata)
                        ?.distinctBy { it.id }
                        .orEmpty()
                    val targetLikedIds = targetLiked.mapTo(HashSet()) { it.id }
                    val baseLikedTime = LocalDateTime.now().minusSeconds(targetLiked.size.toLong())

                    targetLiked.forEachIndexed { idx, metadata ->
                        val orderedTime = if (mode == RestoreMode.OVERWRITE) {
                            baseLikedTime.plusSeconds(idx.toLong())
                        } else {
                            null
                        }
                        upsertOnlineSong(metadata, markLiked = true, likedDateOverride = orderedTime)
                    }

                    if (mode == RestoreMode.OVERWRITE) {
                        existingLiked.forEach { song ->
                            if (!song.song.isLocal &&
                                SourceCapabilities.isLx(song.song.source) &&
                                song.id !in targetLikedIds
                            ) {
                                database.removeLike(song.id)
                            }
                        }
                    }
                }

                if (mode == RestoreMode.OVERWRITE) {
                    val incomingIds = userSheets.mapTo(HashSet()) { it.id }

                    for (existing in existingPlaylists) {
                        if (existing.id !in incomingIds) {
                            val currentSongs = existingPlaylistSongs[existing.id].orEmpty()
                            val hasProtectedSongs = currentSongs.any {
                                it.song.song.isLocal || !SourceCapabilities.isLx(it.song.song.source)
                            }
                            if (!hasProtectedSongs) {
                                database.delete(existing.playlist)
                            } else {
                                currentSongs.forEach { ps ->
                                    if (!ps.song.song.isLocal && SourceCapabilities.isLx(ps.song.song.source)) {
                                        database.delete(ps.map)
                                    }
                                }
                            }
                        }
                    }
                }

                for (sheet in userSheets) {
                    val incomingSongs = sheet.musicList.mapNotNull(PlaylistBackupMapper::jsonItemToMediaMetadata)
                    if (mode == RestoreMode.OVERWRITE) {
                        val existingEntity = database.playlistEntity(sheet.id)
                        val preservedTail = if (existingEntity != null) {
                            val currentSongs = existingPlaylistSongs[sheet.id].orEmpty()
                            val protectedSongs = currentSongs.filter {
                                it.song.song.isLocal || !SourceCapabilities.isLx(it.song.song.source)
                            }
                            currentSongs.forEach { ps ->
                                if (!ps.song.song.isLocal && SourceCapabilities.isLx(ps.song.song.source)) {
                                    database.delete(ps.map)
                                }
                            }
                            if (existingEntity.name != sheet.title) {
                                database.update(existingEntity.copy(name = sheet.title))
                            }
                            protectedSongs.map { it.map }
                        } else {
                            database.insert(
                                PlaylistEntity(
                                    id = sheet.id,
                                    name = sheet.title,
                                    isEditable = true,
                                    isLocal = true,
                                    bookmarkedAt = LocalDateTime.now(),
                                ),
                            )
                            emptyList()
                        }

                        var pos = 0
                        val seenIds = HashSet<String>()
                        for (metadata in incomingSongs) {
                            if (!seenIds.add(metadata.id)) continue
                            upsertOnlineSong(metadata, markLiked = false)
                            database.insert(
                                PlaylistSongMap(
                                    songId = metadata.id,
                                    playlistId = sheet.id,
                                    position = pos++,
                                ),
                            )
                        }
                        for (protectedMap in preservedTail) {
                            if (seenIds.add(protectedMap.songId)) {
                                database.update(protectedMap.copy(position = pos++))
                            }
                        }
                    } else {
                        val targetPlaylistId = sheet.id.takeIf { database.playlistEntity(it) != null }
                            ?: PlaylistEntity.generatePlaylistId().also { newId ->
                                database.insert(
                                    PlaylistEntity(
                                        id = newId,
                                        name = sheet.title,
                                        isEditable = true,
                                        isLocal = true,
                                        bookmarkedAt = LocalDateTime.now(),
                                    ),
                                )
                            }
                        val existingIds = existingPlaylistSongs[targetPlaylistId].orEmpty()
                            .mapTo(HashSet()) { it.song.id }
                        var pos = database.nextPlaylistPosition(targetPlaylistId)
                        for (metadata in incomingSongs) {
                            upsertOnlineSong(metadata, markLiked = false)
                            if (existingIds.add(metadata.id)) {
                                database.insert(
                                    PlaylistSongMap(
                                        songId = metadata.id,
                                        playlistId = targetPlaylistId,
                                        position = pos++,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            if (radioSheet != null) {
                val incomingStations = radioSheet.musicList
                    .mapNotNull(PlaylistBackupMapper::backupJsonToRadioStation)
                applyRadioFavorites(incomingStations, mode)
            } else if (mode == RestoreMode.OVERWRITE) {
                applyRadioFavorites(emptyList(), mode)
            }
        } finally {
            applyingRemoteSync.set(false)
        }
    }

    private fun upsertOnlineSong(
        metadata: MediaMetadata,
        markLiked: Boolean,
        likedDateOverride: LocalDateTime? = null,
    ) {
        val existing = database.songEntityById(metadata.id)
        if (existing == null) {
            database.insert(metadata) { it.mergeWebDavSong(metadata, markLiked, likedDateOverride) }
            return
        }

        val updated = existing.mergeWebDavSong(metadata, markLiked, likedDateOverride)
        if (updated != existing) {
            database.update(updated)
        }
    }

    private suspend fun applyRadioFavorites(incoming: List<RadioStation>, mode: RestoreMode) {
        context.dataStore.edit { prefs ->
            val currentUuids = prefs[RadioFavoritesKey] ?: emptySet()
            val currentStations = RadioFavorites.restore(currentUuids, prefs[RadioFavoriteStationsKey])
            val mergedStations = if (mode == RestoreMode.OVERWRITE) {
                incoming.distinctBy { it.stationUuid }
            } else {
                (currentStations + incoming).distinctBy { it.stationUuid }
            }
            val nextUuids = mergedStations.mapTo(LinkedHashSet()) { it.stationUuid }
            prefs[RadioFavoritesKey] = nextUuids
            prefs[RadioFavoriteStationsKey] = RadioFavorites.updateCache(
                nextUuids,
                prefs[RadioFavoriteStationsKey],
                mergedStations,
            )
        }
    }

    private fun isLocalSyncDataEmpty(sheets: List<BackupSheet>): Boolean {
        if (sheets.size > 1) return false
        return sheets.sumOf { it.musicList.size } == 0
    }

    private data class WebDavCredentials(
        val url: String,
        val username: String,
        val password: String,
    )

    private fun readCredentials(prefs: androidx.datastore.preferences.core.Preferences): WebDavCredentials? {
        val url = prefs[WebDavUrlKey]?.trim().orEmpty()
        val username = prefs[WebDavUsernameKey]?.trim().orEmpty()
        val password = credentialStore.readPassword()
        if (url.isBlank() || username.isBlank() || password.isEmpty()) return null
        return WebDavCredentials(url, username, password)
    }

    private fun validateCredentials(url: String, username: String, password: String): WebDavCredentials {
        val trimmedUrl = url.trim()
        val trimmedUser = username.trim()
        require(trimmedUrl.isNotEmpty() && trimmedUser.isNotEmpty() && password.isNotEmpty()) {
            "WebDAV 地址、账号和密码不可为空"
        }
        return WebDavCredentials(trimmedUrl, trimmedUser, password)
    }

    private suspend fun prepareCredentials(
        configured: WebDavCredentials,
        createDirectory: Boolean,
        missingMessage: String = "WebDAV 未能准备备份目录",
    ): WebDavCredentials {
        val resolvedUrl = WebDavClient.prepareTarget(
            configured.url,
            configured.username,
            configured.password,
            createDirectory,
        ) ?: error(missingMessage)
        return configured.copy(url = resolvedUrl)
    }

    private companion object {
        const val TAG = "WebDavSyncManager"
        const val AUTO_SYNC_DEBOUNCE_MS = 3000L
        const val FOREGROUND_THROTTLE_MS = 30_000L
    }
}

// 同步只恢复在线元数据和喜欢，不替本机添加入库记录，也不覆盖已有的下载状态。
internal fun SongEntity.mergeWebDavSong(
    metadata: MediaMetadata,
    markLiked: Boolean,
    likedDateOverride: LocalDateTime?,
): SongEntity = copy(
    source = source ?: metadata.source,
    sourceId = sourceId ?: metadata.sourceId,
    sourceData = metadata.sourceData ?: sourceData,
    thumbnailUrl = thumbnailUrl ?: metadata.thumbnailUrl,
    liked = liked || markLiked,
    likedDate = if (markLiked) (likedDateOverride ?: likedDate ?: LocalDateTime.now()) else likedDate,
)

internal fun computeWebDavServerKey(url: String, username: String): String =
    PlaylistBackupMapper.hashText("${url.trim().trimEnd('/')}\u0000${username.trim()}")

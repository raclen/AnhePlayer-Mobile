package com.dd3boh.outertune.radio

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.constants.DomesticRadioFavoritesKey
import com.dd3boh.outertune.constants.GlobalRadioRecentHistoryKey
import com.dd3boh.outertune.constants.RadioBitrateKey
import com.dd3boh.outertune.constants.RadioCountryKey
import com.dd3boh.outertune.constants.RadioDomesticRegionKey
import com.dd3boh.outertune.constants.RadioFavoriteStationsKey
import com.dd3boh.outertune.constants.RadioFavoritesKey
import com.dd3boh.outertune.constants.RadioLanguageKey
import com.dd3boh.outertune.constants.RadioModeKey
import com.dd3boh.outertune.constants.RadioRecentHistoryKey
import com.dd3boh.outertune.utils.dataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class DomesticDirectoryState(
    val stations: List<RadioStation> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val cached: Boolean = false,
    val loaded: Boolean = false,
)

internal data class GlobalRadioFilters(
    val countryCode: String = RadioConstants.DEFAULT_COUNTRY,
    val language: String = RadioConstants.DEFAULT_LANGUAGE,
    val bitrateKey: String = RadioConstants.DEFAULT_BITRATE,
)

internal data class GlobalDirectoryState(
    val stations: List<RadioStation> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val failed: Boolean = false,
    val cached: Boolean = false,
    val loaded: Boolean = false,
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
    val request: GlobalRadioDirectoryRequest? = null,
    val loadMoreFailed: Boolean = false,
) {
    val canLoadMore: Boolean
        get() = !loading && !loadingMore && hasMore && (!failed || loadMoreFailed)

    fun startRefresh(): GlobalDirectoryState = copy(
        loading = true,
        loadingMore = false,
        failed = false,
        loadMoreFailed = false,
        hasMore = false,
        nextOffset = 0,
    )
}

@HiltViewModel
internal class RadioViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val cache = RadioDirectoryCache.inDirectory(context.cacheDir)
    private val directoryJobs = mutableMapOf<Int, Job>()
    private var globalDirectoryJob: Job? = null
    private var globalLoadMoreJob: Job? = null
    private var globalRequestGeneration = 0

    private val _directories = MutableStateFlow<Map<Int, DomesticDirectoryState>>(emptyMap())
    val directories = _directories.asStateFlow()

    private val _globalDirectory = MutableStateFlow(GlobalDirectoryState())
    val globalDirectory = _globalDirectory.asStateFlow()

    val radioMode = context.dataStore.data
        .map { RadioMode.fromKey(it[RadioModeKey]) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, RadioMode.DOMESTIC)

    val domesticRegion = context.dataStore.data
        .map { prefs ->
            prefs[RadioDomesticRegionKey]?.takeIf { it in DomesticRadioCatalog.regions }
                ?: DomesticRadioCatalog.regions.first()
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, DomesticRadioCatalog.regions.first())

    val globalFilters = context.dataStore.data
        .map { prefs ->
            GlobalRadioFilters(
                countryCode = RadioConstants.normalizeCountryCode(
                    prefs[RadioCountryKey] ?: RadioConstants.DEFAULT_COUNTRY,
                ),
                language = RadioConstants.normalizeLanguage(
                    prefs[RadioLanguageKey] ?: RadioConstants.DEFAULT_LANGUAGE,
                ),
                bitrateKey = RadioConstants.normalizeBitrate(prefs[RadioBitrateKey]),
            )
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, GlobalRadioFilters())

    val domesticFavoriteStations = context.dataStore.data
        .map {
            val legacy = RadioFavorites.restore(it[RadioFavoritesKey].orEmpty(), it[RadioFavoriteStationsKey])
                .filter(DomesticRadioCatalog::canPlay)
            val domestic = RadioFavorites.restoreDomestic(it[DomesticRadioFavoritesKey])
            (domestic + legacy).distinctBy(RadioStation::stationUuid).sortedBy(RadioStation::displayTitle)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val globalFavoriteStations = context.dataStore.data
        .map {
            RadioFavorites.restore(it[RadioFavoritesKey].orEmpty(), it[RadioFavoriteStationsKey])
                .filter { station -> station.stationUuid.isRadioStationUuid() }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favoriteStations = domesticFavoriteStations

    val recent = context.dataStore.data.map { RadioRecentHistory.restore(it[RadioRecentHistoryKey]) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val globalRecent = context.dataStore.data.map { RadioRecentHistory.restoreGlobal(it[GlobalRadioRecentHistoryKey]) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var queue = emptyList<RadioStation>()
    private var favoriteQueue = false
    private var queueIsGlobal = false
    private var autoSkipRemaining = 0
    private val skipNext: () -> Unit = { step(1) }
    private val skipPrevious: () -> Unit = { step(-1) }

    init {
        RadioPlayerManager.initialize(context)
        RadioPlayerManager.onSkipNext = skipNext
        RadioPlayerManager.onSkipPrevious = skipPrevious
        RadioPlayerManager.currentStation.value?.let { setQueue(listOf(it), it, isGlobalMode = false) }
        viewModelScope.launch {
            domesticFavoriteStations.collect { favorites ->
                val current = RadioPlayerManager.currentStation.value
                if (favoriteQueue && !queueIsGlobal && current != null) setQueue(favorites, current, isGlobalMode = false)
            }
        }
        viewModelScope.launch {
            globalFavoriteStations.collect { favorites ->
                val current = RadioPlayerManager.currentStation.value
                if (favoriteQueue && queueIsGlobal && current != null) setQueue(favorites, current, isGlobalMode = true)
            }
        }
        viewModelScope.launch {
            RadioPlayerManager.playbackState.collect { state ->
                if (state == RadioPlaybackState.PLAYING) autoSkipRemaining = 0
                if (state == RadioPlaybackState.ERROR && autoSkipRemaining > 0) {
                    val failed = RadioPlayerManager.currentStation.value?.stationUuid
                    delay(350)
                    if (autoSkipRemaining > 0 && failed != null &&
                        RadioPlayerManager.playbackState.value == RadioPlaybackState.ERROR &&
                        RadioPlayerManager.currentStation.value?.stationUuid == failed) {
                        autoSkipRemaining--
                        step(1, resetBudget = false)
                    }
                }
            }
        }
    }

    fun updateDomesticRegion(region: String) {
        if (region !in DomesticRadioCatalog.regions) return
        viewModelScope.launch {
            context.dataStore.edit { prefs -> prefs[RadioDomesticRegionKey] = region }
        }
    }

    fun updateGlobalCountry(countryCode: String) {
        val normalized = RadioConstants.normalizeCountryCode(countryCode)
        viewModelScope.launch {
            context.dataStore.edit { prefs -> prefs[RadioCountryKey] = normalized }
        }
    }

    fun openGlobalDirectory(request: GlobalRadioDirectoryRequest) {
        val current = _globalDirectory.value
        if (current.request == request && (current.loading || (current.loaded && !current.failed))) return
        if (current.request != request) {
            cancelGlobalDirectoryRequests()
            _globalDirectory.value = GlobalDirectoryState(request = request)
        }
        loadGlobalDirectory(force = false)
    }

    fun cancelGlobalDirectoryRequests() {
        globalDirectoryJob?.cancel()
        globalLoadMoreJob?.cancel()
        globalRequestGeneration++
        _globalDirectory.update { it.copy(loading = false, loadingMore = false) }
    }

    fun loadGlobalDirectory(force: Boolean = false) {
        val request = _globalDirectory.value.request ?: return
        globalDirectoryJob?.cancel()
        globalLoadMoreJob?.cancel()
        val generation = ++globalRequestGeneration
        val requestUrl = request.stationSearchUrl()
        // 保留旧目录供离线浏览，但新筛选不能沿用旧目录的分页游标。
        _globalDirectory.update { it.startRefresh() }
        globalDirectoryJob = viewModelScope.launch {
            try {
                val result = cache.load(
                    key = RadioDirectoryCache.key(requestUrl),
                    offset = 0,
                    limit = RadioBrowserClient.DEFAULT_PAGE_SIZE,
                    force = force,
                    normalizeStations = RadioStationDeduplicator::deduplicate,
                    onCached = { cached ->
                        if (generation == globalRequestGeneration) {
                            _globalDirectory.update {
                                it.copy(
                                    stations = cached.page.stations,
                                    loading = true,
                                    failed = false,
                                    cached = true,
                                    loaded = true,
                                    hasMore = cached.page.hasMore,
                                    nextOffset = cached.page.nextOffset,
                                )
                            }
                        }
                    },
                ) {
                    request.fetchPage()
                }
                currentCoroutineContext().ensureActive()
                if (generation != globalRequestGeneration) return@launch
                _globalDirectory.update {
                    it.copy(
                        stations = result.page.stations,
                        loading = false,
                        loadingMore = false,
                        failed = false,
                        cached = result.cachedAt != null,
                        loaded = true,
                        hasMore = result.page.hasMore,
                        nextOffset = result.page.nextOffset,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation != globalRequestGeneration) return@launch
                _globalDirectory.update {
                    it.copy(loading = false, loadingMore = false, failed = true)
                }
            }
        }
    }

    fun loadMoreGlobalDirectory() {
        val current = _globalDirectory.value
        val request = current.request ?: return
        if (!current.canLoadMore || globalLoadMoreJob?.isActive == true) return
        val generation = globalRequestGeneration
        _globalDirectory.update { it.copy(loadingMore = true, failed = false, loadMoreFailed = false) }
        globalLoadMoreJob = viewModelScope.launch {
            try {
                val page = request.fetchPage(offset = current.nextOffset)
                currentCoroutineContext().ensureActive()
                if (generation != globalRequestGeneration) return@launch
                _globalDirectory.update { latest ->
                    val merged = RadioStationDeduplicator.deduplicate(latest.stations + page.stations)
                    latest.copy(
                        stations = merged,
                        loadingMore = false,
                        failed = false,
                        hasMore = page.hasMore,
                        nextOffset = page.nextOffset,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation != globalRequestGeneration) return@launch
                _globalDirectory.update { it.copy(loadingMore = false, failed = true, loadMoreFailed = true) }
            }
        }
    }

    fun loadDirectory(categoryId: Int, force: Boolean = false) {
        if (!RadioCategory.usesOnlineDirectory(categoryId) || directoryJobs[categoryId]?.isActive == true) return
        val previous = _directories.value[categoryId] ?: DomesticDirectoryState()
        if (!force && previous.loaded) return
        fun update(state: DomesticDirectoryState) = _directories.update { it + (categoryId to state) }
        update(previous.copy(loading = true, failed = false))
        directoryJobs[categoryId] = viewModelScope.launch {
            try {
                val result = cache.load(
                    key = RadioDirectoryCache.key(DomesticRadioClient.listUrl(categoryId)),
                    offset = 0,
                    limit = DomesticRadioClient.DIRECTORY_LIMIT,
                    force = force,
                    onCached = { cached ->
                        update(DomesticDirectoryState(cached.page.stations, loading = true, cached = true, loaded = true))
                    },
                ) { DomesticRadioClient.fetchDirectory(categoryId) }
                currentCoroutineContext().ensureActive()
                update(DomesticDirectoryState(result.page.stations, cached = result.cachedAt != null, loaded = true))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                val current = _directories.value[categoryId] ?: previous
                update(current.copy(loading = false, failed = true))
            }
        }
    }

    fun play(
        station: RadioStation,
        candidates: List<RadioStation>,
        fromFavorites: Boolean = false,
        isGlobalMode: Boolean = false,
    ) {
        val playable = if (isGlobalMode) {
            RadioBrowserClient.canPlayGlobal(station)
        } else {
            DomesticRadioCatalog.canPlay(station)
        }
        if (!playable) return
        favoriteQueue = fromFavorites
        queueIsGlobal = isGlobalMode
        autoSkipRemaining = 0
        setQueue(candidates, station, isGlobalMode)
        RadioPlayerManager.play(station, isGlobalMode = isGlobalMode)
    }

    private fun setQueue(candidates: List<RadioStation>, station: RadioStation, isGlobalMode: Boolean) {
        val validator: (RadioStation) -> Boolean =
            if (isGlobalMode) RadioBrowserClient::canPlayGlobal else DomesticRadioCatalog::canPlay
        val eligible = candidates.filter(validator).distinctBy(RadioStation::stationUuid)
        queue = if (eligible.any { it.stationUuid == station.stationUuid }) eligible else listOf(station) + eligible
        RadioPlayerManager.updateStationList(queue, queue.indexOfFirst { it.stationUuid == station.stationUuid })
    }

    private fun step(delta: Int, resetBudget: Boolean = true) {
        val id = RadioPlayerManager.currentStation.value?.stationUuid ?: return
        if (queue.size < 2) return
        val index = queue.indexOfFirst { it.stationUuid == id }.coerceAtLeast(0)
        val station = queue[(index + delta + queue.size) % queue.size]
        if (resetBudget) autoSkipRemaining = minOf(4, queue.size - 2)
        val activeFavorites = if (queueIsGlobal) globalFavoriteStations.value else domesticFavoriteStations.value
        setQueue(if (favoriteQueue) activeFavorites else queue, station, queueIsGlobal)
        RadioPlayerManager.play(station, isGlobalMode = queueIsGlobal)
    }

    fun retryPlayback() {
        autoSkipRemaining = 0
        RadioPlayerManager.retry()
    }

    fun toggleFavorite(station: RadioStation) {
        viewModelScope.launch {
            context.dataStore.edit { prefs ->
                if (DomesticRadioCatalog.isStationId(station.stationUuid)) {
                    // 桌面旧版不认识国内电台 ID。命名空间分开，避免 WebDAV 覆盖恢复删掉本地收藏。
                    prefs[DomesticRadioFavoritesKey] = RadioFavorites.toggleDomestic(prefs[DomesticRadioFavoritesKey], station)
                    return@edit
                }
                val ids = prefs[RadioFavoritesKey].orEmpty()
                val next = if (station.stationUuid in ids) ids - station.stationUuid else ids + station.stationUuid
                prefs[RadioFavoritesKey] = next
                prefs[RadioFavoriteStationsKey] = RadioFavorites.updateCache(next, prefs[RadioFavoriteStationsKey], listOf(station))
            }
        }
    }

    fun removeRecent(stationUuid: String, isGlobal: Boolean) {
        if (stationUuid.isBlank()) return
        viewModelScope.launch {
            context.dataStore.edit { prefs ->
                val key = if (isGlobal) GlobalRadioRecentHistoryKey else RadioRecentHistoryKey
                val next = if (isGlobal) {
                    RadioRecentHistory.removeGlobal(prefs[key], stationUuid)
                } else {
                    RadioRecentHistory.remove(prefs[key], stationUuid)
                }
                // 最后一条被删除时移除键，避免空字符串继续参与偏好恢复。
                if (next == null) prefs.remove(key) else prefs[key] = next
            }
        }
    }

    fun clearRecent(isGlobal: Boolean) {
        viewModelScope.launch {
            context.dataStore.edit { prefs ->
                // 国内与全球历史分键保存，这里只清当前目录，不触碰收藏或播放队列。
                prefs.remove(if (isGlobal) GlobalRadioRecentHistoryKey else RadioRecentHistoryKey)
            }
        }
    }

    override fun onCleared() {
        if (RadioPlayerManager.onSkipNext === skipNext) RadioPlayerManager.onSkipNext = null
        if (RadioPlayerManager.onSkipPrevious === skipPrevious) RadioPlayerManager.onSkipPrevious = null
        super.onCleared()
    }
}

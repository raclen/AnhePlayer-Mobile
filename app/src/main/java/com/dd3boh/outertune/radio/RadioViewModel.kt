package com.dd3boh.outertune.radio

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.constants.DomesticRadioFavoritesKey
import com.dd3boh.outertune.constants.RadioFavoritesKey
import com.dd3boh.outertune.constants.RadioFavoriteStationsKey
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

@HiltViewModel
internal class RadioViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val cache = RadioDirectoryCache.inDirectory(context.cacheDir)
    private val directoryJobs = mutableMapOf<Int, Job>()
    private val _directories = MutableStateFlow<Map<Int, DomesticDirectoryState>>(emptyMap())
    val directories = _directories.asStateFlow()

    val favoriteStations = context.dataStore.data
        .map {
            val legacy = RadioFavorites.restore(it[RadioFavoritesKey].orEmpty(), it[RadioFavoriteStationsKey])
            val domestic = RadioFavorites.restoreDomestic(it[DomesticRadioFavoritesKey])
            (domestic + legacy).distinctBy(RadioStation::stationUuid).sortedBy(RadioStation::displayTitle)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recent = context.dataStore.data.map { RadioRecentHistory.restore(it[RadioRecentHistoryKey]) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var queue = emptyList<RadioStation>()
    private var favoriteQueue = false
    private var autoSkipRemaining = 0
    private val skipNext: () -> Unit = { step(1) }
    private val skipPrevious: () -> Unit = { step(-1) }

    init {
        RadioPlayerManager.initialize(context)
        RadioPlayerManager.onSkipNext = skipNext
        RadioPlayerManager.onSkipPrevious = skipPrevious
        RadioPlayerManager.currentStation.value?.let { setQueue(listOf(it), it) }
        viewModelScope.launch {
            favoriteStations.collect { favorites ->
                val current = RadioPlayerManager.currentStation.value
                if (favoriteQueue && current != null) setQueue(favorites, current)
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

    fun play(station: RadioStation, candidates: List<RadioStation>, fromFavorites: Boolean = false) {
        if (!DomesticRadioCatalog.canPlay(station)) return
        favoriteQueue = fromFavorites
        autoSkipRemaining = 0
        setQueue(candidates, station)
        RadioPlayerManager.play(station)
    }

    private fun setQueue(candidates: List<RadioStation>, station: RadioStation) {
        val eligible = candidates.filter(DomesticRadioCatalog::canPlay).distinctBy(RadioStation::stationUuid)
        queue = if (eligible.any { it.stationUuid == station.stationUuid }) eligible else listOf(station) + eligible
        RadioPlayerManager.updateStationList(queue, queue.indexOfFirst { it.stationUuid == station.stationUuid })
    }

    private fun step(delta: Int, resetBudget: Boolean = true) {
        val id = RadioPlayerManager.currentStation.value?.stationUuid ?: return
        if (queue.size < 2) return
        val index = queue.indexOfFirst { it.stationUuid == id }.coerceAtLeast(0)
        val station = queue[(index + delta + queue.size) % queue.size]
        if (resetBudget) autoSkipRemaining = minOf(4, queue.size - 2)
        setQueue(if (favoriteQueue) favoriteStations.value else queue, station)
        RadioPlayerManager.play(station)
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

    override fun onCleared() {
        if (RadioPlayerManager.onSkipNext === skipNext) RadioPlayerManager.onSkipNext = null
        if (RadioPlayerManager.onSkipPrevious === skipPrevious) RadioPlayerManager.onSkipPrevious = null
        super.onCleared()
    }
}

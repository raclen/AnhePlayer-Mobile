package com.dd3boh.outertune.cache

import android.content.Context
import androidx.annotation.OptIn
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.cache.SimpleCache
import com.dd3boh.outertune.constants.MaxCacheSizeKey
import com.dd3boh.outertune.constants.MaxImageCacheSizeKey
import com.dd3boh.outertune.constants.MaxSongCacheSizeKey
import com.dd3boh.outertune.extensions.tryOrNull
import com.dd3boh.outertune.utils.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class CacheUsageSnapshot(
    val songBytes: Long = 0L,
    val imageBytes: Long = 0L,
    val maxCacheSizeMb: Int = CacheQuotaPlanner.DEFAULT_CACHE_SIZE_MB,
    val isCleaning: Boolean = false,
) {
    val totalBytes: Long get() = songBytes + imageBytes
}

/**
 * 统一缓存管理器：协调歌曲播放缓存与 Coil 图像缓存，实现单一上限设置与超限自动清理。
 */
@kotlin.OptIn(FlowPreview::class)
@OptIn(UnstableApi::class)
class AppCacheManager(
    private val context: Context,
    databaseProvider: DatabaseProvider,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val quotaMutex = Mutex()
    private val isEnforcing = AtomicBoolean(false)
    private val quotaTriggerFlow = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    @Volatile
    private var currentMaxCacheSizeMb: Int = loadInitialMaxCacheSizeMb()

    @Volatile
    private var observerStarted = false

    val imageDiskCache: DynamicDiskCache = DynamicDiskCache(
        cacheDirectory = File(context.cacheDir, "coil"),
        initialMaxSizeBytes = initialImageBudgetBytes(),
        onCommit = { scheduleQuotaCheck() },
    )

    private val songEvictor = DynamicLruCacheEvictor(
        budgetProvider = {
            val totalLimit = CacheQuotaPlanner.limitBytesForMb(currentMaxCacheSizeMb)
            CacheQuotaPlanner.songEvictorBudgetBytes(totalLimit, imageDiskCache.size)
        },
        onCacheChanged = { scheduleQuotaCheck() },
    )

    val playerCache: SimpleCache = SimpleCache(
        context.filesDir.resolve("exoplayer"),
        songEvictor,
        databaseProvider,
    )

    private val _usageFlow = MutableStateFlow(
        CacheUsageSnapshot(
            songBytes = safeSongCacheBytes(),
            imageBytes = safeImageCacheBytes(),
            maxCacheSizeMb = currentMaxCacheSizeMb,
        )
    )
    val usageFlow: StateFlow<CacheUsageSnapshot> = _usageFlow.asStateFlow()

    fun isCacheEnabled(): Boolean = currentMaxCacheSizeMb != CacheQuotaPlanner.CACHE_OFF_MB

    fun startObserving() {
        if (observerStarted) return
        observerStarted = true

        scope.launch {
            migrateLegacyPreferencesIfNeeded()
            enforceQuotaNow()
        }

        scope.launch {
            quotaTriggerFlow
                .debounce(180L)
                .collect {
                    enforceQuotaNow()
                }
        }

        scope.launch {
            context.dataStore.data
                .map { resolveMaxCacheSizeMb(it) }
                .distinctUntilChanged()
                .collect { sizeMb ->
                    currentMaxCacheSizeMb = sizeMb
                    enforceQuotaNow()
                }
        }
    }

    /** 立即更新最大缓存上限并在后台自动清理超出部分。 */
    fun updateMaxCacheSize(sizeMb: Int) {
        currentMaxCacheSizeMb = sizeMb
        scope.launch {
            enforceQuotaNow()
        }
    }

    /** 立即清除所有歌曲缓存与图像缓存。 */
    suspend fun clearAllCaches() {
        quotaMutex.withLock {
            isEnforcing.set(true)
            _usageFlow.value = _usageFlow.value.copy(isCleaning = true)
            try {
                clearSongCacheInternal()
                imageDiskCache.clear()
            } finally {
                isEnforcing.set(false)
                publishUsage(isCleaning = false)
            }
        }
    }

    fun refreshUsage() {
        publishUsage(isCleaning = _usageFlow.value.isCleaning)
    }

    private fun scheduleQuotaCheck() {
        // 清理过程中触发的移除回调不重复排期，避免自激循环。
        if (isEnforcing.get()) return
        quotaTriggerFlow.tryEmit(Unit)
    }

    private suspend fun enforceQuotaNow() {
        quotaMutex.withLock {
            isEnforcing.set(true)
            val limitBytes = CacheQuotaPlanner.limitBytesForMb(currentMaxCacheSizeMb)
            val songBytes = safeSongCacheBytes()
            val imageBytes = safeImageCacheBytes()
            val targets = CacheQuotaPlanner.computeTrimTargets(limitBytes, songBytes, imageBytes)

            val needsWork = targets.shouldTrimSong || targets.shouldTrimImage || limitBytes == 0L
            if (needsWork) {
                _usageFlow.value = _usageFlow.value.copy(isCleaning = true)
            }

            try {
                if (limitBytes == 0L) {
                    clearSongCacheInternal()
                    imageDiskCache.updateMaxSize(0L)
                } else {
                    if (targets.shouldTrimSong) {
                        songEvictor.trimTo(playerCache, targets.songTargetBytes)
                    }
                    val postSongBytes = safeSongCacheBytes()
                    val desiredImageBudget = if (limitBytes < 0L) {
                        Long.MAX_VALUE
                    } else if (targets.shouldTrimImage) {
                        targets.imageTargetBytes
                    } else {
                        CacheQuotaPlanner.imageDiskBudgetBytes(limitBytes, postSongBytes)
                    }
                    imageDiskCache.updateMaxSize(desiredImageBudget)

                    // 若图像缓存释放后仍受上限约束，再做一次兜底校正确保总量不超标。
                    if (limitBytes > 0L) {
                        val finalSong = safeSongCacheBytes()
                        val finalImage = safeImageCacheBytes()
                        if (finalSong + finalImage > limitBytes) {
                            val remainingSongTarget = (limitBytes - finalImage).coerceAtLeast(0L)
                            songEvictor.trimTo(playerCache, remainingSongTarget)
                        }
                    }
                }
            } finally {
                isEnforcing.set(false)
                publishUsage(isCleaning = false)
            }
        }
    }

    private fun clearSongCacheInternal() {
        val keys = tryOrNull { playerCache.keys.toList() }.orEmpty()
        keys.forEach { key ->
            runCatching { playerCache.removeResource(key) }
        }
    }

    private fun publishUsage(isCleaning: Boolean) {
        _usageFlow.value = CacheUsageSnapshot(
            songBytes = safeSongCacheBytes(),
            imageBytes = safeImageCacheBytes(),
            maxCacheSizeMb = currentMaxCacheSizeMb,
            isCleaning = isCleaning,
        )
    }

    private fun safeSongCacheBytes(): Long = tryOrNull { playerCache.cacheSpace } ?: 0L

    private fun safeImageCacheBytes(): Long = tryOrNull { imageDiskCache.size } ?: 0L

    private fun loadInitialMaxCacheSizeMb(): Int = runBlocking(Dispatchers.IO) {
        resolveMaxCacheSizeMb(context.dataStore.data.first())
    }

    private fun initialImageBudgetBytes(): Long {
        val limit = CacheQuotaPlanner.limitBytesForMb(currentMaxCacheSizeMb)
        return when {
            limit == 0L -> 0L
            limit < 0L -> Long.MAX_VALUE
            else -> limit
        }
    }

    private fun resolveMaxCacheSizeMb(prefs: Preferences): Int {
        prefs[MaxCacheSizeKey]?.let { return it }
        return CacheQuotaPlanner.migrateLegacyCacheSizeMb(
            songSizeMb = prefs[MaxSongCacheSizeKey],
            imageSizeMb = prefs[MaxImageCacheSizeKey],
        )
    }

    private suspend fun migrateLegacyPreferencesIfNeeded() {
        context.dataStore.edit { prefs ->
            if (prefs[MaxCacheSizeKey] == null) {
                prefs[MaxCacheSizeKey] = CacheQuotaPlanner.migrateLegacyCacheSizeMb(
                    songSizeMb = prefs[MaxSongCacheSizeKey],
                    imageSizeMb = prefs[MaxImageCacheSizeKey],
                )
            }
        }
    }
}

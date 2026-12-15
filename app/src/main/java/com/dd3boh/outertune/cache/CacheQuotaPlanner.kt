package com.dd3boh.outertune.cache

/**
 * 统一缓存配额规划器：将总缓存上限在歌曲缓存与图像缓存之间动态分配并计算超出时的清理目标。
 */
internal object CacheQuotaPlanner {
    const val CACHE_OFF_MB = 0
    const val CACHE_UNLIMITED_MB = -1
    const val DEFAULT_CACHE_SIZE_MB = 512
    const val MB_TO_BYTES = 1024L * 1024L

    val CACHE_SIZE_PRESETS_MB = listOf(0, 128, 256, 512, 1024, 2048, 4096, 8192, -1)

    data class TrimTargets(
        val songTargetBytes: Long,
        val imageTargetBytes: Long,
        val shouldTrimSong: Boolean,
        val shouldTrimImage: Boolean,
    )

    /** 将旧版分离的歌曲缓存与图像缓存配置平滑迁移为统一的缓存上限（MB）。 */
    fun migrateLegacyCacheSizeMb(songSizeMb: Int?, imageSizeMb: Int?): Int {
        if (songSizeMb == null && imageSizeMb == null) {
            return DEFAULT_CACHE_SIZE_MB
        }
        if (songSizeMb == CACHE_UNLIMITED_MB || imageSizeMb == CACHE_UNLIMITED_MB) {
            return CACHE_UNLIMITED_MB
        }
        val song = (songSizeMb ?: 0).coerceAtLeast(0)
        val image = (imageSizeMb ?: DEFAULT_CACHE_SIZE_MB).coerceAtLeast(0)
        val combined = song + image
        if (combined <= 0) {
            return CACHE_OFF_MB
        }
        val positivePresets = CACHE_SIZE_PRESETS_MB.filter { it > 0 }
        return positivePresets.firstOrNull { it >= combined } ?: positivePresets.last()
    }

    /** 将设置中的 MB 值转换为字节上限；-1 表示无限制，0 表示关闭缓存。 */
    fun limitBytesForMb(sizeMb: Int): Long = when {
        sizeMb == CACHE_UNLIMITED_MB -> -1L
        sizeMb <= 0 -> 0L
        else -> sizeMb.toLong() * MB_TO_BYTES
    }

    /** 计算歌曲缓存实时允许的写入上限，避免单边写入突破总上限。 */
    fun songEvictorBudgetBytes(totalLimitBytes: Long, imageBytes: Long): Long {
        if (totalLimitBytes < 0L) return Long.MAX_VALUE
        if (totalLimitBytes == 0L) return 0L
        val safeImage = imageBytes.coerceAtLeast(0L)
        return if (safeImage <= totalLimitBytes / 2L) {
            (totalLimitBytes - safeImage).coerceAtLeast(0L)
        } else {
            (totalLimitBytes / 2L).coerceAtLeast(1L)
        }
    }

    /** 计算图像缓存的实例上限，至少保留一半配额或空闲空间，避免与歌曲缓存互相频繁重建。 */
    fun imageDiskBudgetBytes(totalLimitBytes: Long, songBytes: Long): Long {
        if (totalLimitBytes < 0L) return Long.MAX_VALUE
        if (totalLimitBytes == 0L) return 0L
        val safeSong = songBytes.coerceAtLeast(0L)
        val halfLimit = (totalLimitBytes / 2L).coerceAtLeast(1L)
        return (totalLimitBytes - safeSong)
            .coerceAtLeast(halfLimit)
            .coerceAtMost(totalLimitBytes)
    }

    /** 当总缓存超出上限时，分别计算歌曲缓存与图像缓存需要缩减到的目标字节数。 */
    fun computeTrimTargets(totalLimitBytes: Long, songBytes: Long, imageBytes: Long): TrimTargets {
        val safeSong = songBytes.coerceAtLeast(0L)
        val safeImage = imageBytes.coerceAtLeast(0L)

        if (totalLimitBytes < 0L) {
            return TrimTargets(
                songTargetBytes = Long.MAX_VALUE,
                imageTargetBytes = Long.MAX_VALUE,
                shouldTrimSong = false,
                shouldTrimImage = false,
            )
        }

        if (totalLimitBytes == 0L) {
            return TrimTargets(
                songTargetBytes = 0L,
                imageTargetBytes = 0L,
                shouldTrimSong = safeSong > 0L,
                shouldTrimImage = safeImage > 0L,
            )
        }

        if (safeSong + safeImage <= totalLimitBytes) {
            return TrimTargets(
                songTargetBytes = safeSong,
                imageTargetBytes = safeImage,
                shouldTrimSong = false,
                shouldTrimImage = false,
            )
        }

        val maxImageShare = if (safeSong == 0L) {
            totalLimitBytes
        } else {
            (totalLimitBytes / 2L).coerceAtLeast(1L)
        }
        var imageTarget = minOf(safeImage, maxImageShare)
        var songTarget = (totalLimitBytes - imageTarget).coerceAtLeast(0L)

        if (safeSong < songTarget) {
            imageTarget = minOf(safeImage, (totalLimitBytes - safeSong).coerceAtLeast(1L))
                .coerceAtMost(totalLimitBytes)
            songTarget = (totalLimitBytes - imageTarget).coerceAtLeast(0L)
        }

        return TrimTargets(
            songTargetBytes = songTarget,
            imageTargetBytes = imageTarget,
            shouldTrimSong = safeSong > songTarget,
            shouldTrimImage = safeImage > imageTarget,
        )
    }
}

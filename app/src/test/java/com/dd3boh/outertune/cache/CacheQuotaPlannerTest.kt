package com.dd3boh.outertune.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheQuotaPlannerTest {

    @Test
    fun `旧缓存偏好迁移保留合理默认与显式配置`() {
        assertEquals(512, CacheQuotaPlanner.migrateLegacyCacheSizeMb(null, null))
        assertEquals(512, CacheQuotaPlanner.migrateLegacyCacheSizeMb(0, 512))
        assertEquals(0, CacheQuotaPlanner.migrateLegacyCacheSizeMb(0, 0))
        assertEquals(1024, CacheQuotaPlanner.migrateLegacyCacheSizeMb(512, 512))
        assertEquals(2048, CacheQuotaPlanner.migrateLegacyCacheSizeMb(1024, 512))
        assertEquals(-1, CacheQuotaPlanner.migrateLegacyCacheSizeMb(-1, 512))
        assertEquals(-1, CacheQuotaPlanner.migrateLegacyCacheSizeMb(256, -1))
    }

    @Test
    fun `未超限或无限制时不触发清理`() {
        val underLimit = CacheQuotaPlanner.computeTrimTargets(
            totalLimitBytes = 512L,
            songBytes = 300L,
            imageBytes = 200L,
        )
        assertFalse(underLimit.shouldTrimSong)
        assertFalse(underLimit.shouldTrimImage)

        val unlimited = CacheQuotaPlanner.computeTrimTargets(
            totalLimitBytes = -1L,
            songBytes = 10_000L,
            imageBytes = 5_000L,
        )
        assertFalse(unlimited.shouldTrimSong)
        assertFalse(unlimited.shouldTrimImage)
    }

    @Test
    fun `关闭缓存时要求清理全部歌曲与图像缓存`() {
        val disabled = CacheQuotaPlanner.computeTrimTargets(
            totalLimitBytes = 0L,
            songBytes = 128L,
            imageBytes = 64L,
        )
        assertTrue(disabled.shouldTrimSong)
        assertTrue(disabled.shouldTrimImage)
        assertEquals(0L, disabled.songTargetBytes)
        assertEquals(0L, disabled.imageTargetBytes)
    }

    @Test
    fun `超限时优先缩减超配额一侧并确保总量不超过上限`() {
        // 图像占用未超过半数配额时，仅缩减歌曲缓存避免频繁重建图像缓存。
        val songHeavy = CacheQuotaPlanner.computeTrimTargets(
            totalLimitBytes = 500L,
            songBytes = 420L,
            imageBytes = 120L,
        )
        assertTrue(songHeavy.shouldTrimSong)
        assertFalse(songHeavy.shouldTrimImage)
        assertEquals(380L, songHeavy.songTargetBytes)
        assertEquals(120L, songHeavy.imageTargetBytes)
        assertTrue(songHeavy.songTargetBytes + songHeavy.imageTargetBytes <= 500L)

        // 歌曲占用较少而图像占满超出时，仅缩减图像缓存。
        val imageHeavy = CacheQuotaPlanner.computeTrimTargets(
            totalLimitBytes = 500L,
            songBytes = 80L,
            imageBytes = 460L,
        )
        assertFalse(imageHeavy.shouldTrimSong)
        assertTrue(imageHeavy.shouldTrimImage)
        assertEquals(80L, imageHeavy.songTargetBytes)
        assertEquals(420L, imageHeavy.imageTargetBytes)
        assertTrue(imageHeavy.songTargetBytes + imageHeavy.imageTargetBytes <= 500L)

        // 双方同时超标时各按均衡上限缩减到总上限以内。
        val bothHeavy = CacheQuotaPlanner.computeTrimTargets(
            totalLimitBytes = 500L,
            songBytes = 400L,
            imageBytes = 400L,
        )
        assertTrue(bothHeavy.shouldTrimSong)
        assertTrue(bothHeavy.shouldTrimImage)
        assertEquals(250L, bothHeavy.songTargetBytes)
        assertEquals(250L, bothHeavy.imageTargetBytes)
        assertTrue(bothHeavy.songTargetBytes + bothHeavy.imageTargetBytes <= 500L)
    }
}

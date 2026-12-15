package com.dd3boh.outertune.cache

import okio.FileSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DynamicDiskCacheTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `调小上限立即同步缩容且不丢失最新写入条目`() {
        val dir = tempFolder.newFolder("coil-shrink")
        var commitCount = 0
        val cache = DynamicDiskCache(
            cacheDirectory = dir,
            initialMaxSizeBytes = 10_000L,
            onCommit = { commitCount++ },
        )

        writeEntry(cache, "img1", 3000)
        writeEntry(cache, "img2", 3000)
        writeEntry(cache, "img3", 3000)
        assertEquals(3, commitCount)
        assertEquals(9027L, cache.size)

        // 将上限调小至 4000 字节，应自动淘汰早期缓存使实际占用 <= 4000。
        cache.updateMaxSize(4000L)
        assertTrue("缩容后占用应不超过新上限，实际=${cache.size}", cache.size <= 4000L)
        assertNull(cache.openSnapshot("img1"))
        cache.openSnapshot("img3").use { snapshot ->
            assertNotNull(snapshot)
        }

        cache.shutdown()
    }

    @Test
    fun `运行期关闭再重新开启图像缓存无需重启即可恢复读写`() {
        val dir = tempFolder.newFolder("coil-toggle")
        val cache = DynamicDiskCache(
            cacheDirectory = dir,
            initialMaxSizeBytes = 8192L,
        )

        writeEntry(cache, "cover", 1024)
        assertEquals(1034L, cache.size)

        // 关闭缓存：清空磁盘并拒绝后续读写。
        cache.updateMaxSize(0L)
        assertEquals(0L, cache.size)
        assertNull(cache.openSnapshot("cover"))
        assertNull(cache.openEditor("new_cover"))

        // 重新启用缓存：同一实例立即恢复写入能力。
        cache.updateMaxSize(4096L)
        writeEntry(cache, "new_cover", 1024)
        assertEquals(1038L, cache.size)
        cache.openSnapshot("new_cover").use { snapshot ->
            assertNotNull(snapshot)
        }

        cache.shutdown()
    }

    private fun writeEntry(cache: DynamicDiskCache, key: String, bytesCount: Int) {
        val editor = cache.openEditor(key) ?: error("expected openEditor for $key")
        try {
            FileSystem.SYSTEM.write(editor.data) {
                write(ByteArray(bytesCount) { 0x2A })
            }
            FileSystem.SYSTEM.write(editor.metadata) {
                writeUtf8("meta:$key")
            }
            editor.commit()
        } catch (t: Throwable) {
            editor.abort()
            throw t
        }
    }
}

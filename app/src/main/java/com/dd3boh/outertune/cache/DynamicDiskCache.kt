package com.dd3boh.outertune.cache

import coil3.disk.DiskCache
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * 支持运行期动态调整容量、开关和即时缩容清理的 Coil DiskCache 包装器。
 */
class DynamicDiskCache(
    private val cacheDirectory: File,
    initialMaxSizeBytes: Long,
    private val onCommit: (() -> Unit)? = null,
    private val diskCacheBuilder: (File, Long) -> DiskCache = { dir, maxBytes ->
        DiskCache.Builder()
            .directory(dir.toOkioPath())
            .maxSizeBytes(maxBytes)
            .build()
    },
) : DiskCache {

    private val lock = Any()

    @Volatile
    private var enabled: Boolean = initialMaxSizeBytes > 0L

    @Volatile
    private var configuredMaxSize: Long = normalizeMaxSize(initialMaxSizeBytes)

    @Volatile
    private var delegate: DiskCache? = if (enabled) {
        diskCacheBuilder(cacheDirectory, configuredMaxSize)
    } else {
        null
    }

    override val directory: Path = cacheDirectory.toOkioPath()

    override val fileSystem: FileSystem = FileSystem.SYSTEM

    override val maxSize: Long
        get() = if (enabled) configuredMaxSize else 0L

    override val size: Long
        get() = synchronized(lock) {
            if (!enabled) 0L else runCatching { delegate?.size ?: 0L }.getOrDefault(0L)
        }

    override fun openSnapshot(key: String): DiskCache.Snapshot? {
        val current = synchronized(lock) { if (enabled) delegate else null } ?: return null
        return runCatching { current.openSnapshot(key) }.getOrNull()
    }

    override fun openEditor(key: String): DiskCache.Editor? {
        val current = synchronized(lock) { if (enabled) delegate else null } ?: return null
        val editor = runCatching { current.openEditor(key) }.getOrNull() ?: return null
        return NotifyingEditor(editor)
    }

    override fun remove(key: String): Boolean = synchronized(lock) {
        delegate?.remove(key) ?: false
    }

    override fun clear() {
        synchronized(lock) {
            runCatching { delegate?.clear() }
            if (!enabled) {
                deleteDirectoryContents(cacheDirectory)
            }
        }
        onCommit?.invoke()
    }

    override fun shutdown() {
        synchronized(lock) {
            runCatching { delegate?.shutdown() }
            delegate = null
        }
    }

    /**
     * 更新图像缓存容量上限；当现有缓存超过新上限或关闭缓存时，立即触发磁盘清理。
     */
    fun updateMaxSize(newMaxSizeBytes: Long) {
        synchronized(lock) {
            if (newMaxSizeBytes <= 0L) {
                enabled = false
                configuredMaxSize = 0L
                val old = delegate
                delegate = null
                runCatching { old?.clear() }
                runCatching { old?.shutdown() }
                deleteDirectoryContents(cacheDirectory)
                return
            }

            val normalized = normalizeMaxSize(newMaxSizeBytes)
            val wasDisabled = !enabled || delegate == null
            val existingSize = if (!wasDisabled) runCatching { delegate?.size ?: 0L }.getOrDefault(0L) else 0L
            val previousMax = configuredMaxSize

            enabled = true
            configuredMaxSize = normalized

            if (wasDisabled) {
                val created = diskCacheBuilder(cacheDirectory, normalized)
                runCatching { created.size }
                val trimmed = trimIfNeededOnInit(created, normalized)
                delegate = trimmed
                return
            }

            if (previousMax == normalized && existingSize <= normalized) {
                return
            }

            // 仅当上限变化或需要立即缩容时重建底层 DiskLruCache，close() 会同步执行 trimToSize()。
            val old = delegate
            delegate = null
            runCatching { old?.shutdown() }

            val created = diskCacheBuilder(cacheDirectory, normalized)
            delegate = trimIfNeededOnInit(created, normalized)
        }
    }

    private fun trimIfNeededOnInit(instance: DiskCache, targetBytes: Long): DiskCache {
        val currentSize = runCatching { instance.size }.getOrDefault(0L)
        if (currentSize > targetBytes) {
            runCatching { instance.shutdown() }
            val reopened = diskCacheBuilder(cacheDirectory, targetBytes)
            runCatching { reopened.size }
            return reopened
        }
        return instance
    }

    private inner class NotifyingEditor(
        private val inner: DiskCache.Editor,
    ) : DiskCache.Editor {
        override val metadata: Path get() = inner.metadata
        override val data: Path get() = inner.data

        override fun commit() {
            inner.commit()
            onCommit?.invoke()
        }

        override fun commitAndOpenSnapshot(): DiskCache.Snapshot? {
            val snapshot = inner.commitAndOpenSnapshot()
            if (snapshot != null) {
                onCommit?.invoke()
            }
            return snapshot
        }

        override fun abort() {
            inner.abort()
        }
    }

    private companion object {
        fun normalizeMaxSize(maxSizeBytes: Long): Long =
            if (maxSizeBytes < 0L) Long.MAX_VALUE else maxSizeBytes

        fun deleteDirectoryContents(dir: File) {
            if (!dir.exists()) return
            dir.listFiles()?.forEach { child ->
                if (child.isDirectory) {
                    child.deleteRecursively()
                } else {
                    child.delete()
                }
            }
        }
    }
}

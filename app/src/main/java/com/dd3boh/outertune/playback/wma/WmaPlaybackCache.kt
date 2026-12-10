package com.dd3boh.outertune.playback.wma

import com.dd3boh.wma.WmaException
import com.dd3boh.wma.WmaFailure
import com.dd3boh.wma.WmaPreparer
import java.io.Closeable
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock

internal fun isWmaName(name: String): Boolean = name.endsWith(".wma", ignoreCase = true)

/** 源路径与库内 ID 不变。文件无法从路径直接打开时，允许授权源暂存可读的副本。 */
internal interface WmaInput {
    val identity: String
    fun revision(): String
    fun <T> readIn(directory: File, cancelled: () -> Boolean, read: (File) -> T): T
}

internal class FileWmaInput(private val source: File) : WmaInput {
    override val identity = source.absolutePath

    override fun revision(): String {
        if (!source.isFile || !source.canRead() || source.length() == 0L) throw WmaException(WmaFailure.IO)
        return "${source.length()}:${source.lastModified()}"
    }

    override fun <T> readIn(directory: File, cancelled: () -> Boolean, read: (File) -> T): T = read(source)
}

/** 维护持久缓存和实际读取租约。Media3 close 前，源文件换版或淘汰都不能删除该 WAV。 */
internal class WmaPlaybackCache(
    private val preparer: WmaPreparer,
    private val directory: File,
    private val maxBytes: Long = 512L * 1024 * 1024,
) {
    private val disk = Any()
    private val active = mutableMapOf<File, Int>()
    private val decoder = ReentrantLock()
    private var cleaned = false

    class Lease internal constructor(val file: File, private val release: () -> Unit) : Closeable {
        private var closed = false

        @Synchronized
        override fun close() {
            if (!closed) {
                closed = true
                release()
            }
        }
    }

    fun acquire(source: WmaInput, cancelled: () -> Boolean): Lease {
        checkCancellation(cancelled)
        lookup(source, source.revision(), cancelled)?.let { return it }
        try {
            decoder.lockInterruptibly()
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            throw WmaException(WmaFailure.CANCELLED, error)
        }

        try {
            checkCancellation(cancelled)
            val revision = source.revision()
            lookup(source, revision, cancelled)?.let { return it }
            val published = cacheFile(source, revision)
            if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
                throw WmaException(WmaFailure.IO)
            }
            if (!cleaned) {
                // 只清理本组件中上次进程意外退出的半成品。
                directory.listFiles()?.filter { temporaryName.matches(it.name) }?.forEach { it.delete() }
                cleaned = true
            }
            val temporary = File(directory, "output-${UUID.randomUUID()}.part")
            try {
                source.readIn(directory, cancelled) { input ->
                    preparer.prepareWav(input, temporary, maxBytes, cancelled)
                }
                checkCancellation(cancelled)
                if (source.revision() != revision) throw WmaException(WmaFailure.IO)
                val size = temporary.length()
                if (!temporary.isFile || size <= 0L) throw WmaException(WmaFailure.INVALID)
                if (size > maxBytes) throw WmaException(WmaFailure.TOO_LARGE)
                return synchronized(disk) {
                    checkCancellation(cancelled)
                    makeRoom(size)
                    // 任意失败保留旧文件；API 24 可用的同目录 rename，不回退到非原子复制。
                    if (!temporary.renameTo(published)) throw WmaException(WmaFailure.IO)
                    pin(published)
                }
            } finally {
                temporary.delete()
            }
        } finally {
            decoder.unlock()
        }
    }

    private fun lookup(source: WmaInput, revision: String, cancelled: () -> Boolean): Lease? = synchronized(disk) {
        checkCancellation(cancelled)
        cacheFile(source, revision).takeIf { it.isFile && it.length() > 0L }?.let(::pin)
    }

    private fun pin(file: File): Lease {
        active[file] = (active[file] ?: 0) + 1
        file.setLastModified(System.currentTimeMillis())
        return Lease(file) {
            synchronized(disk) {
                val count = active.getValue(file)
                if (count == 1) active.remove(file) else active[file] = count - 1
            }
        }
    }

    private fun makeRoom(reserve: Long) {
        val entries = directory.listFiles { file -> file.isFile && cacheName.matches(file.name) }.orEmpty()
        var total = entries.sumOf { it.length() }
        for (file in entries.sortedWith(compareBy(File::lastModified, File::getName))) {
            if (total <= maxBytes - reserve) break
            if (file in active) continue
            val size = file.length()
            if (file.delete() || !file.exists()) total -= size
        }
        if (total > maxBytes - reserve) throw WmaException(WmaFailure.TOO_LARGE)
    }

    private fun cacheFile(source: WmaInput, revision: String): File {
        val key = "pcm-wav-1\u0000${source.identity}\u0000$revision"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        return File(directory, "$name.wav")
    }

    private companion object {
        val cacheName = Regex("[a-f0-9]{64}\\.wav")
        val temporaryName = Regex("(?:input|output)-[a-f0-9-]{36}\\.part")
    }
}

internal fun checkCancellation(cancelled: () -> Boolean) {
    if (cancelled()) throw WmaException(WmaFailure.CANCELLED)
}

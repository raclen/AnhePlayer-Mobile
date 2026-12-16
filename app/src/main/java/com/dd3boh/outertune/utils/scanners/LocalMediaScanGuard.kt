package com.dd3boh.outertune.utils.scanners

import java.io.File
import java.io.IOException

internal class LocalMediaScanAccessException(message: String) : IOException(message)

/** 访问受限不等于文件已删除；不完整扫描可以添加歌曲，但不能停用原有曲库。 */
internal class LocalMediaScanGuard {
    var unreadableCount: Int = 0
        private set

    fun recordUnreadable() {
        unreadableCount++
    }

    fun recordUnindexed() {
        unreadableCount++
    }

    fun readableSize(file: File, indexedFileReadable: (() -> Boolean)? = null): Long? = when (val access = file.scanAccess()) {
        is LocalAudioScanAccess.Readable -> access.sizeBytes
        LocalAudioScanAccess.Unreadable -> {
            recordUnreadable()
            null
        }
        LocalAudioScanAccess.Missing -> {
            // 真实路径不可见但媒体 URI 仍可打开时，不能据此认为文件已删除。
            try {
                if (indexedFileReadable?.invoke() == true) recordUnreadable()
            } catch (_: IOException) {
                recordUnreadable()
            } catch (_: SecurityException) {
                recordUnreadable()
            } catch (_: IllegalArgumentException) {
                recordUnreadable()
            } catch (_: UnsupportedOperationException) {
                recordUnreadable()
            }
            null
        }
        LocalAudioScanAccess.Excluded -> null
    }

    fun requireComplete() {
        if (unreadableCount > 0) {
            throw LocalMediaScanAccessException(
                "有 $unreadableCount 项本地音乐或目录无法完整核验（包括无法读取或未被系统索引返回），已保留现有曲库；请检查存储权限或重新授权扫描目录后重试"
            )
        }
    }
}

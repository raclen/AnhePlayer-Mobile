package com.dd3boh.outertune.utils.scanners

import java.io.File

internal sealed class LocalAudioScanAccess {
    data class Readable(val sizeBytes: Long) : LocalAudioScanAccess()
    object Missing : LocalAudioScanAccess()
    object Excluded : LocalAudioScanAccess()
    object Unreadable : LocalAudioScanAccess()
}

/** 本地播放使用文件路径；系统索引和旧的格式缓存都不能证明文件仍然存在。 */
internal fun File.readableSizeBytes(): Long? =
    if (isAbsolute && isFile && canRead()) length() else null

internal fun File.scanSizeBytes(): Long? {
    // 与目录遍历保持一致，忽略移入隐藏回收站的文件以及系统的 .trashed-* 条目。
    if (path.contains("${File.separator}.")) return null
    return readableSizeBytes()?.takeIf { it > 0 }
}

/** 区分旧索引中的可读、已删除和拒绝访问状态，避免把权限问题当成删除。 */
internal fun File.scanAccess(): LocalAudioScanAccess = try {
    if (!isAbsolute || path.contains("${File.separator}.")) {
        LocalAudioScanAccess.Excluded
    } else if (exists()) {
        when {
            isDirectory -> LocalAudioScanAccess.Excluded
            !isFile || !canRead() -> LocalAudioScanAccess.Unreadable
            else -> length().let { size ->
                if (size > 0L) LocalAudioScanAccess.Readable(size) else LocalAudioScanAccess.Excluded
            }
        }
    } else if (nearestExistingParentIsReadableDirectory()) {
        LocalAudioScanAccess.Missing
    } else {
        LocalAudioScanAccess.Unreadable
    }
} catch (_: SecurityException) {
    LocalAudioScanAccess.Unreadable
}

private fun File.nearestExistingParentIsReadableDirectory(): Boolean {
    var parent = parentFile
    while (parent != null) {
        if (parent.exists()) {
            return parent.isDirectory && parent.canRead()
        }
        parent = parent.parentFile
    }
    return false
}

package com.dd3boh.outertune.playback.downloadManager

import kotlinx.coroutines.CancellationException
import java.io.IOException

/** 与音源、网络错误分开，存储失败不能触发重新取址或音质降级。 */
internal class DownloadStorageException(
    message: String = UNAVAILABLE_MESSAGE,
    cause: Throwable? = null,
) : IOException(message, cause) {
    companion object {
        const val UNAVAILABLE_MESSAGE =
            "下载目录不可写或暂时不可用，请检查 U 盘是否连接、是否只读，并重新选择目录授权；也可手动选择车机内部存储"
        const val PERMISSION_MESSAGE =
            "下载目录授权已失效或没有写入权限，请重新选择目录授权；也可手动选择车机内部存储"
        const val LEGACY_PERMISSION_MESSAGE =
            "此设备无法直接写入默认下载目录，请在设置中手动选择并授权下载目录（可选择车机内部存储）；不会自动更改保存位置"
    }
}

internal inline fun <T> withDownloadStorageAccess(action: () -> T): T = try {
    action()
} catch (error: CancellationException) {
    throw error
} catch (error: DownloadStorageException) {
    throw error
} catch (error: Exception) {
    throw DownloadStorageException(
        if (error is SecurityException) DownloadStorageException.PERMISSION_MESSAGE
        else DownloadStorageException.UNAVAILABLE_MESSAGE,
        error,
    )
}

/** 新文件未写完时尝试清理；拔盘后的清理异常不能覆盖原始写入失败或协程取消。 */
internal inline fun <T> writeDownloadFile(file: T, cleanup: (T) -> Unit, write: (T) -> Unit): T =
    withDownloadStorageAccess {
        try {
            write(file)
            file
        } catch (error: Throwable) {
            runCatching { cleanup(file) }
            throw error
        }
    }

/** 空结果可能是车机 provider 的临时失败；有旧记录时不据此清库。 */
internal fun canReconcileDownloadScan(foundIds: Set<String>, existingIds: Set<String>): Boolean =
    foundIds.isNotEmpty() || existingIds.isEmpty()

/** provider 返回循环目录、重复行或无穷数据时，将扫描判为未完成，不继续递归或清记录。 */
internal class DownloadScanGuard(
    private val maxDirectories: Int = 4096,
    private val maxEntries: Int = 50000,
    private val maxDepth: Int = 64,
) {
    private val visited = HashSet<String>()
    private val active = HashSet<String>()
    private val entries = HashSet<Pair<String, String>>()

    fun enterDirectory(id: String, depth: Int): Boolean {
        if (depth > maxDepth || id in active) throw DownloadStorageException()
        if (!visited.add(id)) return false
        if (visited.size > maxDirectories) throw DownloadStorageException()
        active.add(id)
        return true
    }

    fun leaveDirectory(id: String) {
        active.remove(id)
    }

    fun recordEntry(parent: String, child: String) {
        if (!entries.add(parent to child) || entries.size > maxEntries) throw DownloadStorageException()
    }
}

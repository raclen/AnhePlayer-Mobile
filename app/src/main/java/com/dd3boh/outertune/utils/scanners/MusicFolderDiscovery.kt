/*
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.utils.scanners

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.dd3boh.outertune.utils.reportException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

/**
 * 一个「含音乐的文件夹」
 *
 * @param uri 文件夹的 SAF document URI，也是隐藏状态的唯一标识
 * @param path 用于显示的路径（能解析出真实路径时是绝对路径，否则是 URI 字符串）
 * @param directSongCount 直接存放在该文件夹里的音乐数量
 * @param songCount 该文件夹及所有子文件夹里的音乐数量（≥ directSongCount）
 */
data class MusicFolderInfo(
    val uri: Uri,
    val path: String,
    val directSongCount: Int,
    val songCount: Int,
)

/**
 * 扫描「扫描路径」下的所有文件夹，统计其中含音乐的文件夹，供用户挑选要隐藏的文件夹
 *
 * 结果与进度以 StateFlow 形式暴露，方便对话框直接订阅。
 */
object MusicFolderDiscovery {
    private const val TAG = "MusicFolderDiscovery"

    /** 已发现的含音乐文件夹，按路径排序 */
    val folders = MutableStateFlow<List<MusicFolderInfo>>(emptyList())

    /** 是否正在扫描 */
    val isScanning = MutableStateFlow(false)

    /** 已经遍历过的文件夹数量（仅用于进度展示） */
    val scannedDirCount = MutableStateFlow(0)

    /** 已统计到的音乐数量（仅用于进度展示） */
    val scannedSongCount = MutableStateFlow(0)

    /** 是否已经完整扫描过一次（重新进入界面时可复用结果） */
    val hasScanned = MutableStateFlow(false)

    /** 上次扫描是否失败 */
    val scanFailed = MutableStateFlow(false)
    val scanErrorMessage = MutableStateFlow<String?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scanMutex = Mutex()
    private var scanJob: Job? = null

    /**
     * 后台开始扫描（重复调用会取消上一次）
     *
     * 扫描不绑定界面生命周期，对话框关掉也会继续扫完并缓存结果。
     */
    fun scanAsync(context: Context, scanPaths: List<Uri>, syncLibrary: suspend (Context) -> Unit) {
        val appContext = context.applicationContext
        scanJob?.cancel()
        scanJob = scope.launch {
            try {
                scanMutex.withLock { scan(appContext, scanPaths, syncLibrary) }
            } catch (e: CancellationException) {
                // 被新的扫描取代
            } catch (e: Exception) {
                Log.w(TAG, "扫描含音乐文件夹失败: ${e.message}")
            }
        }
    }

    /**
     * 扫描所有 [scanPaths] 下的文件夹
     *
     * 注意：这里刻意**忽略**当前的隐藏列表，把含音乐的文件夹全部列出来，
     * 用户才能看到自己隐藏了什么，并反向取消隐藏。
     */
    private suspend fun scan(context: Context, scanPaths: List<Uri>, syncLibrary: suspend (Context) -> Unit) {
        Log.i(TAG, "------------ DISCOVERY: 开始扫描含音乐的文件夹 ------------")
        isScanning.value = true
        scanFailed.value = false
        scanErrorMessage.value = null
        scannedDirCount.value = 0
        scannedSongCount.value = 0

        val found = ArrayList<MusicFolderInfo>()
        // 同一个目录只统计一次：扫描路径父子重叠、或目录里有符号链接环时不会重复/无限递归
        val visited = HashSet<String>()
        var visitedDirs = 0
        var foundSongs = 0
        val accessGuard = LocalMediaScanGuard()

        try {
            if (scanPaths.isEmpty()) {
                // 没有配置 SAF 扫描路径时，直接查询全盘系统音频索引。
                scanBuiltinMediaDirs(
                    context = context,
                    sink = found,
                    accessGuard = accessGuard,
                    onDirVisited = {
                        visitedDirs++
                        if (visitedDirs % 10 == 0) scannedDirCount.value = visitedDirs
                    },
                    onSongFound = {
                        foundSongs++
                        if (foundSongs % 50 == 0) scannedSongCount.value = foundSongs
                    },
                )
            }
            for (scanPath in scanPaths) {
                currentCoroutineContext().ensureActive()

                val root = documentFileFromUri(context, scanPath)
                if (root == null || !root.isDirectory || !root.canRead()) {
                    accessGuard.recordUnreadable()
                    Log.w(TAG, "跳过无法访问的扫描路径: $scanPath")
                    continue
                }

                walk(
                    context = context,
                    dir = root,
                    sink = found,
                    visited = visited,
                    depth = 0,
                    accessGuard = accessGuard,
                    onDirVisited = {
                        visitedDirs++
                        if (visitedDirs % 10 == 0) scannedDirCount.value = visitedDirs
                    },
                    onSongFound = {
                        foundSongs++
                        if (foundSongs % 50 == 0) scannedSongCount.value = foundSongs
                    },
                )
            }

            scannedDirCount.value = visitedDirs
            scannedSongCount.value = foundSongs
            currentCoroutineContext().ensureActive()
            // 目录发现与入库分别处理；入库失败时仍保留本次已发现的可读目录。
            folders.value = found
                .distinctBy { it.uri.toString() }
                .sortedBy { it.path.lowercase() }
            accessGuard.requireComplete()
            syncLibrary(context)
            hasScanned.value = true
            Log.i(TAG, "------------ DISCOVERY: 完成，共 ${folders.value.size} 个含音乐文件夹 ------------")
        } catch (e: CancellationException) {
            // 取消（关闭对话框或重新扫描）时丢弃半成品，下次打开重新扫
            hasScanned.value = false
            Log.i(TAG, "------------ DISCOVERY: 已取消 ------------")
            throw e
        } catch (e: Throwable) {
            // SAF 实现千奇百怪，任何异常都不能让应用崩在用户脸上
            hasScanned.value = false
            scanFailed.value = true
            scanErrorMessage.value = if (e is LocalMediaScanAccessException) {
                e.message
            } else {
                "目录扫描或曲库同步失败，请检查存储权限后重试"
            }
            reportException(e)
            throw e
        } finally {
            isScanning.value = false
        }
    }

    /** 清空缓存，下次打开对话框时重新扫描 */
    fun invalidate() {
        cancel()
        folders.value = emptyList()
        hasScanned.value = false
    }

    /** 取消当前扫描（保留已得到的列表不覆盖） */
    fun cancel() {
        scanJob?.cancel()
        scanFailed.value = false
        scanErrorMessage.value = null
        scannedDirCount.value = 0
        scannedSongCount.value = 0
    }

    /**
     * 递归遍历文件夹，把含音乐（含子文件夹内的音乐）的文件夹收集到 [sink]
     *
     * @return 该文件夹（含子文件夹）内的音乐数量
     */
    private suspend fun walk(
        context: Context,
        dir: DocumentFile,
        sink: MutableList<MusicFolderInfo>,
        visited: MutableSet<String>,
        depth: Int,
        accessGuard: LocalMediaScanGuard,
        onDirVisited: () -> Unit,
        onSongFound: () -> Unit,
    ): Int {
        currentCoroutineContext().ensureActive()

        // 防环 + 防重复统计
        val key = dir.uri.toString()
        if (!visited.add(key)) return 0
        // 深度上限，避免异常目录结构把栈打爆
        if (depth > MAX_DEPTH) {
            accessGuard.recordUnreadable()
            Log.w(TAG, "目录层数过深，跳过：$key")
            return 0
        }
        if (!dir.canRead()) {
            accessGuard.recordUnreadable()
            return 0
        }
        onDirVisited()

        val children = try {
            dir.listFiles()
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            accessGuard.recordUnreadable()
            Log.w(TAG, "无法读取文件夹: $key: ${e.message}")
            return 0
        }

        // 与扫描器保持一致：含 .nomedia 的文件夹本来就进不了媒体库，这里也跳过
        if (children.any { it.name == ".nomedia" }) return 0

        var direct = 0
        var total = 0
        for (child in children) {
            val name = child.name ?: continue
            if (name.startsWith(".")) continue

            if (isDirectoryFast(child)) {
                total += walk(context, child, sink, visited, depth + 1, accessGuard, onDirVisited, onSongFound)
            } else if (isAudioDocumentFile(child)) {
                if (!child.canRead()) {
                    accessGuard.recordUnreadable()
                    continue
                }
                direct++
                total++
                onSongFound()
            }
        }

        // 只要该文件夹（含子文件夹）里有音乐就列出来，
        // 这样用户可以直接隐藏一整棵目录树（例如 Android/data）
        if (total > 0) {
            sink.add(
                MusicFolderInfo(
                    uri = dir.uri,
                    path = displayPath(context, dir),
                    directSongCount = direct,
                    songCount = total,
                )
            )
        }
        return total
    }

    /**
     * 尽量不额外查询：由 listFiles() 构造出来的 DocumentFile 已经缓存了 mime，
     * 直接用它判断是否为文件夹，避免每个条目都发一次 content 查询
     */
    private fun isDirectoryFast(file: DocumentFile): Boolean {
        val mime = file.type
        return when (mime) {
            DocumentsContract.Document.MIME_TYPE_DIR -> true
            null -> file.isDirectory
            else -> false
        }
    }

    private fun displayPath(context: Context, dir: DocumentFile): String =
        absoluteFilePathFromUri(context, dir.uri) ?: dir.uri.toString()

    /**
     * 设备全盘音乐目录扫描（未配置 SAF 扫描路径时）：直接用 MediaStore 统计包含音乐文件的目录
     */
    private suspend fun scanBuiltinMediaDirs(
        context: Context,
        sink: MutableList<MusicFolderInfo>,
        accessGuard: LocalMediaScanGuard,
        onDirVisited: () -> Unit,
        onSongFound: () -> Unit,
    ) {
        val storageRoots = runCatching {
            context.getExternalFilesDirs(null).mapNotNull { dir ->
                dir?.absolutePath?.substringBefore("/Android")?.takeIf { it.isNotBlank() }
            }.distinct()
        }.getOrNull()?.ifEmpty { null }
            ?: listOf(Environment.getExternalStorageDirectory()?.absolutePath ?: "/storage/emulated/0")

        val directCounts = HashMap<String, Int>()
        val cursor = context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media.DATA, MediaStore.Audio.Media._ID),
            LocalMediaScanner.BUILTIN_MEDIA_STORE_SELECTION,
            LocalMediaScanner.BUILTIN_MEDIA_STORE_SELECTION_ARGS,
            null,
        ) ?: throw IOException("无法读取系统音乐索引")
        cursor.use {
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val path = cursor.getString(0)
                if (path.isNullOrBlank()) {
                    accessGuard.recordUnreadable()
                    continue
                }
                val file = File(path)
                if (accessGuard.readableSize(file) {
                        context.contentResolver.isIndexedAudioReadable(cursor.getLong(1))
                    } == null
                ) continue
                val parent = file.parent ?: continue
                directCounts[parent] = (directCounts[parent] ?: 0) + 1
                onSongFound()
            }
        }

        // 把直接计数向上累加，得到每个文件夹「含子文件夹」的总数
        val totals = HashMap<String, Int>()
        directCounts.forEach { (dir, count) ->
            val normalizedDir = dir.trimEnd('/')
            val root = storageRoots.firstOrNull {
                val r = it.trimEnd('/')
                normalizedDir == r || normalizedDir.startsWith("$r/")
            }?.trimEnd('/')

            var current: String? = normalizedDir
            while (current != null && current != root && (root == null || current.startsWith(root))) {
                totals[current] = (totals[current] ?: 0) + count
                current = File(current).parent?.trimEnd('/')
            }
        }

        totals.forEach { (dir, total) ->
            onDirVisited()
            sink.add(
                MusicFolderInfo(
                    uri = builtinFolderUri(dir),
                    path = dir,
                    directSongCount = directCounts[dir] ?: 0,
                    songCount = total,
                )
            )
        }
    }

    /** 内置目录的标识 URI（后续隐藏判定会拆回绝对路径） */
    fun builtinFolderUri(absolutePath: String): Uri = Uri.parse("$BUILTIN_URI_PREFIX$absolutePath")

    /** 目录递归深度上限 */
    private const val MAX_DEPTH = 32

    /** 内置目录标记前缀 */
    private const val BUILTIN_URI_PREFIX = "builtin-abs:"
}

/**
 * 是否为扫描器认可的音频文件（与 LocalMediaScanner.getScanFiles 的判定规则一致）
 */
fun isAudioDocumentFile(file: DocumentFile): Boolean {
    // 部分系统把授权目录里的 WMA 等音频标成通用 MIME，或不返回 MIME。
    // m3u 播放列表不是歌曲；目录发现和文件扫描使用同一份扩展名规则。
    return LocalMediaScanner.isSupportedAudioDocument(file.name, file.type)
}

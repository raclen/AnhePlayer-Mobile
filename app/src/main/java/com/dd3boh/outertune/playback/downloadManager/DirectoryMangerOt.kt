package com.dd3boh.outertune.playback.downloadManager

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.documentfile.provider.TreeDocumentFileOt
import com.dd3boh.outertune.utils.scanners.documentFileFromUri
import java.io.InputStream

class DownloadDirectoryManagerOt(private var context: Context, private var dir: Uri, extraDirs: List<Uri>) {
    val TAG = DownloadDirectoryManagerOt::class.simpleName.toString()
    var mainDir: DocumentFile? = null
    var allDirs: List<DocumentFile> = mutableListOf()

    /** 未设置自定义目录时写入 Music/AnhePlayer，兼容读取 Music/OuterTune（Android 10+ MediaStore 免写权限） */
    private var builtinDir: MediaStoreDownloadDir? = null
    private var incompleteDirectorySetup = false

    var availableFiles: Set<DocumentFile> = mutableSetOf()

    init {
        doInit(context, dir, extraDirs)
    }

    /** 是否已经初始化目录；实时可写性由 ensureWritable 单独检查，不能据此判断文件已删除。 */
    val isReady: Boolean
        get() = builtinDir != null || runCatching { mainDir?.isDirectory == true }.getOrDefault(false)

    /** 当前生效的下载目录描述 */
    val activeDirDescription: String
        get() = builtinDir?.getDisplayPath() ?: dir.toString()

    fun doInit(context: Context, dir: Uri, extraDirs: List<Uri>) {
        Log.i(TAG, "Initializing download manager: $dir")
        if (this.dir != dir) availableFiles = emptySet()
        this.context = context
        this.dir = dir
        mainDir = null
        allDirs = emptyList()
        incompleteDirectorySetup = false

        builtinDir = null
        try {
            // 只有用户未设置目录才使用内置目录，已选 U 盘失效时不得静默回落。
            if (dir.toString().isBlank()) {
                builtinDir = MediaStoreDownloadDir(context)
            } else {
                mainDir = documentFileFromUri(context, dir)?.takeIf { it.isDirectory }
                    ?: throw DownloadStorageException()
            }
            val newAllDirs = mutableListOf<DocumentFile>().apply { mainDir?.let(::add) }
            for (extraDir in extraDirs.filterNot { it == dir }) {
                try {
                    newAllDirs.add(documentFileFromUri(context, extraDir)?.takeIf { it.isDirectory }
                        ?: throw DownloadStorageException())
                } catch (_: Exception) {
                    // 额外目录失效不阻止主目录下载，但不允许以残缺扫描结果清记录。
                    incompleteDirectorySetup = true
                }
            }
            allDirs = newAllDirs
            Log.i(TAG, "Download manager initialized successfully. ${allDirs.size}")
        } catch (_: Exception) {
            // 不在异常处理里再次查询 provider，避免兜底本身抛出异常。
            Log.w(TAG, "下载目录暂时不可用，请重新选择目录授权")
            mainDir = null
            allDirs = emptyList()
            incompleteDirectorySetup = true
        }
    }

    fun ensureWritable() {
        withDownloadStorageAccess {
            builtinDir?.let { it.ensureWritable(); return }
            val directory = mainDir ?: throw DownloadStorageException()
            if (!directory.isDirectory || !directory.canWrite()) throw DownloadStorageException()
        }
    }

    fun deleteFile(mediaId: String): Boolean {
        builtinDir?.let { return it.deleteFile(mediaId) }
        val file = runCatching { isExists(mediaId) }.getOrNull()
        val deleted = runCatching { file?.delete() == true }.getOrDefault(false)
        if (deleted && file != null) {
            availableFiles = availableFiles - file
        }
        return deleted
    }

    fun saveFile(
        mediaId: String,
        input: InputStream,
        displayName: String?,
        fileExtension: String = ".mka",
    ): Uri? = withDownloadStorageAccess {
        builtinDir?.let { return@withDownloadStorageAccess it.saveFile(mediaId, input, displayName, fileExtension) }

        val resolver = context.contentResolver
        val directory = mainDir

        ensureWritable()
        if (directory == null) throw DownloadStorageException()

        val extension = fileExtension.removePrefix(".").ifBlank { "mka" }
        val mimeType = AudioFormatDetector.mimeTypeForExtension(extension)
        val fileName = "$displayName [$mediaId].$extension"
        val newFile = directory.createFile(mimeType, fileName) ?: throw DownloadStorageException()

        writeDownloadFile(newFile, cleanup = { it.delete() }) { file ->
            resolver.openOutputStream(file.uri)?.use { out -> input.copyTo(out) }
                ?: throw DownloadStorageException()
        }
        availableFiles = availableFiles + newFile
        newFile.uri
    }

    fun isExists(mediaId: String): DocumentFile? {
        return availableFiles.find { it.downloadedMediaId() == mediaId }
    }

    /** 播放链路保留原有的尽力查询行为，单次读取失败不冒泡，也不清缓存。 */
    fun getFilePathIfExists(mediaId: String): Uri? = try {
        requireFilePathIfExists(mediaId)
    } catch (_: DownloadStorageException) {
        null
    }

    internal fun requireFilePathIfExists(mediaId: String): Uri? = withDownloadStorageAccess {
        builtinDir?.let { return@withDownloadStorageAccess it.getFilePathIfExists(mediaId) }
        isExists(mediaId)?.uri
    }

    fun getAvailableFiles() = getAvailableFiles(true)

    fun getAvailableFiles(useCache: Boolean = true): Map<String, Uri> = withDownloadStorageAccess {
        if (incompleteDirectorySetup || (builtinDir == null && mainDir == null)) {
            throw DownloadStorageException()
        }
        val availableFiles = HashMap<String, Uri>()
        builtinDir?.let { builtin ->
            availableFiles.putAll(builtin.getAvailableFiles())
        }
        val result = ArrayList<DocumentFile>()
        val guard = DownloadScanGuard()
        if (builtinDir != null) {
            // 内置目录下额外目录仍然走 SAF
            for (dir in allDirs) {
                scanDownloadDirectory(dir, result, guard)
            }
        } else if (useCache) {
            result.addAll(this.availableFiles.toList())
        } else {
            for (dir in allDirs) {
                scanDownloadDirectory(dir, result, guard)
            }
        }

        for (file in result) {
            val path = file.name ?: continue
            availableFiles[path.substringAfterLast('[').substringBeforeLast(']')] = file.uri
        }
        if (!useCache) {
            this.availableFiles = result.toSet()
        }
        availableFiles
    }

    private fun scanDownloadDirectory(
        directory: DocumentFile,
        result: MutableList<DocumentFile>,
        guard: DownloadScanGuard = DownloadScanGuard(),
        depth: Int = 0,
    ) {
        // DocumentFile.listFiles() 吞掉查询异常并返回空/残缺列表，不能用于下载记录对账。
        val uri = directory.uri
        val key = "${uri.authority}:${DocumentsContract.getDocumentId(uri)}"
        if (!guard.enterDirectory(key, depth)) return
        try {
            context.contentResolver.query(
                uri, arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null,
            )?.use { cursor ->
                if (!cursor.moveToFirst() || cursor.getString(0) != DocumentsContract.Document.MIME_TYPE_DIR) {
                    throw DownloadStorageException()
                }
            } ?: throw DownloadStorageException()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getDocumentId(uri))
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
                null, null, null,
            )?.use { cursor ->
                if (cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING) ||
                    cursor.extras.getString(DocumentsContract.EXTRA_ERROR) != null) {
                    throw DownloadStorageException()
                }
                while (cursor.moveToNext()) {
                    val documentId = cursor.getString(0) ?: throw DownloadStorageException()
                    guard.recordEntry(key, documentId)
                    val name = cursor.getString(1) ?: throw DownloadStorageException()
                    val mime = cursor.getString(2) ?: throw DownloadStorageException()
                    val child = TreeDocumentFileOt(
                        directory, context, DocumentsContract.buildDocumentUriUsingTree(uri, documentId), name, mime,
                    )
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) scanDownloadDirectory(child, result, guard, depth + 1)
                    else result.add(child)
                }
            } ?: throw DownloadStorageException()
        } finally {
            guard.leaveDirectory(key)
        }
    }

    fun getMainDlStorageUsage(): Long = runCatching {
        builtinDir?.let { return@runCatching it.getUsage() }
        if (mainDir == null) return@runCatching -1L
        val result = ArrayList<DocumentFile>()
        scanDownloadDirectory(mainDir!!, result)

        result.filter { it.name != null }.sumOf { it.length() }
    }.getOrDefault(-1L)

    fun getExtraDlStorageUsage(): Long = runCatching {
        val dirs = allDirs.filter { it != mainDir }
        if (dirs.isEmpty()) return@runCatching 0L
        val result = ArrayList<DocumentFile>()
        val guard = DownloadScanGuard()
        for (dir in dirs) {
            scanDownloadDirectory(dir, result, guard)
        }

        result.filter { it.name != null }.sumOf { it.length() }
    }.getOrDefault(-1L)
}

private fun DocumentFile.downloadedMediaId(): String? = name
    ?.substringAfterLast('[', missingDelimiterValue = "")
    ?.substringBeforeLast(']', missingDelimiterValue = "")
    ?.takeIf { it.isNotBlank() }

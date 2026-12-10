package com.dd3boh.outertune.playback.wma

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.dd3boh.outertune.utils.scanners.fileFromUri
import com.dd3boh.wma.WmaException
import com.dd3boh.wma.WmaFailure
import java.io.File
import java.io.IOException
import java.util.UUID

/** 只使用外部存储文档提供方和用户已选、仍有读授权的树。 */
internal fun authorizedWmaDocument(context: Context, file: File, roots: List<Uri>): Uri? {
    if (!file.isAbsolute || file.path.split(File.separatorChar).any { it == "." || it == ".." }) return null
    val grants = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet()
    val candidate = roots.asSequence().filter { it.authority == "com.android.externalstorage.documents" && it in grants }
        .mapNotNull { uri -> fileFromUri(context, uri)?.let { root -> uri to root.path.trimEnd(File.separatorChar) } }
        .filter { (_, root) -> file.path.startsWith(root + File.separator) }
        .maxByOrNull { (_, root) -> root.length } ?: return null
    val (tree, root) = candidate
    val base = DocumentsContract.getTreeDocumentId(tree)
    val child = file.path.substring(root.length + 1).replace(File.separatorChar, '/')
    val id = base + (if (base.endsWith(':') || base.endsWith('/')) "" else "/") + child
    return DocumentsContract.buildDocumentUriUsingTree(tree, id)
}

internal class DocumentWmaInput(
    override val identity: String,
    private val resolver: ContentResolver,
    private val uri: Uri,
) : WmaInput {
    override fun revision(): String = documentAccess {
        val projection = arrayOf(DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        resolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst() || cursor.isNull(0) || cursor.isNull(1) || cursor.getLong(0) <= 0) {
                throw WmaException(WmaFailure.IO)
            }
            return@documentAccess "${cursor.getLong(0)}:${cursor.getLong(1)}"
        }
        throw WmaException(WmaFailure.IO)
    }

    override fun <T> readIn(directory: File, cancelled: () -> Boolean, read: (File) -> T): T {
        val temporary = File(directory, "input-${UUID.randomUUID()}.part")
        try {
            documentAccess {
                if (!temporary.createNewFile()) throw WmaException(WmaFailure.IO)
                val opened = resolver.openInputStream(uri) ?: throw WmaException(WmaFailure.IO)
                opened.use { input ->
                    temporary.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var bytes = 0L
                        while (true) {
                            checkCancellation(cancelled)
                            val count = input.read(buffer)
                            if (count < 0) break
                            bytes += count
                            if (bytes > 512L * 1024 * 1024) throw WmaException(WmaFailure.TOO_LARGE)
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
            checkCancellation(cancelled)
            return read(temporary)
        } finally {
            temporary.delete()
        }
    }

    private inline fun <T> documentAccess(action: () -> T): T = try {
        action()
    } catch (error: WmaException) {
        throw error
    } catch (error: IOException) {
        throw WmaException(WmaFailure.IO, error)
    } catch (error: SecurityException) {
        throw WmaException(WmaFailure.IO, error)
    } catch (error: IllegalArgumentException) {
        throw WmaException(WmaFailure.IO, error)
    }
}

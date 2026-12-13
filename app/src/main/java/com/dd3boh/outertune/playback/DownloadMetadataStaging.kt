package com.dd3boh.outertune.playback

import com.dd3boh.outertune.playback.downloadManager.StagedDownload
import com.dd3boh.outertune.playback.downloadManager.stageDownloadMetadata
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/** 每次只提交已验证的副本，后续失败不会丢掉前一项成功写入的内容。 */
internal suspend fun stageDownloadMetadataParts(
    original: File,
    coverAvailable: Boolean,
    hasEmbeddedCover: suspend (File) -> Boolean,
    writeTags: suspend (File) -> Boolean,
    writeCover: suspend (File) -> Boolean,
): StagedDownload {
    var tagged: File? = null
    var covered: File? = null
    var kept: File? = null
    try {
        val extension = ".${original.extension}"
        val tags = stageDownloadMetadata(original, extension) {
            if (writeTags(it)) null else DownloadMetadataWarning.TAGS
        }
        tagged = tags.file.takeUnless { it == original }
        val result = if (coverAvailable) {
            stageDownloadMetadata(tags.file, extension) {
                if (writeCover(it)) null else DownloadMetadataWarning.COVER
            }.also { covered = it.file.takeUnless { file -> file == tags.file } }
        } else {
            StagedDownload(
                tags.file,
                if (hasEmbeddedCover(tags.file)) null else DownloadMetadataWarning.COVER_NOT_FOUND,
            )
        }
        currentCoroutineContext().ensureActive()
        val warning = DownloadMetadataWarning.fromWriteResults(
            tagsWritten = tags.warning == null,
            coverWritten = result.warning == null,
            coverAvailable = coverAvailable,
        )
        kept = result.file
        return StagedDownload(result.file, warning)
    } finally {
        tagged?.takeUnless { it == kept }?.delete()
        covered?.takeUnless { it == kept }?.delete()
    }
}

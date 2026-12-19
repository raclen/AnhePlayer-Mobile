package com.dd3boh.outertune.source

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_SOURCE
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_ID_PREFIX

object SourceCapabilities {
    private val lxSources = setOf("kg", "wy", "tx", "kw", "qs", "mg")
    private const val SUBSONIC_SOURCE_PREFIX = "subsonic:"
    fun isConcept(source: String?): Boolean = source == KUGOU_CONCEPT_SOURCE
    fun isLx(source: String?): Boolean = source in lxSources
    fun isSubsonic(source: String?): Boolean = source?.startsWith(SUBSONIC_SOURCE_PREFIX) == true &&
        source.removePrefix(SUBSONIC_SOURCE_PREFIX).isNotBlank()
    fun subsonicServerId(source: String?): String? =
        source?.takeIf(::isSubsonic)?.removePrefix(SUBSONIC_SOURCE_PREFIX)
    internal fun isSubsonicMediaId(mediaId: String?): Boolean =
        mediaId?.startsWith(SUBSONIC_SOURCE_PREFIX) == true

    internal fun matchesSubsonicIdentity(song: MediaMetadata): Boolean =
        isSubsonic(song.source) && !song.isLocal && !song.sourceId.isNullOrBlank() &&
            song.id == "${song.source}:${song.sourceId}"
    fun canDownload(source: String?, isLocal: Boolean = false): Boolean =
        !isLocal && (isLx(source) || isSubsonic(source))
    fun canDownload(song: MediaMetadata): Boolean = !song.id.startsWith(KUGOU_CONCEPT_ID_PREFIX) && canDownload(song.source, song.isLocal)
}

package com.dd3boh.lrclib.models

import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
data class Track(
    val id: Int,
    val trackName: String,
    val artistName: String,
    val duration: Double,
    val plainLyrics: String?,
    val syncedLyrics: String?,
)

internal fun List<Track>.bestMatchingFor(
    title: String,
    artist: String,
    duration: Int,
): Track? {
    val normTitle = normalizeLrcLibText(title)
    val artistTokens = splitLrcLibArtists(artist)
    return asSequence()
        .filter { candidate ->
            val candTitle = normalizeLrcLibText(candidate.trackName)
            val titleOk = normTitle.isBlank() ||
                candTitle == normTitle ||
                candTitle.contains(normTitle) ||
                normTitle.contains(candTitle)
            if (!titleOk) return@filter false

            if (artistTokens.isNotEmpty()) {
                val candArtists = splitLrcLibArtists(candidate.artistName)
                val artistOk = artistTokens.any { t ->
                    candArtists.any { c -> c == t || c.contains(t) || t.contains(c) }
                }
                if (!artistOk) return@filter false
            }

            duration <= 0 || abs(candidate.duration.toInt() - duration) <= 5
        }
        .minByOrNull { candidate ->
            if (duration > 0) abs(candidate.duration.toInt() - duration) else 0
        }
}

private fun splitLrcLibArtists(raw: String): List<String> =
    raw.split('/', ',', '，', '、', '&', ';')
        .map(::normalizeLrcLibText)
        .filter {
            it.isNotBlank() && it !in setOf("<unknown>", "unknown", "未知歌手", "未知艺人", "群星", "various artists")
        }

private fun normalizeLrcLibText(text: String): String =
    text.lowercase()
        .replace('\u3000', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()

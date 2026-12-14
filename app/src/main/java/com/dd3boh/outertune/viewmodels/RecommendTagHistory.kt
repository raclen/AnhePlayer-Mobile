package com.dd3boh.outertune.viewmodels

import com.dd3boh.outertune.source.lx.LxRecommendTag
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal object RecommendTagHistory {
    internal const val MAX_ENTRIES = 12
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    internal data class Entry(
        val id: String,
        val name: String,
    )

    fun restore(encoded: String?, sourceId: String): List<LxRecommendTag> {
        val key = sourceId.trim()
        if (key.isEmpty()) return emptyList()
        val all = decodeAll(encoded)
        return all[key].orEmpty().map { LxRecommendTag(id = it.id, name = it.name) }
    }

    fun record(encoded: String?, sourceId: String, tag: LxRecommendTag): String {
        val key = sourceId.trim()
        val id = tag.id.trim()
        val name = tag.name.trim()
        val all = decodeAll(encoded).toMutableMap()
        if (key.isEmpty() || id.isEmpty() || name.isEmpty() || tag == DEFAULT_RECOMMEND_TAG) {
            return json.encodeToString(all)
        }
        val prev = all[key].orEmpty().filterNot { it.id == id }
        val next = (listOf(Entry(id = id, name = name)) + prev).take(MAX_ENTRIES)
        all[key] = next
        return json.encodeToString(all)
    }

    fun clear(encoded: String?, sourceId: String): String? {
        val key = sourceId.trim()
        val all = decodeAll(encoded).toMutableMap()
        if (key.isNotEmpty()) {
            all.remove(key)
        }
        return if (all.isEmpty()) null else json.encodeToString(all)
    }

    private fun decodeAll(encoded: String?): Map<String, List<Entry>> {
        if (encoded.isNullOrBlank()) return emptyMap()
        return try {
            json.decodeFromString<Map<String, List<Entry>>>(encoded)
                .mapNotNull { (sourceId, entries) ->
                    val key = sourceId.trim()
                    if (key.isEmpty()) return@mapNotNull null
                    val clean = entries.mapNotNull { entry ->
                        val id = entry.id.trim()
                        val name = entry.name.trim()
                        if (id.isEmpty() || name.isEmpty()) null else Entry(id = id, name = name)
                    }.distinctBy { it.id }.take(MAX_ENTRIES)
                    if (clean.isEmpty()) null else key to clean
                }
                .toMap()
        } catch (_: IllegalArgumentException) {
            emptyMap()
        }
    }
}

package com.dd3boh.outertune.source.lx

import androidx.datastore.preferences.core.Preferences
import com.dd3boh.outertune.constants.LxActiveSourceIdKey
import com.dd3boh.outertune.constants.LxSourceListKey
import com.dd3boh.outertune.constants.LxSourceNameKey
import com.dd3boh.outertune.constants.LxSourceScriptKey
import com.dd3boh.outertune.constants.LxSourceSelectionRevisionKey
import kotlinx.serialization.decodeFromString

/** 无 UI 或原生运行时依赖的音源快照规则，设置写入也从当前事务读取列表。 */
internal object LxSourceSelection {
    const val LEGACY_SOURCE_ID = "__legacy__"

    fun readSources(settings: Preferences): List<LxSourceItem> {
        val list = settings[LxSourceListKey]?.takeIf(String::isNotBlank)?.let {
            runCatching { lxJson.decodeFromString<List<LxSourceItem>>(it) }.getOrDefault(emptyList())
        }.orEmpty().filter { it.script.isNotBlank() }.distinctBy { it.id }
        if (list.isNotEmpty()) return list
        return settings[LxSourceScriptKey]?.takeIf(String::isNotBlank)?.let {
            listOf(LxSourceItem(LEGACY_SOURCE_ID, settings[LxSourceNameKey].orEmpty(), it, addedAt = 0L))
        }.orEmpty()
    }

    fun orderedSources(settings: Preferences): List<LxSourceItem> {
        val list = readSources(settings)
        val active = list.firstOrNull { it.id == settings[LxActiveSourceIdKey] } ?: list.firstOrNull() ?: return emptyList()
        return listOf(active) + list.filter { it.id != active.id }
    }

    fun matches(settings: Preferences, sources: List<LxSourceItem>, activeId: String, revision: Long): Boolean =
        settings[LxActiveSourceIdKey].orEmpty() == activeId &&
            (settings[LxSourceSelectionRevisionKey] ?: 0L) == revision && orderedSources(settings) == sources
}

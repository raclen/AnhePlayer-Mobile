package com.dd3boh.outertune.source.lx

import androidx.datastore.preferences.core.Preferences
import com.dd3boh.outertune.constants.DEFAULT_LX_AUTO_SWITCH_SOURCE
import com.dd3boh.outertune.constants.LxActiveSourceIdKey
import com.dd3boh.outertune.constants.LxAutoSwitchSourceKey
import com.dd3boh.outertune.constants.LxSourceListKey
import com.dd3boh.outertune.constants.LxSourceNameKey
import com.dd3boh.outertune.constants.LxSourceScriptKey
import com.dd3boh.outertune.constants.LxSourceSelectionRevisionKey
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI

/** 无 UI 或原生运行时依赖的音源快照规则，设置写入也从当前事务读取列表。 */
internal object LxSourceSelection {
    const val LEGACY_SOURCE_ID = "__legacy__"
    const val MAX_SCRIPT_CHARS = 2 * 1024 * 1024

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

    fun autoSwitchEnabled(settings: Preferences): Boolean =
        settings[LxAutoSwitchSourceKey] ?: DEFAULT_LX_AUTO_SWITCH_SOURCE

    // 备用取流和原子保存默认源共用校验，关闭后不接受迟到结果。
    fun matches(settings: Preferences, sources: List<LxSourceItem>, activeId: String, revision: Long): Boolean =
        autoSwitchEnabled(settings) && settings[LxActiveSourceIdKey].orEmpty() == activeId &&
            (settings[LxSourceSelectionRevisionKey] ?: 0L) == revision && orderedSources(settings) == sources

    fun baseSourceName(name: String, version: String?): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == "自定义音源") return trimmed
        val cleanVersion = version?.trim()?.removePrefix("v")?.removePrefix("V")?.takeIf { it.isNotEmpty() }
        if (cleanVersion != null) {
            val suffix = " v$cleanVersion"
            if (trimmed.endsWith(suffix, ignoreCase = true)) {
                return trimmed.dropLast(suffix.length).trim()
            }
        }
        return trimmed
    }

    fun upsertOrReplaceByBaseName(current: List<LxSourceItem>, newItem: LxSourceItem): List<LxSourceItem> {
        val targetBase = baseSourceName(newItem.name, newItem.version)
        val remaining = current.filter { item ->
            if (item.script == newItem.script) return@filter false
            if (targetBase.isNotEmpty() && targetBase != "自定义音源") {
                baseSourceName(item.name, item.version) != targetBase
            } else {
                true
            }
        }
        return listOf(newItem) + remaining
    }

    fun replaceSource(
        current: List<LxSourceItem>,
        targetSourceId: String,
        newScript: String,
        hintUrlOrName: String = "",
        sourceUrl: String? = null,
    ): Result<Pair<List<LxSourceItem>, LxSourceItem>> {
        if (newScript.isBlank()) {
            return Result.failure(IllegalArgumentException("所选音源脚本内容为空"))
        }
        if (newScript.length > MAX_SCRIPT_CHARS) {
            return Result.failure(IllegalArgumentException("所选音源脚本超过 2 MB 限制"))
        }
        val targetIndex = current.indexOfFirst { it.id == targetSourceId }
        if (targetIndex < 0) {
            return Result.failure(IllegalStateException("未找到要替换的音源"))
        }
        val target = current[targetIndex]
        if (target.script == newScript) {
            return Result.failure(IllegalArgumentException("所选脚本与当前版本相同，无需替换"))
        }
        if (current.any { it.id != targetSourceId && it.script == newScript }) {
            return Result.failure(IllegalArgumentException("该版本的音源已存在，请先移除重复项"))
        }

        val resolvedName = LxSourceNameResolver.resolve(newScript, hintUrlOrName)
        val meta = LxSourceNameResolver.parseMeta(newScript)
        val updatedItem = target.copy(
            name = resolvedName,
            script = newScript,
            version = meta.version,
            url = sourceUrl ?: target.url,
            addedAt = System.currentTimeMillis(),
        )
        val nextList = current.toMutableList().apply { set(targetIndex, updatedItem) }
        return Result.success(nextList to updatedItem)
    }

    fun validateExternalUpdateUrl(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= 1024 } ?: return null
        if (value.any { it.isWhitespace() }) return null
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank() || !uri.userInfo.isNullOrEmpty()) return null
        return value
    }

    fun parseUpdateAlertPayload(payload: JsonObject): Pair<String, String?>? {
        val log = (payload["log"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { if (it.length > 1024) it.take(1024) + "..." else it }
            ?: return null
        val updateUrl = validateExternalUpdateUrl((payload["updateUrl"] as? JsonPrimitive)?.contentOrNull)
        return log to updateUrl
    }
}

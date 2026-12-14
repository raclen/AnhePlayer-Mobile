package com.dd3boh.outertune.source.lx

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.dd3boh.outertune.constants.LxActiveSourceIdKey
import com.dd3boh.outertune.constants.LxAutoSwitchSourceKey
import com.dd3boh.outertune.constants.LxSourceListKey
import com.dd3boh.outertune.constants.LxSourceScriptKey
import com.dd3boh.outertune.constants.LxSourceSelectionRevisionKey
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

/** 纯 DataStore 快照测试，不创建 UI 或原生播放器。 */
class LxSourceSelectionTest {
    private val first = LxSourceItem("a", "A", "script a", addedAt = 0)
    private val second = LxSourceItem("b", "B", "script b", addedAt = 0)
    private fun settings() = mutablePreferencesOf(
        LxSourceListKey to lxJson.encodeToString(listOf(first, second)),
        LxActiveSourceIdKey to "a", LxSourceSelectionRevisionKey to 1L,
    )

    @Test fun `default is first while remaining sources retain stored order`() {
        val settings = settings()
        settings[LxActiveSourceIdKey] = "b"
        assertEquals(listOf(second, first), LxSourceSelection.orderedSources(settings))
        assertEquals(listOf(first, second), LxSourceSelection.readSources(settings))
    }

    @Test fun `auto switch defaults on and disabling rejects recovery without changing manual sources`() {
        val settings = settings()
        val sources = LxSourceSelection.orderedSources(settings)
        assertTrue(LxSourceSelection.autoSwitchEnabled(settings))
        settings[LxAutoSwitchSourceKey] = false
        assertFalse(LxSourceSelection.autoSwitchEnabled(settings))
        assertFalse(LxSourceSelection.matches(settings, sources, "a", 1L))
        assertEquals(sources, LxSourceSelection.orderedSources(settings))
        settings[LxAutoSwitchSourceKey] = true
        assertTrue(LxSourceSelection.autoSwitchEnabled(settings))
        assertTrue(LxSourceSelection.matches(settings, sources, "a", 1L))
    }

    @Test fun `same default id after manual roundtrip cannot reuse old revision`() {
        val settings = settings()
        val sources = LxSourceSelection.orderedSources(settings)
        assertTrue(LxSourceSelection.matches(settings, sources, "a", 1L))
        settings[LxActiveSourceIdKey] = "b"
        settings[LxSourceSelectionRevisionKey] = 2L
        settings[LxActiveSourceIdKey] = "a"
        settings[LxSourceSelectionRevisionKey] = 3L
        assertFalse(LxSourceSelection.matches(settings, sources, "a", 1L))
    }

    @Test fun `script removal or replacement rejects prior snapshot`() {
        val settings = settings()
        val sources = LxSourceSelection.orderedSources(settings)
        settings[LxSourceListKey] = lxJson.encodeToString(listOf(first))
        assertFalse(LxSourceSelection.matches(settings, sources, "a", 1L))
        settings[LxSourceListKey] = lxJson.encodeToString(listOf(first, second.copy(script = "new script")))
        assertFalse(LxSourceSelection.matches(settings, sources, "a", 1L))
    }

    @Test fun `legacy snapshots have stable identity and timestamps`() {
        val settings = mutablePreferencesOf(LxSourceScriptKey to "legacy script")
        assertEquals(LxSourceSelection.orderedSources(settings), LxSourceSelection.orderedSources(settings))
        assertEquals(LxSourceSelection.LEGACY_SOURCE_ID, LxSourceSelection.orderedSources(settings).single().id)
        assertTrue(LxSourceSelection.matches(settings, LxSourceSelection.orderedSources(settings), "", 0L))
    }

    @Test fun `reading a live transaction after deletion cannot resurrect the old list`() {
        val settings = settings()
        settings[LxSourceListKey] = lxJson.encodeToString(listOf(second))
        val current = LxSourceSelection.readSources(settings)
        assertEquals(listOf(second), current)
        assertFalse(current.any { it.id == first.id })
    }
}

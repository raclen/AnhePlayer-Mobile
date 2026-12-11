package com.dd3boh.outertune.constants

import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StartupPageTest {
    @Test
    fun cleanInstallAndOldTabSettingsStartInLocalMusic() {
        assertEquals(StartupPage.LOCAL_MUSIC, StartupPage.selected(preferencesOf()))
        val legacy = preferencesOf(stringPreferencesKey("defaultOpenTab") to "playlists")
        assertEquals(StartupPage.LOCAL_MUSIC, StartupPage.selected(legacy))
    }

    @Test
    fun sevenExistingRoutesCanBeSelectedByDefault() {
        val routes = listOf("songs", "playlists", "toplist", "recommend-sheets", "netease-recommend", "kugou", "radio")
        assertEquals(routes, StartupPage.available(preferencesOf()).map { it.route })
        for (route in routes) {
            assertEquals(route, StartupPage.selected(preferencesOf(StartupPageKey to route)).route)
        }
    }

    @Test
    fun hidingAnEntryOnlyExcludesThatPage() {
        val switches = listOf(ShowNeteaseRecommendKey to StartupPage.NETEASE, ShowKugouKey to StartupPage.KUGOU, ShowRadioKey to StartupPage.RADIO)
        for ((key, page) in switches) {
            val hidden = preferencesOf(StartupPageKey to page.route, key to false)
            assertEquals(StartupPage.available(preferencesOf()) - page, StartupPage.available(hidden))
            assertEquals(StartupPage.LOCAL_MUSIC, StartupPage.selected(hidden))
            assertEquals(page, StartupPage.selected(preferencesOf(StartupPageKey to page.route, key to true)))
            assertEquals(StartupPage.PLAYLISTS, StartupPage.selected(preferencesOf(StartupPageKey to "playlists", key to false)))
        }
    }

    @Test
    fun qqZoneIsHiddenByDefaultAndCanBeEnabled() {
        val page = StartupPage.QQ
        assertEquals(StartupPage.LOCAL_MUSIC, StartupPage.selected(preferencesOf(StartupPageKey to page.route)))
        val enabled = preferencesOf(ShowQqZoneKey to true, StartupPageKey to page.route)
        assertEquals(page, StartupPage.selected(enabled))
        assertEquals(StartupPage.available(preferencesOf()), StartupPage.available(enabled) - page)
    }

    @Test
    fun pausedQishuiZoneStaysHiddenEvenIfPreviousVersionEnabledIt() {
        val page = StartupPage.QISHUI
        val previouslyEnabled = preferencesOf(ShowQishuiZoneKey to true, StartupPageKey to page.route)
        assertFalse(page.isVisible(enabled = true))
        assertEquals(StartupPage.available(preferencesOf()), StartupPage.available(previouslyEnabled))
        assertEquals(StartupPage.LOCAL_MUSIC, StartupPage.selected(previouslyEnabled))
    }

    @Test
    fun unsupportedRoutesFallBackToLocalMusic() {
        for (route in listOf("home", "download", "history", "settings", "settings/about", "unknown")) {
            assertEquals(StartupPage.LOCAL_MUSIC, StartupPage.selected(preferencesOf(StartupPageKey to route)))
        }
    }
}

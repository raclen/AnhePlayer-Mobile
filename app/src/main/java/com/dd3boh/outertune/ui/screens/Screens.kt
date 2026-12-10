/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.screens

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.StartupPage

@Immutable
sealed class Screens(
    @StringRes val titleId: Int,
    val icon: ImageVector,
    val route: String,
) {
    data object Home : Screens(R.string.home, Icons.Rounded.Home, "home")
    data object Songs : Screens(R.string.songs, Icons.Rounded.MusicNote, StartupPage.LOCAL_MUSIC.route)
    data object Folders : Screens(R.string.folders, Icons.Rounded.Folder, "folders")
    data object Artists : Screens(R.string.artists, Icons.Rounded.Person, "artists")
    data object Albums : Screens(R.string.albums, Icons.Rounded.Album, "albums")
    data object Playlists : Screens(R.string.playlists, Icons.AutoMirrored.Rounded.QueueMusic, StartupPage.PLAYLISTS.route)
    data object Toplist : Screens(R.string.toplist, Icons.Rounded.Leaderboard, StartupPage.TOPLIST.route)
    data object RecommendSheets : Screens(R.string.recommend_sheets, Icons.Rounded.Whatshot, StartupPage.HOT_PLAYLISTS.route)
    data object NeteaseRecommend : Screens(R.string.netease_recommend, Icons.Rounded.Waves, StartupPage.NETEASE.route)
    data object Download : Screens(R.string.download_manager, Icons.Rounded.Download, "download")
    data object Kugou : Screens(R.string.kugou_zone, Icons.Rounded.Headphones, StartupPage.KUGOU.route)
    data object QqMusic : Screens(R.string.qq_music_zone, Icons.Rounded.MusicNote, StartupPage.QQ.route)
    data object Qishui : Screens(R.string.qishui_music_zone, Icons.Rounded.Sensors, StartupPage.QISHUI.route)
    data object Radio : Screens(R.string.radio, Icons.Rounded.Radio, StartupPage.RADIO.route)
    data object Library : Screens(R.string.library, Icons.Rounded.LibraryMusic, "library")
    data object Settings : Screens(R.string.settings, Icons.Rounded.Settings, "settings")
    data object Player : Screens(R.string.player, Icons.Rounded.PlayCircle, "player")

    enum class LibraryFilter {
        ALL, ALBUMS, ARTISTS, PLAYLISTS, SONGS, FOLDERS
    }

    companion object {
        /*
        Screens
         */

        /**
         * H: Home
         * S: Songs
         * F: Folders
         * A: Artists
         * B: Albums
         * L: Playlists
         * M: Settings
         * P: Player
         *
         * Not/won't implement
         * Q: Queue
         * E: Search
         */
        val screenPairs = listOf(
            Home to 'H',
            Songs to 'S',
            Folders to 'F',
            Artists to 'A',
            Albums to 'B',
            Playlists to 'L',
            Radio to 'R',
            Settings to 'M',
//            Player to 'P',
        )

        fun getAllScreens() = screenPairs.map { it.first }

        fun getScreens(screens: String): List<Screens> {
            val charToScreenMap = screenPairs.associate { (screen, char) -> char to screen }

            return screens.toCharArray().map { char -> charToScreenMap[char] ?: Home }
        }

        fun encodeScreens(list: List<Screens>): String {
            val charToScreenMap = screenPairs.associate { (screen, char) -> char to screen }

            return list.distinct().joinToString("") { screen ->
                charToScreenMap.entries.first { it.value == screen }.key.toString()
            }
        }

        /*
        Filters
         */

        /**
         * A: Albums
         * R: Artists
         * P: Playlists
         * S: Songs
         * F: Folders
         * L: All
         */
        val filterPairs = listOf(
            LibraryFilter.ALBUMS to 'A',
            LibraryFilter.ARTISTS to 'R',
            LibraryFilter.PLAYLISTS to 'P',
            LibraryFilter.SONGS to 'S',
            LibraryFilter.FOLDERS to 'F',
            LibraryFilter.ALL to 'L'
        )

        fun getAllFilters() = filterPairs.map { it.first }

        fun getFilters(filters: String): List<LibraryFilter> {
            val charToFilterMap = filterPairs.associate { (screen, char) -> char to screen }

            return filters.toCharArray().map { char -> charToFilterMap[char] ?: LibraryFilter.ALL }
        }

        fun encodeFilters(list: List<LibraryFilter>): String {
            val charToFilterMap = filterPairs.associate { (screen, char) -> char to screen }

            return list.distinct().joinToString("") { filter ->
                charToFilterMap.entries.first { it.value == filter }.key.toString()
            }
        }
    }
}

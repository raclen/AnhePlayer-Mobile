package com.dd3boh.outertune.constants

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/**
 * Appearance
 */
val DynamicThemeKey = booleanPreferencesKey("dynamicTheme")
val HighContrastKey = booleanPreferencesKey("highContrast")
val PlayerBackgroundStyleKey = stringPreferencesKey("playerBackgroundStyle")
val PlayerCustomBackgroundPathKey = stringPreferencesKey("playerCustomBackgroundPath")
val PlayerCustomBackgroundOpacityKey = floatPreferencesKey("playerCustomBackgroundOpacity")
val ImmersivePlayerKey = booleanPreferencesKey("immersivePlayer")
val DarkModeKey = stringPreferencesKey("darkMode")
val PureBlackKey = booleanPreferencesKey("pureBlack")
val ShowLikedAndDownloadedPlaylist = booleanPreferencesKey("showLikedAndDownloadedPlaylist")
val SwipeToQueueKey = booleanPreferencesKey("swipeToQueue")
val FlatSubfoldersKey = booleanPreferencesKey("flatSubfolders")
val TabletUiKey = booleanPreferencesKey("tabletUi")
val UiScaleModeKey = stringPreferencesKey("uiScaleMode")

val EnabledTabsKey = stringPreferencesKey("enabledTabs")
val EnabledFiltersKey = stringPreferencesKey("enabledFilters")
val StartupPageKey = stringPreferencesKey("startupPage")
val AutoResumeOnStartupKey = booleanPreferencesKey("autoResumeOnStartup")
val SlimNavBarKey = booleanPreferencesKey("slimNavBar")
val LiquidGlassKey = booleanPreferencesKey("liquidGlass")
val ShowKugouKey = booleanPreferencesKey("showKugou")
val ShowNeteaseRecommendKey = booleanPreferencesKey("showNeteaseRecommend")
val ShowQqZoneKey = booleanPreferencesKey("showQqZone")
val ShowQishuiZoneKey = booleanPreferencesKey("showQishuiZone")
val ShowRadioKey = booleanPreferencesKey("showRadio")

/**
 * Content
 */
const val SYSTEM_DEFAULT = "SYSTEM_DEFAULT"
//val LikedAutoDownloadKey = stringPreferencesKey("likedAutoDownloadKey")
val ProxyEnabledKey = booleanPreferencesKey("proxyEnabled")
val ProxyUrlKey = stringPreferencesKey("proxyUrl")
val ProxyTypeKey = stringPreferencesKey("proxyType")

/**
 * 洛雪音源
 */
val LxSourceScriptKey = stringPreferencesKey("lxSourceScript")
val LxSourceNameKey = stringPreferencesKey("lxSourceName")
val LxSourceListKey = stringPreferencesKey("lxSourceList")
val LxActiveSourceIdKey = stringPreferencesKey("lxActiveSourceId")
val LxAutoSwitchSourceKey = booleanPreferencesKey("lxAutoSwitchSource")
const val DEFAULT_LX_AUTO_SWITCH_SOURCE = true
// 同 ID 往返切换也作废旧恢复结果。
val LxSourceSelectionRevisionKey = longPreferencesKey("lxSourceSelectionRevision")
val LxDismissedUpdateAlertsKey = stringPreferencesKey("lxDismissedUpdateAlerts")
val LxSourceQualityKey = stringPreferencesKey("lxSourceQuality")
// 沿用旧版偏好键与默认值，升级后保留已保存的下载音质。
val DownloadQualityKey = stringPreferencesKey("downloadQuality")
const val DEFAULT_DOWNLOAD_QUALITY = "320k"
// 概念版直连不与洛雪播放共用音质，默认仍保持原有的 128k。
val KugouPlaybackQualityKey = stringPreferencesKey("kugouPlaybackQuality")

/**
 * 电台
 */
val RadioModeKey = stringPreferencesKey("radioMode")
val RadioDomesticRegionKey = stringPreferencesKey("radioDomesticRegion")
val RadioBitrateKey = stringPreferencesKey("radioBitrate")
val RadioCountryKey = stringPreferencesKey("radioCountry")
val RadioLanguageKey = stringPreferencesKey("radioLanguage")
val RadioRecentHistoryKey = stringPreferencesKey("radioRecentHistory")
val GlobalRadioRecentHistoryKey = stringPreferencesKey("globalRadioRecentHistory")
val DomesticRadioFavoritesKey = stringPreferencesKey("domesticRadioFavorites")
val RadioFavoritesKey = androidx.datastore.preferences.core.stringSetPreferencesKey("radioFavoriteUuids")
val RadioFavoriteStationsKey = stringPreferencesKey("radioFavoriteStations")
val RadioWakeLockKey = booleanPreferencesKey("radioWakeLock")
val RadioAutoReconnectKey = booleanPreferencesKey("radioAutoReconnect")
val RadioKeepAliveOnTaskClearKey = booleanPreferencesKey("radioKeepAliveOnTaskClear")



/**
 * Player & audio
 */
val AudioDecoderKey = intPreferencesKey("audioDecoder")
val AudioQualityKey = stringPreferencesKey("audioQuality")
val AudioOffloadKey = booleanPreferencesKey("enableOffload")
val AudioGaplessOffloadKey = booleanPreferencesKey("enableGaplessOffload")

val MaxQueuesKey = intPreferencesKey("maxQueues")
val PersistentQueueKey = booleanPreferencesKey("persistentQueue")

val SeekIncrementKey = stringPreferencesKey("seekIncrement")
val SkipSilenceKey = booleanPreferencesKey("skipSilence")
val SkipOnErrorKey = booleanPreferencesKey("skipOnError")
val PlaybackErrorDialogDismissedDayKey = longPreferencesKey("playbackErrorDialogDismissedDay")
val BatteryOptimizationPromptedKey = booleanPreferencesKey("batteryOptimizationPrompted")
val AudioNormalizationKey = booleanPreferencesKey("audioNormalization")
val AllowAudioMixingKey = booleanPreferencesKey("allowAudioMixing")
val AudioFadeEnabledKey = booleanPreferencesKey("audioFadeEnabled")
val AudioFadeDurationMsKey = intPreferencesKey("audioFadeDurationMs")
val AutoLoadMoreKey = booleanPreferencesKey("autoLoadMore")
val KeepAliveKey = booleanPreferencesKey("keepAlive")
val StopMusicOnTaskClearKey = booleanPreferencesKey("stopMusicOnTaskClear")

val PlayerVolumeKey = floatPreferencesKey("playerVolume")
val EqualizerEnabledKey = booleanPreferencesKey("equalizerEnabled")
val EqualizerPresetKey = stringPreferencesKey("equalizerPreset")
val RepeatModeKey = intPreferencesKey("repeatMode")
val ShuffleModeKey = booleanPreferencesKey("shuffleMode")
val LockQueueKey = booleanPreferencesKey("lockQueue")
val minPlaybackDurKey = intPreferencesKey("minPlaybackDur")


/**
 * Lyrics
 */
val ShowLyricsKey = booleanPreferencesKey("showLyrics")
val LyricsTextPositionKey = stringPreferencesKey("lyricsTextPosition")
val MultilineLrcKey = booleanPreferencesKey("multilineLrc")
val LyricTrimKey = booleanPreferencesKey("lyricTrim")
val LyricSourcePrefKey = booleanPreferencesKey("preferLocalLyrics")
val LyricFontSizeKey = intPreferencesKey("lyricFontSize")
val LyricLineSpacingKey = intPreferencesKey("lyricLineSpacing")
val LyricClickable = booleanPreferencesKey("lyricClickable")
val LyricKaraokeEnable = booleanPreferencesKey("lyricKaraokeEnable")
val LyricUpdateSpeed = stringPreferencesKey("lyricUpdateSpeed")
val BluetoothLyricsEnabledKey = booleanPreferencesKey("bluetoothLyricsEnabled")
val BluetoothLyricsModeKey = stringPreferencesKey("bluetoothLyricsMode")
val BluetoothLyricsIncludeTranslationKey = booleanPreferencesKey("bluetoothLyricsIncludeTranslation")
val BluetoothLyricsOnlyWhenBluetoothConnectedKey = booleanPreferencesKey("bluetoothLyricsOnlyWhenBluetoothConnected")


/**
 * Storage
 */
val DownloadExtraPathKey = stringPreferencesKey("dlExtraPath") // previously "downloadExtraPath"
val DownloadPathKey = stringPreferencesKey("dlPath") // previously "downloadPath"
val MaxCacheSizeKey = intPreferencesKey("maxCacheSize")
val MaxImageCacheSizeKey = intPreferencesKey("maxImageCacheSize")
val MaxSongCacheSizeKey = intPreferencesKey("maxSongCacheSize")


/**
 * Privacy
 */
val PauseListenHistoryKey = booleanPreferencesKey("pauseListenHistory")
val PauseSearchHistoryKey = booleanPreferencesKey("pauseSearchHistory")
val EnableLrcLibKey = booleanPreferencesKey("enableLrcLib")


/**
 * Local library
 */
val LocalLibraryEnableKey = booleanPreferencesKey("localLibraryEnable")


/**
 * Local media scanner
 */
val AutomaticScannerKey = booleanPreferencesKey("autoLocalScanner")
val ScannerSensitivityKey = stringPreferencesKey("scannerSensitivity")
val ScannerImplKey = stringPreferencesKey("scannerImpl")
val ScannerStrictFilePathsKey = booleanPreferencesKey("scannerStrictFilePaths")
val ScannerStrictExtKey = booleanPreferencesKey("scannerStrictExt")

val ScanPathsKey = stringPreferencesKey("inclScanPaths") // previously "scanPaths"
val ExcludedScanPathsKey = stringPreferencesKey("exclScanPaths") // previously "excludedScanPaths"
// 隐藏的扫描文件夹（换行分隔的 SAF 目录 URI），由「隐藏文件夹」界面维护，扫描时整棵子树被跳过
val HiddenSongIdsKey = androidx.datastore.preferences.core.stringSetPreferencesKey("hiddenSongIds")
val HiddenSongPathsKey = androidx.datastore.preferences.core.stringSetPreferencesKey("hiddenSongPaths")
// 批量隐藏的本地歌曲（分别记录 songId 与 localPath，便于即时过滤并在「设置 → 本地媒体」恢复）
val LastLocalScanKey = longPreferencesKey("lastLocalScan")

/**
 * Experimental settings
 */
val SwipeToSkipKey = booleanPreferencesKey("swipeToSkip")


/**
 * Non-settings UI preferences
 */
val SongSortTypeKey = stringPreferencesKey("songSortType")
val SongSortDescendingKey = booleanPreferencesKey("songSortDescending")
val FolderSortTypeKey = stringPreferencesKey("folderSortType")
val FolderSongSortTypeKey = stringPreferencesKey("folderSongSortType")
val FolderSongSortDescendingKey = booleanPreferencesKey("folderSongSortDescending")
val PlaylistSongSortTypeKey = stringPreferencesKey("playlistSongSortType")
val PlaylistSongSortDescendingKey = booleanPreferencesKey("playlistSongSortDescending")
val ArtistSortTypeKey = stringPreferencesKey("artistSortType")
val ArtistSortDescendingKey = booleanPreferencesKey("artistSortDescending")
val AlbumSortTypeKey = stringPreferencesKey("albumSortType")
val AlbumSortDescendingKey = booleanPreferencesKey("albumSortDescending")
val PlaylistSortTypeKey = stringPreferencesKey("playlistSortType")
val PlaylistSortDescendingKey = booleanPreferencesKey("playlistSortDescending")
val LibrarySortTypeKey = stringPreferencesKey("librarySortType")
val LibrarySortDescendingKey = booleanPreferencesKey("librarySortDescending")
val ArtistSongSortTypeKey = stringPreferencesKey("artistSongSortType")
val ArtistSongSortDescendingKey = booleanPreferencesKey("artistSongSortDescending")

val SongFilterKey = stringPreferencesKey("songFilter")
val ArtistFilterKey = stringPreferencesKey("artistFilter")
val ArtistViewTypeKey = stringPreferencesKey("artistViewType")
val AlbumFilterKey = stringPreferencesKey("albumFilter")
val PlaylistFilterKey = stringPreferencesKey("playlistFilter")
val AlbumViewTypeKey = stringPreferencesKey("albumViewType")
val PlaylistViewTypeKey = stringPreferencesKey("playlistViewType")
val LibraryFilterKey = stringPreferencesKey("libraryFilter")
val LibraryViewTypeKey = stringPreferencesKey("libraryViewType")

val PlaylistEditLockKey = booleanPreferencesKey("playlistEditLock")

val SearchSourceKey = stringPreferencesKey("searchSource")
val ToplistSourceKey = stringPreferencesKey("toplistSource")
val RecommendTagHistoryKey = stringPreferencesKey("recommendTagHistory")
val OnlinePlaylistFavoritesKey = stringPreferencesKey("onlinePlaylistFavorites")



/**
 * Misc
 */

// 更新检查独立保存缓存、弹窗与已读状态，不复用旧更新器的布尔标记。
val AppUpdateReleaseKey = stringPreferencesKey("appUpdateRelease")
val AppUpdateLastAttemptKey = longPreferencesKey("appUpdateLastAttempt")
val AppUpdateLastAttemptVersionKey = stringPreferencesKey("appUpdateLastAttemptVersion")
val AppUpdateLastSuccessKey = longPreferencesKey("appUpdateLastSuccess")
val AppUpdatePromptedVersionKey = stringPreferencesKey("appUpdatePromptedVersion")
val AppUpdateViewedVersionKey = stringPreferencesKey("appUpdateViewedVersion")

/**
 * WebDAV 备份与歌单同步
 */
val WebDavUrlKey = stringPreferencesKey("webdavUrl")
val WebDavUsernameKey = stringPreferencesKey("webdavUsername")
val WebDavAutoSyncKey = booleanPreferencesKey("webdavAutoSync")
val WebDavResumeModeKey = stringPreferencesKey("webdavResumeMode")
// 开关只控制本机读取和写入哪些分区；缺省保持原歌单同步，音源脚本需用户主动开启。
val WebDavSyncSongsKey = booleanPreferencesKey("webdavSyncSongs")
val WebDavSyncRadioKey = booleanPreferencesKey("webdavSyncRadio")
val WebDavSyncOnlinePlaylistsKey = booleanPreferencesKey("webdavSyncOnlinePlaylists")
val WebDavSyncLxSourcesKey = booleanPreferencesKey("webdavSyncLxSources")

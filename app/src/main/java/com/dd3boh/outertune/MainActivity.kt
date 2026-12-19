/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 O​u​t​er​Tu​ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.core.net.toUri
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.window.core.layout.WindowWidthSizeClass
import com.dd3boh.outertune.constants.AppBarHeight
import com.dd3boh.outertune.constants.DEFAULT_ENABLED_TABS
import com.dd3boh.outertune.constants.DarkMode
import com.dd3boh.outertune.constants.DarkModeKey
import com.dd3boh.outertune.constants.StartupPage
import com.dd3boh.outertune.constants.ShowQishuiZoneKey
import com.dd3boh.outertune.constants.ShowQqZoneKey
import com.dd3boh.outertune.constants.DynamicThemeKey
import com.dd3boh.outertune.constants.EnabledTabsKey
import com.dd3boh.outertune.constants.HighContrastKey
import com.dd3boh.outertune.constants.LibraryFilterKey
import com.dd3boh.outertune.constants.LiquidGlassKey
import com.dd3boh.outertune.constants.MinMiniPlayerHeight
import com.dd3boh.outertune.constants.MiniPlayerHeight
import com.dd3boh.outertune.constants.NavigationBarAnimationSpec
import com.dd3boh.outertune.constants.NavigationBarHeight
import com.dd3boh.outertune.constants.PureBlackKey
import com.dd3boh.outertune.constants.SlimNavBarKey
import com.dd3boh.outertune.constants.UiScaleMode
import com.dd3boh.outertune.constants.UiScaleModeKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.extensions.tabMode
import com.dd3boh.outertune.playback.DownloadMetadataWarning
import com.dd3boh.outertune.playback.DownloadUtil
import com.dd3boh.outertune.playback.downloadQualityDisplayName
import com.dd3boh.outertune.playback.MediaControllerViewModel
import com.dd3boh.outertune.playback.MusicService
import com.dd3boh.outertune.playback.PlayerConnection
import com.dd3boh.outertune.ui.component.rememberBottomSheetState
import com.dd3boh.outertune.ui.component.MainNavigationDrawer
import com.dd3boh.outertune.ui.component.MainNavigationTopBar
import com.dd3boh.outertune.ui.component.SaltPushNavigationDrawer
import com.dd3boh.outertune.ui.component.rememberSaltPushDrawerState
import com.dd3boh.outertune.ui.component.AppUpdatePrompt
import com.dd3boh.outertune.ui.component.PlaybackErrorDialog
import com.dd3boh.outertune.ui.dialog.StandardDialogProperties
import com.dd3boh.outertune.ui.dialog.standardDialogModifier
import com.dd3boh.outertune.ui.component.shimmer.ShimmerTheme
import com.dd3boh.outertune.ui.menu.BottomSheetMenu
import com.dd3boh.outertune.ui.menu.MenuState
import com.dd3boh.outertune.ui.player.BottomSheetPlayer
import com.dd3boh.outertune.ui.screens.AlbumScreen
import com.dd3boh.outertune.ui.screens.HistoryScreen
import com.dd3boh.outertune.ui.screens.HISTORY_SEARCH_REQUESTED
import com.dd3boh.outertune.ui.screens.HomeScreen
import com.dd3boh.outertune.ui.screens.PlayerScreen
import com.dd3boh.outertune.ui.screens.RadioScreen
import com.dd3boh.outertune.ui.screens.RadioListScreen
import com.dd3boh.outertune.ui.screens.RADIO_LIST_ROUTE
import com.dd3boh.outertune.radio.RadioPlaybackService
import com.dd3boh.outertune.radio.RadioPlayerManager
import com.dd3boh.outertune.radio.RadioViewModel
import com.dd3boh.outertune.radio.DomesticRadioCatalog
import com.dd3boh.outertune.radio.RadioCategory
import com.dd3boh.outertune.radio.RadioConstants
import com.dd3boh.outertune.source.subsonic.SubsonicServerStore
import com.dd3boh.outertune.ui.screens.Screens
import com.dd3boh.outertune.ui.screens.StatsScreen
import com.dd3boh.outertune.ui.screens.artist.ArtistAlbumsScreen
import com.dd3boh.outertune.ui.screens.artist.ArtistScreen
import com.dd3boh.outertune.ui.screens.artist.ArtistSongsScreen
import com.dd3boh.outertune.ui.screens.download.DownloadScreen
import com.dd3boh.outertune.ui.screens.library.FolderScreen
import com.dd3boh.outertune.ui.screens.library.LibraryAlbumsScreen
import com.dd3boh.outertune.ui.screens.library.LibraryArtistsScreen
import com.dd3boh.outertune.ui.screens.library.LibraryFoldersScreen
import com.dd3boh.outertune.ui.screens.library.LibraryPlaylistsScreen
import com.dd3boh.outertune.ui.screens.library.LibraryScreen
import com.dd3boh.outertune.ui.screens.library.LibrarySongsScreen
import com.dd3boh.outertune.ui.screens.online.NeteaseRecommendScreen
import com.dd3boh.outertune.ui.screens.online.QishuiMusicScreen
import com.dd3boh.outertune.ui.screens.online.QqMusicScreen
import com.dd3boh.outertune.ui.screens.online.RecommendSheetsScreen
import com.dd3boh.outertune.ui.screens.online.ToplistScreen
import com.dd3boh.outertune.ui.screens.playlist.AutoPlaylistScreen
import com.dd3boh.outertune.ui.screens.playlist.LocalPlaylistScreen
import com.dd3boh.outertune.ui.screens.search.SearchScreen
import com.dd3boh.outertune.ui.screens.subsonic.SubsonicLibraryScreen
import com.dd3boh.outertune.ui.screens.settings.AboutScreen
import com.dd3boh.outertune.ui.screens.settings.AppearanceSettings
import com.dd3boh.outertune.ui.screens.settings.AttributionScreen
import com.dd3boh.outertune.ui.screens.settings.BackupSettingsScreen
import com.dd3boh.outertune.ui.screens.settings.EqualizerScreen
import com.dd3boh.outertune.ui.screens.settings.LibrariesScreen
import com.dd3boh.outertune.ui.screens.settings.LocalFoldersSettings
import com.dd3boh.outertune.ui.screens.settings.LogSettingsScreen
import com.dd3boh.outertune.ui.screens.settings.LxSourceSettings
import com.dd3boh.outertune.ui.screens.settings.ExtensionsSettingsScreen
import com.dd3boh.outertune.ui.screens.settings.RadioSettingsScreen
import com.dd3boh.outertune.ui.screens.settings.SettingsScreen
import com.dd3boh.outertune.ui.screens.settings.StorageSettings
import com.dd3boh.outertune.ui.screens.settings.SubsonicServersSettingsScreen
import com.dd3boh.outertune.ui.theme.LocalLiquidGlassEnabled
import com.dd3boh.outertune.ui.theme.LocalMainBackdrop
import com.dd3boh.outertune.ui.theme.AnhePlayerTheme
import com.dd3boh.outertune.ui.theme.liquidGlassBackdrop
import com.dd3boh.outertune.ui.theme.rememberLiquidGlassBackdropState
import com.dd3boh.outertune.ui.utils.MEDIA_PERMISSION_LEVEL
import com.dd3boh.outertune.ui.utils.appBarScrollBehavior
import com.dd3boh.outertune.ui.utils.calculateUiScaleFactor
import com.dd3boh.outertune.utils.NetworkConnectivityObserver
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.lmScannerCoroutine
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.AppUpdateViewModel
import com.valentinilk.shimmer.LocalShimmerTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.system.exitProcess

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    val MAIN_TAG = "MainOtActivity"

    @Inject
    lateinit var database: MusicDatabase

    @Inject
    lateinit var downloadUtil: DownloadUtil

    @Inject
    lateinit var webDavSyncManager: com.dd3boh.outertune.backup.WebDavSyncManager

    lateinit var connectivityObserver: NetworkConnectivityObserver

    private var playerConnection by mutableStateOf<PlayerConnection?>(null)

    val controllerViewModel: MediaControllerViewModel by viewModels()
    private val appUpdateViewModel: AppUpdateViewModel by viewModels()
    private var isActivityResumed by mutableStateOf(false)
    private var hasActivityWindowFocus by mutableStateOf(false)
    private var startupScanComplete by mutableStateOf(false)
    private var waitingForAudioPermission by mutableStateOf(false)
    private var lastObservedAudioPermission by mutableStateOf<Boolean?>(null)
    private var permissionRequestInFlight = false
    private var permissionScanPending = false
    private var audioPermissionDenied = false
    private var permissionScanGeneration = 0L
    private var isExitingApp = false
    private var autoResumeEligible = false
    private var autoResumePending = false
    private val audioPermissionResults = Channel<Boolean>(Channel.CONFLATED)

    internal val hasAudioPermission: Boolean
        get() = lastObservedAudioPermission ?: (checkSelfPermission(MEDIA_PERMISSION_LEVEL) == PackageManager.PERMISSION_GRANTED)

    internal val isCheckingLocalMedia: Boolean
        get() = !startupScanComplete

    private fun observeAudioPermission(granted: Boolean) {
        val previous = lastObservedAudioPermission
        lastObservedAudioPermission = granted
        if (granted && previous == false) {
            permissionScanGeneration++
            permissionScanPending = true
            audioPermissionDenied = false
            startupScanComplete = false
            audioPermissionResults.trySend(true)
        }
    }

    override fun onResume() {
        super.onResume()
        val wasResumed = isActivityResumed
        isActivityResumed = true
        observeAudioPermission(checkSelfPermission(MEDIA_PERMISSION_LEVEL) == PackageManager.PERMISSION_GRANTED)
        if (!wasResumed && autoResumeEligible) {
            autoResumeEligible = false
            autoResumePending = true
            playerConnection?.service?.let { service ->
                autoResumePending = false
                service.resumePlaybackOnAppStartup()
            }
        }
        appUpdateViewModel.checkAutomatically()
        com.dd3boh.outertune.source.kugou.KugouConcept.onForeground()
        webDavSyncManager.onAppForeground()
    }

    override fun onPause() {
        isActivityResumed = false
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        hasActivityWindowFocus = hasFocus
    }

    // storage permission helpers
    val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            permissionRequestInFlight = false
            observeAudioPermission(isGranted)
            if (!isGranted) {
                audioPermissionDenied = true
                audioPermissionResults.trySend(false)
                Toast.makeText(this, getString(R.string.scanner_missing_storage_perm), Toast.LENGTH_SHORT).show()
            }
        }

    // 通知权限只用于媒体播放卡片；车机依赖该卡片识别当前媒体源，因此冷启动时请求一次。
    // 拒绝不影响播放，旋转或重建 Activity 不重复弹窗（Android 13+ 自身也会限制重复询问）。
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            AppLogManager.i(MAIN_TAG, "通知权限请求结果 granted=$granted")
        }

    private fun requestNotificationPermissionIfNeeded(isFreshStart: Boolean) {
        if (!isFreshStart) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("pendingPermissionScan", permissionScanPending)
        outState.putBoolean("permissionRequestInFlight", permissionRequestInFlight)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        Log.i(MAIN_TAG, "onDestroy() called. isFinishing = $isFinishing")
        try {
            connectivityObserver.unregister()
        } catch (e: UninitializedPropertyAccessException) {
            // lol
        }
        // https://github.com/androidx/media/issues/805
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.UPSIDE_DOWN_CAKE && (playerConnection?.player?.playWhenReady != true || playerConnection?.player?.mediaItemCount == 0)) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(MusicService.NOTIFICATION_ID)
        }
        lifecycle.removeObserver(controllerViewModel)
        playerConnection = null

        super.onDestroy()
    }

    @SuppressLint("UnusedBoxWithConstraintsScope")
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 车机在活动窗口未声明音量流时，会把方向盘音量键路由到蓝牙通道；固定到媒体流后按键才调音乐音量。
        volumeControlStream = AudioManager.STREAM_MUSIC
        requestNotificationPermissionIfNeeded(isFreshStart = savedInstanceState == null)
        webDavSyncManager.start()
        lastObservedAudioPermission = checkSelfPermission(MEDIA_PERMISSION_LEVEL) == PackageManager.PERMISSION_GRANTED
        permissionScanPending = savedInstanceState?.getBoolean("pendingPermissionScan") == true &&
            lastObservedAudioPermission == true
        permissionRequestInFlight = savedInstanceState?.getBoolean("permissionRequestInFlight") == true
        if (permissionScanPending) audioPermissionResults.trySend(true)
        autoResumeEligible = savedInstanceState == null &&
            intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        lifecycle.addObserver(controllerViewModel)
        controllerViewModel.addControllerCallback(lifecycle) { controller, _ ->
            val connection = PlayerConnection(controllerViewModel, database)
            playerConnection = connection
            if (autoResumePending) {
                autoResumePending = false
                connection.service.resumePlaybackOnAppStartup()
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setContent {
            Log.v(MAIN_TAG, "RC-1")
            val coroutineScope = rememberCoroutineScope()
            val haptic = LocalHapticFeedback.current
            val snackbarHostState = remember { SnackbarHostState() }
            val appUpdateState by appUpdateViewModel.state.collectAsState()

            val enableDynamicTheme by rememberPreference(DynamicThemeKey, defaultValue = true)
            val darkTheme by rememberEnumPreference(DarkModeKey, defaultValue = DarkMode.AUTO)
            val highContrastCompat by rememberPreference(HighContrastKey, defaultValue = false)
            val pureBlack by rememberPreference(PureBlackKey, defaultValue = false)
            val isSystemInDarkTheme = isSystemInDarkTheme()
            val useDarkTheme = remember(darkTheme, isSystemInDarkTheme) {
                if (darkTheme == DarkMode.AUTO) isSystemInDarkTheme else darkTheme == DarkMode.ON
            }

            val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass
            val tabMode = this@MainActivity.tabMode()
            val useNavRail by remember {
                derivedStateOf {
                    windowSizeClass.windowWidthSizeClass == WindowWidthSizeClass.EXPANDED && !tabMode
                }
            }


            var filter by rememberEnumPreference(LibraryFilterKey, Screens.LibraryFilter.ALL)
            val (slimNav) = rememberPreference(SlimNavBarKey, defaultValue = false)
            val (enabledTabs) = rememberPreference(EnabledTabsKey, defaultValue = DEFAULT_ENABLED_TABS)
            val navigationItems = remember {
                Screens.getScreens(enabledTabs)
            }
            // 起点属于这次导航任务；改设置或重建 Activity 都不应重置现有返回栈。
            var initialRoute by rememberSaveable { mutableStateOf<String?>(null) }
            val startupRoute = initialRoute ?: run {
                LaunchedEffect(Unit) {
                    initialRoute = if (intent?.data == null && (intent?.action == null || intent.action == Intent.ACTION_MAIN)) {
                        StartupPage.selected(dataStore.data.first()).route
                    } else {
                        Screens.Songs.route
                    }
                }
                return@setContent
            }

            LaunchedEffect(Unit) {
                var handledPermissionGeneration = -1L

                suspend fun runScan(trigger: ScanTrigger) {
                    startupScanComplete = false
                    val result = withContext(lmScannerCoroutine) {
                        scanInit(
                            this@MainActivity, database, downloadUtil, coroutineScope, playerConnection,
                            snackbarHostState, trigger,
                        )
                    }
                    if (result.localScanAttempted || trigger == ScanTrigger.AUDIO_PERMISSION_GRANTED) {
                        // 启动已实际扫描时，合并下载扫描期间到达的授权事件。
                        handledPermissionGeneration = permissionScanGeneration
                        permissionScanPending = false
                    }
                    waitingForAudioPermission = result.status == ScanStatus.WAITING_PERMISSION && !audioPermissionDenied
                    startupScanComplete = !waitingForAudioPermission && !permissionScanPending
                    if (waitingForAudioPermission) {
                        observeAudioPermission(
                            checkSelfPermission(MEDIA_PERMISSION_LEVEL) == PackageManager.PERMISSION_GRANTED,
                        )
                        if (!permissionScanPending && !permissionRequestInFlight) {
                            permissionRequestInFlight = true
                            permissionLauncher.launch(MEDIA_PERMISSION_LEVEL)
                        }
                    }
                }

                // local media & download folders auto scan
                runScan(ScanTrigger.STARTUP)
                for (granted in audioPermissionResults) {
                    if (!granted) {
                        waitingForAudioPermission = false
                        permissionScanPending = false
                        startupScanComplete = true
                    } else if (permissionScanPending || permissionScanGeneration > handledPermissionGeneration) {
                        runScan(ScanTrigger.AUDIO_PERMISSION_GRANTED)
                    }
                }
            }


            // 下载失败提示：以前下载失败是静默的，用户看不到任何反馈
            LaunchedEffect(Unit) {
                downloadUtil.downloadFailures.collect { failure ->
                    val result = snackbarHostState.showSnackbar(
                        message = getString(R.string.download_failed_single, failure.title, failure.reason),
                        actionLabel = getString(R.string.download_retry).takeIf { failure.retryable },
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        downloadUtil.retryFailedDownload(failure.songId)
                    }
                }
            }

            LaunchedEffect(Unit) {
                downloadUtil.downloadMetadataNotices.collect { notice ->
                    // 系统弹窗和歌曲菜单可能盖住根页面的提示条，回到前台后再提示。
                    snapshotFlow { isActivityResumed && hasActivityWindowFocus }.first { it }
                    val part = when (notice.warning) {
                        DownloadMetadataWarning.TAGS -> R.string.download_metadata_part_tags
                        DownloadMetadataWarning.COVER -> R.string.download_metadata_part_cover
                        DownloadMetadataWarning.TAGS_AND_COVER -> R.string.download_metadata_part_both
                        DownloadMetadataWarning.PREPARATION -> R.string.download_metadata_part_preparation
                        DownloadMetadataWarning.COVER_NOT_FOUND -> R.string.download_metadata_part_cover_not_found
                        DownloadMetadataWarning.TAGS_AND_COVER_NOT_FOUND -> R.string.download_metadata_part_tags_cover_not_found
                    }
                    snackbarHostState.showSnackbar(
                        message = getString(R.string.download_metadata_partial, notice.title, getString(part)),
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                }
            }

            LaunchedEffect(Unit) {
                downloadUtil.downloadQualityNotices.collect { notice ->
                    snapshotFlow { isActivityResumed && hasActivityWindowFocus }.first { it }
                    val message = if (notice.isUnknownSelection) {
                        getString(
                            R.string.download_quality_detected,
                            notice.title,
                            notice.displayQuality,
                        )
                    } else {
                        getString(
                            R.string.download_quality_fallback,
                            notice.title,
                            notice.displayQuality,
                            downloadQualityDisplayName(notice.requestedQuality),
                        )
                    }
                    snackbarHostState.showSnackbar(
                        message = message,
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                }
            }

            LaunchedEffect(useDarkTheme) {
                setSystemBarAppearance(useDarkTheme)
            }
            try {
                connectivityObserver.unregister()
            } catch (e: UninitializedPropertyAccessException) {
                // lol
            }
            connectivityObserver = NetworkConnectivityObserver(this@MainActivity)
            val isNetworkConnected by connectivityObserver.networkStatus.collectAsState(true)
            val uiScaleMode by rememberEnumPreference(UiScaleModeKey, defaultValue = UiScaleMode.AUTO)
            val configuration = LocalConfiguration.current
            val baseDensity = LocalDensity.current
            val uiScaleFactor = remember(
                uiScaleMode,
                configuration.screenWidthDp,
                configuration.screenHeightDp,
                baseDensity.fontScale,
            ) {
                calculateUiScaleFactor(
                    mode = uiScaleMode,
                    screenWidthDp = configuration.screenWidthDp,
                    screenHeightDp = configuration.screenHeightDp,
                    systemFontScale = baseDensity.fontScale,
                )
            }
            val scaledDensity = remember(baseDensity, uiScaleFactor) {
                Density(
                    density = baseDensity.density * uiScaleFactor,
                    fontScale = baseDensity.fontScale,
                )
            }

            CompositionLocalProvider(LocalDensity provides scaledDensity) {
            AnhePlayerTheme(
                context = this@MainActivity,
                playerConnection = playerConnection,
                enableDynamicTheme = enableDynamicTheme,
                isSystemInDarkTheme = isSystemInDarkTheme,
                darkTheme = useDarkTheme,
                pureBlack = pureBlack,
                highContrastCompat = highContrastCompat,
            ) {
                Log.v(MAIN_TAG, "RC-2.1")
                val density = LocalDensity.current
                val windowsInsets = WindowInsets.systemBars
                val bottomInset = with(density) { windowsInsets.getBottom(density).toDp() }
                val cutoutInsets = WindowInsets.displayCutout

                val navController = rememberNavController()
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val subsonicServerStore = remember { SubsonicServerStore.get(this@MainActivity) }
                val subsonicServers by subsonicServerStore.servers.collectAsState()
                val subsonicServerEntries = remember(subsonicServers) {
                    subsonicServers.map { it.id to it.name }
                }
                val showQqZone = rememberPreference(ShowQqZoneKey, StartupPage.QQ.visibleByDefault)
                val showQishuiZone = StartupPage.QISHUI.isVisible(
                    rememberPreference(ShowQishuiZoneKey, StartupPage.QISHUI.visibleByDefault).value,
                )
                val currentEntry = navBackStackEntry
                val currentRoute = currentEntry?.destination?.route
                val hiddenZone = when (currentRoute) {
                    Screens.QqMusic.route -> !showQqZone.value
                    Screens.Qishui.route -> !showQishuiZone
                    else -> !showQqZone.value && currentRoute?.startsWith("online_playlist/") == true &&
                        currentEntry.arguments?.getString("kind") == "account" &&
                        currentEntry.arguments?.getString("source") == "tx"
                }
                LaunchedEffect(currentEntry, hiddenZone) {
                    if (hiddenZone && currentEntry != null && navController.currentBackStackEntry == currentEntry) {
                        navController.navigate(Screens.Songs.route) {
                            popUpTo(currentEntry.destination.id) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }
                fun isRadioRoute(route: String?) = route == Screens.Radio.route || route?.substringBefore('?') == RADIO_LIST_ROUTE
                val isRadioDestination = isRadioRoute(navBackStackEntry?.destination?.route)
                val appBarState = rememberTopAppBarState()
                DisposableEffect(navController, appBarState) {
                    var wasRadio = isRadioRoute(navController.currentDestination?.route)
                    val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
                        // 切页只展开顶栏，不改变目标页面的列表位置。
                        appBarState.heightOffset = 0f
                        appBarState.contentOffset = 0f
                        AppLogManager.crashTrail.navigate(destination.route)
                        val isRadio = isRadioRoute(destination.route)
                        if (wasRadio && !isRadio) RadioPlayerManager.stop()
                        wasRadio = isRadio
                    }
                    navController.addOnDestinationChangedListener(listener)
                    onDispose { navController.removeOnDestinationChangedListener(listener) }
                }

                val tabOpenedFromShortcut = remember {
                    // reroute to library page for new layout is handled in NavHost section
                    when (intent?.action) {
                        ACTION_SONGS -> if (navigationItems.contains(Screens.Songs)) Screens.Songs else Screens.Library
                        ACTION_ALBUMS -> if (navigationItems.contains(Screens.Albums)) Screens.Albums else Screens.Library
                        ACTION_PLAYLISTS -> if (navigationItems.contains(Screens.Playlists)) Screens.Playlists else Screens.Library
                        else -> null
                    }
                }
                // setup filters for new layout
                if (tabOpenedFromShortcut != null && navigationItems.contains(Screens.Library)) {
                    filter = when (intent?.action) {
                        ACTION_SONGS -> Screens.LibraryFilter.SONGS
                        ACTION_ALBUMS -> Screens.LibraryFilter.ALBUMS
                        ACTION_PLAYLISTS -> Screens.LibraryFilter.PLAYLISTS
                        ACTION_SEARCH -> {
                            navController.navigate("search")
                            filter
                        } // do change filter for search
                        else -> Screens.LibraryFilter.ALL
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    val maxW = maxWidth
                    Log.v(MAIN_TAG, "RC-2.2")

                    fun getNavPadding(): Dp {
                        return 0.dp
                    }

                    val liquidGlassEnabled by rememberPreference(LiquidGlassKey, defaultValue = true)
                    val mainBackdrop = rememberLiquidGlassBackdropState()
                    val miniPlayerExtraBottom = if (liquidGlassEnabled) 10.dp else 0.dp

                    val playerBottomSheetState = rememberBottomSheetState(
                        dismissedBound = 0.dp,
                        collapsedBound = bottomInset + MiniPlayerHeight + miniPlayerExtraBottom + getNavPadding(),
                        expandedBound = maxHeight,
                    )

                    val playerAwareWindowInsets =
                        remember(
                            bottomInset,
                            liquidGlassEnabled,
                            playerBottomSheetState.isDismissed,
                        ) {
                            var bottom = bottomInset

                            if (!playerBottomSheetState.isDismissed) {
                                bottom += MiniPlayerHeight + miniPlayerExtraBottom
                            }
                            windowsInsets
                                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
                                .add(cutoutInsets.only(WindowInsetsSides.Horizontal))
                                .add(WindowInsets(top = AppBarHeight, bottom = bottom))
                        }

                    val scrollBehavior = appBarScrollBehavior(
                        state = appBarState,
                        canScroll = {
                            val entry = navController.currentBackStackEntry
                            val route = entry?.destination?.route
                            // 转场中旧页面可能还在惯性滚动，不能让它收起新页面的顶栏。
                            entry?.lifecycle?.currentState == Lifecycle.State.RESUMED &&
                                route != null && route.substringBefore('/') != "search" &&
                                // 设置主页及其子页只滚动内容，保留左上角菜单或返回按钮。
                                route.substringBefore('/') != Screens.Settings.route &&
                                (playerBottomSheetState.isCollapsed || playerBottomSheetState.isDismissed)
                        }
                    )


                    val menuSheetState = rememberModalBottomSheetState()
                    val menuState = remember(menuSheetState) { MenuState(menuSheetState) }
                    CompositionLocalProvider(
                        LocalDatabase provides database,
                        LocalContentColor provides contentColorFor(MaterialTheme.colorScheme.surface),
                        LocalMenuState provides menuState,
                        LocalPlayerConnection provides playerConnection,
                        LocalPlayerAwareWindowInsets provides playerAwareWindowInsets,
                        LocalDownloadUtil provides downloadUtil,
                        LocalShimmerTheme provides ShimmerTheme,
                        LocalNetworkConnected provides isNetworkConnected,
                        LocalSnackbarHostState provides snackbarHostState,
                        LocalLiquidGlassEnabled provides liquidGlassEnabled,
                        LocalMainBackdrop provides if (liquidGlassEnabled) mainBackdrop else null,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                        ) {
                            Log.v(MAIN_TAG, "RC-3")
                            val drawerState = rememberSaltPushDrawerState(DrawerValue.Closed)
                            var showExitConfirmDialog by rememberSaveable { mutableStateOf(false) }

                            val navHost: @Composable() (() -> Unit) = @Composable {
                                NavHost(
                                    navController = navController,
                                    startDestination = startupRoute,
                                    enterTransition = {
                                        val currentRouteIndex = navigationItems.indexOfFirst {
                                            it.route == targetState.destination.route
                                        }
                                        val previousRouteIndex = navigationItems.indexOfFirst {
                                            it.route == initialState.destination.route
                                        }

                                        if (currentRouteIndex == -1 || currentRouteIndex > previousRouteIndex)
                                            slideInHorizontally { it / 8 } + fadeIn(tween(200))
                                        else
                                            slideInHorizontally { -it / 8 } + fadeIn(tween(200))
                                    },
                                    exitTransition = {
                                        val currentRouteIndex = navigationItems.indexOfFirst {
                                            it.route == initialState.destination.route
                                        }
                                        val targetRouteIndex = navigationItems.indexOfFirst {
                                            it.route == targetState.destination.route
                                        }

                                        if (targetRouteIndex == -1 || targetRouteIndex > currentRouteIndex)
                                            slideOutHorizontally { -it / 8 } + fadeOut(tween(100))
                                        else
                                            slideOutHorizontally { it / 8 } + fadeOut(tween(100))
                                    },
                                    popEnterTransition = {
                                        val currentRouteIndex = navigationItems.indexOfFirst {
                                            it.route == targetState.destination.route
                                        }
                                        val previousRouteIndex = navigationItems.indexOfFirst {
                                            it.route == initialState.destination.route
                                        }

                                        if (previousRouteIndex != -1 && previousRouteIndex < currentRouteIndex)
                                            slideInHorizontally { it / 8 } + fadeIn(tween(200))
                                        else
                                            slideInHorizontally { -it / 8 } + fadeIn(tween(200))
                                    },
                                    popExitTransition = {
                                        val currentRouteIndex = navigationItems.indexOfFirst {
                                            it.route == initialState.destination.route
                                        }
                                        val targetRouteIndex = navigationItems.indexOfFirst {
                                            it.route == targetState.destination.route
                                        }

                                        if (currentRouteIndex != -1 && currentRouteIndex < targetRouteIndex)
                                            slideOutHorizontally { -it / 8 } + fadeOut(tween(100))
                                        else
                                            slideOutHorizontally { it / 8 } + fadeOut(tween(100))
                                    },
                                    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                                )
                                {
                                    composable(Screens.Home.route) {
                                        HomeScreen(navController)
                                    }
                                    composable(Screens.Songs.route) {
                                        LibrarySongsScreen(navController, scrollBehavior = scrollBehavior)
                                    }
                                    composable(Screens.Folders.route) {
                                        LibraryFoldersScreen(navController, scrollBehavior)
                                    }
                                    composable(
                                        route = "${Screens.Folders.route}/{path}",
                                        arguments = listOf(
                                            navArgument("path") {
                                                type = NavType.StringType
                                            }
                                        )
                                    ) {
                                        FolderScreen(navController, scrollBehavior)
                                    }
                                    composable(Screens.Artists.route) {
                                        LibraryArtistsScreen(navController)
                                    }
                                    composable(Screens.Albums.route) {
                                        LibraryAlbumsScreen(navController)
                                    }
                                    composable(Screens.Playlists.route) {
                                        LibraryPlaylistsScreen(navController)
                                    }
                                    composable(Screens.Toplist.route) {
                                        ToplistScreen(navController)
                                    }
                                    composable(Screens.RecommendSheets.route) {
                                        RecommendSheetsScreen(navController)
                                    }
                                    composable(Screens.NeteaseRecommend.route) {
                                        NeteaseRecommendScreen(navController)
                                    }
                                    composable(Screens.QqMusic.route) {
                                        if (showQqZone.value) QqMusicScreen(navController)
                                    }
                                    composable(Screens.Qishui.route) {
                                        if (showQishuiZone) QishuiMusicScreen(navController)
                                    }
                                    composable(Screens.Download.route) {
                                        DownloadScreen(navController)
                                    }
                                    composable(
                                        route = "music_server/{serverId}",
                                        arguments = listOf(navArgument("serverId") { type = NavType.StringType }),
                                    ) { entry ->
                                        SubsonicLibraryScreen(
                                            navController = navController,
                                            scrollBehavior = scrollBehavior,
                                            serverId = entry.arguments?.getString("serverId").orEmpty(),
                                            serverStore = subsonicServerStore,
                                        )
                                    }
                                    composable(Screens.Kugou.route) {
                                        com.dd3boh.outertune.ui.screens.kugou.KugouHomeScreen(navController, scrollBehavior)
                                    }
                                    composable(
                                        route = "kugou/search?query={query}",
                                        arguments = listOf(navArgument("query") {
                                            type = NavType.StringType
                                            defaultValue = ""
                                        }),
                                    ) {
                                        com.dd3boh.outertune.ui.screens.kugou.KugouSearchScreen(navController, scrollBehavior)
                                    }
                                    composable("kugou/browse/{kind}", arguments = listOf(navArgument("kind") { type = NavType.StringType })) {
                                        com.dd3boh.outertune.ui.screens.kugou.KugouBrowseScreen(navController, scrollBehavior)
                                    }
                                    composable("kugou/collection/{type}/{id}", arguments = listOf(
                                        navArgument("type") { type = NavType.StringType },
                                        navArgument("id") { type = NavType.StringType },
                                    )) {
                                        com.dd3boh.outertune.ui.screens.kugou.KugouCollectionScreen(navController, scrollBehavior)
                                    }
                                    composable(
                                        "kugou/my-playlists?section={section}",
                                        arguments = listOf(navArgument("section") { type = NavType.StringType; defaultValue = "" }),
                                    ) { entry ->
                                        com.dd3boh.outertune.ui.screens.kugou.KugouAccountPlaylistsScreen(
                                            navController,
                                            scrollBehavior,
                                            initialSection = entry.arguments?.getString("section").orEmpty(),
                                        )
                                    }
                                    composable("kugou/account-playlist/{listId}?accountScope={accountScope}", arguments = listOf(
                                        navArgument("listId") { type = NavType.StringType },
                                        navArgument("accountScope") { type = NavType.StringType; defaultValue = "" },
                                    )) {
                                        com.dd3boh.outertune.ui.screens.kugou.KugouAccountPlaylistScreen(navController, scrollBehavior)
                                    }
                                    composable("settings/kugou") {
                                        com.dd3boh.outertune.ui.screens.kugou.KugouAccountScreen(navController, scrollBehavior)
                                    }
                                    composable(Screens.Radio.route) { entry ->
                                        RadioScreen(
                                            viewModel = hiltViewModel<RadioViewModel>(entry),
                                            isCurrentDestination = navBackStackEntry == entry && drawerState.currentValue == DrawerValue.Closed,
                                            onExit = {
                                                if (navController.currentBackStackEntry == entry) {
                                                    RadioPlayerManager.stop()
                                                    if (navController.previousBackStackEntry != null) navController.popBackStack()
                                                    else navController.navigate(Screens.Songs.route) {
                                                        popUpTo(Screens.Radio.route) { inclusive = true }
                                                        launchSingleTop = true
                                                    }
                                                }
                                            },
                                            onList = { category, region, query, favorites ->
                                                if (navController.currentBackStackEntry == entry) {
                                                    navController.navigate("$RADIO_LIST_ROUTE?category=$category&region=${android.net.Uri.encode(region)}&query=${android.net.Uri.encode(query)}&favorites=$favorites") {
                                                        launchSingleTop = true
                                                    }
                                                }
                                            },
                                            onGlobalList = { countryCode, genreTag, query ->
                                                if (navController.currentBackStackEntry == entry) {
                                                    navController.navigate("$RADIO_LIST_ROUTE?global=true&region=${android.net.Uri.encode(countryCode)}&genre=${android.net.Uri.encode(genreTag.orEmpty())}&query=${android.net.Uri.encode(query)}") {
                                                        launchSingleTop = true
                                                    }
                                                }
                                            },
                                            onRecentList = { global ->
                                                if (navController.currentBackStackEntry == entry) {
                                                    navController.navigate("$RADIO_LIST_ROUTE?recent=true&global=$global") {
                                                        launchSingleTop = true
                                                    }
                                                }
                                            },
                                        )
                                    }
                                    composable(
                                        "$RADIO_LIST_ROUTE?category={category}&region={region}&query={query}&favorites={favorites}&recent={recent}&global={global}&genre={genre}",
                                        arguments = listOf(
                                            navArgument("category") { type = NavType.IntType; defaultValue = 0 },
                                            navArgument("region") { type = NavType.StringType; defaultValue = "全国" },
                                            navArgument("query") { type = NavType.StringType; defaultValue = "" },
                                            navArgument("favorites") { type = NavType.BoolType; defaultValue = false },
                                            navArgument("recent") { type = NavType.BoolType; defaultValue = false },
                                            navArgument("global") { type = NavType.BoolType; defaultValue = false },
                                            navArgument("genre") { type = NavType.StringType; defaultValue = "" },
                                        ),
                                    ) { entry ->
                                        val radioEntry = remember(entry) { navController.getBackStackEntry(Screens.Radio.route) }
                                        val global = entry.arguments?.getBoolean("global") == true
                                        RadioListScreen(
                                            viewModel = hiltViewModel<RadioViewModel>(radioEntry),
                                            categoryId = entry.arguments?.getInt("category")?.takeIf { it == 0 || RadioCategory.fromId(it) != null } ?: 0,
                                            region = if (global) RadioConstants.normalizeCountryCode(entry.arguments?.getString("region"))
                                                else entry.arguments?.getString("region")?.takeIf { it in DomesticRadioCatalog.regions } ?: "全国",
                                            initialQuery = entry.arguments?.getString("query").orEmpty(),
                                            favorites = entry.arguments?.getBoolean("favorites") == true,
                                            recent = entry.arguments?.getBoolean("recent") == true,
                                            global = global,
                                            genreTag = entry.arguments?.getString("genre")?.takeIf { tag -> RadioConstants.GENRE_FILTERS.any { it.tag == tag } },
                                            onBack = { if (navController.currentBackStackEntry == entry) navController.popBackStack() },
                                        )
                                    }
                                    composable(Screens.Library.route) {
                                        LibraryScreen(navController, scrollBehavior)
                                    }
                                    composable(Screens.Player.route) {
                                        PlayerScreen(navController, bottomPadding = getNavPadding())
                                    }
                                    composable("history") {
                                        HistoryScreen(navController, showTopBar = false)
                                    }
                                    composable("stats") {
                                        StatsScreen(navController)
                                    }
                                    composable("search") { entry ->
                                        SearchScreen(navController, entry)
                                    }
                                    composable(
                                        route = "search/{query}?source={source}&type={type}",
                                        arguments = listOf(
                                            navArgument("query") {
                                                type = NavType.StringType
                                            },
                                            navArgument("source") {
                                                type = NavType.StringType
                                                defaultValue = ""
                                            },
                                            navArgument("type") {
                                                type = NavType.StringType
                                                defaultValue = "songs"
                                            },
                                        )
                                    ) { entry ->
                                        SearchScreen(navController, entry)
                                    }
                                    composable(
                                        route = "online_playlist/{source}/{id}?title={title}&kind={kind}&cover={cover}&subtitle={subtitle}&description={description}&accountScope={accountScope}",
                                        arguments = listOf(
                                            navArgument("source") { type = NavType.StringType },
                                            navArgument("id") { type = NavType.StringType },
                                            navArgument("title") { type = NavType.StringType; defaultValue = "" },
                                            navArgument("kind") { type = NavType.StringType; defaultValue = "playlist" },
                                            navArgument("cover") { type = NavType.StringType; defaultValue = "" },
                                            navArgument("subtitle") { type = NavType.StringType; defaultValue = "" },
                                            navArgument("description") { type = NavType.StringType; defaultValue = "" },
                                            navArgument("accountScope") { type = NavType.StringType; defaultValue = "" },
                                        ),
                                    ) { entry ->
                                        if (showQqZone.value || entry.arguments?.getString("kind") != "account" ||
                                            entry.arguments?.getString("source") != "tx"
                                        ) {
                                            com.dd3boh.outertune.ui.screens.search.OnlinePlaylistScreen(navController, scrollBehavior)
                                        }
                                    }
                                    composable(
                                        route = "album/{albumId}",
                                        arguments = listOf(
                                            navArgument("albumId") {
                                                type = NavType.StringType
                                            },
                                        )
                                    ) {
                                        AlbumScreen(navController, scrollBehavior)
                                    }
                                    composable(
                                        route = "artist/{artistId}",
                                        arguments = listOf(
                                            navArgument("artistId") {
                                                type = NavType.StringType
                                            }
                                        )
                                    ) {
                                        ArtistScreen(navController, scrollBehavior)
                                    }
                                    composable(
                                        route = "artist/{artistId}/songs",
                                        arguments = listOf(
                                            navArgument("artistId") {
                                                type = NavType.StringType
                                            }
                                        )
                                    ) {
                                        ArtistSongsScreen(navController, scrollBehavior)
                                    }
                                    composable(
                                        route = "artist/{artistId}/albums",
                                        arguments = listOf(
                                            navArgument("artistId") {
                                                type = NavType.StringType
                                            }
                                        )
                                    ) {
                                        ArtistAlbumsScreen(navController, scrollBehavior)
                                    }
                                    composable(
                                        route = "local_playlist/{playlistId}",
                                        arguments = listOf(
                                            navArgument("playlistId") {
                                                type = NavType.StringType
                                            }
                                        )
                                    ) {
                                        LocalPlaylistScreen(navController, scrollBehavior)
                                    }
                                    composable(
                                        route = "auto_playlist/{playlistId}",
                                        arguments = listOf(
                                            navArgument("playlistId") {
                                                type = NavType.StringType
                                            }
                                        )
                                    ) {
                                        AutoPlaylistScreen(navController, scrollBehavior)
                                    }
                                    composable("settings") {
                                        SettingsScreen(navController, scrollBehavior)
                                    }
                                    composable("settings/appearance") {
                                        AppearanceSettings(navController, scrollBehavior)
                                    }
                                    composable("settings/equalizer") {
                                        EqualizerScreen(navController, scrollBehavior)
                                    }
                                    composable("settings/lx_source") {
                                        LxSourceSettings(navController, scrollBehavior)
                                    }
                                    composable("settings/radio") {
                                        RadioSettingsScreen(navController, scrollBehavior)
                                    }
                                    composable("settings/extensions") {
                                        ExtensionsSettingsScreen(navController, scrollBehavior)
                                    }
                                    composable("settings/storage") {
                                        StorageSettings(navController, scrollBehavior)
                                    }
                                    composable("settings/backup") {
                                        BackupSettingsScreen(navController, scrollBehavior)
                                    }
                                    composable("settings/subsonic") {
                                        SubsonicServersSettingsScreen(
                                            navController = navController,
                                            scrollBehavior = scrollBehavior,
                                            serverStore = subsonicServerStore,
                                        )
                                    }
                                    composable("settings/local") {
                                        LocalFoldersSettings(navController, scrollBehavior)
                                    }
                                    composable("settings/local/folders") {
                                        LocalFoldersSettings(navController, scrollBehavior)
                                    }
                                    composable("settings/log") {
                                        LogSettingsScreen(navController, scrollBehavior)
                                    }
                                    composable("settings/about") {
                                        AboutScreen(navController, scrollBehavior, appUpdateViewModel)
                                    }
                                    composable("settings/about/attribution") {
                                        AttributionScreen(navController, scrollBehavior)
                                    }
                                    composable("settings/about/oss_licenses") {
                                        LibrariesScreen(navController, scrollBehavior)
                                    }
                                }
                            }

                            val navbar: @Composable() (() -> Unit) = @Composable {
                                val navigationBarHeight by animateDpAsState(
                                    targetValue = NavigationBarHeight,
                                    animationSpec = NavigationBarAnimationSpec,
                                    label = ""
                                )

                                NavigationBar(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .height(bottomInset + getNavPadding())
                                        .offset {
                                            if (navigationBarHeight == 0.dp) {
                                                IntOffset(
                                                    x = 0,
                                                    y = (bottomInset + NavigationBarHeight).roundToPx()
                                                )
                                            } else {
                                                val slideOffset =
                                                    (bottomInset + NavigationBarHeight) * playerBottomSheetState.progress.coerceIn(
                                                        0f,
                                                        1f
                                                    )
                                                val hideOffset =
                                                    (bottomInset + NavigationBarHeight) * (1 - navigationBarHeight / NavigationBarHeight)
                                                IntOffset(
                                                    x = 0,
                                                    y = (slideOffset + hideOffset).roundToPx()
                                                )
                                            }
                                        },
                                    containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(6.dp)
                                ) {
                                    navigationItems.fastForEach { screen ->
                                        // TODO: display selection when based on root page user entered
//                                        val isSelected = navBackStackEntry?.destination?.hierarchy?.any {
//                                            it.route?.substringBefore("?")?.substringBefore("/") == screen.route
//                                        } == true
                                        NavigationBarItem(
                                            selected = navBackStackEntry?.destination?.hierarchy?.any { it.route == screen.route } == true,
                                            icon = {
                                                Icon(
                                                    screen.icon,
                                                    contentDescription = null
                                                )
                                            },
                                            label = {
                                                if (!slimNav) {
                                                    Text(
                                                        text = stringResource(screen.titleId),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            },
                                            onClick = {
                                                if (playerBottomSheetState.isExpanded) {
                                                    playerBottomSheetState.collapseSoft()
                                                }

                                                if (navBackStackEntry?.destination?.hierarchy?.any { it.route == screen.route } == true) {
                                                    navBackStackEntry?.savedStateHandle?.set(
                                                        "scrollToTop",
                                                        true
                                                    )
                                                } else if (navigationItems.none { scr -> navBackStackEntry?.destination?.hierarchy?.any { it.route == scr.route } == true }) {
                                                    // this eye bleach allows you to navigate back when you tap on the navbar on a non-root page
                                                    // TODO: nav3 allows us to access back stack... maybe do indicators properly and remove this hack
                                                    navController.navigateUp()
                                                } else {
                                                    navController.navigate(screen.route) {
                                                        popUpTo(navController.graph.startDestinationId) {
                                                            saveState = true
                                                        }
                                                        launchSingleTop = true
                                                        restoreState = true
                                                    }
                                                }

                                                haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                                            }
                                        )
                                    }
                                }
                            }

                            @Composable
                            fun navRail(alignment: Alignment) {
                                val layoutDirection = LocalLayoutDirection.current
                                val navigationBarHeight by animateDpAsState(
                                    targetValue = NavigationBarHeight,
                                    animationSpec = NavigationBarAnimationSpec,
                                    label = ""
                                )
                                val leftInset = remember {
                                    derivedStateOf {
                                        playerAwareWindowInsets.getLeft(density, layoutDirection).dp
                                    }
                                }
                                NavigationRail(
                                    containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(6.dp),
                                    header = {
                                        Spacer(Modifier.height(8.dp))
                                        Image(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .padding(start = 8.dp),
                                            painter = painterResource(R.drawable.app_logo),
                                            contentDescription = null
                                        )
                                    },
                                    modifier = Modifier
                                        .align(alignment)
                                        .fillMaxHeight()
                                        .verticalScroll(rememberScrollState())
                                        .offset {
                                            if (navigationBarHeight == 0.dp) {
                                                IntOffset(
                                                    x = 0,
                                                    y = (bottomInset + NavigationBarHeight).roundToPx()
                                                )
                                            } else {
                                                val slideOffset =
                                                    (bottomInset + NavigationBarHeight + leftInset.value) *
                                                            playerBottomSheetState.progress.coerceIn(0f, 1f)
                                                val hideOffset =
                                                    (bottomInset + NavigationBarHeight) * (1 - navigationBarHeight / NavigationBarHeight)
                                                IntOffset(
                                                    x = -(slideOffset + hideOffset).roundToPx(),
                                                    y = 0
                                                )
                                            }
                                        },
                                ) {
                                    navigationItems.fastForEach { screen ->
                                        // TODO: display selection when based on root page user entered
//                                                val isSelected = navBackStackEntry?.destination?.hierarchy?.any {
//                                                    it.route?.substringBefore("?")?.substringBefore("/") == screen.route
//                                                } == true
                                        NavigationRailItem(
                                            selected = navBackStackEntry?.destination?.hierarchy?.any { it.route == screen.route } == true,
                                            icon = {
                                                Icon(
                                                    screen.icon,
                                                    contentDescription = null
                                                )
                                            },
                                            label = {
                                                if (!slimNav) {
                                                    Text(
                                                        text = stringResource(screen.titleId),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            },
                                            onClick = {
                                                if (playerBottomSheetState.isExpanded) {
                                                    playerBottomSheetState.collapseSoft()
                                                }
                                                if (navBackStackEntry?.destination?.hierarchy?.any { it.route == screen.route } == true) {
                                                    navBackStackEntry?.savedStateHandle?.set(
                                                        "scrollToTop",
                                                        true
                                                    )
                                                } else {
                                                    navController.navigate(screen.route) {
                                                        popUpTo(navController.graph.startDestinationId) {
                                                            saveState = true
                                                        }

                                                        launchSingleTop = true
                                                        restoreState = true
                                                    }
                                                }

                                                haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                                            }
                                        )
                                    }
                                }
                            }

                            val bottomSheetMenu: @Composable() (() -> Unit) = @Composable {
                                BottomSheetMenu(
                                    state = LocalMenuState.current,
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                )
                            }

                            SaltPushNavigationDrawer(
                                drawerState = drawerState,
                                gesturesEnabled = !isRadioDestination && !playerBottomSheetState.isExpanded && !menuState.isVisible,
                                drawerContent = {
                                    MainNavigationDrawer(
                                        currentRoute = navBackStackEntry?.destination?.route,
                                        currentServerId = navBackStackEntry?.arguments?.getString("serverId"),
                                        serverEntries = subsonicServerEntries,
                                        drawerState = drawerState,
                                        hasUnreadUpdate = appUpdateState.hasUnreadUpdate,
                                        onNavigate = { route ->
                                            if (playerBottomSheetState.isExpanded) {
                                                playerBottomSheetState.collapseSoft()
                                            }
                                            val isMusicServerRoute = route.startsWith("music_server/")
                                            val currentRouteIsMusicServer = navBackStackEntry?.destination?.route == "music_server/{serverId}"
                                            val isSameRoute = if (isMusicServerRoute) {
                                                currentRouteIsMusicServer &&
                                                    navBackStackEntry?.arguments?.getString("serverId") == route.removePrefix("music_server/")
                                            } else {
                                                navBackStackEntry?.destination?.route == route
                                            }
                                            if (isSameRoute) {
                                                navBackStackEntry?.savedStateHandle?.set("scrollToTop", true)
                                            } else {
                                                navController.navigate(route) {
                                                    val root = navController.graph.startDestinationId
                                                    if (runCatching { navController.getBackStackEntry(root) }.isSuccess) {
                                                        // 参数化服务器路由共用同一个 destination，不能恢复上一台服务器的保存状态。
                                                        popUpTo(root) { saveState = !currentRouteIsMusicServer }
                                                    } else {
                                                        popUpTo(Screens.Songs.route) { saveState = !currentRouteIsMusicServer }
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = !isMusicServerRoute
                                                }
                                            }
                                            haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                                            coroutineScope.launch { drawerState.close() }
                                        },
                                        onExitApp = {
                                            haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                                            coroutineScope.launch { drawerState.close() }
                                            showExitConfirmDialog = true
                                        },
                                    )
                                },
                            ) {
                                Box(Modifier.fillMaxSize()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .liquidGlassBackdrop(mainBackdrop, enabled = liquidGlassEnabled)
                                            .background(MaterialTheme.colorScheme.surface)
                                    ) {
                                        navHost()
                                    }
                                    MainNavigationTopBar(
                                        currentRoute = navBackStackEntry?.destination?.route,
                                        currentServerTitle = navBackStackEntry?.arguments?.getString("serverId")
                                            ?.let { id -> subsonicServers.firstOrNull { it.id == id }?.name },
                                        onOpenDrawer = {
                                            if (playerBottomSheetState.isExpanded) {
                                                playerBottomSheetState.collapseSoft()
                                            }
                                            coroutineScope.launch { drawerState.open() }
                                        },
                                        onSearch = {
                                            if (navBackStackEntry?.destination?.route == "history") {
                                                navBackStackEntry?.savedStateHandle?.set(HISTORY_SEARCH_REQUESTED, true)
                                            } else {
                                                navController.navigate(if (navBackStackEntry?.destination?.route == Screens.Kugou.route) "kugou/search" else "search") {
                                                    launchSingleTop = true
                                                }
                                            }
                                        },
                                        scrollBehavior = scrollBehavior,
                                    )

                                    if (!isRadioDestination) {
                                        BottomSheetPlayer(state = playerBottomSheetState, navController = navController)
                                    }
                                    bottomSheetMenu()

                                    SnackbarHost(
                                        hostState = snackbarHostState,
                                        modifier = Modifier
                                            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
                                            .align(Alignment.BottomCenter),
                                    )
                                }
                            }

                            AppUpdatePrompt(
                                state = appUpdateState,
                                viewModel = appUpdateViewModel,
                                canShow = isActivityResumed && hasActivityWindowFocus && startupScanComplete &&
                                    (navBackStackEntry?.destination?.route == startupRoute ||
                                        navBackStackEntry?.destination?.route == Screens.Songs.route) &&
                                    playerBottomSheetState.isCollapsed &&
                                    drawerState.currentValue == DrawerValue.Closed &&
                                    drawerState.targetValue == DrawerValue.Closed &&
                                    !showExitConfirmDialog &&
                                    !menuState.isVisible && snackbarHostState.currentSnackbarData == null,
                                onViewUpdate = {
                                    navController.navigate("settings/about") { launchSingleTop = true }
                                },
                            )

                            if (showExitConfirmDialog) {
                                AlertDialog(
                                    modifier = Modifier.standardDialogModifier(),
                                    properties = StandardDialogProperties,
                                    onDismissRequest = { showExitConfirmDialog = false },
                                    title = { Text(stringResource(R.string.exit_app_confirm_title)) },
                                    text = { Text(stringResource(R.string.exit_app_confirm_message)) },
                                    confirmButton = {
                                        TextButton(
                                            onClick = {
                                                showExitConfirmDialog = false
                                                exitAppCompletely()
                                            },
                                            colors = ButtonDefaults.textButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error,
                                            ),
                                        ) {
                                            Text(stringResource(R.string.exit_app_confirm_action))
                                        }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { showExitConfirmDialog = false }) {
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    },
                                )
                            }

                            val playbackErrorDialogInfo by playerConnection?.playbackErrorDialogInfo?.collectAsState()
                                ?: remember { mutableStateOf(null) }

                            playbackErrorDialogInfo?.let { info ->
                                PlaybackErrorDialog(
                                    info = info,
                                    onDismiss = {
                                        playerConnection?.dismissPlaybackErrorDialog()
                                    },
                                    onDismissForToday = {
                                        playerConnection?.dismissPlaybackErrorDialogForToday()
                                    },
                                )
                            }

                            if (BuildConfig.DEBUG) {
                                val debugColour = Color.Red
                                Column(
                                    modifier = Modifier.padding(start = 50.dp, top = 100.dp)
                                ) {
                                    Text(
                                        text = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) | ${BuildConfig.FLAVOR}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = debugColour
                                    )
                                    Text(
                                        text = "${BuildConfig.APPLICATION_ID} | ${BuildConfig.BUILD_TYPE}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = debugColour
                                    )
                                    Text(
                                        text = "${Build.BRAND} ${Build.DEVICE} (${Build.MODEL})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = debugColour
                                    )
                                    Text(
                                        text = "${Build.VERSION.SDK_INT} (${Build.ID})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = debugColour
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    /**
     * 彻底关闭应用：先取消进行中的下载、释放电台与音乐前台服务并落盘队列进度，
     * 再从最近任务移除 Activity 并终止进程，确保车机等无法划掉卡片的设备上可真正冷启动。
     */
    private fun exitAppCompletely() {
        if (isExitingApp) return
        isExitingApp = true
        AppLogManager.i(MAIN_TAG, "用户主动触发彻底退出应用")

        // 1. 取消进行中的单曲下载，触发暂存文件清理（不删除已下载音频）
        runCatching { downloadUtil.downloadMgr.cancelAll() }

        // 2. 停止电台播放、释放 MediaSession 与 WakeLock，并结束 START_STICKY 前台服务
        runCatching { RadioPlayerManager.release() }
        runCatching { stopService(Intent(this, RadioPlaybackService::class.java)) }

        // 3. 优雅关闭音乐服务：先保存播放队列和断点，再停播、解绑内部控制器、移除通知并 stopSelf
        val musicService = playerConnection?.service
        runCatching { musicService?.shutdownForAppExit() }
        lifecycle.removeObserver(controllerViewModel)
        runCatching { controllerViewModel.releaseForExit() }
        playerConnection = null
        runCatching { stopService(Intent(this, MusicService::class.java)) }

        // 4. 兜底清理残留的播放通知
        runCatching {
            val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(MusicService.NOTIFICATION_ID)
            nm?.cancel(RadioPlaybackService.NOTIFICATION_ID)
        }

        // 5. 关闭页面并从最近任务列表移除，短暂延迟等待服务 onDestroy 完成，再彻底结束进程
        finishAndRemoveTask()
        Handler(Looper.getMainLooper()).postDelayed({
            Process.killProcess(Process.myPid())
            exitProcess(0)
        }, 250L)
    }

    private fun setSystemBarAppearance(isDark: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView.rootView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }

        // sdk24 support
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            window.navigationBarColor = (if (isDark) Color.Transparent else Color.Black.copy(alpha = 0.2f)).toArgb()
        }
    }

    companion object {
        const val ACTION_SEARCH = "com.dd3boh.outertune.action.SEARCH"
        const val ACTION_SONGS = "com.dd3boh.outertune.action.SONGS"
        const val ACTION_ALBUMS = "com.dd3boh.outertune.action.ALBUMS"
        const val ACTION_PLAYLISTS = "com.dd3boh.outertune.action.PLAYLISTS"
    }
}

val LocalDatabase = staticCompositionLocalOf<MusicDatabase> { error("No database provided") }
val LocalMenuState = staticCompositionLocalOf<MenuState> { error("No menu state provided") }
val LocalPlayerConnection = staticCompositionLocalOf<PlayerConnection?> { error("No PlayerConnection provided") }
val LocalPlayerAwareWindowInsets = compositionLocalOf<WindowInsets> { error("No player WindowInsets provided") }
val LocalDownloadUtil = staticCompositionLocalOf<DownloadUtil> { error("No DownloadUtil provided") }
val LocalNetworkConnected = staticCompositionLocalOf<Boolean> { error("No Network Status provided") }
val LocalSnackbarHostState = staticCompositionLocalOf<SnackbarHostState> { error("No SnackbarHostState provided") }

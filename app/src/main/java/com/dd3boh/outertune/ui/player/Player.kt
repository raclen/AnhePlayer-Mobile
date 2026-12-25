/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.player

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEachIndexed
import androidx.media3.common.C
import androidx.media3.common.Player.REPEAT_MODE_ALL
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.REPEAT_MODE_ONE
import androidx.media3.common.Player.STATE_ENDED
import androidx.media3.common.Player.STATE_READY
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.DEFAULT_CUSTOM_BACKGROUND_OPACITY
import com.dd3boh.outertune.constants.DEFAULT_PLAYER_BACKGROUND
import com.dd3boh.outertune.constants.DarkMode
import com.dd3boh.outertune.constants.DarkModeKey
import com.dd3boh.outertune.constants.ImmersivePlayerKey
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.ListItemHeight
import com.dd3boh.outertune.constants.LockQueueKey
import com.dd3boh.outertune.constants.LyricClickable
import com.dd3boh.outertune.constants.LyricFontSizeKey
import com.dd3boh.outertune.constants.LyricLineSpacingKey
import com.dd3boh.outertune.constants.LyricsPosition
import com.dd3boh.outertune.constants.LyricsTextPositionKey
import com.dd3boh.outertune.constants.PlayerBackgroundStyle
import com.dd3boh.outertune.constants.PlayerBackgroundStyleKey
import com.dd3boh.outertune.constants.PlayerCustomBackgroundOpacityKey
import com.dd3boh.outertune.constants.PlayerCustomBackgroundPathKey
import com.dd3boh.outertune.constants.PlayerHorizontalPadding
import com.dd3boh.outertune.constants.QueuePeekHeight
import com.dd3boh.outertune.constants.SeekIncrement
import com.dd3boh.outertune.constants.SeekIncrementKey
import com.dd3boh.outertune.constants.ShowLyricsKey
import com.dd3boh.outertune.constants.SwipeToSkipKey
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.extensions.isPowerSaver
import com.dd3boh.outertune.extensions.move
import com.dd3boh.outertune.extensions.metadata
import com.dd3boh.outertune.extensions.supportsWideScreen
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.extensions.toggleRepeatMode
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.artistDisplayText
import com.dd3boh.outertune.playback.PlayerConnection
import com.dd3boh.outertune.playback.QueueBoard
import com.dd3boh.outertune.ui.component.BottomSheet
import com.dd3boh.outertune.ui.component.BottomSheetState
import com.dd3boh.outertune.ui.component.CoverImage
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.LyricsDisplay
import com.dd3boh.outertune.ui.component.LyricsSourceBadge
import com.dd3boh.outertune.ui.component.LyricsStyle
import com.dd3boh.outertune.ui.component.LyricsView
import com.dd3boh.outertune.ui.component.PlayerSliderTrack
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.button.ResizableIconButton
import com.dd3boh.outertune.ui.component.dismissedAnchor
import com.dd3boh.outertune.ui.component.items.MediaMetadataListItem
import com.dd3boh.outertune.ui.component.rememberBottomSheetState
import com.dd3boh.outertune.ui.component.rememberPlayerPosition
import com.dd3boh.outertune.ui.component.showLyricsMenu
import com.dd3boh.outertune.ui.component.toLyricsDisplay
import com.dd3boh.outertune.ui.dialog.QueueHistoryDialog
import com.dd3boh.outertune.ui.menu.PlayerMenu
import androidx.compose.ui.graphics.luminance
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.LocalLiquidGlassEnabled
import com.dd3boh.outertune.ui.theme.extractGradientColors
import com.dd3boh.outertune.ui.theme.rememberCoverVisualPalette
import com.dd3boh.outertune.ui.utils.DEFAULT_LYRIC_FONT_SIZE
import com.dd3boh.outertune.ui.utils.DEFAULT_LYRIC_LINE_SPACING
import com.dd3boh.outertune.ui.utils.MAX_LYRIC_FONT_SIZE
import com.dd3boh.outertune.ui.utils.MAX_LYRIC_LINE_SPACING
import com.dd3boh.outertune.ui.utils.MIN_LYRIC_FONT_SIZE
import com.dd3boh.outertune.ui.utils.MIN_LYRIC_LINE_SPACING
import com.dd3boh.outertune.ui.utils.SnapLayoutInfoProvider
import com.dd3boh.outertune.ui.utils.albumBrowseRoute
import com.dd3boh.outertune.ui.utils.artistBrowseRoute
import com.dd3boh.outertune.ui.utils.fadingEdge
import com.dd3boh.outertune.ui.utils.featheredVerticalEdges
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.LocalArtworkVersions
import com.dd3boh.outertune.utils.QueueOpenEntry
import com.dd3boh.outertune.utils.coilCoroutine
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.max
import kotlin.math.roundToInt

@SuppressLint("UnusedBoxWithConstraintsScope")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BottomSheetPlayer(
    state: BottomSheetState,
    navController: NavController,
    modifier: Modifier = Modifier,
) {
    val TAG = "BottomSheetPlayer"
    Log.v(TAG, "PLR-1")

    val context = LocalContext.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val queueBoard by playerConnection.service.queueBoard.collectAsState()

    val playerBackground by rememberEnumPreference(
        key = PlayerBackgroundStyleKey,
        defaultValue = DEFAULT_PLAYER_BACKGROUND
    )

    val darkTheme by rememberEnumPreference(DarkModeKey, defaultValue = DarkMode.AUTO)
    val isSystemInDarkTheme = isSystemInDarkTheme()
    val useDarkTheme = remember(darkTheme, isSystemInDarkTheme) {
        if (darkTheme == DarkMode.AUTO) isSystemInDarkTheme else darkTheme == DarkMode.ON
    }

    val showLyrics by rememberPreference(ShowLyricsKey, defaultValue = false)

    val qbInit by playerConnection.service.qbInit.collectAsState()

    val useLandscapeLayout = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            context.supportsWideScreen()

    LaunchedEffect(qbInit, queueBoard.masterQueues.toList()) {
        Log.d(TAG, "Queues changed. qbInit = $qbInit")
        if (qbInit && !queueBoard.masterQueues.isEmpty() && state.isDismissed) {
            Log.d(TAG, "Triggering sheet collapseSoft")
            state.collapseSoft()
        } else if ((!qbInit || queueBoard.masterQueues.isEmpty()) && !state.isDismissed) {
            Log.d(TAG, "Triggering sheet dismiss")
            state.dismiss()
        }
    }


    BottomSheet(
        state = state,
        modifier = modifier,
        background = {
            PlayerBackground(
                playerConnection = playerConnection,
                playerBackground = playerBackground,
                showLyrics = showLyrics,
                useDarkTheme = useDarkTheme,
                immersive = true,
            )
        },
        collapsedBackgroundColor = if (LocalLiquidGlassEnabled.current) {
            Color.Transparent
        } else {
            MaterialTheme.colorScheme.surfaceColorAtElevation(6.dp)
        },
        onDismiss = {
            playerConnection.softKillPlayer()
        },
        collapsedContent = {
            MiniPlayer()
        }
    ) {
        Log.v(TAG, "PLR-3.0")

        if (useLandscapeLayout) {
            LandscapePlayer(state, navController, queueBoard)
        } else {
            PortraitPlayer(state, navController, queueBoard)
        }
    }
}

@Composable
internal fun ObservePlayerExpansion(state: BottomSheetState) {
    val expanded = state.isExpanded
    LaunchedEffect(expanded) {
        if (expanded) AppLogManager.crashTrail.playerExpanded()
    }
}

private const val LANDSCAPE_TAB_LYRICS = 0
private const val LANDSCAPE_TAB_QUEUE = 1

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LandscapePlayer(
    playerSheetState: BottomSheetState,
    navController: NavController,
    queueBoard: QueueBoard,
    enableQueueSheet: Boolean = true,
) {
    val currentView = LocalView.current
    val haptic = LocalHapticFeedback.current
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current ?: return
    ObservePlayerExpansion(playerSheetState)

    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
    val currentSong by playerConnection.currentSong.collectAsState(initial = null)
    val error by playerConnection.error.collectAsState()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val playbackState by playerConnection.playbackState.collectAsState()
    val repeatMode by playerConnection.repeatMode.collectAsState()
    val shuffleModeEnabled by playerConnection.shuffleModeEnabled.collectAsState()
    val canSkipPrevious by playerConnection.canSkipPrevious.collectAsState()
    val canSkipNext by playerConnection.canSkipNext.collectAsState()
    val currentWindowIndex by playerConnection.currentWindowIndex.collectAsState()
    val queueWindows by playerConnection.queueWindows.collectAsState()
    val playerLyrics by playerConnection.currentLyrics.collectAsState()
    val lyricsDisplay = remember(playerLyrics) { playerLyrics.toLyricsDisplay() }

    val darkTheme by rememberEnumPreference(DarkModeKey, defaultValue = DarkMode.AUTO)
    val isSystemInDarkTheme = isSystemInDarkTheme()
    val useDarkTheme = remember(darkTheme, isSystemInDarkTheme) {
        if (darkTheme == DarkMode.AUTO) isSystemInDarkTheme else darkTheme == DarkMode.ON
    }
    val playerBackground by rememberEnumPreference(
        key = PlayerBackgroundStyleKey,
        defaultValue = DEFAULT_PLAYER_BACKGROUND
    )
    val useImmersiveBackground = playerBackground != PlayerBackgroundStyle.FOLLOW_THEME
    val onDarkSurface = useDarkTheme || useImmersiveBackground
    val onBackgroundColor = if (useImmersiveBackground) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    val seekIncrement by rememberEnumPreference(key = SeekIncrementKey, defaultValue = SeekIncrement.OFF)
    val swipeToSkip by rememberPreference(SwipeToSkipKey, defaultValue = false)
    var showLyrics by rememberPreference(ShowLyricsKey, defaultValue = false)
    var rightTab by rememberSaveable { mutableIntStateOf(LANDSCAPE_TAB_LYRICS) }
    // 车机/横屏全屏歌词：覆盖整个播放页，只保留歌词与基本播控
    var fullscreenLyrics by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(showLyrics) {
        if (showLyrics) rightTab = LANDSCAPE_TAB_LYRICS
    }

    DisposableEffect(rightTab, playerSheetState.isExpanded, fullscreenLyrics) {
        currentView.keepScreenOn =
            playerSheetState.isExpanded && (rightTab == LANDSCAPE_TAB_LYRICS || fullscreenLyrics)
        onDispose {
            currentView.keepScreenOn = false
        }
    }

    val playerPosition = rememberPlayerPosition(playerConnection)
    var sliderPosition by remember { mutableStateOf<Long?>(null) }
    var duration by rememberSaveable(playbackState, mediaMetadata) {
        mutableLongStateOf(playerConnection.player.duration)
    }
    LaunchedEffect(playbackState, mediaMetadata) {
        if (playbackState == STATE_READY) {
            while (isActive) {
                duration = playerConnection.player.duration
                delay(500)
            }
        }
    }

    val dismissedBound = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    val queueSheetState = rememberBottomSheetState(
        dismissedBound = dismissedBound,
        expandedBound = playerSheetState.expandedBound,
        collapsedBound = dismissedBound,
        initialAnchor = dismissedAnchor,
    )

    val vPadding = max(
        WindowInsets.safeDrawing.getTop(LocalDensity.current),
        WindowInsets.safeDrawing.getBottom(LocalDensity.current)
    )
    val vPaddingDp = with(LocalDensity.current) { vPadding.toDp() }
    val verticalInsets = WindowInsets(left = 0.dp, top = vPaddingDp, right = 0.dp, bottom = vPaddingDp)

    if (fullscreenLyrics) {
        FullscreenLyricsPlayer(
            playerConnection = playerConnection,
            display = lyricsDisplay,
            lyricsSource = playerLyrics?.source,
            mediaMetadata = mediaMetadata,
            isPlaying = isPlaying,
            onSeek = { target ->
                playerConnection.player.seekTo(target)
                playerPosition.longValue = target
            },
            onBackgroundColor = onBackgroundColor,
            onClose = { fullscreenLyrics = false },
        )
    } else Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).add(verticalInsets)
            )
            .padding(horizontal = 24.dp, vertical = 14.dp)
            .fillMaxSize()
    ) {
        // 左栏：居中大封面 + 歌曲信息 + 加粗进度条 + 车机高对比播控
        BoxWithConstraints(
            modifier = Modifier
                .weight(0.43f)
                .fillMaxHeight()
                .nestedScroll(playerSheetState.preUpPostDownNestedScrollConnection)
        ) {
            val paneMaxWidth = maxWidth
            val paneMaxHeight = maxHeight
            val isCompactHeight = paneMaxHeight < 440.dp
            val contentWidth = minOf(paneMaxWidth, 420.dp)
            val playPauseRoundness by animateDpAsState(
                targetValue = if (isPlaying) 22.dp else 34.dp,
                animationSpec = tween(durationMillis = 120, easing = LinearEasing),
                label = "landscapePlayPauseRoundness"
            )
            val coverShape = RoundedCornerShape(20.dp)
            val coverBorderColor = if (onDarkSurface) {
                Color.White.copy(alpha = 0.14f)
            } else {
                AppStyle.surfaces.hairlineColor
            }

            val coverCard: @Composable (Modifier) -> Unit = { coverModifier ->
                val previousMediaMetadata = if (swipeToSkip && playerConnection.player.hasPreviousMediaItem()) {
                    playerConnection.player.getMediaItemAt(playerConnection.player.previousMediaItemIndex).metadata
                } else null
                val nextMediaMetadata = if (swipeToSkip && playerConnection.player.hasNextMediaItem()) {
                    playerConnection.player.getMediaItemAt(playerConnection.player.nextMediaItemIndex).metadata
                } else null
                val mediaItems = listOfNotNull(previousMediaMetadata, mediaMetadata, nextMediaMetadata)
                val currentMediaIndex = when {
                    mediaMetadata == null -> -1
                    previousMediaMetadata == null -> 0
                    else -> 1
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = coverModifier
                        .shadow(
                            elevation = 16.dp,
                            shape = coverShape,
                            ambientColor = Color.Black.copy(alpha = 0.35f),
                            spotColor = Color.Black.copy(alpha = 0.45f),
                        )
                        .clip(coverShape)
                        .background(onBackgroundColor.copy(alpha = 0.08f))
                        .border(1.dp, coverBorderColor, coverShape)
                ) {
                    val playbackError = error
                    if (playbackError != null) {
                        ThumbnailPlaybackError(
                            error = playbackError,
                            retry = playerConnection.player::prepare
                        )
                    } else if (!swipeToSkip || mediaItems.size <= 1) {
                        CoverImage(
                            model = mediaMetadata?.getThumbnailModel(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClickLabel = stringResource(R.string.tablet_player_switch_pane),
                                ) {
                                    rightTab = if (rightTab == LANDSCAPE_TAB_LYRICS) {
                                        LANDSCAPE_TAB_QUEUE
                                    } else {
                                        LANDSCAPE_TAB_LYRICS
                                    }
                                    haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                                }
                        )
                    } else {
                        val thumbnailLazyGridState = rememberLazyGridState()
                        val currentItem by remember { derivedStateOf { thumbnailLazyGridState.firstVisibleItemIndex } }
                        val itemScrollOffset by remember { derivedStateOf { thumbnailLazyGridState.firstVisibleItemScrollOffset } }

                        LaunchedEffect(itemScrollOffset) {
                            if (!thumbnailLazyGridState.isScrollInProgress || itemScrollOffset != 0) return@LaunchedEffect
                            if (currentItem > currentMediaIndex) {
                                playerConnection.player.seekToNext()
                            } else if (currentItem < currentMediaIndex) {
                                playerConnection.player.seekToPreviousMediaItem()
                            }
                        }

                        LaunchedEffect(mediaMetadata, currentWindowIndex, currentMediaIndex, canSkipPrevious, canSkipNext) {
                            val index = maxOf(0, currentMediaIndex)
                            if (playerSheetState.isExpanded) {
                                thumbnailLazyGridState.animateScrollToItem(index)
                            } else {
                                thumbnailLazyGridState.scrollToItem(index)
                            }
                        }

                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val itemWidth = this.maxWidth
                            val snapLayout = remember(thumbnailLazyGridState) {
                                SnapLayoutInfoProvider(
                                    lazyGridState = thumbnailLazyGridState,
                                    positionInLayout = { layoutSize, itemSize ->
                                        layoutSize / 2f - itemSize / 2f
                                    }
                                )
                            }
                            LazyHorizontalGrid(
                                state = thumbnailLazyGridState,
                                rows = GridCells.Fixed(1),
                                flingBehavior = rememberSnapFlingBehavior(snapLayout),
                                userScrollEnabled = playerSheetState.isExpanded,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(mediaItems) { item ->
                                    CoverImage(
                                        model = item.getThumbnailModel(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .width(itemWidth)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val titleArtistColumn: @Composable (Modifier) -> Unit = { colModifier ->
                Column(modifier = colModifier) {
                    Text(
                        text = mediaMetadata?.title.orEmpty(),
                        style = if (isCompactHeight) {
                            MaterialTheme.typography.titleMedium
                        } else {
                            MaterialTheme.typography.titleLarge.copy(fontSize = 23.sp, lineHeight = 29.sp)
                        },
                        color = onBackgroundColor,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .basicMarquee(iterations = 1, initialDelayMillis = 3000)
                            .clickable(enabled = mediaMetadata?.albumBrowseRoute() != null) {
                                mediaMetadata?.albumBrowseRoute()?.let(navController::navigate)
                                playerSheetState.collapseSoft()
                            }
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(modifier = Modifier.basicMarquee(iterations = 1, initialDelayMillis = 5000)) {
                        mediaMetadata?.artists?.fastForEachIndexed { index, artist ->
                            Text(
                                text = artist.name,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
                                color = onBackgroundColor.copy(alpha = 0.72f),
                                maxLines = 1,
                                modifier = Modifier.clickable(enabled = mediaMetadata?.artistBrowseRoute(artist) != null) {
                                    mediaMetadata?.artistBrowseRoute(artist)?.let(navController::navigate)
                                    playerSheetState.collapseSoft()
                                }
                            )
                            if (index != mediaMetadata?.artists?.lastIndex) {
                                Text(
                                    text = ", ",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
                                    color = onBackgroundColor.copy(alpha = 0.72f),
                                )
                            }
                        }
                    }
                }
            }

            val shuffleDescription = stringResource(
                if (shuffleModeEnabled) R.string.action_shuffle_on else R.string.action_shuffle_off
            )
            val previousDescription = stringResource(R.string.player_previous)
            val playPauseDescription = when {
                playbackState == STATE_ENDED -> stringResource(R.string.player_replay)
                isPlaying -> stringResource(R.string.player_pause)
                else -> stringResource(R.string.play)
            }
            val nextDescription = stringResource(R.string.player_next)
            val repeatDescription = stringResource(
                when (repeatMode) {
                    REPEAT_MODE_OFF -> R.string.repeat_mode_off
                    REPEAT_MODE_ALL -> R.string.repeat_mode_all
                    REPEAT_MODE_ONE -> R.string.repeat_mode_one
                    else -> R.string.repeat_mode_off
                }
            )

            val openPlayerMenu: () -> Unit = {
                menuState.show(playerMenu = true) {
                    PlayerMenu(
                        mediaMetadata = mediaMetadata,
                        navController = navController,
                        playerBottomSheetState = playerSheetState,
                        onDismiss = menuState::dismiss
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = if (isCompactHeight) Arrangement.SpaceEvenly else Arrangement.Center,
                modifier = Modifier
                    .fillMaxHeight()
                    .width(contentWidth)
                    .align(Alignment.Center)
                    .padding(horizontal = 4.dp)
            ) {
                if (isCompactHeight) {
                    val coverSize = (paneMaxHeight * 0.36f).coerceIn(72.dp, 120.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        coverCard(Modifier.size(coverSize))
                        titleArtistColumn(Modifier.weight(1f))
                        LandscapeActionButtons(
                            liked = currentSong?.song?.liked == true,
                            onToggleLike = playerConnection::toggleLike,
                            onMoreClick = openPlayerMenu,
                            onBackgroundColor = onBackgroundColor,
                            onDarkSurface = onDarkSurface,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                } else {
                    val coverSize = minOf(contentWidth * 0.72f, paneMaxHeight * 0.48f).coerceIn(148.dp, 300.dp)
                    coverCard(Modifier.size(coverSize))
                    Spacer(Modifier.height(22.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        titleArtistColumn(Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        LandscapeActionButtons(
                            liked = currentSong?.song?.liked == true,
                            onToggleLike = playerConnection::toggleLike,
                            onMoreClick = openPlayerMenu,
                            onBackgroundColor = onBackgroundColor,
                            onDarkSurface = onDarkSurface,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }

                // 车机加粗进度条与等宽时间
                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = (sliderPosition ?: playerPosition.longValue).toFloat(),
                        valueRange = 0f..(if (duration == C.TIME_UNSET || duration <= 0L) 0f else duration.toFloat()),
                        onValueChange = { sliderPosition = it.toLong() },
                        onValueChangeFinished = {
                            sliderPosition?.let {
                                playerConnection.player.seekTo(it)
                                playerPosition.longValue = it
                            }
                            sliderPosition = null
                            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        },
                        thumb = { Spacer(modifier = Modifier.size(0.dp)) },
                        track = { sliderState ->
                            PlayerSliderTrack(
                                sliderState = sliderState,
                                colors = SliderDefaults.colors(
                                    activeTrackColor = onBackgroundColor,
                                    inactiveTrackColor = onBackgroundColor.copy(alpha = 0.20f),
                                ),
                                trackHeight = 4.5.dp,
                                showThumb = true,
                                thumbRadius = if (sliderPosition != null) 7.5.dp else 5.5.dp,
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                    ) {
                        val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                        Text(
                            text = makeTimeString(sliderPosition ?: playerPosition.longValue),
                            style = timeStyle,
                            color = onBackgroundColor.copy(alpha = 0.75f),
                        )
                        Text(
                            text = if (duration != C.TIME_UNSET && duration > 0L) makeTimeString(duration) else "",
                            style = timeStyle,
                            color = onBackgroundColor.copy(alpha = 0.75f),
                        )
                    }
                }

                Spacer(Modifier.height(if (isCompactHeight) 8.dp else 14.dp))

                // 主播控按钮行（高对比主播放键 + 大热区）
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ResizableIconButton(
                        icon = if (shuffleModeEnabled) R.drawable.shuffle_on else R.drawable.shuffle_off,
                        modifier = Modifier
                            .size(40.dp)
                            .padding(7.dp)
                            .semantics { contentDescription = shuffleDescription },
                        color = onBackgroundColor.copy(alpha = if (shuffleModeEnabled) 1f else 0.78f),
                        enabled = playerConnection.player.currentMediaItem != null,
                        onClick = {
                            playerConnection.triggerShuffle()
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                    )
                    ResizableIconButton(
                        icon = Icons.Rounded.SkipPrevious,
                        enabled = canSkipPrevious,
                        modifier = Modifier
                            .size(44.dp)
                            .padding(6.dp)
                            .semantics { contentDescription = previousDescription },
                        color = onBackgroundColor,
                        onClick = {
                            if (playerConnection.player.currentMediaItem == null) {
                                queueBoard.setCurrQueue()
                            }
                            playerConnection.player.seekToPrevious()
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                    )
                    if (seekIncrement != SeekIncrement.OFF) {
                        ResizableIconButton(
                            icon = Icons.Rounded.FastRewind,
                            modifier = Modifier
                                .size(38.dp)
                                .padding(4.dp),
                            color = onBackgroundColor,
                            enabled = playerConnection.player.currentMediaItem != null,
                            onClick = {
                                playerConnection.player.seekTo(
                                    (playerConnection.player.currentPosition - seekIncrement.millisec).coerceAtLeast(0L)
                                )
                            }
                        )
                    }
                    val playContainerColor = if (onDarkSurface) {
                        Color.White.copy(alpha = 0.94f)
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                    val playContentColor = if (onDarkSurface) {
                        Color(0xFF14161A)
                    } else {
                        MaterialTheme.colorScheme.onPrimary
                    }
                    Box(
                        modifier = Modifier
                            .size(if (isCompactHeight) 54.dp else 66.dp)
                            .shadow(
                                elevation = 10.dp,
                                shape = RoundedCornerShape(playPauseRoundness),
                                ambientColor = Color.Black.copy(alpha = 0.30f),
                                spotColor = Color.Black.copy(alpha = 0.35f),
                            )
                            .clip(RoundedCornerShape(playPauseRoundness))
                            .background(playContainerColor)
                            .clickable(onClickLabel = playPauseDescription) {
                                if (playerConnection.player.currentMediaItem == null) {
                                    queueBoard.setCurrQueue()
                                    playerConnection.player.togglePlayPause()
                                } else if (playbackState == STATE_ENDED) {
                                    playerConnection.player.seekTo(0, 0)
                                    playerConnection.player.playWhenReady = true
                                } else {
                                    playerConnection.player.togglePlayPause()
                                }
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                            }
                    ) {
                        Image(
                            imageVector = when {
                                playbackState == STATE_ENDED -> Icons.Rounded.Replay
                                isPlaying -> Icons.Rounded.Pause
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = playPauseDescription,
                            colorFilter = ColorFilter.tint(playContentColor),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(if (isCompactHeight) 28.dp else 34.dp)
                        )
                    }
                    if (seekIncrement != SeekIncrement.OFF) {
                        ResizableIconButton(
                            icon = Icons.Rounded.FastForward,
                            modifier = Modifier
                                .size(38.dp)
                                .padding(4.dp),
                            color = onBackgroundColor,
                            enabled = playerConnection.player.currentMediaItem != null,
                            onClick = {
                                playerConnection.player.seekTo(playerConnection.player.currentPosition + seekIncrement.millisec)
                            }
                        )
                    }
                    ResizableIconButton(
                        icon = Icons.Rounded.SkipNext,
                        enabled = canSkipNext,
                        modifier = Modifier
                            .size(44.dp)
                            .padding(6.dp)
                            .semantics { contentDescription = nextDescription },
                        color = onBackgroundColor,
                        onClick = {
                            playerConnection.player.seekToNext()
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                    )
                    ResizableIconButton(
                        icon = when (repeatMode) {
                            REPEAT_MODE_OFF -> R.drawable.repeat_off
                            REPEAT_MODE_ALL -> R.drawable.repeat_on
                            REPEAT_MODE_ONE -> R.drawable.repeat_one
                            else -> R.drawable.repeat_off
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .padding(7.dp)
                            .semantics { contentDescription = repeatDescription },
                        color = onBackgroundColor.copy(alpha = if (repeatMode == REPEAT_MODE_OFF) 0.78f else 1f),
                        enabled = playerConnection.player.currentMediaItem != null,
                        onClick = {
                            playerConnection.player.toggleRepeatMode()
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                    )
                }
            }
        }

        // 右栏：毛玻璃歌词 / 播放队列卡片（顶部独立切换栏，正文零遮挡）
        LandscapeRightPane(
            playerConnection = playerConnection,
            queueBoard = queueBoard,
            queueSheetState = queueSheetState,
            rightTab = rightTab,
            onSelectTab = { tab ->
                rightTab = tab
                showLyrics = (tab == LANDSCAPE_TAB_LYRICS)
            },
            lyricsDisplay = lyricsDisplay,
            lyricsSource = playerLyrics?.source,
            mediaMetadata = mediaMetadata,
            isPlaying = isPlaying,
            currentWindowIndex = currentWindowIndex,
            queueWindows = queueWindows,
            positionProvider = { sliderPosition ?: playerPosition.longValue },
            onSeek = { target ->
                playerConnection.player.seekTo(target)
                playerPosition.longValue = target
            },
            onBackgroundColor = onBackgroundColor,
            useDarkTheme = onDarkSurface,
            onEnterFullscreen = { fullscreenLyrics = true },
            modifier = Modifier
                .weight(0.57f)
                .fillMaxHeight()
        )
    }

    if (enableQueueSheet) {
        QueueSheet(
            state = queueSheetState,
            playerBottomSheetState = playerSheetState,
            onTerminate = {
                playerSheetState.dismiss()
                queueBoard.detachedHead = false
            },
            navController = navController
        )
    }
}

@Composable
private fun LandscapeRightPane(
    playerConnection: PlayerConnection,
    queueBoard: QueueBoard,
    queueSheetState: BottomSheetState,
    rightTab: Int,
    onSelectTab: (Int) -> Unit,
    lyricsDisplay: LyricsDisplay,
    lyricsSource: com.dd3boh.outertune.lyrics.LyricsSource?,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    currentWindowIndex: Int,
    queueWindows: List<androidx.media3.common.Timeline.Window>,
    positionProvider: () -> Long,
    onSeek: (Long) -> Unit,
    onBackgroundColor: Color,
    useDarkTheme: Boolean,
    onEnterFullscreen: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val menuState = LocalMenuState.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val shuffleModeEnabled by playerConnection.shuffleModeEnabled.collectAsState()
    val repeatMode by playerConnection.repeatMode.collectAsState()

    val lyricsFontSize by rememberPreference(LyricFontSizeKey, DEFAULT_LYRIC_FONT_SIZE)
    val clampedFontSize = lyricsFontSize.coerceIn(MIN_LYRIC_FONT_SIZE, MAX_LYRIC_FONT_SIZE)
    val lyricsLineSpacing by rememberPreference(LyricLineSpacingKey, DEFAULT_LYRIC_LINE_SPACING)
    val clampedLineSpacing = lyricsLineSpacing.coerceIn(MIN_LYRIC_LINE_SPACING, MAX_LYRIC_LINE_SPACING)
    val lyricsClickable by rememberPreference(LyricClickable, true)

    val lyricsStyle = remember(onBackgroundColor, clampedFontSize, clampedLineSpacing) {
        LyricsStyle(
            activeColor = onBackgroundColor,
            inactiveColor = onBackgroundColor.copy(alpha = 0.44f),
            fontSize = clampedFontSize.sp,
            lineHeight = (clampedFontSize * 1.32f).sp,
            fontWeight = FontWeight.Bold,
            translationScale = 0.74f,
            textAlign = TextAlign.Left,
            startPadding = 28.dp,
            endPadding = 28.dp,
            lineSpacing = clampedLineSpacing.dp,
        )
    }

    val queueListState = rememberLazyListState()
    val queueWindowRows = remember { QueueWindowRows() }
    val queueSnapshotRows = remember { QueueSnapshotRows() }
    val fallbackQueue = if (queueWindows.isEmpty()) queueBoard.getCurrentQueue() else null
    val queueCount = if (queueWindows.isNotEmpty()) queueWindows.size else fallbackQueue?.getSize() ?: 0
    val activeIndex = if (queueWindows.isNotEmpty()) currentWindowIndex else fallbackQueue?.getQueuePosShuffled() ?: -1

    val currentQueueId = queueBoard.getCurrentQueue()?.id
    val currentQueuePosition by rememberUpdatedState(activeIndex to queueCount)
    // 打开队列页或切换队列时定位；普通编辑和切歌不打断当前浏览位置。
    LaunchedEffect(rightTab, currentQueueId) {
        if (rightTab == LANDSCAPE_TAB_QUEUE) {
            val index = snapshotFlow {
                val (target, count) = currentQueuePosition
                target.takeIf { it in 0 until count }
            }.filterNotNull().first()
            queueListState.scrollToItem(index)
        }
    }

    // 浅色主题开启沉浸背景时前景色为纯白，面板底色需随前景亮度自适应，避免白字落浅底。
    val onDarkSurface = useDarkTheme || onBackgroundColor.luminance() > 0.5f
    val dockContainerColor = if (onDarkSurface) {
        Color.Black.copy(alpha = 0.34f)
    } else {
        AppStyle.surfaces.cardBackground.copy(alpha = 0.92f)
    }
    val dockBorder = BorderStroke(
        Dp.Hairline,
        if (onDarkSurface) onBackgroundColor.copy(alpha = 0.16f) else AppStyle.surfaces.hairlineColor,
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = if (onDarkSurface) {
            Color.Black.copy(alpha = 0.28f)
        } else {
            AppStyle.surfaces.cardBackground.copy(alpha = 0.78f)
        },
        border = BorderStroke(
            Dp.Hairline,
            if (onDarkSurface) onBackgroundColor.copy(alpha = 0.16f) else AppStyle.surfaces.hairlineColor,
        ),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = modifier
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val showInlineSourceBadge = maxWidth >= 400.dp
            val topFade = (maxHeight * 0.08f).coerceIn(20.dp, 36.dp)
            val bottomFade = (maxHeight * 0.10f).coerceIn(24.dp, 44.dp)

            // 顶部独立控制栏 + 下方无遮挡内容区，确保歌词永不被按钮遮挡
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = dockContainerColor,
                        border = dockBorder,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(3.dp)
                        ) {
                            LandscapePaneChip(
                                selected = rightTab == LANDSCAPE_TAB_LYRICS,
                                label = stringResource(R.string.lyrics_settings_title),
                                onBackgroundColor = onBackgroundColor,
                                onClick = { onSelectTab(LANDSCAPE_TAB_LYRICS) },
                            )
                            val queueLabel = if (queueCount > 0 && activeIndex >= 0) {
                                "${stringResource(R.string.queue)} ${activeIndex + 1}/$queueCount"
                            } else {
                                stringResource(R.string.queue)
                            }
                            LandscapePaneChip(
                                selected = rightTab == LANDSCAPE_TAB_QUEUE,
                                label = queueLabel,
                                onBackgroundColor = onBackgroundColor,
                                onClick = { onSelectTab(LANDSCAPE_TAB_QUEUE) },
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (rightTab == LANDSCAPE_TAB_LYRICS) {
                            val metadata = mediaMetadata
                            if (showInlineSourceBadge && metadata != null && lyricsDisplay != LyricsDisplay.Loading) {
                                Surface(
                                    shape = CircleShape,
                                    color = dockContainerColor,
                                    border = dockBorder,
                                ) {
                                    LyricsSourceBadge(
                                        source = lyricsSource,
                                        color = onBackgroundColor.copy(alpha = 0.80f),
                                        onClick = { menuState.showLyricsMenu(playerConnection, metadata) },
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = onEnterFullscreen,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fullscreen,
                                    contentDescription = stringResource(R.string.lyrics_fullscreen_enter),
                                    tint = onBackgroundColor.copy(alpha = 0.88f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            mediaMetadata?.let { currentMeta ->
                                IconButton(
                                    onClick = { menuState.showLyricsMenu(playerConnection, currentMeta) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = stringResource(R.string.more_options),
                                        tint = onBackgroundColor.copy(alpha = 0.88f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        } else {
                            if (activeIndex in 0 until queueCount) {
                                IconButton(
                                    onClick = {
                                        coroutineScope.launch {
                                            queueListState.animateScrollToItem(activeIndex)
                                        }
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MyLocation,
                                        contentDescription = stringResource(R.string.player_locate_current_track),
                                        tint = onBackgroundColor.copy(alpha = 0.88f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    queueSheetState.openPlaybackQueue(QueueOpenEntry.LANDSCAPE, playerConnection)
                                    haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInFull,
                                    contentDescription = stringResource(R.string.player_expand_queue),
                                    tint = onBackgroundColor.copy(alpha = 0.88f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (rightTab == LANDSCAPE_TAB_LYRICS) {
                        LyricsView(
                            display = lyricsDisplay,
                            positionProvider = positionProvider,
                            onSeek = {
                                onSeek(it)
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            },
                            style = lyricsStyle,
                            clickable = lyricsClickable,
                            modifier = Modifier
                                .fillMaxSize()
                                .fadingEdge(top = topFade, bottom = bottomFade)
                        )
                    } else {
                var showClearConfirm by remember { mutableStateOf(false) }
                var showQueueHistory by remember { mutableStateOf(false) }
                var lockQueue by rememberPreference(LockQueueKey, defaultValue = false)
                val queueItems = remember { mutableStateListOf<QueueSongRow>() }
                var dragInfo by remember { mutableStateOf<Pair<Int, Int>?>(null) }
                var dragOriginalRows by remember { mutableStateOf<List<QueueSongRow>?>(null) }
                LaunchedEffect(queueWindows, fallbackQueue?.id, queueBoard.removalRevision) {
                    queueItems.clear()
                    if (queueWindows.isNotEmpty()) {
                        queueItems.addAll(queueWindowRows.update(queueWindows))
                    } else {
                        fallbackQueue?.let { queue ->
                            queueItems.addAll(queueSnapshotRows.update(queue.id, queue.getCurrentQueueShuffled()))
                        }
                    }
                }
                val reorderableState = rememberReorderableLazyListState(
                    lazyListState = queueListState,
                    scrollThresholdPadding = WindowInsets.systemBars.add(
                        WindowInsets(top = ListItemHeight, bottom = ListItemHeight)
                    ).asPaddingValues(),
                ) { from, to ->
                    val fromIndex = queueItems.indexOfFirst { it.key == from.key }
                    val toIndex = queueItems.indexOfFirst { it.key == to.key }
                    if (fromIndex !in queueItems.indices || toIndex !in queueItems.indices) {
                        return@rememberReorderableLazyListState
                    }
                    if (dragInfo == null) dragOriginalRows = queueItems.toList()
                    val initialIndex = dragInfo?.first ?: fromIndex
                    dragInfo = initialIndex to toIndex
                    queueItems.move(fromIndex, toIndex)
                }
                LaunchedEffect(reorderableState.isAnyItemDragging) {
                    if (!reorderableState.isAnyItemDragging) {
                        dragInfo?.let { (from, to) ->
                            val originalRows = dragOriginalRows
                            dragInfo = null
                            dragOriginalRows = null
                            if (from != to) {
                                if (queueBoard.moveSong(from, to)) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else if (originalRows != null) {
                                    queueItems.clear()
                                    queueItems.addAll(originalRows)
                                }
                            }
                        }
                    }
                }
                val queuePlayMode = PlayMode.from(shuffleModeEnabled, repeatMode)
                val activeQueueKey = if (dragInfo != null) {
                    dragOriginalRows?.getOrNull(activeIndex)?.key
                } else if (fallbackQueue != null) {
                    queueItems.getOrNull(activeIndex)?.key
                } else {
                    queueItems.firstOrNull { it.windowIndex == activeIndex }?.key
                } ?: queueItems.getOrNull(activeIndex)?.key
                val activeQueueDisplayIndex = activeQueueKey?.let { key -> queueItems.indexOfFirst { it.key == key } }
                    ?.takeIf { it in queueItems.indices } ?: activeIndex

                if (showClearConfirm) {
                    com.dd3boh.outertune.ui.dialog.DefaultDialog(
                        onDismiss = { showClearConfirm = false },
                        title = { Text(stringResource(R.string.queue_clear_confirm_title)) },
                        buttons = {
                            TextButton(onClick = { showClearConfirm = false }) {
                                Text(stringResource(android.R.string.cancel))
                            }
                            TextButton(
                                onClick = {
                                    showClearConfirm = false
                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                    queueBoard.getAllQueues().forEach { queueBoard.deleteQueue(it) }
                                    playerConnection.player.clearMediaItems()
                                }
                            ) {
                                Text(
                                    text = stringResource(R.string.queue_clear),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.queue_clear_confirm_message),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (showQueueHistory) QueueHistoryDialog(onDismiss = { showQueueHistory = false })

                Column(modifier = Modifier.fillMaxSize()) {
                    QueueHeaderBar(
                        activeIndex = activeQueueDisplayIndex,
                        totalCount = queueItems.size,
                        queueTitle = queueBoard.getCurrentQueue()?.title.orEmpty(),
                        playMode = queuePlayMode,
                        contentColor = onBackgroundColor,
                        onLocateActive = {
                            if (activeQueueDisplayIndex in queueItems.indices) {
                                coroutineScope.launch {
                                    queueListState.animateScrollToItem(activeQueueDisplayIndex)
                                }
                            }
                        },
                        onClearClick = { showClearConfirm = true },
                        onHistoryClick = { showQueueHistory = true },
                        onPlayModeClick = {
                            queuePlayMode.next().applyTo(playerConnection)
                            haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                        },
                        isQueueLocked = lockQueue,
                        onQueueLockClick = { lockQueue = !lockQueue },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )

                    if (queueItems.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.queues_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = onBackgroundColor.copy(alpha = 0.65f)
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            LazyColumn(
                                state = queueListState,
                                contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .fadingEdge(top = 8.dp, bottom = 18.dp)
                            ) {
                                itemsIndexed(
                                    items = queueItems,
                                    key = { _, row -> row.key }
                                ) { _, row ->
                                    val isCurrent = row.key == activeQueueKey
                                    val canReorder = !lockQueue && if (fallbackQueue != null) {
                                        queueItems.size == fallbackQueue.getSize()
                                    } else {
                                        queueItems.size == queueWindows.size
                                    }
                                    ReorderableItem(
                                        state = reorderableState,
                                        key = row.key,
                                        enabled = canReorder,
                                    ) {
                                        QueueTrackRow(
                                            song = row.song,
                                            isActive = isCurrent,
                                            darkSurface = useDarkTheme,
                                            contentColor = onBackgroundColor,
                                            onClick = {
                                                val queueIndex = if (queueWindows.isNotEmpty()) {
                                                    row.windowIndex
                                                } else {
                                                    queueItems.indexOfFirst { it.key == row.key }
                                                }
                                                if (queueIndex !in queueItems.indices) return@QueueTrackRow
                                                if (queueWindows.isNotEmpty()) {
                                                    if (isCurrent) {
                                                        playerConnection.player.togglePlayPause()
                                                    } else {
                                                        playerConnection.player.seekToDefaultPosition(queueIndex)
                                                        playerConnection.player.play()
                                                    }
                                                } else if (fallbackQueue != null) {
                                                    queueBoard.setCurrQueue(fallbackQueue, true)
                                                    playerConnection.player.seekToDefaultPosition(queueIndex)
                                                    playerConnection.player.prepare()
                                                    playerConnection.player.playWhenReady = true
                                                }
                                            },
                                            onRemove = {
                                                val queueIndex = if (queueWindows.isNotEmpty()) {
                                                    row.windowIndex
                                                } else {
                                                    queueItems.indexOfFirst { it.key == row.key }
                                                }
                                                if (queueIndex !in queueItems.indices) return@QueueTrackRow
                                                if (queueWindows.isNotEmpty()) {
                                                    if (queueBoard.removeCurrentQueueSong(queueIndex)) {
                                                        playerConnection.player.removeMediaItem(queueIndex)
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                } else if (fallbackQueue != null) {
                                                    if (queueBoard.removeSong(fallbackQueue, queueIndex)) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                }
                                            },
                                            dragHandleModifier = if (canReorder) Modifier.draggableHandle() else null,
                                        )
                                    }
                                }
                            }
                            LazyColumnScrollbar(state = queueListState)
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
 * 车机/横屏全屏歌词：歌词铺满整块播放页，顶部只留歌曲信息与退出按钮，
 * 底部保留进度条和上一首 / 播放暂停 / 下一首，方便驾驶时单手操作。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullscreenLyricsPlayer(
    playerConnection: PlayerConnection,
    display: LyricsDisplay,
    lyricsSource: com.dd3boh.outertune.lyrics.LyricsSource?,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    onBackgroundColor: Color,
    onClose: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val menuState = LocalMenuState.current
    val playerPosition = rememberPlayerPosition(playerConnection)
    val playbackState by playerConnection.playbackState.collectAsState()
    val canSkipPrevious by playerConnection.canSkipPrevious.collectAsState()
    val canSkipNext by playerConnection.canSkipNext.collectAsState()
    val repeatMode by playerConnection.repeatMode.collectAsState()

    val lyricsTextPosition by rememberEnumPreference(LyricsTextPositionKey, LyricsPosition.CENTER)
    var lyricsFontSize by rememberPreference(LyricFontSizeKey, DEFAULT_LYRIC_FONT_SIZE)
    val clampedFontSize = lyricsFontSize.coerceIn(MIN_LYRIC_FONT_SIZE, MAX_LYRIC_FONT_SIZE)
    val lyricsLineSpacing by rememberPreference(LyricLineSpacingKey, DEFAULT_LYRIC_LINE_SPACING)
    val clampedLineSpacing = lyricsLineSpacing.coerceIn(MIN_LYRIC_LINE_SPACING, MAX_LYRIC_LINE_SPACING)
    val lyricsClickable by rememberPreference(LyricClickable, true)

    var sliderPosition by remember { mutableStateOf<Long?>(null) }
    var duration by rememberSaveable(playbackState, mediaMetadata) {
        mutableLongStateOf(playerConnection.player.duration)
    }
    LaunchedEffect(playbackState, mediaMetadata) {
        if (playbackState == STATE_READY) {
            while (isActive) {
                duration = playerConnection.player.duration
                delay(500)
            }
        }
    }

    BackHandler(onBack = onClose)

    // semantics/clickable 的 label 是普通 lambda，stringResource 需要先在可组合作用域取值
    val previousDescription = stringResource(R.string.player_previous)
    val nextDescription = stringResource(R.string.player_next)
    val playPauseDescription = stringResource(if (isPlaying) R.string.player_pause else R.string.play)
    val repeatDescription = stringResource(
        when (repeatMode) {
            REPEAT_MODE_OFF -> R.string.repeat_mode_off
            REPEAT_MODE_ALL -> R.string.repeat_mode_all
            REPEAT_MODE_ONE -> R.string.repeat_mode_one
            else -> R.string.repeat_mode_off
        }
    )

    val lyricsStyle = remember(onBackgroundColor, clampedFontSize, clampedLineSpacing, lyricsTextPosition) {
        LyricsStyle(
            activeColor = onBackgroundColor,
            inactiveColor = onBackgroundColor.copy(alpha = 0.5f),
            fontSize = clampedFontSize.sp,
            lineHeight = (clampedFontSize * 1.25f).sp,
            fontWeight = FontWeight.Bold,
            translationScale = 0.72f,
            textAlign = when (lyricsTextPosition) {
                LyricsPosition.LEFT -> TextAlign.Left
                LyricsPosition.CENTER -> TextAlign.Center
                LyricsPosition.RIGHT -> TextAlign.Right
            },
            startPadding = 56.dp,
            endPadding = 56.dp,
            lineSpacing = clampedLineSpacing.dp,
        )
    }

    val vPadding = max(
        WindowInsets.safeDrawing.getTop(LocalDensity.current),
        WindowInsets.safeDrawing.getBottom(LocalDensity.current)
    )
    val vPaddingDp = with(LocalDensity.current) { vPadding.toDp() }
    val verticalInsets = WindowInsets(left = 0.dp, top = vPaddingDp, right = 0.dp, bottom = vPaddingDp)
    val dockColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.42f)
    val dockBorder = BorderStroke(0.5.dp, onBackgroundColor.copy(alpha = 0.14f))

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).add(verticalInsets)
            )
            .padding(horizontal = 24.dp, vertical = 8.dp)
    ) {
        val compactHeight = maxHeight < 420.dp
        val fadeHeight = (maxHeight * 0.1f).coerceIn(20.dp, 64.dp)

        LyricsView(
            display = display,
            positionProvider = { sliderPosition ?: playerPosition.longValue },
            onSeek = {
                onSeek(it)
                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            },
            style = lyricsStyle,
            clickable = lyricsClickable,
            modifier = Modifier
                .fillMaxSize()
                .fadingEdge(top = fadeHeight, bottom = fadeHeight)
        )

        // 顶部：歌曲信息 + 歌词来源 + 退出全屏
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = mediaMetadata?.title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = onBackgroundColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.basicMarquee(iterations = 1, initialDelayMillis = 3000),
                )
                Text(
                    text = mediaMetadata?.artistDisplayText().orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = onBackgroundColor.copy(alpha = 0.66f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (mediaMetadata != null && display != LyricsDisplay.Loading) {
                Surface(
                    shape = CircleShape,
                    color = dockColor,
                    border = dockBorder,
                ) {
                    LyricsSourceBadge(
                        source = lyricsSource,
                        color = onBackgroundColor.copy(alpha = 0.75f),
                        onClick = { menuState.showLyricsMenu(playerConnection, mediaMetadata) },
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = dockColor,
                border = dockBorder,
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.lyrics_fullscreen_exit),
                        tint = onBackgroundColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // 底部：进度条 + 播控胶囊，平时半透明悬浮在歌词下方
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compactHeight) 0.dp else 2.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Slider(
                value = (sliderPosition ?: playerPosition.longValue).toFloat(),
                valueRange = 0f..(if (duration == C.TIME_UNSET || duration <= 0L) 0f else duration.toFloat()),
                onValueChange = { sliderPosition = it.toLong() },
                onValueChangeFinished = {
                    sliderPosition?.let {
                        playerConnection.player.seekTo(it)
                        playerPosition.longValue = it
                    }
                    sliderPosition = null
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                },
                thumb = { Spacer(modifier = Modifier.size(0.dp)) },
                track = { sliderState ->
                    PlayerSliderTrack(
                        sliderState = sliderState,
                        colors = SliderDefaults.colors(
                            activeTrackColor = onBackgroundColor,
                            inactiveTrackColor = onBackgroundColor.copy(alpha = 0.22f),
                        ),
                        trackHeight = 2.5.dp,
                        showThumb = true,
                        thumbRadius = if (sliderPosition != null) 5.5.dp else 4.dp,
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            ) {
                val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                Text(
                    text = makeTimeString(sliderPosition ?: playerPosition.longValue),
                    style = timeStyle,
                    color = onBackgroundColor.copy(alpha = 0.72f),
                )
                Text(
                    text = if (duration != C.TIME_UNSET && duration > 0L) makeTimeString(duration) else "",
                    style = timeStyle,
                    color = onBackgroundColor.copy(alpha = 0.72f),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactHeight) 16.dp else 24.dp, Alignment.CenterHorizontally),
                modifier = Modifier.padding(top = 2.dp)
            ) {
                ResizableIconButton(
                    icon = Icons.Rounded.SkipPrevious,
                    enabled = canSkipPrevious,
                    modifier = Modifier
                        .size(34.dp)
                        .semantics { contentDescription = previousDescription },
                    color = onBackgroundColor,
                    onClick = {
                        playerConnection.player.seekToPrevious()
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    }
                )
                Box(
                    modifier = Modifier
                        .size(if (compactHeight) 48.dp else 56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClickLabel = playPauseDescription) {
                            if (playbackState == STATE_ENDED) {
                                playerConnection.player.seekTo(0, 0)
                                playerConnection.player.playWhenReady = true
                            } else {
                                playerConnection.player.togglePlayPause()
                            }
                            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        }
                ) {
                    Image(
                        imageVector = when {
                            playbackState == STATE_ENDED -> Icons.Rounded.Replay
                            isPlaying -> Icons.Rounded.Pause
                            else -> Icons.Rounded.PlayArrow
                        },
                        contentDescription = playPauseDescription,
                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimary),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(if (compactHeight) 26.dp else 30.dp)
                    )
                }
                ResizableIconButton(
                    icon = Icons.Rounded.SkipNext,
                    enabled = canSkipNext,
                    modifier = Modifier
                        .size(34.dp)
                        .semantics { contentDescription = nextDescription },
                    color = onBackgroundColor,
                    onClick = {
                        playerConnection.player.seekToNext()
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    }
                )
                ResizableIconButton(
                    icon = when (repeatMode) {
                        REPEAT_MODE_OFF -> R.drawable.repeat_off
                        REPEAT_MODE_ALL -> R.drawable.repeat_on
                        REPEAT_MODE_ONE -> R.drawable.repeat_one
                        else -> R.drawable.repeat_off
                    },
                    enabled = playerConnection.player.currentMediaItem != null,
                    modifier = Modifier
                        .size(30.dp)
                        .semantics { contentDescription = repeatDescription },
                    color = onBackgroundColor,
                    onClick = {
                        playerConnection.player.toggleRepeatMode()
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    }
                )
            }
        }
    }
}

@Composable
private fun LandscapePaneChip(
    selected: Boolean,
    label: String,
    onBackgroundColor: Color,
    onClick: () -> Unit,
) {
    val onDarkSurface = onBackgroundColor.luminance() > 0.5f
    val containerColor = when {
        !selected -> Color.Transparent
        onDarkSurface -> Color.White.copy(alpha = 0.92f)
        else -> AppStyle.surfaces.activeRowBackground
    }
    val contentColor = when {
        !selected -> onBackgroundColor.copy(alpha = 0.74f)
        onDarkSurface -> Color(0xFF14161A)
        else -> MaterialTheme.colorScheme.primary
    }
    val border = when {
        !selected -> null
        onDarkSurface -> null
        else -> BorderStroke(Dp.Hairline, AppStyle.surfaces.activeRowBorder)
    }
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = border,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun LandscapeActionButtons(
    liked: Boolean,
    onToggleLike: () -> Unit,
    onMoreClick: () -> Unit,
    onBackgroundColor: Color,
    onDarkSurface: Boolean,
) {
    val containerColor = if (onDarkSurface) {
        Color.White.copy(alpha = 0.12f)
    } else {
        AppStyle.surfaces.cardBackground.copy(alpha = 0.88f)
    }
    val border = BorderStroke(
        Dp.Hairline,
        if (onDarkSurface) Color.White.copy(alpha = 0.18f) else AppStyle.surfaces.hairlineColor,
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            onClick = onToggleLike,
            shape = CircleShape,
            color = containerColor,
            border = border,
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    painter = painterResource(if (liked) R.drawable.favorite else R.drawable.favorite_border),
                    contentDescription = stringResource(R.string.action_like),
                    tint = if (liked) Color(0xFFFF5A6E) else onBackgroundColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Surface(
            onClick = onMoreClick,
            shape = CircleShape,
            color = containerColor,
            border = border,
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.more_options),
                    tint = onBackgroundColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}


@Composable
fun ActionButtons(
    playerSheetState: BottomSheetState,
    navController: NavController,
) {
    val TAG = "ActionButtons()"
    Log.v(TAG, "PLR-AB-1")

    val playerConnection = LocalPlayerConnection.current ?: return
    val menuState = LocalMenuState.current


    val currentSong by playerConnection.currentSong.collectAsState(initial = null)
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()

    Spacer(modifier = Modifier.width(10.dp))

    Box(
        modifier = Modifier
            .offset(y = 5.dp)
            .size(36.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.primary)
    ) {
        ResizableIconButton(
            icon = if (currentSong?.song?.liked == true) R.drawable.favorite else R.drawable.favorite_border,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.Center)
                .size(24.dp),
            onClick = playerConnection::toggleLike
        )
    }

    Spacer(modifier = Modifier.width(7.dp))

    Box(
        modifier = Modifier
            .offset(y = 5.dp)
            .size(36.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.primary)
    ) {
        ResizableIconButton(
            icon = Icons.Rounded.MoreVert,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .size(24.dp)
                .align(Alignment.Center),
            onClick = {
                menuState.show(playerMenu = true) {
                    PlayerMenu(
                        mediaMetadata = mediaMetadata,
                        navController = navController,
                        playerBottomSheetState = playerSheetState,
                        onDismiss = menuState::dismiss
                    )
                }
            }
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlsContent(
    playerSheetState: BottomSheetState,
    queueSheetState: BottomSheetState,
    navController: NavController,
    queueBoard: QueueBoard,
    showQueueHint: Boolean = false,
) {
    val TAG = "ControlsContent()"
    Log.v(TAG, "PLR-CC-1")

    val haptic = LocalHapticFeedback.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()


    val isPlaying by playerConnection.isPlaying.collectAsState()
    val repeatMode by playerConnection.repeatMode.collectAsState()
    val canSkipPrevious by playerConnection.canSkipPrevious.collectAsState()
    val canSkipNext by playerConnection.canSkipNext.collectAsState()

    val playPauseRoundness by animateDpAsState(
        targetValue = if (isPlaying) 24.dp else 36.dp,
        animationSpec = tween(durationMillis = 100, easing = LinearEasing),
        label = "playPauseRoundness"
    )


    val seekIncrement by rememberEnumPreference(
        key = SeekIncrementKey,
        defaultValue = SeekIncrement.OFF
    )

    val showLyrics by rememberPreference(ShowLyricsKey, defaultValue = false)

    val darkTheme by rememberEnumPreference(DarkModeKey, defaultValue = DarkMode.AUTO)
    val isSystemInDarkTheme = isSystemInDarkTheme()
    val useDarkTheme = remember(darkTheme, isSystemInDarkTheme) {
        if (darkTheme == DarkMode.AUTO) isSystemInDarkTheme else darkTheme == DarkMode.ON
    }

    val playerBackground by rememberEnumPreference(
        key = PlayerBackgroundStyleKey,
        defaultValue = DEFAULT_PLAYER_BACKGROUND
    )


    val onBackgroundColor = when (playerBackground) {
        PlayerBackgroundStyle.FOLLOW_THEME -> MaterialTheme.colorScheme.secondary
        else ->
            if (useDarkTheme)
                MaterialTheme.colorScheme.onSurface
            else {
                val c = MaterialTheme.colorScheme.secondary
                c.copy(alpha = 1f, red = c.red - 0.2f, green = c.green - 0.2f, blue = c.blue - 0.2f)
            }
    }


    val playbackState by playerConnection.playbackState.collectAsState()
    var duration by rememberSaveable(playbackState) {
        mutableLongStateOf(playerConnection.player.duration)
    }

    var position by remember(playbackState) {
        mutableLongStateOf(playerConnection.player.currentPosition)
    }

    LaunchedEffect(playbackState) {
        if (playbackState == STATE_READY) {
            while (isActive) {
                delay(500)
                position = playerConnection.player.currentPosition
                duration = playerConnection.player.duration
            }
        }
    }


    var sliderPosition by remember {
        mutableStateOf<Long?>(null)
    }

    BoxWithConstraints() {
        val maxW = maxWidth
        val compactWidth = maxW < 400.dp
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // action buttons for landscape (above title)
            if (compactWidth) {
                Row(
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = PlayerHorizontalPadding, end = PlayerHorizontalPadding, bottom = 16.dp)
                ) {
                    ActionButtons(playerSheetState, navController)
                }
            }

            Row(
                horizontalArrangement = Arrangement.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PlayerHorizontalPadding)
            ) {
                Row {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mediaMetadata?.title ?: "",
                            style = MaterialTheme.typography.titleLarge,
                            color = onBackgroundColor,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .basicMarquee(
                                    iterations = 1,
                                    initialDelayMillis = 3000
                                )
                                .clickable(enabled = mediaMetadata?.albumBrowseRoute() != null) {
                                    mediaMetadata?.albumBrowseRoute()?.let(navController::navigate)
                                    playerSheetState.collapseSoft()
                                }
                        )

                        Row {
                            mediaMetadata?.artists?.fastForEachIndexed { index, artist ->
                                Text(
                                    text = artist.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = onBackgroundColor,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .basicMarquee(
                                            iterations = 1,
                                            initialDelayMillis = 5000
                                        )
                                        .clickable(enabled = mediaMetadata?.artistBrowseRoute(artist) != null) {
                                            mediaMetadata?.artistBrowseRoute(artist)?.let(navController::navigate)
                                            playerSheetState.collapseSoft()
                                        }
                                )

                                if (index != mediaMetadata?.artists?.lastIndex) {
                                    Text(
                                        text = ", ",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = onBackgroundColor
                                    )
                                }
                            } ?: Text(
                                text = "",
                                style = MaterialTheme.typography.titleMedium,
                                color = onBackgroundColor,
                                maxLines = 1,
                            )
                        }
                    }

                    // action buttons for portrait (inline with title)
                    if (!compactWidth) {
                        ActionButtons(playerSheetState, navController)
                    }
                }
            }

            Slider(
                value = (sliderPosition ?: position).toFloat(),
                valueRange = 0f..(if (duration == C.TIME_UNSET) 0f else duration.toFloat()),
                onValueChange = {
                    sliderPosition = it.toLong()
                    // slider too granular for this haptic to feel right
//                    haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                },
                onValueChangeFinished = {
                    sliderPosition?.let {
                        playerConnection.player.seekTo(it)
                        position = it
                    }
                    sliderPosition = null
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                },
                thumb = { Spacer(modifier = Modifier.size(0.dp)) },
                track = { sliderState ->
                    PlayerSliderTrack(
                        sliderState = sliderState,
                        colors = SliderDefaults.colors()
                    )
                },
                modifier = Modifier.padding(horizontal = PlayerHorizontalPadding)
            )

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PlayerHorizontalPadding + 4.dp)
            ) {
                Text(
                    text = makeTimeString(sliderPosition ?: position),
                    style = MaterialTheme.typography.labelMedium,
                    color = onBackgroundColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = if (duration != C.TIME_UNSET) makeTimeString(duration) else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = onBackgroundColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PlayerHorizontalPadding)
            ) {
                val shuffleModeEnabled by playerConnection.shuffleModeEnabled.collectAsState()

                Box(modifier = Modifier.weight(1f)) {
                    ResizableIconButton(
                        icon = if (shuffleModeEnabled) R.drawable.shuffle_on else R.drawable.shuffle_off,
                        modifier = Modifier
                            .size(32.dp)
                            .padding(4.dp)
                            .align(Alignment.Center),
                        color = onBackgroundColor,
                        enabled = playerConnection.player.currentMediaItem != null,
                        onClick = {
                            playerConnection.triggerShuffle()
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    ResizableIconButton(
                        icon = Icons.Rounded.SkipPrevious,
                        enabled = canSkipPrevious,
                        modifier = Modifier
                            .size(32.dp)
                            .align(Alignment.Center),
                        color = onBackgroundColor,
                        onClick = {
                            if (playerConnection.player.currentMediaItem == null) {
                                queueBoard.setCurrQueue()
                            }
                            playerConnection.player.seekToPrevious()
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                    )
                }

                if (seekIncrement != SeekIncrement.OFF) {
                    Box(modifier = Modifier.weight(1f)) {
                        ResizableIconButton(
                            icon = Icons.Rounded.FastRewind,
                            modifier = Modifier
                                .size(32.dp)
                                .align(Alignment.Center),
                            color = onBackgroundColor,
                            enabled = playerConnection.player.currentMediaItem != null,
                            onClick = {
                                playerConnection.player.seekTo(playerConnection.player.currentPosition - seekIncrement.millisec)
                            }
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .size(if (maxW >= 320.dp) if (showLyrics) 56.dp else 72.dp else 42.dp)
                        .animateContentSize()
                        .clip(RoundedCornerShape(playPauseRoundness))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable {
                            if (playerConnection.player.currentMediaItem == null) {
                                queueBoard.setCurrQueue()
                                playerConnection.player.togglePlayPause()
                            } else if (playbackState == STATE_ENDED) {
                                playerConnection.player.seekTo(0, 0)
                                playerConnection.player.playWhenReady = true
                            } else {
                                playerConnection.player.togglePlayPause()
                            }
                            // play/pause is slightly harder haptic
                            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        }
                ) {
                    Image(
                        imageVector = if (playbackState == STATE_ENDED) Icons.Rounded.Replay else if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimary),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(36.dp)
                    )
                }

                Spacer(Modifier.width(8.dp))

                if (seekIncrement != SeekIncrement.OFF) {
                    Box(modifier = Modifier.weight(1f)) {
                        ResizableIconButton(
                            icon = Icons.Rounded.FastForward,
                            modifier = Modifier
                                .size(32.dp)
                                .align(Alignment.Center),
                            color = onBackgroundColor,
                            enabled = playerConnection.player.currentMediaItem != null,
                            onClick = {
                                //ExoPlayer seek increment can only be set in builder
                                //playerConnection.player.seekForward()
                                playerConnection.player.seekTo(playerConnection.player.currentPosition + seekIncrement.millisec)
                            }
                        )
                    }
                }



                Box(modifier = Modifier.weight(1f)) {
                    ResizableIconButton(
                        icon = Icons.Rounded.SkipNext,
                        enabled = canSkipNext,
                        modifier = Modifier
                            .size(32.dp)
                            .align(Alignment.Center),
                        color = onBackgroundColor,
                        onClick = {
                            playerConnection.player.seekToNext()
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    ResizableIconButton(
                        icon = when (repeatMode) {
                            REPEAT_MODE_OFF -> R.drawable.repeat_off
                            REPEAT_MODE_ALL -> R.drawable.repeat_on
                            REPEAT_MODE_ONE -> R.drawable.repeat_one
                            else -> throw IllegalStateException()
                        },
                        modifier = Modifier
                            .size(32.dp)
                            .padding(4.dp)
                            .align(Alignment.Center),
                        color = onBackgroundColor,
                        enabled = playerConnection.player.currentMediaItem != null,
                        onClick = {
                            playerConnection.player.toggleRepeatMode()
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                    )
                }
            }

            // queue hint for landscape
            if (showQueueHint) {
                Spacer(Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .height(QueuePeekHeight)
                        .fillMaxWidth()
                        .clickable(
                            onClick = {
                                queueSheetState.openPlaybackQueue(QueueOpenEntry.LANDSCAPE, playerConnection)
                                haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                            }
                        )
                ) {
                    IconButton(onClick = {
                        queueSheetState.openPlaybackQueue(QueueOpenEntry.LANDSCAPE, playerConnection)
                        haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.ExpandLess,
                            tint = MaterialTheme.colorScheme.onSurface,
                            contentDescription = null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PlayerBackground(
    playerConnection: PlayerConnection,
    playerBackground: PlayerBackgroundStyle,
    showLyrics: Boolean,
    useDarkTheme: Boolean,
    immersive: Boolean = false,
) {
    val TAG = "PlayerBackground"
    Log.v(TAG, "PLR_BG-1")

    val context = LocalContext.current
    val immersivePlayer by rememberPreference(ImmersivePlayerKey, defaultValue = true)
    val customBackgroundPath by rememberPreference(PlayerCustomBackgroundPathKey, defaultValue = "")
    val customBackgroundOpacity by rememberPreference(
        PlayerCustomBackgroundOpacityKey,
        defaultValue = DEFAULT_CUSTOM_BACKGROUND_OPACITY,
    )
    val customBackground = remember(customBackgroundPath, playerBackground) {
        if (playerBackground == PlayerBackgroundStyle.CUSTOM_IMAGE && customBackgroundPath.isNotBlank()) {
            // 只持久化文件名，系统备份恢复后仍能定位到应用私有目录
            File(context.filesDir, customBackgroundPath).takeIf { it.isFile }
        } else {
            null
        }
    }
    // 竖屏非跟随主题时使用深色背景（白色文字）；开启「沉浸式播放」时进一步启用封面边缘视觉采样
    val immersiveDark = immersive && playerBackground != PlayerBackgroundStyle.FOLLOW_THEME
    // 自定义背景是静态图片，不再采样封面、叠模糊或做逐帧动画
    val useVisualSampling = immersiveDark && immersivePlayer &&
            playerBackground != PlayerBackgroundStyle.CUSTOM_IMAGE
    // 系统低于 Android 12 时 blur 无效，回退为渐变
    val useBlur = playerBackground == PlayerBackgroundStyle.BLUR &&
            (!immersiveDark || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
    val useLegacyGradient = !useVisualSampling && playerBackground != PlayerBackgroundStyle.CUSTOM_IMAGE && (
            playerBackground == PlayerBackgroundStyle.GRADIENT ||
                    (immersiveDark && playerBackground == PlayerBackgroundStyle.BLUR && !useBlur)
            )

    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
    val visualPalette by rememberCoverVisualPalette(mediaMetadata = mediaMetadata, enabled = useVisualSampling)
    val sampledTop by animateColorAsState(
        targetValue = visualPalette.topColor,
        animationSpec = tween(700),
        label = "playerBgTop",
    )
    val sampledMid by animateColorAsState(
        targetValue = visualPalette.middleColor,
        animationSpec = tween(700),
        label = "playerBgMid",
    )
    val sampledBottom by animateColorAsState(
        targetValue = visualPalette.bottomColor,
        animationSpec = tween(700),
        label = "playerBgBottom",
    )
    val lyricsScrimAlpha by animateFloatAsState(
        targetValue = if (showLyrics) 0.16f else 0.0f,
        animationSpec = tween(450),
        label = "playerLyricsScrim",
    )

    Box(
        modifier = Modifier
            .background(
                when {
                    customBackground != null -> ImmersivePlayerBaseColor
                    useVisualSampling -> sampledBottom
                    immersiveDark -> ImmersivePlayerBaseColor
                    else -> MaterialTheme.colorScheme.surfaceColorAtElevation(NavigationBarDefaults.Elevation)
                }
            )
            .fillMaxSize()
    ) {
        if (customBackground != null) {
            // 静态图只解码一次，由 Coil 缓存；不做模糊与逐帧动画
            AsyncImage(
                model = customBackground,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(customBackgroundOpacity),
            )
            // 保留深色遮罩，保证歌词与按钮在低透明度下仍然可读
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (showLyrics) 0.24f else 0.16f))
            )
        } else if (useVisualSampling) {
            val bottomDeep = lerp(sampledBottom, Color.Black, 0.14f)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.00f to sampledTop,
                            0.24f to lerp(sampledTop, sampledMid, 0.55f),
                            0.50f to sampledMid,
                            0.76f to lerp(sampledMid, sampledBottom, 0.55f),
                            0.90f to sampledBottom,
                            1.00f to bottomDeep,
                        )
                    )
            )

            if (useBlur) {
                AnimatedContent(
                    targetState = mediaMetadata,
                    transitionSpec = {
                        fadeIn(tween(900)).togetherWith(fadeOut(tween(900)))
                    },
                    label = "immersiveBlurBackground",
                ) { metadata ->
                    AsyncImage(
                        model = metadata?.getThumbnailModel(120, 120),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(96.dp)
                            .featheredVerticalEdges(topFraction = 0.24f, bottomFraction = 0.28f)
                            .alpha(if (showLyrics) 0.20f else 0.26f)
                    )
                }
            }

            if (lyricsScrimAlpha > 0.001f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = lyricsScrimAlpha))
                )
            }
        } else {
            var gradientColors by remember {
                mutableStateOf<List<Color>>(emptyList())
            }

            val legacyArtworkVersion = maxOf(
                LocalArtworkVersions.observeVersion(mediaMetadata?.localPath),
                LocalArtworkVersions.observeVersion(mediaMetadata?.thumbnailUrl),
            )
            LaunchedEffect(mediaMetadata, legacyArtworkVersion, useLegacyGradient) {
                if (!useLegacyGradient || context.isPowerSaver()) return@LaunchedEffect

                withContext(coilCoroutine) {
                    val result = context.imageLoader.execute(
                        ImageRequest.Builder(context)
                            .data(mediaMetadata?.getThumbnailModel(100, 100))
                            .allowHardware(false)
                            .build()
                    )

                    val bitmap = result.image?.toBitmap()?.extractGradientColors()
                    bitmap?.let {
                        gradientColors = it
                    }
                }
            }

            AnimatedContent(
                targetState = mediaMetadata,
                transitionSpec = {
                    fadeIn(tween(1000)).togetherWith(fadeOut(tween(1000)))
                }
            ) { metadata ->
                if (useBlur) {
                    Log.v(TAG, "PLR-2.2a")
                    AsyncImage(
                        model = LocalArtworkVersions.rememberResolvedModel(metadata?.getThumbnailModel(100, 100)),
                        contentDescription = null,
                        contentScale = if (immersiveDark) ContentScale.Crop else ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(100.dp)
                            .alpha(if (immersiveDark) 0.85f else 0.5f)
                    )
                }
            }

            AnimatedContent(
                targetState = gradientColors,
                transitionSpec = {
                    fadeIn(tween(1000)).togetherWith(fadeOut(tween(1000)))
                }
            ) { colors ->
                if (useLegacyGradient && colors.size >= 2) {
                    Log.v(TAG, "PLR-2.2b")
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.verticalGradient(colors), alpha = if (immersiveDark) 0.75f else 0.4f)
                    )
                }
            }

            if (immersiveDark) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.3f))
                )
            } else if (playerBackground != PlayerBackgroundStyle.FOLLOW_THEME && showLyrics) {
                Log.v(TAG, "PLR-2.2c")
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (useDarkTheme) Color.Black.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.5f))
                )
            }
        }
    }
}

private val ImmersivePlayerBaseColor = Color(0xFF1E1E22)
